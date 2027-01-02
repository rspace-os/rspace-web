package com.researchspace.api.v1.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiExternalStorageOperationResult;
import com.researchspace.api.v1.model.ApiGalleryFilestoreDeleteRequest;
import com.researchspace.api.v1.model.ApiGalleryFilestoreFolderRequest;
import com.researchspace.api.v1.model.ApiGalleryFilestoreLinkedDocument;
import com.researchspace.api.v1.model.ApiGalleryFilestoreMoveRequest;
import com.researchspace.api.v1.model.ApiGalleryFilestoreOperationRequest;
import com.researchspace.api.v1.model.ApiGalleryFilestoreSidecarFile;
import com.researchspace.api.v1.model.ApiGalleryFilestoreSidecarFileRequest;
import com.researchspace.api.v1.model.ApiGalleryFilestoreTransferRequest;
import com.researchspace.api.v1.model.EcatAudioFileStub;
import com.researchspace.api.v1.model.NfsClientStub;
import com.researchspace.api.v1.model.NfsUserFileSystem;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.netfiles.NfsFileSystemOption;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.views.CompositeRecordOperationResult;
import com.researchspace.netfiles.ApiNfsCredentials;
import com.researchspace.netfiles.DeletableTarget;
import com.researchspace.netfiles.FilestoreAuditMetadata;
import com.researchspace.netfiles.NfsAuthentication;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsFactory;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.netfiles.WritableNfsClient;
import com.researchspace.netfiles.WriteAttribution;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.ExternalStorageManager;
import com.researchspace.service.FilestoreOperationForbiddenException;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsFieldLinkManager;
import com.researchspace.service.NfsFileHandler;
import com.researchspace.service.NfsManager;
import com.researchspace.service.RecordDeletionManager;
import com.researchspace.service.impl.FilestoreWriteManagerImpl;
import com.researchspace.service.inventory.FilestoreLinkingItem;
import com.researchspace.service.inventory.InventoryLinkManager;
import com.researchspace.service.metadata.GeneratedSidecarFile;
import com.researchspace.service.metadata.S3SidecarFileService;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import jakarta.ws.rs.NotFoundException;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;

@ExtendWith(MockitoExtension.class)
class GalleryFilestoresApiControllerWriteOpsTest {

  private static final String USERNAME = "username";
  private static final String PASSWORD = "password";
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-06-18T10:00:00Z"), ZoneOffset.UTC);

  @Mock private NfsManager nfsManager;
  @Mock private RecordDeletionManager deletionManager;
  @Mock private BaseRecordManager baseRecordManager;
  @Mock private NfsAuthentication nfsAuthentication;
  @Mock private ExternalStorageManager externalStorageManager;
  @Mock private NfsFileHandler nfsFileHandler;
  @Mock private NfsFactory nfsFactory;
  @Mock private IPropertyHolder propertyHolder;
  @Mock private S3SidecarFileService s3SidecarFileService;
  @Mock private NfsFieldLinkManager nfsFieldLinkManager;
  @Mock private InventoryLinkManager inventoryLinkManager;
  @Mock private User user;

  private final Long validFilestorePathId = 1L;
  private final NfsClient nfsClientLoggedIn = new NfsClientStub(USERNAME, true);
  private final Set<Long> validRecordIds = Set.of(123L, 456L);

  private GalleryFilestoresApiController controller;
  private GalleryFilestoresCredentialsStore credentialsStore;

  @BeforeEach
  void setup() throws IOException {
    credentialsStore = new GalleryFilestoresCredentialsStore(nfsAuthentication);

    FilestoreWriteManagerImpl filestoreWriteManager = new FilestoreWriteManagerImpl();
    filestoreWriteManager.setNfsManager(nfsManager);
    filestoreWriteManager.setNfsFactory(nfsFactory);
    filestoreWriteManager.setBaseRecordManager(baseRecordManager);
    filestoreWriteManager.setExternalStorageManager(externalStorageManager);
    filestoreWriteManager.setCredentialsStore(credentialsStore);
    filestoreWriteManager.setAclChecker(GalleryFilestoreTestUtils.filestoreAclCheckerForTest());
    filestoreWriteManager.setClock(FIXED_CLOCK);
    filestoreWriteManager.setProperties(propertyHolder);
    filestoreWriteManager.setMessages(mock(MessageSourceUtils.class));

    controller = new GalleryFilestoresApiController();
    controller.nfsManager = nfsManager;
    controller.credentialsStore = credentialsStore;
    controller.aclChecker = GalleryFilestoreTestUtils.filestoreAclCheckerForTest();
    controller.deletionManager = deletionManager;
    controller.filestoreWriteManager = filestoreWriteManager;
    controller.setNfsFileHandler(nfsFileHandler);
    controller.setNfsFactory(nfsFactory);
    controller.properties = propertyHolder;
    controller.s3SidecarFileService = s3SidecarFileService;
    controller.nfsFieldLinkManager = nfsFieldLinkManager;
    controller.inventoryLinkManager = inventoryLinkManager;
    controller.metadataSidecarFileEnabled = true;
    controller.messages = mock(MessageSourceUtils.class);

    when(propertyHolder.isNetFileStoresEnabled()).thenReturn(true);
  }

  private void stubUploadPrerequisites() throws IOException {
    when(nfsManager.getNfsFileStore(validFilestorePathId))
        .thenReturn(
            GalleryFilestoreTestUtils.createIrodsFileSystemAndFileStore(
                validFilestorePathId, "Filestore_1", user));
    when(nfsAuthentication.validateCredentials(any(), any(), any())).thenReturn(null);
    when(nfsAuthentication.login(eq(USERNAME), eq(PASSWORD), any(), any()))
        .thenReturn(nfsClientLoggedIn);
  }

  private void stubValidGalleryRecords() {
    when(baseRecordManager.get(eq(123L), any())).thenReturn(new EcatAudioFileStub(1L, "file1.wav"));
    when(baseRecordManager.get(eq(456L), any())).thenReturn(new EcatAudioFileStub(2L, "file2.wav"));
    when(baseRecordManager.retrieveMediaFile(any(User.class), eq(123L)))
        .thenReturn(new EcatAudioFileStub(1L, "file1.wav"));
    when(baseRecordManager.retrieveMediaFile(any(User.class), eq(456L)))
        .thenReturn(new EcatAudioFileStub(2L, "file2.wav"));
  }

  private void stubSuccessfulUpload() throws IOException {
    when(nfsManager.uploadFilesToNfs(
            anyCollection(), anyString(), any(WritableNfsClient.class), any()))
        .thenReturn(new ApiExternalStorageOperationResult());
  }

  @Test
  void uploadFromGallery_removeOriginal_invokesUploadAndDelete() throws BindException, IOException {
    stubUploadPrerequisites();
    stubValidGalleryRecords();
    stubSuccessfulUpload();
    when(deletionManager.deleteMediaFileSet(anySet(), any()))
        .thenReturn(new CompositeRecordOperationResult<>());
    ApiGalleryFilestoreOperationRequest request =
        new ApiGalleryFilestoreOperationRequest(
            validRecordIds, new ApiNfsCredentials(null, USERNAME, PASSWORD), true);

    controller.uploadFromGallery(
        validFilestorePathId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(nfsManager)
        .uploadFilesToNfs(anyCollection(), anyString(), any(WritableNfsClient.class), any());
    verify(deletionManager).deleteMediaFileSet(anySet(), any(User.class));
  }

  @Test
  void uploadFromGallery_keepOriginal_invokesUploadButNotDelete()
      throws BindException, IOException {
    stubUploadPrerequisites();
    stubValidGalleryRecords();
    stubSuccessfulUpload();
    ApiGalleryFilestoreOperationRequest request =
        new ApiGalleryFilestoreOperationRequest(
            validRecordIds, new ApiNfsCredentials(null, USERNAME, PASSWORD));

    controller.uploadFromGallery(
        validFilestorePathId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(nfsManager)
        .uploadFilesToNfs(anyCollection(), anyString(), any(WritableNfsClient.class), any());
    verify(deletionManager, never()).deleteMediaFileSet(anySet(), any());
  }

  @Test
  void uploadFromGallery_multipleInvalidRecordIds_allErrorsReported() throws IOException {
    stubUploadPrerequisites();
    when(baseRecordManager.get(eq(789L), any()))
        .thenThrow(new ObjectRetrievalFailureException("EcatMediaFile", "789"));
    when(baseRecordManager.get(eq(987L), any()))
        .thenThrow(new ObjectRetrievalFailureException("EcatMediaFile", "987"));
    ApiGalleryFilestoreOperationRequest request =
        new ApiGalleryFilestoreOperationRequest(
            Set.of(789L, 987L), new ApiNfsCredentials(null, USERNAME, PASSWORD));
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    BindException ex =
        assertThrows(
            BindException.class,
            () -> controller.uploadFromGallery(validFilestorePathId, request, errors, user));

    assertThat(ex.getAllErrors()).hasSize(2);
  }

  @Test
  void transferBetweenFilestores_sameSourceAndDestFilestoreId_throwsUnsupportedOperation() {
    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest(
            "src/file.txt", validFilestorePathId, "dst/file.txt", false);
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        UnsupportedOperationException.class,
        () -> controller.transferBetweenFilestores(validFilestorePathId, request, errors, user));
  }

  @Test
  void transferBetweenFilestores_sameAbsoluteKeyAcrossTwoFilestores_throwsUnsupportedOperation() {
    // Two distinct filestores sharing the same root path (same underlying bucket) with the same
    // relative path resolve to an identical S3 key — a self-copy that must be rejected.
    Long srcId = 10L;
    Long dstId = 20L;
    NfsFileStore srcFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user);
    srcFilestore.setPath("shared-root");
    NfsFileStore dstFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user);
    dstFilestore.setPath("shared-root");
    when(nfsManager.getNfsFileStore(srcId)).thenReturn(srcFilestore);
    when(nfsManager.getNfsFileStore(dstId)).thenReturn(dstFilestore);
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("file.png", dstId, "file.png", false);
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        UnsupportedOperationException.class,
        () -> controller.transferBetweenFilestores(srcId, request, errors, user));
  }

  @Test
  void transferBetweenFilestores_transferCapableFilestores_returnsSuccessResult()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);

    ApiExternalStorageOperationResult result =
        controller.transferBetweenFilestores(
            srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    assertThat(result.getFileInfoDetails()).hasSize(1);
    assertTrue(result.getFileInfoDetails().iterator().next().getSucceeded());
  }

  @Test
  void transferBetweenFilestores_deleteSourceTrue_invokesDeleteOnSource()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", true);

    ApiExternalStorageOperationResult result =
        controller.transferBetweenFilestores(
            srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(srcClient).copyObject(any(), any(), any(), any());
    verify(srcClient).deleteFile("src/file.txt");
    assertTrue(result.getFileInfoDetails().iterator().next().getSucceeded());
  }

  @Test
  void transferBetweenFilestores_deleteSourceFalse_doesNotInvokeDelete()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);

    controller.transferBetweenFilestores(
        srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(srcClient).copyObject(any(), any(), any(), any());
    verify(srcClient, never()).deleteFile(anyString());
  }

  @Test
  void transferBetweenFilestores_copyObjectThrowsIOException_returnsFailedResult()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    doThrow(new IOException("boom")).when(srcClient).copyObject(any(), any(), any(), any());
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", true);

    ApiExternalStorageOperationResult result =
        controller.transferBetweenFilestores(
            srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    assertThat(result.getFileInfoDetails()).hasSize(1);
    assertFalse(result.getFileInfoDetails().iterator().next().getSucceeded());
    assertNotNull(result.getFileInfoDetails().iterator().next().getReason());
    verify(srcClient, never()).deleteFile(anyString());
  }

  @Test
  void transferBetweenFilestores_passesTransferAttributionToCopyObject()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn("alice");

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);

    controller.transferBetweenFilestores(
        srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    WriteAttribution expected = new WriteAttribution("alice", null, Instant.now(FIXED_CLOCK));
    verify(srcClient)
        .copyObject("src/file.txt", destClient, "dst/file.txt", expected.metadataForRecord(null));
  }

  @Test
  void transferBetweenFilestores_backendNotSupportingTransfer_throwsUnsupportedOperation() {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    // writable but supportsServerSideTransfer() == false — must be rejected
    WritableNfsClient nonTransferCapable = mock(WritableNfsClient.class);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(nonTransferCapable);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        UnsupportedOperationException.class,
        () -> controller.transferBetweenFilestores(srcId, request, errors, user));
  }

  @Test
  void transferBetweenFilestores_nonWritableBackend_throwsUnsupportedOperation() {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    // backend returns a plain NfsClient that is NOT a WritableNfsClient → must produce UOE (501)
    NfsClient nonWritable = mock(NfsClient.class);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(nonWritable);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        UnsupportedOperationException.class,
        () -> controller.transferBetweenFilestores(srcId, request, errors, user));
  }

  @Test
  void transferBetweenFilestores_sourceFilestoreHasConfiguredRootPath_prependsRootToSourceKey()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    NfsFileStore srcFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user);
    srcFilestore.setPath("src-root");
    when(nfsManager.getNfsFileStore(srcId)).thenReturn(srcFilestore);
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    // sourcePath may have a leading '/' — this is what RemoteFile.remotePath returns (relative to
    // filestore root, not bucket root)
    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("/file.png", dstId, "file.png", false);

    controller.transferBetweenFilestores(
        srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(srcClient).copyObject(eq("src-root/file.png"), eq(destClient), any(), any());
  }

  @Test
  void transferBetweenFilestores_destFilestoreHasConfiguredRootPath_prependsRootToDestKey()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    NfsFileStore dstFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user);
    dstFilestore.setPath("dst-root");
    when(nfsManager.getNfsFileStore(dstId)).thenReturn(dstFilestore);
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("/file.png", dstId, "file.png", false);

    controller.transferBetweenFilestores(
        srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(srcClient).copyObject(any(), eq(destClient), eq("dst-root/file.png"), any());
  }

  @Test
  void transferBetweenFilestores_destPathWithLeadingSlash_doesNotProduceDoubleSlashInKey()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    NfsFileStore dstFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user);
    dstFilestore.setPath("dst-root");
    when(nfsManager.getNfsFileStore(dstId)).thenReturn(dstFilestore);
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("/file.png", dstId, "/file.png", false);

    controller.transferBetweenFilestores(
        srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(srcClient).copyObject(any(), eq(destClient), eq("dst-root/file.png"), any());
  }

  @Test
  void transferBetweenFilestores_sourceHasRootPathAndDeleteTrue_deleteFileUsesAbsoluteKey()
      throws BindException, IOException {
    Long srcId = 10L;
    Long dstId = 20L;
    NfsFileStore srcFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user);
    srcFilestore.setPath("src-root");
    when(nfsManager.getNfsFileStore(srcId)).thenReturn(srcFilestore);
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("/file.png", dstId, "file.png", true);

    controller.transferBetweenFilestores(
        srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(srcClient).deleteFile("src-root/file.png");
  }

  @Test
  void uploadFromGallery_folderRecordId_throwsBindException() throws IOException {
    stubUploadPrerequisites();
    // folder rejection happens in retrieveMediaFiles, independent of the move/copy flag
    Long folderId = 999L;
    BaseRecord folderMock = mock(BaseRecord.class);
    when(folderMock.isFolder()).thenReturn(true);
    when(baseRecordManager.get(eq(folderId), any())).thenReturn(folderMock);
    ApiGalleryFilestoreOperationRequest request =
        new ApiGalleryFilestoreOperationRequest(
            Set.of(folderId), new ApiNfsCredentials(null, USERNAME, PASSWORD));
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    BindException ex =
        assertThrows(
            BindException.class,
            () -> controller.uploadFromGallery(validFilestorePathId, request, errors, user));

    assertThat(ex.getAllErrors()).hasSize(1);
    assertEquals("recordIds", ex.getGlobalError().getObjectName());
    assertEquals("gallery.filestore.folder.uploadRejected", ex.getGlobalError().getCode());
    assertNull(ex.getGlobalError().getDefaultMessage());
  }

  @Test
  void uploadFromGallery_userNotOnWriteAllowlist_throwsAuthorizationException() throws IOException {
    // override the permissive default with a allowlist that excludes the request's user
    NfsFileStore restrictedFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(2L, "restricted", user);
    NfsFileSystem restrictedFs = restrictedFilestore.getFileSystem();
    restrictedFs.setReadAllowlist("*");
    restrictedFs.setWriteAllowlist("alice"); // USER's username is "username", not "alice"
    when(nfsManager.getNfsFileStore(2L)).thenReturn(restrictedFilestore);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreOperationRequest request =
        new ApiGalleryFilestoreOperationRequest(
            validRecordIds, new ApiNfsCredentials(null, USERNAME, PASSWORD));
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        AuthorizationException.class,
        () -> controller.uploadFromGallery(2L, request, errors, user));

    verify(nfsManager, never())
        .uploadFilesToNfs(anyCollection(), anyString(), any(WritableNfsClient.class), any());
  }

  @Test
  void transferBetweenFilestores_userNotOnDestWriteAllowlist_throwsAuthorizationException() {
    Long srcId = 10L;
    Long dstId = 20L;
    when(nfsManager.getNfsFileStore(srcId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user));
    NfsFileStore destFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user);
    destFilestore.getFileSystem().setWriteAllowlist("alice"); // user is "username"
    when(nfsManager.getNfsFileStore(dstId)).thenReturn(destFilestore);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        AuthorizationException.class,
        () -> controller.transferBetweenFilestores(srcId, request, errors, user));
  }

  @Test
  void transferBetweenFilestores_readOnlySourceNonDeleting_isAllowed()
      throws BindException, IOException {
    // a non-deleting transfer only reads the source, so write access on the source is not required
    Long srcId = 10L;
    Long dstId = 20L;
    NfsFileStore srcFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user);
    srcFilestore
        .getFileSystem()
        .setWriteAllowlist("alice"); // read stays '*', so source is readable
    when(nfsManager.getNfsFileStore(srcId)).thenReturn(srcFilestore);
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    WritableNfsClient srcClient = mock(WritableNfsClient.class);
    WritableNfsClient destClient = mock(WritableNfsClient.class);
    when(srcClient.supportsServerSideTransfer()).thenReturn(true);
    when(destClient.supportsServerSideTransfer()).thenReturn(true);
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn(srcClient, destClient);
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", false);

    ApiExternalStorageOperationResult result =
        controller.transferBetweenFilestores(
            srcId, request, new BeanPropertyBindingResult(request, "request"), user);

    assertTrue(result.getFileInfoDetails().iterator().next().getSucceeded());
    verify(srcClient, never()).deleteFile(any());
  }

  @Test
  void transferBetweenFilestores_deleteSourceWithoutSourceWrite_throwsAuthorizationException() {
    // deleting the source modifies it, so write access on the source is required
    Long srcId = 10L;
    Long dstId = 20L;
    NfsFileStore srcFilestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(srcId, "src", user);
    srcFilestore.getFileSystem().setWriteAllowlist("alice"); // user is "username"
    when(nfsManager.getNfsFileStore(srcId)).thenReturn(srcFilestore);
    when(nfsManager.getNfsFileStore(dstId))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(dstId, "dst", user));
    when(user.getUsername()).thenReturn(USERNAME);

    ApiGalleryFilestoreTransferRequest request =
        new ApiGalleryFilestoreTransferRequest("src/file.txt", dstId, "dst/file.txt", true);
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        AuthorizationException.class,
        () -> controller.transferBetweenFilestores(srcId, request, errors, user));
  }

  @Test
  void uploadFromGallery_unauthorizedMediaFile_propagatesAuthorizationExceptionAndDoesNotUpload()
      throws IOException {
    stubUploadPrerequisites();
    // AuthorizationException must propagate (rather than be caught and translated to a
    // BindException), so the surrounding transaction rolls back cleanly.
    Long unauthorizedId = 888L;
    when(baseRecordManager.get(eq(unauthorizedId), any()))
        .thenReturn(new EcatAudioFileStub(unauthorizedId, "secret.wav"));
    when(baseRecordManager.retrieveMediaFile(any(User.class), eq(unauthorizedId)))
        .thenThrow(new AuthorizationException("no read permission"));
    ApiGalleryFilestoreOperationRequest request =
        new ApiGalleryFilestoreOperationRequest(
            Set.of(unauthorizedId), new ApiNfsCredentials(null, USERNAME, PASSWORD));
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    assertThrows(
        AuthorizationException.class,
        () -> controller.uploadFromGallery(validFilestorePathId, request, errors, user));

    verify(nfsManager, never())
        .uploadFilesToNfs(anyCollection(), anyString(), any(WritableNfsClient.class), any());
  }

  /** Wires an S3 filestore + a mock writable client resolved by the factory, for the new ops. */
  private WritableNfsClient setupS3FilestoreWithClient(Long id) {
    NfsFileStore filestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(id, "s3fs", user);
    when(nfsManager.getNfsFileStore(id)).thenReturn(filestore);
    WritableNfsClient s3Client = mock(WritableNfsClient.class);
    when(nfsFactory.getNfsClient(any(), any(), eq(filestore.getFileSystem()))).thenReturn(s3Client);
    return s3Client;
  }

  @Test
  void createFolder_delegatesToManagerWithCreatorMetadata() throws Exception {
    WritableNfsClient s3Client = setupS3FilestoreWithClient(5L);
    when(user.getUsername()).thenReturn(USERNAME);
    ApiGalleryFilestoreFolderRequest request =
        new ApiGalleryFilestoreFolderRequest("parent", "newfolder");

    controller.createFolder(5L, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(s3Client)
        .createFolder(
            "parent/newfolder",
            Map.of("rspace-created-by", USERNAME, "rspace-created-at", "2026-06-18T10:00:00Z"));
  }

  @Test
  void uploadLocalFile_enabledS3Filestore_uploadsNamedFileIntoGivenFolder() throws Exception {
    WritableNfsClient s3Client = setupS3FilestoreWithClient(5L);
    nfsManager
        .getNfsFileStore(5L)
        .getFileSystem()
        .setClientOption(NfsFileSystemOption.S3_DIRECT_UPLOAD_ENABLED, "true");
    when(user.getUsername()).thenReturn(USERNAME);
    when(s3Client.uploadFile(argThat(f -> "a.txt".equals(f.getName())), eq("dir"), any()))
        .thenReturn("dir/a.txt");
    MockMultipartFile file =
        new MockMultipartFile("file", "a.txt", "text/plain", "hello".getBytes());

    ApiExternalStorageOperationResult result = controller.uploadLocalFile(5L, file, "dir", user);

    assertEquals("dir/a.txt", result.getFileInfoDetails().iterator().next().getFileName());
  }

  @Test
  void uploadLocalFile_refusedWhenFilestoresDisabled() {
    when(propertyHolder.isNetFileStoresEnabled()).thenReturn(false);
    MockMultipartFile file =
        new MockMultipartFile("file", "a.txt", "text/plain", "hello".getBytes());

    assertThrows(
        UnsupportedOperationException.class,
        () -> controller.uploadLocalFile(5L, file, "dir", user));
    verifyNoInteractions(nfsManager);
  }

  @Test
  void moveWithinFilestore_delegatesToManager() throws Exception {
    WritableNfsClient s3Client = setupS3FilestoreWithClient(5L);
    when(user.getUsername()).thenReturn(USERNAME);
    when(s3Client.moveWithin("src/a.txt", "dest")).thenReturn("dest/a.txt");
    ApiGalleryFilestoreMoveRequest request =
        new ApiGalleryFilestoreMoveRequest("src/a.txt", "dest");

    controller.moveWithinFilestore(
        5L, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(s3Client).moveWithin("src/a.txt", "dest");
  }

  @Test
  void deleteFromFilestore_gateAllows_deletes() throws Exception {
    WritableNfsClient s3Client = setupS3FilestoreWithClient(5L);
    when(user.getUsername()).thenReturn(USERNAME);
    when(propertyHolder.getS3DeleteWindowMinutes()).thenReturn(60);
    when(s3Client.resolveDeletableTarget("dir/f.txt"))
        .thenReturn(
            new DeletableTarget(
                "dir/f.txt",
                new FilestoreAuditMetadata(USERNAME, Instant.parse("2026-06-18T09:30:00Z"))));
    ApiGalleryFilestoreDeleteRequest request = new ApiGalleryFilestoreDeleteRequest("dir/f.txt");

    controller.deleteFromFilestore(
        5L, request, new BeanPropertyBindingResult(request, "request"), user);

    verify(s3Client).deleteByKey("dir/f.txt");
  }

  @Test
  void deleteFromFilestore_gateDeniesForeignItem_returns403() throws Exception {
    WritableNfsClient s3Client = setupS3FilestoreWithClient(5L);
    when(user.getUsername()).thenReturn(USERNAME);
    when(s3Client.resolveDeletableTarget("dir/f.txt"))
        .thenReturn(
            new DeletableTarget(
                "dir/f.txt",
                new FilestoreAuditMetadata("someoneelse", Instant.parse("2026-06-18T09:30:00Z"))));
    ApiGalleryFilestoreDeleteRequest request = new ApiGalleryFilestoreDeleteRequest("dir/f.txt");
    BeanPropertyBindingResult errors = new BeanPropertyBindingResult(request, "request");

    // FilestoreOperationForbiddenException is mapped to HTTP 403 by ApiControllerAdvice
    assertThrows(
        FilestoreOperationForbiddenException.class,
        () -> controller.deleteFromFilestore(5L, request, errors, user));
    verify(s3Client, never()).deleteByKey(any());
  }

  @Test
  void previewSidecarFile_delegatesToServiceAndMapsResponse() {
    GeneratedSidecarFile generated =
        new GeneratedSidecarFile("XRD-Experiments.sidecar.yaml", "yaml-body");
    when(s3SidecarFileService.preview(1L, "XRD-Experiments", user)).thenReturn(generated);

    ApiGalleryFilestoreSidecarFile result =
        controller.previewSidecarFile(
            1L, new ApiGalleryFilestoreSidecarFileRequest("XRD-Experiments"), user);

    assertEquals("XRD-Experiments.sidecar.yaml", result.getFilename());
    assertEquals("yaml-body", result.getContent());
  }

  @Test
  void saveSidecarFile_delegatesToServiceSave() {
    GeneratedSidecarFile generated =
        new GeneratedSidecarFile("XRD-Experiments.sidecar.yaml", "yaml-body");
    when(s3SidecarFileService.save(1L, "XRD-Experiments", user)).thenReturn(generated);

    controller.saveSidecarFile(
        1L, new ApiGalleryFilestoreSidecarFileRequest("XRD-Experiments"), user);

    verify(s3SidecarFileService).save(1L, "XRD-Experiments", user);
  }

  @Test
  void sidecarFileEndpointsRejectedWhenFeatureDisabled() {
    controller.metadataSidecarFileEnabled = false;
    ApiGalleryFilestoreSidecarFileRequest req =
        new ApiGalleryFilestoreSidecarFileRequest("XRD-Experiments");
    assertThrows(
        UnsupportedOperationException.class, () -> controller.previewSidecarFile(1L, req, user));
    assertThrows(
        UnsupportedOperationException.class, () -> controller.saveSidecarFile(1L, req, user));
  }

  @Test
  void getFilestoreItemLinkedDocuments_mapsReadableRowsAndOwnerOnlyPlaceholders() {
    RecordInformation readable = new RecordInformation();
    readable.setId(11L);
    readable.setOid(new GlobalIdentifier(GlobalIdPrefix.SD, 11L));
    readable.setName("Doc one");
    readable.setOwnerFullName("Ada Lovelace");
    RecordInformation hidden = new RecordInformation();
    hidden.setOwnerFullName("Grace Hopper");
    when(nfsManager.getNfsFileStore(1L))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(1L, "s3", user));
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/XRD/run.dat", user))
        .thenReturn(List.of(readable, hidden));

    List<ApiGalleryFilestoreLinkedDocument> result =
        controller.getFilestoreItemLinkedDocuments(1L, "/XRD/run.dat", user);

    assertEquals(2, result.size());
    assertEquals("SD11", result.get(0).getGlobalId());
    assertEquals("Doc one", result.get(0).getName());
    assertNull(result.get(1).getId());
    assertNull(result.get(1).getGlobalId());
    assertEquals("Grace Hopper", result.get(1).getOwnerFullName());
  }

  @Test
  void getFilestoreItemLinkedDocuments_appendsTheLinkingInventoryItemsAfterTheDocuments() {
    NfsFileStore store = GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(1L, "s3", user);
    store.setPath("/data");
    when(nfsManager.getNfsFileStore(1L)).thenReturn(store);
    RecordInformation doc = new RecordInformation();
    doc.setId(11L);
    doc.setOid(new GlobalIdentifier(GlobalIdPrefix.SD, 11L));
    doc.setName("Doc one");
    doc.setOwnerFullName("Ada Lovelace");
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/XRD/run.dat", user)).thenReturn(List.of(doc));
    when(inventoryLinkManager.findItemsLinkingFilestorePaths(
            store.getFileSystem(), List.of("/data/XRD/run.dat"), user))
        .thenReturn(
            List.of(
                new FilestoreLinkingItem("SA7", "Buffer A", "SAMPLE", "Ada Lovelace", "IsSourceOf"),
                new FilestoreLinkingItem(null, null, "INSTRUMENT", "Grace Hopper", null)));

    List<ApiGalleryFilestoreLinkedDocument> result =
        controller.getFilestoreItemLinkedDocuments(1L, "/XRD/run.dat", user);

    assertEquals(3, result.size());
    assertEquals("SD11", result.get(0).getGlobalId());
    assertEquals("SA7", result.get(1).getGlobalId());
    assertEquals(7L, result.get(1).getId());
    assertEquals("Buffer A", result.get(1).getName());
    assertEquals("SAMPLE", result.get(1).getType());
    // an item the caller cannot read gives away its kind and its owner only
    assertNull(result.get(2).getId());
    assertNull(result.get(2).getGlobalId());
    assertNull(result.get(2).getName());
    assertEquals("INSTRUMENT", result.get(2).getType());
    assertEquals("Grace Hopper", result.get(2).getOwnerFullName());
  }

  @Test
  void getFilestoreItemLinkedDocuments_listsAReadableItemOncePerRelationWithThatRelation() {
    NfsFileStore store = GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(1L, "s3", user);
    when(nfsManager.getNfsFileStore(1L)).thenReturn(store);
    FilestoreLinkingItem hidden =
        new FilestoreLinkingItem(null, null, "INSTRUMENT", "Grace Hopper", null);
    when(inventoryLinkManager.findItemsLinkingFilestorePaths(
            store.getFileSystem(), List.of("/run.dat"), user))
        .thenReturn(
            List.of(
                hidden,
                hidden,
                new FilestoreLinkingItem("SA7", "Buffer A", "SAMPLE", "Ada Lovelace", "IsSourceOf"),
                new FilestoreLinkingItem(
                    "SA7", "Buffer A", "SAMPLE", "Ada Lovelace", "References")));

    List<ApiGalleryFilestoreLinkedDocument> result =
        controller.getFilestoreItemLinkedDocuments(1L, "/run.dat", user);

    // the lookup gives a hidden item no relation, and the row passes that through
    assertThat(result)
        .extracting(
            ApiGalleryFilestoreLinkedDocument::getGlobalId,
            ApiGalleryFilestoreLinkedDocument::getRelationType)
        .containsExactly(
            tuple(null, null),
            tuple(null, null),
            tuple("SA7", "IsSourceOf"),
            tuple("SA7", "References"));
  }

  @Test
  void getFilestoreItemLinkedDocuments_looksDocumentsAndItemsUpByThePathTheirLinksStore() {
    NfsFileStore store = GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(1L, "s3", user);
    store.setPath("/data");
    when(nfsManager.getNfsFileStore(1L)).thenReturn(store);
    RecordInformation doc = new RecordInformation();
    doc.setId(11L);
    doc.setOid(new GlobalIdentifier(GlobalIdPrefix.SD, 11L));
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/XRD/run.dat", user)).thenReturn(List.of(doc));
    when(inventoryLinkManager.findItemsLinkingFilestorePaths(
            store.getFileSystem(), List.of("/data/XRD/run.dat"), user))
        .thenReturn(
            List.of(
                new FilestoreLinkingItem(
                    "SA7", "Buffer A", "SAMPLE", "Ada Lovelace", "IsSourceOf")));

    // under a filestore path, a link stores its path with a leading slash, whether or not the
    // client sent one
    List<ApiGalleryFilestoreLinkedDocument> result =
        controller.getFilestoreItemLinkedDocuments(1L, "XRD/run.dat", user);

    assertThat(result)
        .extracting(ApiGalleryFilestoreLinkedDocument::getGlobalId)
        .containsExactly("SD11", "SA7");
  }

  @Test
  void getFilestoreItemLinkedDocuments_keepsADoubledLeadingSlashAsItsOwnKey() {
    NfsFileStore store = GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(1L, "s3", user);
    store.setPath("/data");
    when(nfsManager.getNfsFileStore(1L)).thenReturn(store);
    RecordInformation doc = new RecordInformation();
    doc.setId(11L);
    doc.setOid(new GlobalIdentifier(GlobalIdPrefix.SD, 11L));
    // the document index keeps data//run.dat, another S3 key than data/run.dat
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "//run.dat", user)).thenReturn(List.of(doc));

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "//run.dat", user))
        .extracting(ApiGalleryFilestoreLinkedDocument::getGlobalId)
        .containsExactly("SD11");
    verify(inventoryLinkManager)
        .findItemsLinkingFilestorePaths(store.getFileSystem(), List.of("/data//run.dat"), user);
  }

  private NfsClient loginToIrodsFilestore() {
    NfsFileStore store = GalleryFilestoreTestUtils.createIrodsFileSystemAndFileStore(1L, "i", user);
    when(nfsManager.getNfsFileStore(1L)).thenReturn(store);
    credentialsStore
        .getCredentialsMapCache()
        .put(
            new NfsUserFileSystem(user, store.getFileSystem().getId()),
            new ApiNfsCredentials(user, USERNAME, PASSWORD));
    NfsClient client = mock(NfsClient.class);
    when(nfsAuthentication.login(eq(USERNAME), eq(PASSWORD), any(), any())).thenReturn(client);
    return client;
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginFilesystemRefusedWithoutLogin() {
    when(nfsManager.getNfsFileStore(1L))
        .thenReturn(GalleryFilestoreTestUtils.createIrodsFileSystemAndFileStore(1L, "i", user));

    assertThrows(
        ExternalApiAuthorizationException.class,
        () -> controller.getFilestoreItemLinkedDocuments(1L, "/a", user));
    verifyNoInteractions(nfsFieldLinkManager);
    verifyNoInteractions(inventoryLinkManager);
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginFilesystemRefusedWhenTheItemsTypeCannotBeRead()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    // like SMBJ when the file a download would open is missing: a folder of that name elsewhere
    // is not browsed in its place
    when(client.isFolder(atPath("report.txt"))).thenThrow(new IOException("not found"));

    assertThrows(
        NotFoundException.class,
        () -> controller.getFilestoreItemLinkedDocuments(1L, "report.txt", user));
    verify(client).isFolder(atPath("report.txt"));
    verify(client, never()).createFileTree(any(), any(), any());
    verify(client, never()).queryNfsFileForDownload(any());
    verifyNoInteractions(nfsFieldLinkManager);
    verifyNoInteractions(inventoryLinkManager);
    verify(client).closeSession();
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginFilesystemRefusedForUnreadableFile()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    // like SFTP, where a file the caller cannot open still has a type to read
    when(client.isFolder(atPath("/a.dat"))).thenReturn(false);
    when(client.queryNfsFileForDownload(any())).thenThrow(new IOException("permission denied"));

    assertThrows(
        NotFoundException.class,
        () -> controller.getFilestoreItemLinkedDocuments(1L, "/a.dat", user));
    verify(client).isFolder(atPath("/a.dat"));
    verify(client, never()).createFileTree(any(), any(), any());
    verifyNoInteractions(nfsFieldLinkManager);
    verifyNoInteractions(inventoryLinkManager);
    verify(client).closeSession();
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginFilesystemAnswersForReadableFile()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    when(client.isFolder(atPath("/a.dat"))).thenReturn(false);
    NfsFileDetails readable = new NfsFileDetails("a.dat");
    readable.setRemoteInputStream(new ByteArrayInputStream(new byte[0]));
    when(client.queryNfsFileForDownload(any())).thenReturn(readable);
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/a.dat", user)).thenReturn(List.of());

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "/a.dat", user)).isEmpty();
    verify(client).releaseNfsFileAfterDownload(readable);
    verify(client).closeSession();
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginJudgesAFileByTheItemADownloadOpens()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    // like SMBJ under a server URL naming a folder after the share: report.txt opens
    // projectreport.txt at the share root, whatever else is named report.txt
    when(client.isFolder(atPath("report.txt"))).thenReturn(false);
    NfsFileDetails readable = new NfsFileDetails("projectreport.txt");
    readable.setRemoteInputStream(new ByteArrayInputStream(new byte[0]));
    when(client.queryNfsFileForDownload(atPath("report.txt"))).thenReturn(readable);
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "report.txt", user)).thenReturn(List.of());

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "report.txt", user)).isEmpty();
    verify(client).releaseNfsFileAfterDownload(readable);
    verify(client, never()).createFileTree(any(), any(), any());
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginFilesystemAnswersForListableFolder()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    when(client.isFolder(atPath("/XRD"))).thenReturn(true);
    when(client.createFileTree(eq("/XRD"), any(), any())).thenReturn(new NfsFileTreeNode());
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/XRD/", user)).thenReturn(List.of());

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "/XRD/", user)).isEmpty();
    verify(client, never()).queryNfsFileForDownload(any());
    // the item itself is asked: a parent's listing can hide a folder whose name starts with a dot
    verify(client, never()).queryForNfsFolder(any());
    verify(client).closeSession();
  }

  private static NfsTarget atPath(String path) {
    return argThat(target -> target != null && path.equals(target.getPath()));
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginChecksNestedFileUnderTheFilestoreBasePath()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    nfsManager.getNfsFileStore(1L).setPath("/data");
    when(client.isFolder(atPath("/data/XRD/run.dat"))).thenReturn(false);
    NfsFileDetails readable = new NfsFileDetails("run.dat");
    readable.setRemoteInputStream(new ByteArrayInputStream(new byte[0]));
    when(client.queryNfsFileForDownload(atPath("/data/XRD/run.dat"))).thenReturn(readable);
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/XRD/run.dat", user)).thenReturn(List.of());

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "/XRD/run.dat", user)).isEmpty();
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginChecksNestedFolderUnderTheFilestoreBasePath()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    nfsManager.getNfsFileStore(1L).setPath("/data");
    when(client.isFolder(atPath("/data/XRD/raw"))).thenReturn(true);
    when(client.createFileTree(eq("/data/XRD/raw"), any(), any()))
        .thenReturn(new NfsFileTreeNode());
    when(nfsFieldLinkManager.getLinkedDocuments(1L, "/XRD/raw/", user)).thenReturn(List.of());

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "/XRD/raw/", user)).isEmpty();
  }

  @Test
  void getFilestoreItemLinkedDocuments_perUserLoginFilesystemRefusedForUnlistableFolder()
      throws IOException {
    NfsClient client = loginToIrodsFilestore();
    // like SMB, where a folder's type still reads when listing the folder is denied
    when(client.isFolder(atPath("/XRD"))).thenReturn(true);
    when(client.createFileTree(any(), any(), any())).thenThrow(new IOException("access denied"));

    assertThrows(
        NotFoundException.class,
        () -> controller.getFilestoreItemLinkedDocuments(1L, "/XRD/", user));
    assertThrows(
        NotFoundException.class, () -> controller.getFilestoreItemLinkedDocuments(1L, "/", user));
    verify(client).isFolder(any());
    verify(client, never()).queryNfsFileForDownload(any());
    verifyNoInteractions(nfsFieldLinkManager);
    verifyNoInteractions(inventoryLinkManager);
  }

  @ParameterizedTest
  @CsvSource({
    // without its leading slash, the path would run into the base: /dataXRD/run.dat
    "/data, /XRD/run.dat, /data/XRD",
    // under no base, a path without the slash can name another item, relative to the login's home
    "'', XRD/run.dat, XRD",
    "/, XRD/run.dat, /XRD"
  })
  void getFilestoreItemLinkedDocuments_perUserLoginChecksThePathTheLinksStore(
      String basePath, String linkPath, String parentPath) throws IOException {
    NfsClient client = loginToIrodsFilestore();
    nfsManager.getNfsFileStore(1L).setPath(basePath);
    when(client.isFolder(atPath(parentPath + "/run.dat"))).thenReturn(false);
    NfsFileDetails readable = new NfsFileDetails("run.dat");
    readable.setRemoteInputStream(new ByteArrayInputStream(new byte[0]));
    when(client.queryNfsFileForDownload(atPath(parentPath + "/run.dat"))).thenReturn(readable);
    when(nfsFieldLinkManager.getLinkedDocuments(1L, linkPath, user)).thenReturn(List.of());

    assertThat(controller.getFilestoreItemLinkedDocuments(1L, "XRD/run.dat", user)).isEmpty();
    verify(inventoryLinkManager)
        .findItemsLinkingFilestorePaths(any(), eq(List.of(parentPath + "/run.dat")), eq(user));
  }

  @Test
  void getFilestoreItemLinkedDocuments_refusedWhenFilestoresDisabled() {
    when(propertyHolder.isNetFileStoresEnabled()).thenReturn(false);

    assertThrows(
        UnsupportedOperationException.class,
        () -> controller.getFilestoreItemLinkedDocuments(1L, "/a", user));
    verifyNoInteractions(nfsFieldLinkManager);
    verifyNoInteractions(inventoryLinkManager);
  }

  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows file names cannot hold \" or \\")
  void downloadEscapesQuotesAndBackslashesInTheFileName(@TempDir Path dir) throws IOException {
    WritableNfsClient client = setupS3FilestoreWithClient(1L);
    File downloaded = Files.writeString(dir.resolve("a\\b\"c.txt"), "x").toFile();
    NfsFileDetails details = new NfsFileDetails(downloaded.getName());
    details.setLocalFile(downloaded);
    when(nfsFileHandler.downloadNfsFileToRSpace(any(NfsTarget.class), eq(client)))
        .thenReturn(details);
    MockHttpServletResponse response = new MockHttpServletResponse();

    controller.downloadFromFilestore(1L, "/a\\b\"c.txt", null, user, response);

    assertEquals(
        "attachment; filename=\"a\\\\b\\\"c.txt\"", response.getHeader("Content-Disposition"));
  }
}
