package com.researchspace.search.impl;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.commons.lang3.time.DurationFormatUtils;
import org.hibernate.search.mapper.pojo.massindexing.MassIndexingMonitor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs the progress of a search index rebuild every {@link #LOG_EVERY} items, and a summary when it
 * completes. Its logger is kept at INFO in log4j2.xml so production logs show it. Also serves as
 * the Hibernate Search mass indexer's monitor, whose methods may be called from several threads.
 */
public class IndexRebuildProgress implements MassIndexingMonitor {

  static final int LOG_EVERY = 1000;

  private static final Logger log = LoggerFactory.getLogger(IndexRebuildProgress.class);

  private final String indexName;
  private final String doneLabel;
  private final long total;
  private final long startNanos = System.nanoTime();
  private final AtomicLong indexed = new AtomicLong();

  public IndexRebuildProgress(String indexName, String doneLabel, long total) {
    this.indexName = indexName;
    this.doneLabel = doneLabel;
    this.total = total;
  }

  // the total is counted up front: the mass indexer adds each entity type's count only when it
  // starts indexing that type, which makes the percentage jump back
  @Override
  public void addToTotalCount(long increment) {}

  @Override
  public void documentsAdded(long increment) {
    long previous = indexed.getAndAdd(increment);
    long current = previous + increment;
    if (previous / LOG_EVERY < current / LOG_EVERY) {
      log.info(
          "{}: {} of {} {} ({}%)",
          indexName, current, total, doneLabel, total == 0 ? 0 : current * 100 / total);
    }
  }

  // the mass indexer reports failures to its own failure handler, not to this monitor
  @Override
  public void indexingCompleted() {
    long indexedCount = indexed.get();
    logSummary(indexedCount, Math.max(0, total - indexedCount) + " not " + doneLabel);
  }

  /** Summary for a caller that counts its own failures; it may have stopped early. */
  public void indexingCompleted(long failed) {
    long indexedCount = indexed.get();
    long notAttempted = total - indexedCount - failed;
    logSummary(
        indexedCount,
        failed + " failed" + (notAttempted > 0 ? ", " + notAttempted + " not attempted" : ""));
  }

  /**
   * Summary for a caller whose rebuild was aborted by {@code cause}. Items it added but could not
   * commit are not searchable, so the summary counts committed items separately.
   */
  public void indexingAborted(long failed, long committed, Throwable cause) {
    long added = indexed.get();
    long notAttempted = total - added - failed;
    log.warn(
        "{}: rebuild aborted after {}, {} of {} added, {} committed, {} failed{}: {}",
        indexName,
        elapsed(),
        added,
        total,
        committed,
        failed,
        notAttempted > 0 ? ", " + notAttempted + " not attempted" : "",
        cause.toString());
  }

  private String elapsed() {
    return DurationFormatUtils.formatDurationHMS(
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
  }

  private void logSummary(long indexedCount, String outcome) {
    log.info(
        "{}: rebuild ended after {}, {} of {} {}, {}",
        indexName,
        elapsed(),
        indexedCount,
        total,
        doneLabel,
        outcome);
  }

  @Override
  public void documentsBuilt(long increment) {}

  @Override
  public void entitiesLoaded(long increment) {}
}
