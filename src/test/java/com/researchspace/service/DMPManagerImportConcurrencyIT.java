package com.researchspace.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Two imports of the same new plan by one user at the same time save it once. */
class DMPManagerImportConcurrencyIT extends RealTransactionSpringTestBase {

  private @Autowired DMPManager dmpManager;
  private @Autowired PlatformTransactionManager transactionManager;
  private @Autowired JdbcTemplate jdbcTemplate;

  @Test
  void overlappingFirstImportsOfAPlanSaveOneRow() throws Exception {
    User user = createInitAndLoginAnyUser();
    DmpDto plan = new DmpDto("4001", "Plan", DMPSource.DMP_ONLINE, null, null);
    CountDownLatch firstSaved = new CountDownLatch(1);
    CountDownLatch finishFirst = new CountDownLatch(1);
    ExecutorService threads = Executors.newFixedThreadPool(2);
    try {
      // the first import's transaction stays open until the second import has started
      Future<?> first =
          threads.submit(
              () ->
                  new TransactionTemplate(transactionManager)
                      .executeWithoutResult(
                          status -> {
                            dmpManager.saveImportedPlan(user, plan, null, List.of());
                            firstSaved.countDown();
                            awaitQuietly(finishFirst);
                          }));
      assertTrue(firstSaved.await(30, SECONDS));
      Future<?> second =
          threads.submit(() -> dmpManager.saveImportedPlan(user, plan, null, List.of()));

      assertThrows(TimeoutException.class, () -> second.get(2, SECONDS));
      finishFirst.countDown();
      first.get(30, SECONDS);
      second.get(30, SECONDS);
    } finally {
      finishFirst.countDown();
      threads.shutdownNow();
    }

    assertEquals(
        1,
        jdbcTemplate.queryForObject(
            "select count(*) from DMPUser where user_id = ? and dmpId = '4001'",
            Integer.class,
            user.getId()));
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(30, SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
