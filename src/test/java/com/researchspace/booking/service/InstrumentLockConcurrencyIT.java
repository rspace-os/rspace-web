package com.researchspace.booking.service;

import static com.researchspace.testutils.ConcurrencyTestSupport.await;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.dao.InstrumentDao;
import com.researchspace.testutils.ConcurrencyTestSupport;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class InstrumentLockConcurrencyIT extends RealTransactionSpringTestBase {
  private final InstrumentDao instruments;

  @Autowired
  InstrumentLockConcurrencyIT(InstrumentDao instruments) {
    this.instruments = instruments;
  }

  @Test
  void sortedInstrumentLocksDoNotLockTheOwnerBeforeTheRemainingInstruments() throws Exception {
    var owner = createInitAndLoginAnyUser();
    long first = createBasicInstrumentForUser(owner, "First lock target").getId();
    long second = createBasicInstrumentForUser(owner, "Second lock target").getId();
    assertTrue(first < second);
    var firstLocked = new CountDownLatch(1);
    var secondLocked = new CountDownLatch(1);
    var workers = Executors.newFixedThreadPool(2);
    try {
      var batch =
          workers.submit(
              () ->
                  new TransactionTemplate(getTxMger())
                      .executeWithoutResult(
                          status -> {
                            assertTrue(instruments.lockById(first).isPresent());
                            firstLocked.countDown();
                            await(secondLocked);
                            assertTrue(instruments.lockById(second).isPresent());
                          }));
      var single =
          workers.submit(
              () ->
                  new TransactionTemplate(getTxMger())
                      .executeWithoutResult(
                          status -> {
                            await(firstLocked);
                            // Stop after the single-target writer owns its instrument row, before
                            // refresh.
                            sessionFactory
                                .getCurrentSession()
                                .createNativeQuery(
                                    "select id from InstrumentEntity where id = :id for update",
                                    Long.class)
                                .setParameter("id", second)
                                .getSingleResult();
                            secondLocked.countDown();
                            assertTrue(instruments.lockById(second).isPresent());
                          }));
      batch.get(30, TimeUnit.SECONDS);
      single.get(30, TimeUnit.SECONDS);
    } finally {
      firstLocked.countDown();
      secondLocked.countDown();
      ConcurrencyTestSupport.shutdown(workers, Duration.ofSeconds(30));
    }
  }
}
