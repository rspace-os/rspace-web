package com.researchspace.service.chemistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.model.RSChemElement;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class DeferredChemistryIndexWritesTest {

  private final Logger logger = (Logger) LogManager.getLogger(DeferredChemistryIndexWrites.class);
  private final StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
  private final ChemistryProvider provider = mock(ChemistryProvider.class);
  private final RSChemElement first = element(1L);
  private final RSChemElement second = element(2L);
  private DeferredChemistryIndexWrites writes;

  private static RSChemElement element(long id) {
    RSChemElement element = RSChemElement.builder().ecatChemFileId(100 + id).build();
    element.setId(id);
    return element;
  }

  @BeforeEach
  void bind() {
    capture.start();
    logger.addAppender(capture);
    TransactionSynchronizationManager.initSynchronization();
    writes = DeferredChemistryIndexWrites.bindToCurrentTransaction();
    writes.add(first, provider);
    writes.add(second, provider);
    // saved twice in one transaction, indexed once
    writes.add(first, provider);
  }

  @AfterEach
  void clearSynchronization() {
    TransactionSynchronizationManager.unbindResourceIfPossible(DeferredChemistryIndexWrites.class);
    TransactionSynchronizationManager.clearSynchronization();
    logger.removeAppender(capture);
    capture.stop();
  }

  @Test
  void bindingRegistersWithTheTransaction() {
    assertSame(writes, DeferredChemistryIndexWrites.current().orElseThrow());
    assertThat(TransactionSynchronizationManager.getSynchronizations()).containsExactly(writes);
  }

  @Test
  void aSuspendedTransactionUnbindsUntilResumed() {
    writes.suspend();
    assertTrue(DeferredChemistryIndexWrites.current().isEmpty());

    writes.resume();
    assertSame(writes, DeferredChemistryIndexWrites.current().orElseThrow());
  }

  @Test
  void commitIndexesEachElementOnce() {
    writes.afterCommit();
    writes.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);

    InOrder inOrder = Mockito.inOrder(provider);
    inOrder.verify(provider).save(first);
    inOrder.verify(provider).save(second);
    inOrder.verifyNoMoreInteractions();
    assertTrue(DeferredChemistryIndexWrites.current().isEmpty());
  }

  @Test
  void anIndexFailureAfterCommitIsLoggedAndTheRestAreStillSent() {
    doThrow(new IllegalStateException("index down")).when(provider).save(first);

    writes.afterCommit();

    verify(provider).save(second);
    assertThat(capture.logContents).containsOnlyOnce("Chem element 1 of chemistry file 101");
  }

  @Test
  void rollbackSendsNothing() {
    writes.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

    verifyNoInteractions(provider);
    assertTrue(DeferredChemistryIndexWrites.current().isEmpty());
  }
}
