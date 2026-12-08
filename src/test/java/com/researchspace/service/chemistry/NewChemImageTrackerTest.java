package com.researchspace.service.chemistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class NewChemImageTrackerTest {

  private final Logger logger = (Logger) LogManager.getLogger(NewChemImageTracker.class);
  private final StringAppenderForTestLogging capture = new StringAppenderForTestLogging();

  @TempDir Path dir;
  private Path first;
  private Path second;
  private NewChemImageTracker tracker;

  @BeforeEach
  void bindTracker() throws IOException {
    capture.start();
    logger.addAppender(capture);
    TransactionSynchronizationManager.initSynchronization();
    first = Files.writeString(dir.resolve("chem_1.png"), "png1");
    second = Files.writeString(dir.resolve("chem_2.png"), "png2");
    tracker = NewChemImageTracker.bindToCurrentTransaction();
    tracker.recordNewImage(first, 1L);
    tracker.recordNewImage(second, 2L);
  }

  @AfterEach
  void clearSynchronization() {
    TransactionSynchronizationManager.unbindResourceIfPossible(NewChemImageTracker.class);
    TransactionSynchronizationManager.clearSynchronization();
    logger.removeAppender(capture);
    capture.stop();
  }

  @Test
  void bindingRegistersTheTrackerWithTheTransaction() {
    assertSame(tracker, NewChemImageTracker.current().orElseThrow());
    assertThat(TransactionSynchronizationManager.getSynchronizations()).containsExactly(tracker);
  }

  @Test
  void aSuspendedTransactionUnbindsUntilResumed() {
    tracker.suspend();
    assertTrue(NewChemImageTracker.current().isEmpty());

    tracker.resume();
    assertSame(tracker, NewChemImageTracker.current().orElseThrow());
  }

  @Test
  void rollbackDeletesRecordedFiles() {
    tracker.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

    assertFalse(Files.exists(first));
    assertFalse(Files.exists(second));
    assertTrue(NewChemImageTracker.current().isEmpty());
  }

  @Test
  void unknownOutcomeKeepsFilesAndLogsEachForReconciliation() {
    tracker.afterCompletion(TransactionSynchronization.STATUS_UNKNOWN);

    assertTrue(Files.exists(first));
    assertTrue(Files.exists(second));
    assertThat(capture.logContents)
        .containsOnlyOnce(first + " of chem element 1")
        .containsOnlyOnce(second + " of chem element 2");
    assertTrue(NewChemImageTracker.current().isEmpty());
  }

  @Test
  void commitKeepsFiles() {
    tracker.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);

    assertTrue(Files.exists(first));
    assertTrue(Files.exists(second));
    assertThat(capture.logContents).isEmpty();
    assertTrue(NewChemImageTracker.current().isEmpty());
  }
}
