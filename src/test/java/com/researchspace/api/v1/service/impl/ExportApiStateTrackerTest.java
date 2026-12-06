package com.researchspace.api.v1.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.archive.ExportRecordList;
import com.researchspace.core.util.progress.ProgressMonitor;
import com.researchspace.core.util.progress.ProgressMonitorImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExportApiStateTrackerTest {
  ExportApiStateTracker tracker;
  ProgressMonitor monitor;

  @BeforeEach
  void before() {
    tracker = new ExportApiStateTracker();
    monitor = new ProgressMonitorImpl(10, "a test monitor");
  }

  @Test
  void addGetRemove() {
    tracker.addExportRecordList("a", new ExportRecordList());
    tracker.addProgressMonitor("a", monitor);
    // can't overwrite with same key
    ExportRecordList replacementRecords = new ExportRecordList();
    assertThrows(
        IllegalArgumentException.class, () -> tracker.addExportRecordList("a", replacementRecords));
    ProgressMonitorImpl replacementMonitor = new ProgressMonitorImpl(10, "a test monitor");
    assertThrows(
        IllegalArgumentException.class, () -> tracker.addProgressMonitor("a", replacementMonitor));

    // get(id) works as expected
    assertThat(tracker.getById("b")).isNotPresent();
    assertThat(tracker.getProgressMonitorById("b")).isNotPresent();
    assertThat(tracker.getById("a")).isPresent();
    assertThat(tracker.getProgressMonitorById("a")).isPresent();

    // clear should remove all state for this id
    tracker.clear("a");
    assertThat(tracker.getById("a")).isNotPresent();
    assertThat(tracker.getProgressMonitorById("a")).isNotPresent();
  }
}
