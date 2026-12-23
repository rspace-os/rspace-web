package com.researchspace.spring.taskexecutors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@ExtendWith(MockitoExtension.class)
class ShiroThreadBindingSubjectThreadPoolExecutorTest {

  @Mock Subject subject;

  // released after each test, so a failed assertion cannot leave the worker holding the JVM open
  private final CountDownLatch release = new CountDownLatch(1);
  private ThreadPoolTaskExecutor pool;

  @BeforeEach
  void setUp() {
    when(subject.associateWith(any(Callable.class))).thenAnswer(inv -> inv.getArgument(0));
    ThreadContext.bind(subject);
    pool = ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor(1, 1, 1);
    pool.initialize();
  }

  @AfterEach
  void tearDown() {
    release.countDown();
    pool.shutdown();
    ThreadContext.unbindSubject();
  }

  @Test
  void cancellingAQueuedTaskFreesItsQueueSlot() throws Exception {
    CountDownLatch workerBusy = new CountDownLatch(1);
    pool.submit(
        () -> {
          workerBusy.countDown();
          release.await();
          return null;
        });
    assertTrue(workerBusy.await(5, TimeUnit.SECONDS));
    Future<Object> queued = pool.submit(() -> null);
    assertThrows(TaskRejectedException.class, () -> pool.submit(() -> null));

    queued.cancel(true);

    Future<String> fresh = pool.submit(() -> "ran");
    release.countDown();
    assertEquals("ran", fresh.get(5, TimeUnit.SECONDS));
  }
}
