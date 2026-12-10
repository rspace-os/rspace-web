package com.researchspace.service;

import static com.researchspace.testutils.NetFilesTestFactory.createAnyNfsFileSystem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.researchspace.dao.NfsDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatAudio;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.netfiles.WritableNfsClient;
import com.researchspace.testutils.NetFilesTestFactory;
import com.researchspace.testutils.SpringTransactionalTest;
import java.io.File;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;

public class NfsManagerTest extends SpringTransactionalTest {

  private static final String USER = "user1a";

  @Autowired private NfsDao nfsDao;
  @Autowired private UserManager userManager;
  @Mock private FileStore fileStore;
  @Mock private WritableNfsClient writableNfsClient;

  private NfsFileSystem testFileSystem;

  @BeforeEach
  public void setUp() throws Exception {
    MockitoAnnotations.openMocks(this);
    testFileSystem = createAnyNfsFileSystem();
    nfsMgr.setFileStore(fileStore);
  }

  @Test
  public void disableKeepsSettingsSavedByAnotherSysadmin() {
    String name = "disable-" + System.nanoTime();
    testFileSystem.setName(name);
    testFileSystem.setReadAllowlist("user1a");
    nfsMgr.saveNfsFileSystem(testFileSystem);
    Long id = findFileSystemByName(name).getId();

    NfsFileSystem secondAdminEdit = createAnyNfsFileSystem();
    secondAdminEdit.setId(id);
    secondAdminEdit.setName(name);
    secondAdminEdit.setUrl("changed.researchspace.com:22");
    secondAdminEdit.setReadAllowlist("user2b");
    nfsMgr.saveNfsFileSystem(secondAdminEdit);

    nfsMgr.disableNfsFileSystem(id);
    sessionFactory.getCurrentSession().flush();
    sessionFactory.getCurrentSession().clear();

    NfsFileSystem reloaded = findFileSystemByName(name);
    assertTrue(reloaded.isDisabled());
    assertEquals("changed.researchspace.com:22", reloaded.getUrl());
    assertEquals("user2b", reloaded.getReadAllowlist());
  }

  @Test
  public void disableUnknownFileSystemThrows() {
    assertThrows(IllegalArgumentException.class, () -> nfsMgr.disableNfsFileSystem(-12345L));
  }

  private NfsFileSystem findFileSystemByName(String name) {
    return nfsMgr.getFileSystems().stream()
        .filter(fs -> name.equals(fs.getName()))
        .findFirst()
        .orElseThrow();
  }

  @Test
  public void testSaveDeleteFilestore() {

    User user = userManager.getUserByUsername(USER);
    nfsMgr.saveNfsFileSystem(testFileSystem);

    int initialFolderCount = nfsMgr.getFileStoreInfosForUser(user).size();

    NfsFileStore fileStore = NetFilesTestFactory.createAnyNfsFileStore(user);
    fileStore.setFileSystem(testFileSystem);
    nfsMgr.saveNfsFileStore(fileStore);
    assertNotNull(fileStore.getId());
    assertFalse(fileStore.isDeleted());
    assertThat(nfsMgr.getFileStoreInfosForUser(user)).hasSize(initialFolderCount + 1);
    assertNotNull(fileStore.getFileSystem());
    assertEquals(testFileSystem, fileStore.getFileSystem());

    nfsMgr.markFileStoreAsDeleted(fileStore);
    NfsFileStore deletedFolder = nfsMgr.getNfsFileStore(fileStore.getId());
    assertNotNull(deletedFolder);
    assertTrue(deletedFolder.isDeleted());
    assertThat(nfsMgr.getFileStoreInfosForUser(user)).hasSize(initialFolderCount);
  }

  @Test
  public void saveRejectsEditOfDeletedFileSystem() {
    nfsMgr.saveNfsFileSystem(testFileSystem);
    Long deletedId = testFileSystem.getId();
    nfsMgr.deleteNfsFileSystem(deletedId);
    int fileSystemsCount = nfsMgr.getFileSystems().size();
    NfsFileSystem staleEdit = createAnyNfsFileSystem();
    staleEdit.setId(deletedId);

    IllegalArgumentException thrown =
        assertThrows(IllegalArgumentException.class, () -> nfsMgr.saveNfsFileSystem(staleEdit));
    assertThat(thrown.getMessage()).contains("File system " + deletedId + " no longer exists");
    assertThat(nfsMgr.getFileSystems()).hasSize(fileSystemsCount);
  }

  @Test
  public void saveDeleteTestFileSystem() {

    int initialFileSystemsCount = nfsMgr.getFileSystems().size();

    assertNull(testFileSystem.getId());
    nfsMgr.saveNfsFileSystem(testFileSystem);
    assertNotNull(testFileSystem.getId());
    assertFalse(testFileSystem.isDisabled());
    assertThat(nfsMgr.getFileSystems()).hasSize(initialFileSystemsCount + 1);

    nfsMgr.deleteNfsFileSystem(testFileSystem.getId());
    assertThat(nfsMgr.getFileSystems()).hasSize(initialFileSystemsCount);
  }

  @Test
  public void testListingFileSystems() {

    int initialFileSystemsCount = nfsMgr.getFileSystems().size();
    int initialActiveFileSystemsCount = nfsMgr.getActiveFileSystems().size();

    // add 2 filesystems
    NfsFileSystem fileSystem1 = new NfsFileSystem();
    NfsFileSystem fileSystem2 = new NfsFileSystem();
    fileSystem2.setDisabled(true);

    nfsMgr.saveNfsFileSystem(fileSystem1);
    nfsMgr.saveNfsFileSystem(fileSystem2);

    assertThat(nfsMgr.getFileSystems()).hasSize(initialFileSystemsCount + 2);
    assertThat(nfsMgr.getActiveFileSystems()).hasSize(initialActiveFileSystemsCount + 1);

    nfsMgr.deleteNfsFileSystem(fileSystem1.getId());
    nfsMgr.deleteNfsFileSystem(fileSystem2.getId());
    assertThat(nfsMgr.getFileSystems()).hasSize(initialFileSystemsCount);
  }

  @Test
  public void testCantDeleteFileSystemWithExistingFileStore() {
    NfsFileSystem fileSystem = new NfsFileSystem();
    nfsMgr.saveNfsFileSystem(fileSystem);

    NfsFileStore fileStore = new NfsFileStore();
    fileStore.setFileSystem(fileSystem);
    nfsMgr.saveNfsFileStore(fileStore);

    boolean deleted = nfsMgr.deleteNfsFileSystem(fileSystem.getId());
    assertFalse(deleted);
    NfsFileSystem retrievedFileSystem = nfsMgr.getFileSystem(fileSystem.getId());
    assertNotNull(retrievedFileSystem);

    // user marked file store as deleted, but they might created links using it, so still don't
    // allow
    nfsMgr.markFileStoreAsDeleted(fileStore);

    boolean deletedAgain = nfsMgr.deleteNfsFileSystem(fileSystem.getId());
    assertFalse(deletedAgain);
    NfsFileSystem retrievedAgain = nfsMgr.getFileSystem(fileSystem.getId());
    assertNotNull(retrievedAgain);

    // real delete of a file store
    nfsDao.deleteNfsFileStore(fileStore);
    boolean finalDelete = nfsMgr.deleteNfsFileSystem(fileSystem.getId());
    assertTrue(finalDelete);

    try {
      nfsMgr.getFileSystem(fileSystem.getId());
      fail();
    } catch (IllegalStateException e) {
      // expected
    }
    NfsFileSystem finalRetrieve = nfsDao.getNfsFileSystem(fileSystem.getId());
    assertNull(finalRetrieve);
  }

  @Test
  public void testUploadFiles() throws IOException, UnsupportedOperationException {
    List<EcatMediaFile> listRecordToMove = List.of(new EcatImage(), new EcatAudio());

    when(fileStore.findFile(any())).thenReturn(new File(""));

    nfsMgr.uploadFilesToNfs(listRecordToMove, "", writableNfsClient);

    verify(fileStore, times(2)).findFile(any());
    verify(writableNfsClient).uploadFilesToNfs(any(), any(), any());
  }

  @Test
  public void sambaFilestoreSavedWithCorrectPath() throws JsonProcessingException {

    User user = userManager.getUserByUsername(USER);

    NfsFileSystem testSambaFileSystem = new NfsFileSystem();
    testSambaFileSystem.setName("testFileSystem");
    testSambaFileSystem.setClientType(NfsClientType.SAMBA);
    testSambaFileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    testSambaFileSystem.setUrl("smb://test.com");
    nfsMgr.saveNfsFileSystem(testSambaFileSystem);

    NfsFileStore createdFileStore =
        nfsMgr.createAndSaveNewFileStore(
            testSambaFileSystem.getId(),
            "jcifs path format",
            "smb://test.com/samba-folder/BE/",
            user);
    assertEquals("/samba-folder/BE", createdFileStore.getPath());

    createdFileStore =
        nfsMgr.createAndSaveNewFileStore(
            testSambaFileSystem.getId(), "smbj path format", "/BE/", user);
    assertEquals("/BE", createdFileStore.getPath());
  }
}
