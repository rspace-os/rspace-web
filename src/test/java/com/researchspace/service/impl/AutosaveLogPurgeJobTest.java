package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.service.AutosaveLogManager;
import com.researchspace.testutils.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;

@ExtendWith(MockitoExtension.class)
class AutosaveLogPurgeJobTest {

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

    verify(manager).getLowestAutosaveLogId();
    verifyNoMoreInteractions(manager);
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

  @Test
  void newSweepWaitsTwentyFourHoursAfterThePreviousSweepStarted() {
    when(manager.getLowestAutosaveLogId()).thenReturn(1L, 3L);
    when(manager.getHighestAutosaveLogId()).thenReturn(5L, 9L);
    AutosaveLogPurgeJob job = job(100);

    job.purgeExpiredAutosaveLogs();
    clock.advance(Duration.ofHours(23));
    assertEquals(0, job.purgeExpiredAutosaveLogs());
    clock.advance(Duration.ofHours(1));
    job.purgeExpiredAutosaveLogs();

    Instant laterCutoff = CUTOFF.plus(Duration.ofHours(24));
    InOrder order = inOrder(manager);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(1, 6, CUTOFF);
    order.verify(manager).deleteAutosaveLogsCreatedBefore(3, 10, laterCutoff);
    verify(manager, times(2)).getLowestAutosaveLogId();
    verify(manager, times(2)).getHighestAutosaveLogId();
  }

  @Test
  void failureToStartASweepIsRetriedByTheNextRun() {
    when(manager.getLowestAutosaveLogId())
        .thenThrow(new CannotAcquireLockException("lock wait timeout"))
        .thenReturn(1L);
    when(manager.getHighestAutosaveLogId()).thenReturn(5L);
    when(manager.deleteAutosaveLogsCreatedBefore(1, 6, CUTOFF)).thenReturn(2);
    AutosaveLogPurgeJob job = job(100);

    assertEquals(0, job.purgeExpiredAutosaveLogs());
    assertEquals(2, job.purgeExpiredAutosaveLogs());
  }
}
