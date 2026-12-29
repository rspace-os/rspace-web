package com.researchspace.netfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.service.NfsManager;
import com.researchspace.testutils.DefaultTestContext;
import com.researchspace.testutils.NetFilesTestFactory;
import com.researchspace.testutils.WithSpringContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// needs the database, which fast runs do not start
@DisabledIfSystemProperty(named = "fast", matches = ".*")
@WithSpringContext
@DefaultTestContext
class NfsExportLinkScannerTransactionTest {

  @Autowired private NfsExportLinkScanner nfsExportLinkScanner;
  @Autowired private NfsManager nfsManager;

  private NfsFileSystem fileSystem;

  @BeforeEach
  void saveFileSystem() {
    fileSystem = NetFilesTestFactory.createAnyNfsFileSystem();
    nfsManager.saveNfsFileSystem(fileSystem);
  }

  @AfterEach
  void deleteFileSystem() {
    nfsManager.deleteNfsFileSystem(fileSystem.getId());
  }

  @Test
  void remoteQueriesRunWithoutTransaction() {
    NfsFileStore fileStore = new NfsFileStore();
    fileStore.setId(1L);
    fileStore.setPath("");
    fileStore.setFileSystem(fileSystem);
    NfsExportPlan plan = new NfsExportPlan();
    plan.addFoundFileStore(fileStore);
    plan.addFoundFileSystem(fileSystem.toFileSystemInfo());
    plan.addFoundNfsLink(fileSystem.getId(), "/test.txt", new NfsElement(1L, "/test.txt"));

    List<Boolean> transactionActiveDuringQuery = new ArrayList<>();
    NfsClient client = Mockito.mock(NfsClient.class);
    Mockito.when(client.isUserLoggedIn()).thenReturn(true);
    Mockito.when(client.queryForNfsFile(Mockito.any()))
        .thenAnswer(
            invocation -> {
              transactionActiveDuringQuery.add(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return null;
            });

    NfsReadAccess readAccess =
        nfsExportLinkScanner.loadCurrentReadAccess(plan, new User("anyUser"));
    nfsExportLinkScanner.scanFileSystemsForFoundNfsLinks(
        plan, Map.of(fileSystem.getId(), client), null, readAccess);

    assertEquals(1, transactionActiveDuringQuery.size());
    assertFalse(transactionActiveDuringQuery.get(0));
  }
}
