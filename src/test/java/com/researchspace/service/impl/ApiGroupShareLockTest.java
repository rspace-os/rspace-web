package com.researchspace.service.impl;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ApiGroupShareLockTest {

  private final ApiGroupShareLock lock = new ApiGroupShareLock();

  @Test
  void concurrentCallsAreSerialised() throws Exception {
    AtomicInteger inside = new AtomicInteger();
    AtomicInteger maxInside = new AtomicInteger();
    int threads = 8;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Integer>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        int id = i;
        results.add(
            executor.submit(
                () -> {
                  start.await();
                  return lock.callLocked(
                      () -> {
                        maxInside.accumulateAndGet(inside.incrementAndGet(), Math::max);
                        sleepBriefly();
                        inside.decrementAndGet();
                        return id;
                      });
                }));
      }
      start.countDown();
      for (int i = 0; i < threads; i++) {
        assertEquals(i, results.get(i).get(10, SECONDS));
      }
    } finally {
      start.countDown();
      executor.shutdownNow();
    }

    assertEquals(1, maxInside.get());
  }

  private static void sleepBriefly() {
    try {
      Thread.sleep(20);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
