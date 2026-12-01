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
  private final long startNanos = System.nanoTime();
  private final AtomicLong total = new AtomicLong();
  private final AtomicLong indexed = new AtomicLong();

  /**
   * @param indexName starts each log line, e.g. "Database search index"
   */
  public IndexRebuildProgress(String indexName) {
    this.indexName = indexName;
  }

  @Override
  public void addToTotalCount(long increment) {
    total.addAndGet(increment);
  }

  @Override
  public void documentsAdded(long increment) {
    long previous = indexed.getAndAdd(increment);
    long current = previous + increment;
    if (previous / LOG_EVERY < current / LOG_EVERY) {
      long totalCount = total.get();
      log.info(
          "{}: {} of {} indexed ({}%)",
          indexName, current, totalCount, totalCount == 0 ? 0 : current * 100 / totalCount);
    }
  }

  @Override
  public void indexingCompleted() {
    long indexedCount = indexed.get();
    long totalCount = total.get();
    log.info(
        "{}: rebuild finished in {}, {} of {} indexed, {} not indexed",
        indexName,
        DurationFormatUtils.formatDurationHMS(
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)),
        indexedCount,
        totalCount,
        Math.max(0, totalCount - indexedCount));
  }

  @Override
  public void documentsBuilt(long increment) {}

  @Override
  public void entitiesLoaded(long increment) {}
}
