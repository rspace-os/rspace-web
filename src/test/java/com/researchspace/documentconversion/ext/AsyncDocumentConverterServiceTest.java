package com.researchspace.documentconversion.ext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.spring.taskexecutors.ShiroThreadBindingSubjectThreadPoolExecutor;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@ExtendWith(MockitoExtension.class)
class AsyncDocumentConverterServiceTest {

  private static final String BUSY = "converter busy";
  private static final String FAILED = "conversion failed";

  @Mock AsyncDocConverterService runner;
  @Mock Convertible toConvert;

  private final File outfile = new File("out.png");
  private final List<ThreadPoolTaskExecutor> pools = new ArrayList<>();
  private final List<ExecutorService> callers = new ArrayList<>();
  // released after each test, so a failed assertion cannot leave workers holding the JVM open
  private final CountDownLatch release = new CountDownLatch(1);

  @AfterEach
  void shutdown() {
    release.countDown();
    pools.forEach(ThreadPoolTaskExecutor::shutdown);
    callers.forEach(ExecutorService::shutdownNow);
    ThreadContext.unbindSubject();
  }

  private ThreadPoolTaskExecutor pool(int threads, int queue) {
    ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
    pool.setCorePoolSize(threads);
    pool.setMaxPoolSize(threads);
    pool.setQueueCapacity(queue);
    pool.initialize();
    pools.add(pool);
    return pool;
  }

  private AsyncDocumentConverterService service(int waitSeconds) {
    return new AsyncDocumentConverterService(runner, waitSeconds, () -> BUSY, () -> FAILED);
  }

  /** Each job counts its start, then holds its worker until released, even if interrupted. */
  private void submitBlockingJobs(ThreadPoolTaskExecutor pool, AtomicInteger started) {
    when(runner.submitAsync(any(Convertible.class), anyString(), any(File.class)))
        .thenAnswer(
            inv ->
                pool.submit(
                    () -> {
                      started.incrementAndGet();
                      awaitUninterruptibly(release);
                      return new ConversionResult(outfile, "image/png");
                    }));
  }

  private static void awaitUninterruptibly(CountDownLatch latch) {
    while (true) {
      try {
        latch.await();
        return;
      } catch (InterruptedException e) {
        // keep holding the worker, like a conversion that ignores the interrupt
      }
    }
  }

  @Test
  void timedOutQueuedJobsNeverStart() throws Exception {
    ThreadPoolTaskExecutor pool = pool(2, 20);
    AtomicInteger started = new AtomicInteger();
    submitBlockingJobs(pool, started);
    AsyncDocumentConverterService service = service(1);

    ExecutorService callerPool = Executors.newFixedThreadPool(10);
    callers.add(callerPool);
    List<Future<ConversionResult>> results = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      results.add(callerPool.submit(() -> service.convert(toConvert, "png", outfile)));
    }
    for (Future<ConversionResult> result : results) {
      ConversionResult r = result.get(10, TimeUnit.SECONDS);
      assertFalse(r.isSuccessful());
      assertTrue(r.isTransientFailure());
      assertEquals(BUSY, r.getErrorMsg());
    }

    release.countDown();
    pool.getThreadPoolExecutor().shutdown();
    assertTrue(pool.getThreadPoolExecutor().awaitTermination(10, TimeUnit.SECONDS));
    assertEquals(2, started.get(), "only the jobs already running when callers gave up start");
  }

  @Test
  void expiredQueuedConversionFreesItsQueueSlotOnTheProductionExecutor(@Mock Subject subject) {
    when(subject.associateWith(any(Callable.class))).thenAnswer(inv -> inv.getArgument(0));
    ThreadContext.bind(subject);
    ThreadPoolTaskExecutor pool =
        ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor(1, 1, 1);
    pool.initialize();
    pools.add(pool);
    AtomicInteger started = new AtomicInteger();
    submitBlockingJobs(pool, started);
    runner.submitAsync(toConvert, "png", outfile);

    ConversionResult expired = service(1).convert(toConvert, "png", outfile);

    assertTrue(expired.isTransientFailure());
    // the worker is still busy; a fresh conversion only fits if the expired one left the queue
    runner.submitAsync(toConvert, "png", outfile);
    assertEquals(1, started.get());
  }

  @Test
  void queueFullReturnsTransientResult() throws Exception {
    ThreadPoolTaskExecutor pool = pool(1, 1);
    AtomicInteger started = new AtomicInteger();
    submitBlockingJobs(pool, started);
    runner.submitAsync(toConvert, "png", outfile);
    runner.submitAsync(toConvert, "png", outfile);

    ConversionResult result = service(30).convert(toConvert, "png", outfile);

    assertFalse(result.isSuccessful());
    assertTrue(result.isTransientFailure());
    assertEquals(BUSY, result.getErrorMsg());
  }

  @Test
  void executionExceptionReturnsNonTransientFailure() {
    when(runner.submitAsync(toConvert, "png", outfile))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("bad document")));

    ConversionResult result = service(30).convert(toConvert, "png", outfile);

    assertFalse(result.isSuccessful());
    assertFalse(result.isTransientFailure());
    assertEquals(FAILED, result.getErrorMsg());
  }

  @Test
  void defaultConstructorResolvesCatalogMessagesWithoutDiagnostics() {
    when(runner.submitAsync(toConvert, "png", outfile))
        .thenReturn(
            CompletableFuture.failedFuture(new IllegalStateException("/tmp/aspose-42 exit 3")));

    ConversionResult result =
        new AsyncDocumentConverterService(runner).convert(toConvert, "png", outfile);

    assertEquals("Document conversion failed.", result.getErrorMsg());
    assertThat(result.getErrorMsg()).doesNotContain("aspose-42");
  }

  @Test
  void interruptRestoresFlagAndCancels() {
    CompletableFuture<ConversionResult> neverCompletes = new CompletableFuture<>();
    when(runner.submitAsync(toConvert, "png", outfile)).thenReturn(neverCompletes);

    Thread.currentThread().interrupt();
    try {
      ConversionResult result = service(30).convert(toConvert, "png", outfile);

      assertTrue(Thread.currentThread().isInterrupted());
      assertTrue(result.isTransientFailure());
      assertTrue(neverCompletes.isCancelled());
    } finally {
      Thread.interrupted();
    }
  }
}
