package com.researchspace.netfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.service.DiskSpaceChecker;
import com.researchspace.service.FilestoreAclChecker;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsManager;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class NfsExportLinkScannerTest {

  private static final long FS_ID = 11L;
  private static final long FILESTORE_ID = 21L;
  private static final String LINK_KEY = FS_ID + "_/test.txt";

  @Mock private NfsManager nfsManager;
  @Mock private NfsClient nfsClient;

  private FilestoreAclChecker aclChecker;
  private MessageSourceUtils messages;
  private NfsExportLinkScanner scanner;
  private User exporter;
  private ArchiveExportConfig exportConfig;
  private NfsExportPlan plan;
  private Map<Long, NfsClient> nfsClients;

  @BeforeEach
  void setUp() {
    aclChecker = GalleryFilestoreTestUtils.filestoreAclCheckerForTest();
    messages = new MessageSourceUtils(new JsonMessageSource());
    scanner =
        new NfsExportLinkScanner(nfsManager, aclChecker, messages, mock(DiskSpaceChecker.class));

    exporter = new User("testUser");
    exportConfig = new ArchiveExportConfig();
    exportConfig.setExporter(exporter);

    NfsFileSystem planFileSystem = fileSystemReadableBy("testUser");
    NfsFileStore fileStore = new NfsFileStore();
    fileStore.setId(FILESTORE_ID);
    fileStore.setPath("");
    fileStore.setFileSystem(planFileSystem);

    plan = new NfsExportPlan();
    plan.addFoundFileStore(fileStore);
    plan.addFoundFileSystem(planFileSystem.toFileSystemInfo());
    plan.addFoundNfsLink(FS_ID, "/test.txt", new NfsElement(FILESTORE_ID, "/test.txt"));

    nfsClients = Map.of(FS_ID, nfsClient);
  }

  @Test
  void userOnReadAllowlist_queriesForNfsFile() {
    when(nfsManager.getFileSystem(FS_ID)).thenReturn(fileSystemReadableBy("testUser"));
    when(nfsClient.isUserLoggedIn()).thenReturn(true);
    NfsFileDetails details = new NfsFileDetails("test.txt");
    details.setFileSystemFullPath("/test.txt");
    when(nfsClient.queryForNfsFile(any(NfsTarget.class))).thenReturn(details);

    scan(exportConfig);

    verify(nfsClient).queryForNfsFile(any(NfsTarget.class));
    assertThat(plan.getCheckedNfsLinks()).containsEntry(LINK_KEY, details);
  }

  @Test
  void deniedExporterWithNullConfigSendsNoQuery() throws IOException {
    when(nfsManager.getFileSystem(FS_ID)).thenReturn(fileSystemReadableBy("alice"));

    scan(null);

    assertNotAccessibleAndNotQueried();
  }

  @Test
  void nullExporterRejected() {
    assertThrows(NullPointerException.class, () -> scanner.loadCurrentReadAccess(plan, null));
  }

  @Test
  void revokedAllowlistAfterQuickPlanSendsNoRemoteQuery() throws IOException {
    // the plan still holds the file system as it was when the quick plan allowed the exporter
    when(nfsManager.getFileSystem(FS_ID)).thenReturn(fileSystemReadableBy("alice"));

    scan(exportConfig);

    assertNotAccessibleAndNotQueried();
  }

  @Test
  void disabledFileSystemMarkedNotAccessible() throws IOException {
    when(nfsManager.getFileSystem(FS_ID)).thenThrow(new IllegalStateException("not active"));

    scan(exportConfig);

    assertNotAccessibleAndNotQueried();
  }

  @Test
  void constructorRejectsNullAclChecker() {
    DiskSpaceChecker diskSpaceChecker = mock(DiskSpaceChecker.class);
    assertThrows(
        NullPointerException.class,
        () -> new NfsExportLinkScanner(nfsManager, null, messages, diskSpaceChecker));
  }

  private void scan(ArchiveExportConfig config) {
    NfsReadAccess readAccess = scanner.loadCurrentReadAccess(plan, exporter);
    scanner.scanFileSystemsForFoundNfsLinks(plan, nfsClients, config, readAccess);
  }

  private void assertNotAccessibleAndNotQueried() throws IOException {
    assertThat(plan.getCheckedNfsLinkMessages())
        .containsEntry(
            LINK_KEY, messages.getMessage(NfsExportLinkScanner.RESOURCE_NOT_ACCESSIBLE_MSG_KEY));
    assertThat(plan.getCheckedNfsLinks()).containsKey(LINK_KEY);
    assertNull(plan.getCheckedNfsLinks().get(LINK_KEY));
    verify(nfsClient, never()).queryForNfsFile(any());
    verify(nfsClient, never()).queryForNfsFolder(any());
  }

  private static NfsFileSystem fileSystemReadableBy(String readAllowlist) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setId(FS_ID);
    fileSystem.setName("test fs");
    fileSystem.setAuthType(NfsAuthenticationType.NONE);
    fileSystem.setClientType(NfsClientType.S3);
    fileSystem.setReadAllowlist(readAllowlist);
    return fileSystem;
  }
}
