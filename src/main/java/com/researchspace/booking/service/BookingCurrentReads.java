package com.researchspace.booking.service;

import com.researchspace.api.ConcurrentChangeClassifier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Converts a database-rejected scheduling snapshot into a retryable booking conflict. */
public final class BookingCurrentReads {
  private static final Logger log = LoggerFactory.getLogger(BookingCurrentReads.class);

  /** MariaDB ER_CHECKREAD: the row changed after this transaction's snapshot. */
  private static final int SNAPSHOT_REJECTED = 1020;

  private BookingCurrentReads() {}

  public static <T> T read(Supplier<T> query) {
    try {
      return query.get();
    } catch (RuntimeException exception) {
      if (!ConcurrentChangeClassifier.isConcurrentChange(exception)
          || (!ConcurrentChangeClassifier.hasSqlErrorCode(exception, SNAPSHOT_REJECTED)
              && !ConcurrentChangeClassifier.isStale(exception))) {
        throw exception;
      }
      log.warn("Scheduling state changed during a locking read", exception);
      throw new BookingConcurrentModificationException(exception);
    }
  }
}
