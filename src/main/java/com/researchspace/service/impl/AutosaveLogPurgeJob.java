package com.researchspace.service.impl;

import com.researchspace.service.AutosaveLogManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Scheduled purge of {@code FieldAutosaveLog} rows older than {@link #RETENTION}.
 *
 * <p>The table has no index on {@code creationDate}, so each run walks the primary key in ranges of
 * {@code rangeSize} ids, deleting expired rows in one transaction per range. A sweep fixes its
 * cutoff and its high-water id (the highest id when it started) and ends at that id, so rows
 * written during the sweep are left for the next one. Ids and creation dates do not rise together,
 * so a sweep never stops early on a recent row, and an empty range still advances the cursor. A run
 * processes at most {@code maxRangesPerRun} ranges and the next run resumes where it stopped. A new
 * sweep starts from the lowest id no sooner than {@link #MIN_INTERVAL_BETWEEN_SWEEPS} after the
 * previous one started, so the hourly trigger only resumes capped sweeps. The start time is kept in
 * memory: the first run after a restart may start a sweep at once.
 */
@Slf4j
@Component("autosaveLogPurgeJob")
public class AutosaveLogPurgeJob {

  public static final Duration RETENTION = Duration.ofDays(90);
  static final int RANGE_SIZE = 10_000;
  static final int MAX_RANGES_PER_RUN = 100;
  static final Duration PAUSE_BETWEEN_RANGES = Duration.ofMillis(100);
  static final Duration MIN_INTERVAL_BETWEEN_SWEEPS = Duration.ofHours(24);

  interface Pause {
    void after(long nextId) throws InterruptedException;
  }

  private record Sweep(Instant cutoff, long highWaterId, long nextId) {
    boolean isComplete() {
      return nextId > highWaterId;
    }
  }

  private final AutosaveLogManager autosaveLogManager;
  private final Clock clock;
  private final int rangeSize;
  private final int maxRangesPerRun;
  private final Pause pause;
  private Sweep sweep;
  private Instant lastSweepStart;

  @Autowired
  public AutosaveLogPurgeJob(AutosaveLogManager autosaveLogManager) {
    this(
        autosaveLogManager,
        Clock.systemUTC(),
        RANGE_SIZE,
        MAX_RANGES_PER_RUN,
        nextId -> Thread.sleep(PAUSE_BETWEEN_RANGES.toMillis()));
  }

  AutosaveLogPurgeJob(
      AutosaveLogManager autosaveLogManager,
      Clock clock,
      int rangeSize,
      int maxRangesPerRun,
      Pause pause) {
    this.autosaveLogManager = autosaveLogManager;
    this.clock = clock;
    this.rangeSize = rangeSize;
    this.maxRangesPerRun = maxRangesPerRun;
    this.pause = pause;
  }

  /**
   * Runs one bounded batch of the current sweep, starting a new sweep if none is in progress.
   *
   * @return the number of rows deleted in this run
   */
  public synchronized int purgeExpiredAutosaveLogs() {
    int deleted = 0;
    int ranges = 0;
    try {
      if (sweep == null) {
        if (lastSweepStart != null
            && clock.instant().isBefore(lastSweepStart.plus(MIN_INTERVAL_BETWEEN_SWEEPS))) {
          return 0;
        }
        sweep = startSweep();
        if (sweep == null) {
          return 0;
        }
      }
      while (!sweep.isComplete() && ranges < maxRangesPerRun) {
        long toIdExclusive = Math.min(sweep.nextId() + rangeSize, sweep.highWaterId() + 1);
        deleted +=
            autosaveLogManager.deleteAutosaveLogsCreatedBefore(
                sweep.nextId(), toIdExclusive, sweep.cutoff());
        sweep = new Sweep(sweep.cutoff(), sweep.highWaterId(), toIdExclusive);
        ranges++;
        if (!sweep.isComplete()) {
          pause.after(toIdExclusive);
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("Autosave log purge interrupted at id {}", sweep.nextId(), e);
    } catch (RuntimeException e) {
      if (sweep == null) {
        log.warn("Autosave log purge could not start a sweep; the next run retries it", e);
        return deleted;
      }
      log.warn("Autosave log purge failed at id {}; the next run retries it", sweep.nextId(), e);
    }
    log.info(
        "Autosave log purge deleted {} rows in {} ranges; next id {}, high-water id {}",
        deleted,
        ranges,
        sweep.nextId(),
        sweep.highWaterId());
    if (sweep.isComplete()) {
      sweep = null;
    }
    return deleted;
  }

  private Sweep startSweep() {
    Long lowestId = autosaveLogManager.getLowestAutosaveLogId();
    if (lowestId == null) {
      return null;
    }
    Long highWaterId = autosaveLogManager.getHighestAutosaveLogId();
    if (highWaterId == null) {
      return null;
    }
    Instant now = clock.instant();
    lastSweepStart = now;
    return new Sweep(now.minus(RETENTION), highWaterId, lowestId);
  }
}
