package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.service.AutosaveLogManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;

@ExtendWith(MockitoExtension.class)
class AutosaveLogPurgeJobTest {

  static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
  private static final Instant CUTOFF = NOW.minus(Duration.ofDays(90));

  @Mock private AutosaveLogManager manager;
  private final MutableClock clock = new MutableClock(NOW);

  private AutosaveLogPurgeJob job(int maxRangesPerRun) {
    return new AutosaveLogPurgeJob(manager, clock, 10, maxRangesPerRun, nextId -> {});
  }

  @Test
  void emptyTableDeletesNothing() {
    when(manager.getLowestAutosaveLogId()).thenReturn(null);

    assertEquals(0, job(100).purgeExpiredAutosaveLogs());

    verify(manager, never()).getHighestAutosaveLogId();
    verify(manager, never()).deleteAutosaveLogsCreatedBefore(anyLong(), anyLong(), eq(CUTOFF));
  }

  @Test
  void sweepCoversLowestToHighWaterIdIncludingEmptyRanges() {
    when(manager.getLowestAutosaveLogId()).thenReturn(5L);
    when(manager.getHighestAutosaveLogId()).thenReturn(25L);
    when(manager.deleteAutosaveLogsCreatedBefore(5, 15, CUTOFF)).thenReturn(3);
    when(manager.deleteAutosaveLogsCreatedBefore(15, 25, CUTOFF)).thenReturn(0);
    when(manager.deleteAutosaveLogsCreatedBefore(25, 26, CUTOFF)).thenReturn(1);

    assertEquals(4, job(100).purgeExpiredAutosaveLogs());
  }

  @Test
  void cutoffAndHighWaterIdStayFixedWhileCappedRunsResume() {
    when(manager.getLowestAutosaveLogId()).thenReturn(1L);
    when(manager.getHighestAutosaveLogId()).thenReturn(35L);
    AutosaveLogPurgeJob job = job(2);

    job.purgeExpiredAutosaveLogs();
    clock.advance(Duration.ofDays(1));
    job.purgeExpiredAutosaveLogs();

    InOrder order = inOrder(manager);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(1, 11, CUTOFF);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(11, 21, CUTOFF);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(21, 31, CUTOFF);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(31, 36, CUTOFF);
    verify(manager, times(1)).getHighestAutosaveLogId();
  }

  @Test
  void runAfterCompletedSweepStartsNewSweepWithNewCutoffAndHighWaterId() {
    when(manager.getLowestAutosaveLogId()).thenReturn(1L, 4L);
    when(manager.getHighestAutosaveLogId()).thenReturn(8L, 30L);
    AutosaveLogPurgeJob job = job(100);

    job.purgeExpiredAutosaveLogs();
    clock.advance(Duration.ofDays(2));
    job.purgeExpiredAutosaveLogs();

    Instant laterCutoff = CUTOFF.plus(Duration.ofDays(2));
    InOrder order = inOrder(manager);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(1, 9, CUTOFF);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(4, 14, laterCutoff);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(14, 24, laterCutoff);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(24, 31, laterCutoff);
  }

  @Test
  void failedRangeIsRetriedByTheNextRun() {
    when(manager.getLowestAutosaveLogId()).thenReturn(1L);
    when(manager.getHighestAutosaveLogId()).thenReturn(15L);
    when(manager.deleteAutosaveLogsCreatedBefore(1, 11, CUTOFF)).thenReturn(3);
    when(manager.deleteAutosaveLogsCreatedBefore(11, 16, CUTOFF))
        .thenThrow(new CannotAcquireLockException("lock wait timeout"))
        .thenReturn(2);
    AutosaveLogPurgeJob job = job(100);

    assertEquals(3, job.purgeExpiredAutosaveLogs());
    assertEquals(2, job.purgeExpiredAutosaveLogs());

    verify(manager, times(2)).deleteAutosaveLogsCreatedBefore(11, 16, CUTOFF);
    verify(manager, times(1)).getLowestAutosaveLogId();
  }
}
