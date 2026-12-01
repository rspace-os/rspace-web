package com.researchspace.search.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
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
    IndexRebuildProgress progress = new IndexRebuildProgress("Test index", 2500);
    // ignored: the mass indexer reports each type's count late, so the total is passed up front
    progress.addToTotalCount(100);

    progress.documentsAdded(999);
    assertThat(capture.logContents).isEmpty();
    progress.documentsAdded(1);
    assertThat(capture.logContents).isEqualTo("Test index: 1000 of 2500 indexed (40%)");

    capture.clearLog();
    // a batch crossing a multiple of 1000 logs once, with the count after the batch
    progress.documentsAdded(1450);
    assertThat(capture.logContents).isEqualTo("Test index: 2450 of 2500 indexed (98%)");

    capture.clearLog();
    progress.indexingCompleted();
    assertThat(capture.logContents)
        .startsWith("Test index: rebuild finished in ")
        .endsWith(", 2450 of 2500 indexed, 50 not indexed");
  }
}
