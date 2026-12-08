package com.researchspace.core.util;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Documents that interrupting a thread running a command (as a cancelled document conversion does)
 * stops the wait and destroys the child process.
 */
@EnabledOnOs(OS.LINUX)
class CommandLineRunnerInterruptTest {

  @Test
  void interruptStopsWaitAndKillsChildProcess() throws Exception {
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<Integer> run =
          pool.submit(
              () -> new CommandLineRunner().runCommandReturningExitStatus("sleep 30", 60000));
      assertTrue(
          waitFor(CommandLineRunnerInterruptTest::sleepChildRunning, 5000),
          "sleep 30 never started");

      run.cancel(true);
      pool.shutdown();

      assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS), "runner did not return");
      assertTrue(waitFor(() -> !sleepChildRunning(), 3000), "sleep 30 still running");
    } finally {
      pool.shutdownNow();
    }
  }

  private static boolean sleepChildRunning() {
    return ProcessHandle.current()
        .descendants()
        .filter(ProcessHandle::isAlive)
        .anyMatch(p -> p.info().commandLine().map(c -> c.contains("sleep 30")).orElse(false));
  }

  private static boolean waitFor(BooleanSupplier condition, long millis)
      throws InterruptedException {
    long deadline = System.currentTimeMillis() + millis;
    while (System.currentTimeMillis() < deadline) {
      if (condition.getAsBoolean()) {
        return true;
      }
      Thread.sleep(50);
    }
    return condition.getAsBoolean();
  }
}
