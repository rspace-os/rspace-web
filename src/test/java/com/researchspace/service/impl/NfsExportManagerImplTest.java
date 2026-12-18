package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsExportLinkScanner;
import com.researchspace.netfiles.NfsExportPlan;
import com.researchspace.netfiles.NfsReadAccess;
import com.researchspace.service.DiskSpaceChecker;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsManager;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class NfsExportManagerImplTest {

  private static final long DENIED_FS_ID = 11L;
  private static final long READABLE_FS_ID = 12L;

  @Mock private NfsManager nfsManager;
  @InjectMocks private NfsExportManagerImpl nfsExportManager;

  @Test
  void loginRefreshSkipsDeniedFileSystem() {
    User exporter = new User("testUser");
    NfsFileSystem denied = fileSystem(DENIED_FS_ID, "alice");
    NfsFileSystem readable = fileSystem(READABLE_FS_ID, "testUser");
    NfsExportPlan plan = new NfsExportPlan();
    plan.addFoundFileSystem(denied.toFileSystemInfo());
    plan.addFoundFileSystem(readable.toFileSystemInfo());
    // as left by an earlier refresh, when the exporter could still read it
    plan.getFoundFileSystems().get(0).setLoggedAs("staleName");
    when(nfsManager.getFileSystem(DENIED_FS_ID)).thenReturn(denied);
    when(nfsManager.getFileSystem(READABLE_FS_ID)).thenReturn(readable);
    Map<Long, NfsClient> nfsClients = new HashMap<>();
    when(nfsManager.getLoggedAsUsernameIfUserLoggedIn(READABLE_FS_ID, nfsClients, exporter))
        .thenReturn("testUser");
    NfsReadAccess readAccess = readAccess(plan, exporter);

    nfsExportManager.checkLoggedAsStatusForFileSystemsInExportPlan(plan, nfsClients, readAccess);

    verify(nfsManager, never()).getLoggedAsUsernameIfUserLoggedIn(eq(DENIED_FS_ID), any(), any());
    assertNull(plan.getFoundFileSystems().get(0).getLoggedAs());
    assertEquals("testUser", plan.getFoundFileSystems().get(1).getLoggedAs());
  }

  @Test
  void loginRefreshClearsExpiredLogin() {
    User exporter = new User("testUser");
    NfsFileSystem readable = fileSystem(READABLE_FS_ID, "testUser");
    NfsExportPlan plan = new NfsExportPlan();
    plan.addFoundFileSystem(readable.toFileSystemInfo());
    plan.getFoundFileSystems().get(0).setLoggedAs("staleName");
    when(nfsManager.getFileSystem(READABLE_FS_ID)).thenReturn(readable);
    Map<Long, NfsClient> nfsClients = new HashMap<>();
    NfsReadAccess readAccess = readAccess(plan, exporter);

    nfsExportManager.checkLoggedAsStatusForFileSystemsInExportPlan(plan, nfsClients, readAccess);

    verify(nfsManager).getLoggedAsUsernameIfUserLoggedIn(READABLE_FS_ID, nfsClients, exporter);
    assertNull(plan.getFoundFileSystems().get(0).getLoggedAs());
  }

  private NfsReadAccess readAccess(NfsExportPlan plan, User exporter) {
    return new NfsExportLinkScanner(
            nfsManager,
            GalleryFilestoreTestUtils.filestoreAclCheckerForTest(),
            new MessageSourceUtils(new JsonMessageSource()),
            mock(DiskSpaceChecker.class))
        .loadCurrentReadAccess(plan, exporter);
  }

  private static NfsFileSystem fileSystem(long id, String readAllowlist) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setId(id);
    fileSystem.setName("fs " + id);
    fileSystem.setAuthType(NfsAuthenticationType.NONE);
    fileSystem.setClientType(NfsClientType.S3);
    fileSystem.setReadAllowlist(readAllowlist);
    return fileSystem;
  }
}
