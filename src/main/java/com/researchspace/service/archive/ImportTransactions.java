package com.researchspace.service.archive;

import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs one archive import step (setup, a Gallery item, a document, the link fix-up) in its own
 * transaction, so a failure rolls back that step alone. When the import runs inside a caller's
 * transaction (example content for a new user), the step runs directly in it instead: a joined
 * {@link TransactionTemplate} would mark the caller's transaction rollback-only on any exception,
 * including the ones the import catches and reports, and the caller's commit would then fail.
 */
final class ImportTransactions {

  private ImportTransactions() {}

  static <T> T inOwnTransaction(PlatformTransactionManager transactionManager, Supplier<T> step) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      return step.get();
    }
    return new TransactionTemplate(transactionManager).execute(status -> step.get());
  }

  static void inOwnTransactionWithoutResult(
      PlatformTransactionManager transactionManager, Runnable step) {
    inOwnTransaction(
        transactionManager,
        () -> {
          step.run();
          return null;
        });
  }
}
