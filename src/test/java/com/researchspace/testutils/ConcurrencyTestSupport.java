package com.researchspace.testutils;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Bounded waits for tests that coordinate threads, failing the test instead of hanging. */
public final class ConcurrencyTestSupport {

  private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);

  private ConcurrencyTestSupport() {}

  /** Waits up to 20 seconds for the latch. */
  public static void await(CountDownLatch latch) {
    await(latch, DEFAULT_TIMEOUT);
  }

  /** Waits for the latch, failing on timeout or interruption. */
  public static void await(CountDownLatch latch, Duration timeout) {
    try {
      if (!latch.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
        throw new AssertionError("Timed out after " + timeout + " waiting for a test step");
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new AssertionError(exception);
    }
  }

  /** Interrupts the executor's tasks and fails unless it stops within 20 seconds. */
  public static void shutdown(ExecutorService executor) {
    shutdown(executor, DEFAULT_TIMEOUT);
  }

  /** Interrupts the executor's tasks and fails unless it stops within the timeout. */
  public static void shutdown(ExecutorService executor, Duration timeout) {
    executor.shutdownNow();
    try {
      if (!executor.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
        throw new AssertionError("Executor did not stop within " + timeout);
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new AssertionError(exception);
    }
  }
}
