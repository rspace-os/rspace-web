package com.researchspace.search.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import java.io.IOException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IndexRebuildProgressTest {

  private final Logger logger = (Logger) LogManager.getLogger(IndexRebuildProgress.class);
  private final StringAppenderForTestLogging capture = new StringAppenderForTestLogging();

  @BeforeEach
  void captureLog() {
    capture.start();
    logger.addAppender(capture);
  }

  @AfterEach
  void stopCapture() {
    logger.removeAppender(capture);
    capture.stop();
  }

  @Test
  void logsEveryThousandItemsAndSummary() {
    IndexRebuildProgress progress = new IndexRebuildProgress("Test index", "processed", 2500);
    // a no-op: the total is fixed up front
    progress.addToTotalCount(100);

    progress.documentsAdded(999);
    assertThat(capture.logContents).isEmpty();
    progress.documentsAdded(1);
    assertEquals("Test index: 1000 of 2500 processed (40%)", capture.logContents);

    capture.clearLog();
    // a batch crossing a multiple of 1000 logs once, with the count after the batch
    progress.documentsAdded(1450);
    assertEquals("Test index: 2450 of 2500 processed (98%)", capture.logContents);

    capture.clearLog();
    progress.indexingCompleted();
    assertThat(capture.logContents)
        .startsWith("Test index: rebuild ended after ")
        .endsWith(", 2450 of 2500 processed, 50 not processed");
  }

  @Test
  void summaryNamesFailuresAndItemsNotAttempted() {
    IndexRebuildProgress progress = new IndexRebuildProgress("Test index", "indexed", 10);
    progress.documentsAdded(6);

    progress.indexingCompleted(1);
    assertThat(capture.logContents)
        .startsWith("Test index: rebuild ended after ")
        .endsWith(", 6 of 10 indexed, 1 failed, 3 not attempted");

    capture.clearLog();
    progress.indexingCompleted(4);
    assertThat(capture.logContents).endsWith(", 6 of 10 indexed, 4 failed");
  }

  @Test
  void abortedSummarySeparatesCommittedFromAdded() {
    IndexRebuildProgress progress = new IndexRebuildProgress("Test index", "indexed", 10);
    progress.documentsAdded(6);

    progress.indexingAborted(1, 4, new IOException("disk full"));

    assertThat(capture.logContents)
        .startsWith("Test index: rebuild aborted after ")
        .endsWith(
            ", 6 of 10 added, 4 committed, 1 failed, 3 not attempted:"
                + " java.io.IOException: disk full");
  }
}
