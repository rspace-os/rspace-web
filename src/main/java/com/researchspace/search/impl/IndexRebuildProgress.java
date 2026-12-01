package com.researchspace.search.impl;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.commons.lang3.time.DurationFormatUtils;
import org.hibernate.search.mapper.pojo.massindexing.MassIndexingMonitor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs the progress of a search index rebuild every {@link #LOG_EVERY} indexed items, and a summary
 * when it completes. Its logger is kept at INFO in log4j2.xml so production logs show it. Also
 * serves as the Hibernate Search mass indexer's monitor, whose methods may be called from several
 * threads.
 */
public class IndexRebuildProgress implements MassIndexingMonitor {

  static final int LOG_EVERY = 1000;

  private static final Logger log = LoggerFactory.getLogger(IndexRebuildProgress.class);

  private final String indexName;
  private final long total;
  private final boolean countsFailures;
  private final long startNanos = System.nanoTime();
  private final AtomicLong indexed = new AtomicLong();
  private final AtomicLong failed = new AtomicLong();

  public IndexRebuildProgress(String indexName, long total) {
    this(indexName, total, false);
  }

  private IndexRebuildProgress(String indexName, long total, boolean countsFailures) {
    this.indexName = indexName;
    this.total = total;
    this.countsFailures = countsFailures;
  }

  /** For a caller that reports each failed item with {@link #documentFailed()}. */
  public static IndexRebuildProgress countingFailures(String indexName, long total) {
    return new IndexRebuildProgress(indexName, total, true);
  }

  public void documentFailed() {
    failed.incrementAndGet();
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
          "{}: {} of {} indexed ({}%)",
          indexName, current, total, total == 0 ? 0 : current * 100 / total);
    }
  }

  @Override
  public void indexingCompleted() {
    String duration =
        DurationFormatUtils.formatDurationHMS(
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
    long indexedCount = indexed.get();
    if (countsFailures) {
      log.info(
          "{}: rebuild ended after {}, {} of {} indexed, {} failed",
          indexName,
          duration,
          indexedCount,
          total,
          failed.get());
    } else {
      // the mass indexer reports failures to its own failure handler, not to this monitor
      log.info(
          "{}: rebuild ended after {}, {} of {} indexed, {} not indexed",
          indexName,
          duration,
          indexedCount,
          total,
          Math.max(0, total - indexedCount));
    }
  }

  @Override
  public void documentsBuilt(long increment) {}

  @Override
  public void entitiesLoaded(long increment) {}
}
