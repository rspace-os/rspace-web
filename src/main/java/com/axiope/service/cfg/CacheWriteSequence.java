package com.axiope.service.cfg;

import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Counts committed writes to the {@link CommitOrderedCache}s, so a read can tell whether a write
 * committed after its transaction began. Registered on the transaction manager, it records the
 * count when each transaction begins. Under MariaDB's repeatable-read default, a transaction's
 * snapshot starts with its first read, after that point, so a read whose recorded count is still
 * current cannot have loaded data older than the last write.
 */
public class CacheWriteSequence implements TransactionExecutionListener {

  private final ThreadLocal<Long> beginning = new ThreadLocal<>();
  private long writes;

  @Override
  public void beforeBegin(TransactionExecution transaction) {
    beginning.set(current());
  }

  @Override
  public void afterBegin(TransactionExecution transaction, Throwable beginFailure) {
    Long writesAtBegin = beginning.get();
    beginning.remove();
    if (beginFailure == null
        && writesAtBegin != null
        && TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new Begin(writesAtBegin));
    }
  }

  /**
   * The write count a read starting now must still see when it fills the cache: the count when the
   * current transaction began, or the current count outside a transaction this listener saw begin,
   * where each statement reads the latest committed data.
   */
  long readStart() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      for (TransactionSynchronization synchronization :
          TransactionSynchronizationManager.getSynchronizations()) {
        if (synchronization instanceof Begin begin) {
          return begin.writes();
        }
      }
    }
    return current();
  }

  /** Runs {@code fill} only if no write has committed since {@code readStart}. */
  synchronized void fillIfCurrent(long readStart, Runnable fill) {
    if (writes == readStart) {
      fill.run();
    }
  }

  /** Counts a committed write and runs its {@code invalidation} before any later fill. */
  synchronized void write(Runnable invalidation) {
    writes++;
    invalidation.run();
  }

  private synchronized long current() {
    return writes;
  }

  /** Marks the write count when the current transaction began. */
  private record Begin(long writes) implements TransactionSynchronization {}
}
