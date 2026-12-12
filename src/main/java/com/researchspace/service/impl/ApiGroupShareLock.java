package com.researchspace.service.impl;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Serialises the group shares that API document creation triggers.
 *
 * <p>Sharing a record with a group adds a permission to the group and saves the group row, which is
 * versioned. Two API creates that share into the same group at the same time therefore race on that
 * row, and the loser fails with an optimistic-lock error after its document has been committed,
 * leaving it unshared and without the posted field content. This lock covers:
 *
 * <ul>
 *   <li>the explicit share into a shared folder or notebook named by {@code parentFolderId};
 *   <li>the create step for users with autoshare groups: the autoshare listener shares the new
 *       document in its own transaction once the create commits, in the calling thread.
 * </ul>
 *
 * <p>One lock covers all groups, so shares into different groups also wait for each other, but only
 * for the share itself. Creates without a shared target and without autoshare do not take it.
 *
 * <p>The lock is released when the action returns, so the share must have committed by then. That
 * holds only when this class is called outside a transaction: inside one, the share commits after
 * unlock and concurrent shares race again. A warning is logged once if that happens. Any change
 * that wraps API document creation in a single transaction (for example to save the fields with the
 * create, RSDEV-1966) must keep these calls outside it.
 *
 * <p>Other writers of the same rows (sharing from the UI or the sharing API, group edits) do not
 * take this lock, so a concurrent one can still fail the share step, as before. The lock lives in
 * this JVM, which is enough for a single-node deployment.
 *
 * <p>Deliberately not a {@code *Manager} and not transactional, so no transaction wraps the lock.
 * It lives in the root context so the root and servlet copies of the API beans share one lock.
 */
@Slf4j
@Component
public class ApiGroupShareLock {

  private final Lock lock = new ReentrantLock();
  private final AtomicBoolean transactionWarningLogged = new AtomicBoolean();

  /**
   * Runs {@code action} while holding the group share lock.
   *
   * @param action the share, or the create that triggers an autoshare; must commit before it
   *     returns
   * @return the action's result
   */
  public <T> T callLocked(Supplier<T> action) {
    if (TransactionSynchronizationManager.isActualTransactionActive()
        && transactionWarningLogged.compareAndSet(false, true)) {
      log.warn(
          "API group share called inside a transaction: the share commits after the lock is"
              + " released, so concurrent shares into one group can fail");
    }
    lock.lock();
    try {
      return action.get();
    } finally {
      lock.unlock();
    }
  }
}
