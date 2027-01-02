package com.researchspace.spring.taskexecutors;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.Subject;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * For service methods that run as background threads using Spring's @Asynch annotation, this can
 * cause problems when doing permission lookups, since the the Shiro Subject is bound to a thread.
 *
 * <p>This class overrides methods where appropriate, in order to bind the subject to the thread to
 * be executed.
 */
public class ShiroThreadBindingSubjectThreadPoolExecutor extends ThreadPoolTaskExecutor {

  private static final long serialVersionUID = -5478877629946489046L;
  // for test introspection
  int configuredQueueCapacity;

  /**
   * Not used, this is just to report a value that is set into a private variable in superclass
   * rspac-2150
   *
   * @return
   */
  public int getConfiguredQueueCapacity() {
    return configuredQueueCapacity;
  }

  public static ThreadPoolTaskExecutor createNewExecutor(
      int corePoolSize, int maxPoolSize, int queueCapacity) {
    ShiroThreadBindingSubjectThreadPoolExecutor rc =
        new ShiroThreadBindingSubjectThreadPoolExecutor();
    rc.setCorePoolSize(corePoolSize);
    rc.setMaxPoolSize(maxPoolSize);
    rc.setQueueCapacity(queueCapacity);
    rc.configuredQueueCapacity = queueCapacity;
    return rc;
  }

  /**
   * Binds the current Shiro subject to the task. Cancelling the returned future also removes a
   * queued task from the queue, so callers that give up free its slot for new work at once.
   */
  @Override
  public <T> Future<T> submit(Callable<T> task) {
    ThreadPoolExecutor executor = getThreadPoolExecutor();
    Subject subject = SecurityUtils.getSubject();
    FutureTask<T> future = new QueueReleasingFutureTask<>(subject.associateWith(task), executor);
    try {
      executor.execute(future);
    } catch (RejectedExecutionException ex) {
      throw new TaskRejectedException(
          "Executor [" + executor + "] did not accept task: " + task, ex);
    }
    return future;
  }

  private static final class QueueReleasingFutureTask<T> extends FutureTask<T> {
    private final ThreadPoolExecutor executor;

    QueueReleasingFutureTask(Callable<T> callable, ThreadPoolExecutor executor) {
      super(callable);
      this.executor = executor;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      boolean cancelled = super.cancel(mayInterruptIfRunning);
      if (cancelled) {
        executor.remove(this);
      }
      return cancelled;
    }
  }
}
