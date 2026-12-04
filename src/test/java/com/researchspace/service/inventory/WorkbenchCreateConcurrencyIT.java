package com.researchspace.service.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationResult;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.dao.ContainerDao;
import com.researchspace.model.User;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Parallel creates for one user must queue on the workbench, not deadlock or lose counts. */
public class WorkbenchCreateConcurrencyIT extends RealTransactionSpringTestBase {

  private @Autowired ContainerDao containerDao;

  private User user;
  private Long workbenchId;
  private JdbcTemplate jdbc;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    user = createAndSaveUser(getRandomAlphabeticString("wb"));
    initUsers(user);
    logoutAndLoginAs(user);
    createBasicSampleForUser(user);
    jdbc = new JdbcTemplate(dataSource);
    workbenchId =
        jdbc.queryForObject(
            "select id from Container where owner_id=? and containerType='WORKBENCH'",
            Long.class,
            user.getId());
  }

  @Test
  public void overlappingCreatesKeepWorkbenchCountExact() throws Exception {
    assertSecondCreateWaitsAndCountStaysExact(
        () -> sampleApiMgr.createNewApiSample(newSample("second"), user));
  }

  @Test
  public void overlappingBulkCreateKeepsWorkbenchCountExact() throws Exception {
    List<ApiInventoryRecordInfo> records =
        new ArrayList<>(List.of(newSample("bulk1"), newSample("bulk2")));
    assertSecondCreateWaitsAndCountStaysExact(
        () -> {
          ApiInventoryBulkOperationResult result =
              inventoryBulkOpApiMgr.runBulkOperation(
                  new InventoryBulkOperationConfig(
                      BulkApiOperationType.CREATE, records, true, user));
          assertEquals(2, result.getSuccessCount());
        });
  }

  @Test
  public void parallelCreatesForOneUserAllSucceed() throws Exception {
    CountDownLatch startLine = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<?>> creates = new ArrayList<>();
      for (int i = 0; i < 10; i++) {
        String name = "parallel" + i;
        creates.add(
            pool.submit(
                () -> {
                  startLine.await();
                  return sampleApiMgr.createNewApiSample(newSample(name), user);
                }));
      }
      startLine.countDown();
      for (Future<?> create : creates) {
        create.get(60, TimeUnit.SECONDS);
      }
      assertEquals(11, storedSubSampleCount());
      assertEquals(storedSubSampleCount(), workbenchSubSampleCount());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  public void lockedWorkbenchLeavesTheUsersOtherContainersWritable() throws Exception {
    List<ApiContainer> containers = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      containers.add(createBasicContainerForUser(user, "shelf" + i));
    }
    Long otherContainerId = containers.get(10).getId();
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<?> locking =
          pool.submit(
              () ->
                  new TransactionTemplate(getTxMger())
                      .executeWithoutResult(
                          tx -> {
                            assertEquals(workbenchId, containerDao.lockWorkbenchForUser(user));
                            held.countDown();
                            awaitQuietly(release);
                          }));
      assertTrue(held.await(30, TimeUnit.SECONDS));

      // through the owner_id index alone the lock would cover every container the user owns
      Future<Integer> update =
          pool.submit(
              () ->
                  jdbc.update(
                      "update Container set description='moved' where id=?", otherContainerId));
      assertEquals(1, update.get(10, TimeUnit.SECONDS));

      release.countDown();
      locking.get(30, TimeUnit.SECONDS);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  /**
   * Thread A creates a sample and holds its transaction open; then {@code secondCreate} runs in its
   * own transaction and must wait for A, and recount the workbench from A's committed data.
   */
  private void assertSecondCreateWaitsAndCountStaysExact(Runnable secondCreate) throws Exception {
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<?> first =
          pool.submit(
              () ->
                  new TransactionTemplate(getTxMger())
                      .executeWithoutResult(
                          tx -> {
                            sampleApiMgr.createNewApiSample(newSample("first"), user);
                            sessionFactory.getCurrentSession().flush();
                            held.countDown();
                            awaitQuietly(release);
                          }));
      assertTrue(held.await(30, TimeUnit.SECONDS));

      Future<?> second = pool.submit(secondCreate);
      assertThrows(
          TimeoutException.class,
          () -> second.get(2, TimeUnit.SECONDS),
          "the second create must wait for the first");
      release.countDown();
      first.get(30, TimeUnit.SECONDS);
      second.get(30, TimeUnit.SECONDS);

      assertEquals(
          storedSubSampleCount(),
          workbenchSubSampleCount(),
          "the workbench count must include the subsamples of both creates");
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  private ApiSampleWithFullSubSamples newSample(String name) {
    return new ApiSampleWithFullSubSamples(name);
  }

  private int workbenchSubSampleCount() {
    return jdbc.queryForObject(
        "select contentCountSubSamples from Container where id=?", Integer.class, workbenchId);
  }

  private int storedSubSampleCount() {
    return jdbc.queryForObject(
        "select count(*) from SubSample ss join ContainerLocation cl on ss.parentLocation_id=cl.id"
            + " where cl.container_id=?",
        Integer.class,
        workbenchId);
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
