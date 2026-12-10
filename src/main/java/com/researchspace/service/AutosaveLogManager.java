package com.researchspace.service;

import java.time.Instant;

/**
 * Transactional access to the {@code FieldAutosaveLog} table for {@link
 * com.researchspace.service.impl.AutosaveLogPurgeJob}. Each call runs in its own transaction.
 */
public interface AutosaveLogManager {

  /**
   * @return the lowest autosave log id, or {@code null} if there are no rows
   */
  Long getLowestAutosaveLogId();

  /**
   * @return the highest autosave log id, or {@code null} if there are no rows
   */
  Long getHighestAutosaveLogId();

  /**
   * Deletes autosave log rows with {@code fromId <= id < toIdExclusive} created before {@code
   * cutoff}, in one transaction.
   *
   * @return the number of rows deleted
   */
  int deleteAutosaveLogsCreatedBefore(long fromId, long toIdExclusive, Instant cutoff);
}
