package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiGalleryFilestoreOperationRequest;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.model.field.LocalizedUnsupportedOperationException;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystemOption;
import com.researchspace.netfiles.DeletableTarget;
import com.researchspace.netfiles.FilestoreAuditMetadata;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsFactory;
import com.researchspace.netfiles.WritableNfsClient;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.FilestoreItemExistsException;
import com.researchspace.service.FilestoreOperationForbiddenException;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MediaContentMismatchException;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsManager;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;

class FilestoreWriteManagerImplTest {

  private static final Long FS_ID = 1L;
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-06-18T12:00:00Z"), ZoneOffset.UTC);

  @Mock private NfsManager nfsManager;
  @Mock private NfsFactory nfsFactory;
  @Mock private IPropertyHolder properties;
  @Mock private User user;

  private final WritableNfsClient client = mock(WritableNfsClient.class);
  private FilestoreWriteManagerImpl manager;

  @BeforeEach
  void setup() {
    MockitoAnnotations.openMocks(this);
    manager = new FilestoreWriteManagerImpl();
    manager.setNfsManager(nfsManager);
    manager.setNfsFactory(nfsFactory);
    manager.setAclChecker(GalleryFilestoreTestUtils.filestoreAclCheckerForTest());
    manager.setProperties(properties);
    manager.setMessages(mock(MessageSourceUtils.class));
    manager.setClock(FIXED_CLOCK);

    when(properties.getS3DeleteWindowMinutes()).thenReturn(60);
    when(user.getUsername()).thenReturn("alice");
    when(nfsManager.getNfsFileStore(FS_ID))
        .thenReturn(GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(FS_ID, "fs", user));
    when(nfsFactory.getNfsClient(any(), any(), any())).thenReturn((NfsClient) client);
  }

  private BindingResult errors() {
    return new BeanPropertyBindingResult(new Object(), "request");
  }

  private static FilestoreAuditMetadata meta(String createdBy, String createdAt) {
    return new FilestoreAuditMetadata(createdBy, Instant.parse(createdAt));
  }

  @Test
  void deleteFromFilestore_passesGate_deletesTarget() throws Exception {
    when(client.resolveDeletableTarget("dir/file.txt"))
        .thenReturn(new DeletableTarget("dir/file.txt", meta("alice", "2026-06-18T11:30:00Z")));

    manager.deleteFromFilestore(FS_ID, "dir/file.txt", errors(), user);

    verify(client).deleteByKey("dir/file.txt");
  }

  @Test
  void deleteFromFilestore_gateDenies_throwsAndDeletesNothing() throws Exception {
    // created 90 minutes before the fixed clock; window is 60 minutes. Exercises the manager's
    // clock + window-property -> cutoff wiring and that a denial becomes a 403 with no delete.
    // (The per-condition predicate logic is covered by FilestoreAuditMetadataTest.)
    when(client.resolveDeletableTarget("dir/file.txt"))
        .thenReturn(new DeletableTarget("dir/file.txt", meta("alice", "2026-06-18T10:30:00Z")));
    BindingResult errors = errors();

    assertThrows(
        FilestoreOperationForbiddenException.class,
        () -> manager.deleteFromFilestore(FS_ID, "dir/file.txt", errors, user));
    verify(client, never()).deleteByKey(any());
  }

  @Test
  void deleteFromFilestore_noCreationRecord_deniedWithoutDeleting() throws Exception {
    // No created-by/at (written outside RSpace): denied as no-metadata, not as non-creator.
    when(client.resolveDeletableTarget("dir/file.txt"))
        .thenReturn(new DeletableTarget("dir/file.txt", FilestoreAuditMetadata.from(null)));
    BindingResult errors = errors();

    assertThrows(
        FilestoreOperationForbiddenException.class,
        () -> manager.deleteFromFilestore(FS_ID, "dir/file.txt", errors, user));
    verify(client, never()).deleteByKey(any());
  }

  @Test
  void deleteFromFilestore_rootPath_rejectedWithoutTouchingClient() throws Exception {
    BindingResult errors = errors();
    BindException exception =
        assertThrows(
            BindException.class, () -> manager.deleteFromFilestore(FS_ID, "/", errors, user));
    assertCodedGlobalError(exception, "path", "netFileStores.write.rootModificationForbidden");
    verify(client, never()).resolveDeletableTarget(any());
    verify(client, never()).deleteByKey(any());
  }

  @Test
  void moveWithinFilestore_rootSource_rejectedWithoutTouchingClient() throws Exception {
    BindingResult errors = errors();
    BindException exception =
        assertThrows(
            BindException.class,
            () -> manager.moveWithinFilestore(FS_ID, "/", "dest", errors, user));
    assertCodedGlobalError(
        exception, "sourcePath", "netFileStores.write.rootModificationForbidden");
    verify(client, never()).moveWithin(any(), any());
  }

  @Test
  void createFolderInFilestore_delegatesWithCreatedByAndCreatedAt() throws Exception {
    String result = manager.createFolderInFilestore(FS_ID, "parent", "newfolder", errors(), user);

    assertEquals("parent/newfolder", result);
    verify(client)
        .createFolder(
            "parent/newfolder",
            Map.of("rspace-created-by", "alice", "rspace-created-at", "2026-06-18T12:00:00Z"));
  }

  @Test
  void createFolderInFilestore_atRootOfFilestoreWithConfiguredRootPrefix_noDoubleSlash()
      throws Exception {
    // Regression: when the filestore has a non-empty configured root and a folder is created at the
    // filestore root (empty parentPath), the key must be "root/newfolder", not "root//newfolder".
    // A double slash lists as an empty-named folder in S3.
    var filestore = GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(FS_ID, "fs", user);
    filestore.setPath("bucket-prefix");
    when(nfsManager.getNfsFileStore(FS_ID)).thenReturn(filestore);

    String result = manager.createFolderInFilestore(FS_ID, "", "newfolder", errors(), user);

    verify(client)
        .createFolder(
            "bucket-prefix/newfolder",
            Map.of("rspace-created-by", "alice", "rspace-created-at", "2026-06-18T12:00:00Z"));
    assertEquals("newfolder", result);
  }

  @Test
  void createFolderInFilestore_invalidName_rejectedWithoutCreating() throws Exception {
    // path separator or leading/trailing whitespace is rejected before any S3 call
    BindingResult slashErrors = errors();
    BindException slashException =
        assertThrows(
            BindException.class,
            () -> manager.createFolderInFilestore(FS_ID, "parent", "a/b", slashErrors, user));
    assertCodedGlobalError(slashException, "folderName", "netFileStores.write.folderName.invalid");

    BindingResult spacesErrors = errors();
    BindException spacesException =
        assertThrows(
            BindException.class,
            () -> manager.createFolderInFilestore(FS_ID, "parent", " spaced ", spacesErrors, user));
    assertCodedGlobalError(spacesException, "folderName", "netFileStores.write.folderName.invalid");
    verify(client, never()).createFolder(any(), any());
  }

  private NfsFileStore directUploadFilestore(boolean enabled) {
    NfsFileStore filestore =
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(FS_ID, "fs", user);
    filestore
        .getFileSystem()
        .setClientOption(NfsFileSystemOption.S3_DIRECT_UPLOAD_ENABLED, String.valueOf(enabled));
    when(nfsManager.getNfsFileStore(FS_ID)).thenReturn(filestore);
    return filestore;
  }

  private static InputStream content(String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void uploadLocalFile_enabled_uploadsNamedFileWithCreatorMetadataAndDeletesTempFile()
      throws Exception {
    directUploadFilestore(true);
    List<File> uploaded = new ArrayList<>();
    when(client.uploadFile(any(), eq("dir"), any()))
        .thenAnswer(
            inv -> {
              File f = inv.getArgument(0);
              assertEquals("data.csv", f.getName());
              assertEquals("a,b", Files.readString(f.toPath()));
              uploaded.add(f);
              return "dir/data.csv";
            });

    String result =
        manager.uploadLocalFileToFilestore(
            FS_ID, "dir", "data.csv", content("a,b"), errors(), user);

    assertEquals("dir/data.csv", result);
    verify(client)
        .uploadFile(
            any(),
            eq("dir"),
            eq(Map.of("rspace-created-by", "alice", "rspace-created-at", "2026-06-18T12:00:00Z")));
    assertFalse(uploaded.get(0).getParentFile().exists());
  }

  @Test
  void uploadLocalFile_withConfiguredRootPrefix_returnsFilestoreRelativePath() throws Exception {
    directUploadFilestore(true).setPath("/bucket-prefix");
    when(client.uploadFile(any(), eq("/bucket-prefix/sub"), any()))
        .thenReturn("bucket-prefix/sub/data.csv");

    String result =
        manager.uploadLocalFileToFilestore(FS_ID, "/sub", "data.csv", content("x"), errors(), user);

    assertEquals("sub/data.csv", result);
  }

  @ParameterizedTest
  @ValueSource(strings = {"..", "../outside", "sub/../..", "./sub"})
  void uploadLocalFile_dotSegmentInFolderPath_rejectedBeforeLookingUpTheFilestore(String folderPath)
      throws Exception {
    BindingResult errors = errors();

    BindException exception =
        assertThrows(
            BindException.class,
            () ->
                manager.uploadLocalFileToFilestore(
                    FS_ID, folderPath, "data.csv", content("x"), errors, user));
    assertCodedGlobalError(exception, "path", "netFileStores.write.path.invalid");
    verify(nfsManager, never()).getNfsFileStore(any());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(booleans = false)
  void uploadLocalFile_optionNotTrue_forbiddenWithoutUploading(Boolean option) throws Exception {
    if (option != null) {
      directUploadFilestore(option);
    }
    BindingResult errors = errors();

    assertThrows(
        FilestoreOperationForbiddenException.class,
        () ->
            manager.uploadLocalFileToFilestore(
                FS_ID, "dir", "data.csv", content("x"), errors, user));
    verify(nfsFactory, never()).getNfsClient(any(), any(), any());
  }

  @Test
  void uploadLocalFile_optionSetOnNonS3FileSystem_forbiddenWithoutBuildingAClient()
      throws Exception {
    directUploadFilestore(true).getFileSystem().setClientType(NfsClientType.IRODS);
    BindingResult errors = errors();

    assertThrows(
        FilestoreOperationForbiddenException.class,
        () ->
            manager.uploadLocalFileToFilestore(
                FS_ID, "dir", "data.csv", content("x"), errors, user));
    verify(nfsFactory, never()).getNfsClient(any(), any(), any());
  }

  @Test
  void uploadLocalFile_backendFails_badRequestAndTempDirectoryDeleted() throws Exception {
    directUploadFilestore(true);
    List<File> uploaded = new ArrayList<>();
    when(client.uploadFile(any(), eq("dir"), any()))
        .thenAnswer(
            inv -> {
              uploaded.add(inv.getArgument(0));
              throw new IOException("boom");
            });
    BindingResult errors = errors();

    BindException exception =
        assertThrows(
            BindException.class,
            () ->
                manager.uploadLocalFileToFilestore(
                    FS_ID, "dir", "data.csv", content("x"), errors, user));
    ObjectError error = exception.getBindingResult().getGlobalError();
    assertEquals("file", error.getObjectName());
    assertEquals("netFileStores.write.upload.failed", error.getCode());
    assertFalse(uploaded.get(0).getParentFile().exists());
  }

  @Test
  void uploadLocalFile_imageContentNotMatchingItsExtension_rejectedWithoutUploading()
      throws Exception {
    directUploadFilestore(true);
    BindingResult errors = errors();

    assertThrows(
        MediaContentMismatchException.class,
        () ->
            manager.uploadLocalFileToFilestore(
                FS_ID, "dir", "photo.png", content("not an image"), errors, user));
    verify(client, never()).uploadFile(any(), any(), any());
  }

  @Test
  void uploadLocalFile_validImageFromAnUnmarkableStream_uploadedUnchanged() throws Exception {
    directUploadFilestore(true);
    byte[] png = RSpaceTestUtils.getResourceAsByteArray("Picture1.png");
    InputStream unmarkable =
        new FilterInputStream(new ByteArrayInputStream(png)) {
          @Override
          public boolean markSupported() {
            return false;
          }
        };
    when(client.uploadFile(any(), eq("dir"), any()))
        .thenAnswer(
            inv -> {
              assertArrayEquals(png, Files.readAllBytes(((File) inv.getArgument(0)).toPath()));
              return "dir/photo.png";
            });

    manager.uploadLocalFileToFilestore(FS_ID, "dir", "photo.png", unmarkable, errors(), user);

    verify(client).uploadFile(any(), eq("dir"), any());
  }

  @Test
  void uploadLocalFile_anotherUsersFilestore_notFoundWithoutBuildingAClient() throws Exception {
    User bob = mock(User.class);
    when(bob.getUsername()).thenReturn("bob");
    directUploadFilestore(true).setUser(bob);
    BindingResult errors = errors();

    BindException exception =
        assertThrows(
            BindException.class,
            () ->
                manager.uploadLocalFileToFilestore(
                    FS_ID, "dir", "data.csv", content("x"), errors, user));
    assertEquals(
        "netFileStores.write.filestore.notFound",
        exception.getBindingResult().getGlobalError().getCode());
    verify(nfsFactory, never()).getNfsClient(any(), any(), any());
  }

  @Test
  void uploadLocalFile_deletedFilestore_notFoundWithoutBuildingAClient() throws Exception {
    directUploadFilestore(true).setDeleted(true);
    BindingResult errors = errors();

    BindException exception =
        assertThrows(
            BindException.class,
            () ->
                manager.uploadLocalFileToFilestore(
                    FS_ID, "dir", "data.csv", content("x"), errors, user));
    assertEquals(
        "netFileStores.write.filestore.notFound",
        exception.getBindingResult().getGlobalError().getCode());
    verify(nfsFactory, never()).getNfsClient(any(), any(), any());
  }

  @Test
  void uploadLocalFile_disabledFileSystem_forbiddenWithoutBuildingAClient() throws Exception {
    directUploadFilestore(true).getFileSystem().setDisabled(true);
    BindingResult errors = errors();

    assertThrows(
        FilestoreOperationForbiddenException.class,
        () ->
            manager.uploadLocalFileToFilestore(
                FS_ID, "dir", "data.csv", content("x"), errors, user));
    verify(nfsFactory, never()).getNfsClient(any(), any(), any());
  }

  @Test
  void uploadLocalFile_userNotOnWriteAllowlist_deniedWithoutUploading() throws Exception {
    directUploadFilestore(false).getFileSystem().setWriteAllowlist("bob");
    BindingResult errors = errors();

    assertThrows(
        AuthorizationException.class,
        () ->
            manager.uploadLocalFileToFilestore(
                FS_ID, "dir", "data.csv", content("x"), errors, user));
    verify(client, never()).uploadFile(any(), any(), any());
  }

  @ParameterizedTest
  @CsvSource({
    "data.csv, data (1).csv",
    "README, README (1)",
    ".env, .env (1)",
    "a.tar.gz, a.tar (1).gz",
    // as browsers name repeated downloads
    "'report (1).pdf', 'report (1) (1).pdf'"
  })
  void uploadLocalFile_nameTaken_uploadedUnderANumberedName(String name, String renamed)
      throws Exception {
    directUploadFilestore(true);
    List<String> tried = new ArrayList<>();
    when(client.uploadFile(any(), eq("dir"), any()))
        .thenAnswer(
            inv -> {
              File f = inv.getArgument(0);
              tried.add(f.getName());
              assertEquals("x", Files.readString(f.toPath()));
              if (tried.size() == 1) {
                throw new FileAlreadyExistsException("dir/" + f.getName());
              }
              return "dir/" + f.getName();
            });

    String result =
        manager.uploadLocalFileToFilestore(FS_ID, "dir", name, content("x"), errors(), user);

    assertEquals("dir/" + renamed, result);
    assertEquals(List.of(name, renamed), tried);
  }

  @Test
  void uploadLocalFile_noFreeNumberedName_conflictAndTempFileDeleted() throws Exception {
    directUploadFilestore(true);
    List<File> uploaded = new ArrayList<>();
    when(client.uploadFile(any(), eq("dir"), any()))
        .thenAnswer(
            inv -> {
              uploaded.add(inv.getArgument(0));
              throw new FileAlreadyExistsException("taken");
            });
    BindingResult errors = errors();

    assertThrows(
        FilestoreItemExistsException.class,
        () ->
            manager.uploadLocalFileToFilestore(
                FS_ID, "dir", "data.csv", content("x"), errors, user));
    assertThat(uploaded).hasSize(101);
    assertEquals("data (1).csv", uploaded.get(1).getName());
    assertEquals("data (100).csv", uploaded.get(100).getName());
    assertFalse(uploaded.get(0).getParentFile().exists());
  }

  @Test
  void uploadLocalFile_numberedNameWouldBeTooLong_conflictWithoutRetrying() throws Exception {
    directUploadFilestore(true);
    String name = "é".repeat(125) + "a.txt";
    when(client.uploadFile(any(), eq("dir"), any()))
        .thenThrow(new FileAlreadyExistsException("dir/" + name));
    BindingResult errors = errors();

    assertThrows(
        FilestoreItemExistsException.class,
        () -> manager.uploadLocalFileToFilestore(FS_ID, "dir", name, content("x"), errors, user));
    verify(client, times(1)).uploadFile(any(), any(), any());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        " ",
        "..",
        ".",
        "../evil.txt",
        "a/b.txt",
        "a\\b.txt",
        " lead.txt",
        "trail.txt ",
        "a\tb.txt"
      })
  void uploadLocalFile_invalidFileName_rejectedBeforeLookingUpTheFilestore(String fileName)
      throws Exception {
    BindingResult errors = errors();

    BindException exception =
        assertThrows(
            BindException.class,
            () ->
                manager.uploadLocalFileToFilestore(
                    FS_ID, "dir", fileName, content("x"), errors, user));
    assertCodedGlobalError(exception, "fileName", "netFileStores.write.fileName.invalid");
    verify(nfsManager, never()).getNfsFileStore(any());
  }

  @Test
  void uploadLocalFile_fileNameTooLongForTheServer_rejectedBeforeLookingUpTheFilestore()
      throws Exception {
    BindingResult errors = errors();
    String name = "é".repeat(125) + "ab.txt";

    BindException exception =
        assertThrows(
            BindException.class,
            () ->
                manager.uploadLocalFileToFilestore(FS_ID, "dir", name, content("x"), errors, user));
    assertCodedGlobalError(exception, "fileName", "netFileStores.write.fileName.invalid");
    verify(nfsManager, never()).getNfsFileStore(any());
  }

  @Test
  void uploadLocalFile_fileNameOfExactly255Bytes_uploaded() throws Exception {
    directUploadFilestore(true);
    String name = "é".repeat(125) + "a.txt";
    when(client.uploadFile(any(), eq("dir"), any())).thenReturn("dir/" + name);

    assertEquals(
        "dir/" + name,
        manager.uploadLocalFileToFilestore(FS_ID, "dir", name, content("x"), errors(), user));
  }

  @Test
  void moveWithinFilestore_keyUnderSiblingPrefix_notStrippedAsIfUnderTheRoot() throws Exception {
    var filestore = GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(FS_ID, "fs", user);
    filestore.setPath("/bucket-prefix");
    when(nfsManager.getNfsFileStore(FS_ID)).thenReturn(filestore);
    when(client.moveWithin(any(), any())).thenReturn("bucket-prefix-other/a.txt");

    assertEquals(
        "bucket-prefix-other/a.txt",
        manager.moveWithinFilestore(FS_ID, "src/a.txt", "dest", errors(), user));
  }

  private static void assertCodedGlobalError(
      BindException exception, String objectName, String code) {
    ObjectError error = exception.getBindingResult().getGlobalError();
    assertEquals(objectName, error.getObjectName());
    assertEquals(code, error.getCode());
    assertNull(error.getDefaultMessage());
  }

  @Test
  void moveWithinFilestore_delegatesAndReturnsDestKey() throws Exception {
    when(client.moveWithin("src/a.txt", "destFolder")).thenReturn("destFolder/a.txt");

    String result = manager.moveWithinFilestore(FS_ID, "src/a.txt", "destFolder", errors(), user);

    assertEquals("destFolder/a.txt", result);
    verify(client).moveWithin("src/a.txt", "destFolder");
  }

  @Test
  void getAuditMetadata_delegatesToClientWithResolvedPath() throws Exception {
    FilestoreAuditMetadata expected =
        new FilestoreAuditMetadata("alice", Instant.parse("2026-06-18T12:00:00Z"));
    when(client.getAuditMetadata("dir/a.txt")).thenReturn(expected);

    FilestoreAuditMetadata result = manager.getAuditMetadata(FS_ID, "dir/a.txt", user);

    assertEquals(expected, result);
    verify(client).getAuditMetadata("dir/a.txt");
  }

  @Test
  void uploadToFilestore_codedFailureFromTheClient_isReportedWithItsText() throws Exception {
    manager.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    BaseRecordManager baseRecordManager = mock(BaseRecordManager.class);
    manager.setBaseRecordManager(baseRecordManager);
    EcatMediaFile mediaFile = mock(EcatMediaFile.class);
    when(mediaFile.getId()).thenReturn(5L);
    when(mediaFile.getName()).thenReturn("a.txt");
    when(mediaFile.isMediaRecord()).thenReturn(true);
    when(baseRecordManager.get(5L, user)).thenReturn(mediaFile);
    when(baseRecordManager.retrieveMediaFile(user, 5L)).thenReturn(mediaFile);
    when(nfsManager.uploadFilesToNfs(anyCollection(), any(), eq(client), any()))
        .thenThrow(
            new LocalizedUnsupportedOperationException("netFileStores.irods.httpApi.authFailed"));
    ApiGalleryFilestoreOperationRequest request = new ApiGalleryFilestoreOperationRequest();
    request.setRecordIds(Set.of(5L));
    BindingResult errors = errors();

    BindException refused =
        assertThrows(
            BindException.class, () -> manager.uploadToFilestore(FS_ID, request, errors, user));

    assertEquals(
        "iRODS did not accept the username or password.",
        refused.getGlobalErrors().get(0).getDefaultMessage());
  }
}
