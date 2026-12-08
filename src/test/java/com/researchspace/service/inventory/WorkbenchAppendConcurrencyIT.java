package com.researchspace.service.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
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
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * A fast-path append held open after its first item, overlapping another workbench writer for the
 * same user (RSDEV-1974). After both commit, every workbench coordinate is unique and every counter
 * equals an SQL count of what the workbench holds.
 */
public class WorkbenchAppendConcurrencyIT extends RealTransactionSpringTestBase {

  private static final String NEEDS_EVERY_WRITER_LOCKED =
      "Needs the S38b workbench-lock ticket (to be filed): every workbench writer locks the"
          + " workbench first. Enable when it lands; must pass before RSDEV-1974 merges";

  private @Autowired WorkbenchAppendContext workbenchAppendContext;

  private User user;
  private Long workbenchId;
  private JdbcTemplate jdbc;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    user = createAndSaveUser(getRandomAlphabeticString("wbconc"));
    initUsers(user);
    logoutAndLoginAs(user);
    jdbc = new JdbcTemplate(dataSource);
    sampleApiMgr.createNewApiSample(WorkbenchAppendIT.sampleWithSubSamples("seed", 5), user);
    workbenchId =
        jdbc.queryForObject(
            "select id from Container where owner_id=? and containerType='WORKBENCH'",
            Long.class,
            user.getId());
  }

  @Test
  public void sampleCreateOverlappingAtomicBulkCreate() throws Exception {
    assertOverlapKeepsWorkbenchExact(
        () -> sampleApiMgr.createNewApiSample(new ApiSampleWithFullSubSamples("other"), user));
  }

  @Disabled(NEEDS_EVERY_WRITER_LOCKED)
  @Test
  public void instrumentCreateOverlappingAtomicBulkCreate() throws Exception {
    assertOverlapKeepsWorkbenchExact(() -> createBasicInstrumentForUser(user, "instrument"));
  }

  @Disabled(NEEDS_EVERY_WRITER_LOCKED)
  @Test
  public void moveOntoWorkbenchOverlappingAtomicBulkCreate() throws Exception {
    ApiContainer shelf = createBasicContainerForUser(user, "shelf");
    ApiSubSample stored = new ApiSubSample("stored");
    stored.setParentContainer(shelf);
    ApiSampleWithFullSubSamples onShelf = new ApiSampleWithFullSubSamples("onShelf");
    onShelf.setSubSamples(new ArrayList<>(List.of(stored)));
    Long storedId = sampleApiMgr.createNewApiSample(onShelf, user).getSubSamples().get(0).getId();
    ApiContainer workbenchRef = new ApiContainer();
    workbenchRef.setId(workbenchId);

    assertOverlapKeepsWorkbenchExact(
        () -> {
          ApiSubSample move = new ApiSubSample();
          move.setId(storedId);
          move.setParentContainer(workbenchRef);
          subSampleApiMgr.updateApiSubSample(move, user);
        });
  }

  /**
   * Thread A runs an atomic bulk create of two samples on the fast path and pauses after placing
   * the first; {@code otherWriter} then runs on thread B and must not finish while A is paused.
   */
  private void assertOverlapKeepsWorkbenchExact(Runnable otherWriter) throws Exception {
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    Object sampleManager = AopTestUtils.getUltimateTargetObject(sampleApiMgr);
    Object bulkManager = AopTestUtils.getUltimateTargetObject(inventoryBulkOpApiMgr);
    WorkbenchAppendContext spy = pauseBeforeSecondItem(held, release);
    ReflectionTestUtils.setField(sampleManager, "workbenchAppendContext", spy);
    ReflectionTestUtils.setField(bulkManager, "workbenchAppendContext", spy);
    try {
      Future<?> bulk =
          pool.submit(
              () -> {
                List<ApiInventoryRecordInfo> records =
                    new ArrayList<>(
                        List.of(
                            new ApiSampleWithFullSubSamples("bulk0"),
                            new ApiSampleWithFullSubSamples("bulk1")));
                assertEquals(
                    2,
                    inventoryBulkOpApiMgr
                        .runBulkOperation(
                            new InventoryBulkOperationConfig(
                                BulkApiOperationType.CREATE, records, true, user))
                        .getSuccessCount());
              });
      assertTrue(held.await(30, TimeUnit.SECONDS));

      Future<?> other = pool.submit(otherWriter);
      assertThrows(
          TimeoutException.class,
          () -> other.get(2, TimeUnit.SECONDS),
          "the other writer must wait for the paused bulk create");
      release.countDown();
      bulk.get(30, TimeUnit.SECONDS);
      other.get(30, TimeUnit.SECONDS);
    } finally {
      release.countDown();
      pool.shutdownNow();
      ReflectionTestUtils.setField(sampleManager, "workbenchAppendContext", workbenchAppendContext);
      ReflectionTestUtils.setField(bulkManager, "workbenchAppendContext", workbenchAppendContext);
    }

    List<Integer> coords =
        jdbc.queryForList(
            "select coordX from ContainerLocation where container_id=? order by coordX",
            Integer.class,
            workbenchId);
    assertEquals(coords.size(), coords.stream().distinct().count(), "duplicate coordX: " + coords);
    assertEquals(
        0,
        jdbc.queryForObject(
            "select count(*) from ContainerLocation where container_id=? and coordY<>1",
            Integer.class,
            workbenchId));
    WorkbenchAppendIT.assertWorkbenchCountersMatchStoredRecords(jdbc, workbenchId);
  }

  /** Pauses the bulk create's thread at its third lock call, after its first item is placed. */
  private WorkbenchAppendContext pauseBeforeSecondItem(
      CountDownLatch held, CountDownLatch release) {
    WorkbenchAppendContext spy = Mockito.spy(workbenchAppendContext);
    AtomicInteger bulkThreadCalls = new AtomicInteger();
    Thread[] bulkThread = new Thread[1];
    doAnswer(
            invocation -> {
              if (bulkThread[0] == null) {
                bulkThread[0] = Thread.currentThread();
              }
              if (Thread.currentThread() == bulkThread[0]
                  && bulkThreadCalls.incrementAndGet() == 3) {
                held.countDown();
                release.await(30, TimeUnit.SECONDS);
              }
              return invocation.callRealMethod();
            })
        .when(spy)
        .lockWorkbench(any());
    return spy;
  }
}
