package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.controller.GalleryFilestoresCredentialsStore;
import com.researchspace.dao.NfsDao;
import com.researchspace.model.User;
import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileStoreInfo;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.netfiles.NfsFileSystemInfo;
import com.researchspace.model.netfiles.NfsUserPermissions;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFactory;
import com.researchspace.netfiles.NfsRSpaceProvidedAuthentication;
import com.researchspace.netfiles.irods.IRODSClient;
import com.researchspace.netfiles.irods.IrodsHttpClient;
import com.researchspace.netfiles.s3.S3NfsClient;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.aws.S3Utilities;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit tests for {@link NfsManagerImpl}, focusing on auto-login behaviour for S3 file systems.
 *
 * <p>S3 file systems use {@link NfsAuthenticationType#NONE} and should auto-authenticate on the
 * first call without requiring manual login.
 */
public class NfsManagerImplTest {

  @Mock private NfsDao nfsDao;
  @Mock private NfsFactory nfsFactory;
  @Mock private SystemPropertyPermissionManager systemPropertyPermissionManager;
  @Mock private GalleryFilestoresCredentialsStore credentialsStore;

  @InjectMocks private NfsManagerImpl nfsManager;

  private User testUser;
  private NfsFileSystem s3FileSystem;
  private static final Long FILE_SYSTEM_ID = 1L;

  @BeforeEach
  void setUp() {
    MockitoAnnotations.openMocks(this);
    ReflectionTestUtils.setField(
        nfsManager, "messages", new MessageSourceUtils(new JsonMessageSource()));

    testUser = new User("testUser");

    s3FileSystem = new NfsFileSystem();
    s3FileSystem.setId(FILE_SYSTEM_ID);
    s3FileSystem.setName("Test S3");
    s3FileSystem.setClientType(NfsClientType.S3);
    s3FileSystem.setAuthType(NfsAuthenticationType.NONE);

    when(nfsDao.getNfsFileSystem(FILE_SYSTEM_ID)).thenReturn(s3FileSystem);

    nfsManager.setAclChecker(GalleryFilestoreTestUtils.filestoreAclCheckerForTest());
  }

  @Test
  public void s3FileSystem_autoAuthenticatesOnFirstCall() {
    S3Utilities s3Utilities = mock(S3Utilities.class);
    // S3 uses global credentials, so username is null → displayed as "(unknown)"
    S3NfsClient s3Client = new S3NfsClient(null, s3Utilities);

    NfsRSpaceProvidedAuthentication auth = mock(NfsRSpaceProvidedAuthentication.class);
    when(auth.validateCredentials(any(), any(), any())).thenReturn(null);
    when(auth.login(any(), any(), eq(s3FileSystem), eq(testUser))).thenReturn(s3Client);

    when(nfsFactory.getNfsAuthentication(s3FileSystem)).thenReturn(auth);

    Map<Long, NfsClient> nfsClients = new HashMap<>();

    // First call — should auto-authenticate and return "(unknown)" for S3 global credentials
    String loggedAs =
        nfsManager.getLoggedAsUsernameIfUserLoggedIn(FILE_SYSTEM_ID, nfsClients, testUser);

    assertNotNull(loggedAs, "S3 should auto-authenticate on first call");
    assertEquals("(unknown)", loggedAs);
    assertNotNull(nfsClients.get(FILE_SYSTEM_ID), "S3 client should be stored in session map");
  }

  @Test
  public void s3FileSystem_returnsNullForDisabledFileSystem() {
    NfsFileSystem disabled = new NfsFileSystem();
    disabled.setId(2L);
    disabled.setDisabled(true);
    when(nfsDao.getNfsFileSystem(2L)).thenReturn(disabled);

    Map<Long, NfsClient> nfsClients = new HashMap<>();

    String loggedAs = nfsManager.getLoggedAsUsernameIfUserLoggedIn(2L, nfsClients, testUser);

    assertNull(loggedAs, "disabled filesystem should return null");
  }

  @Test
  public void getActiveFileSystemInfos_populatesUserPermissionsForRequestingUser() {
    s3FileSystem.setReadAllowlist("testUser");
    s3FileSystem.setWriteAllowlist(null);
    when(nfsDao.getActiveFileSystems()).thenReturn(List.of(s3FileSystem));

    List<NfsFileSystemInfo> infos = nfsManager.getActiveFileSystemInfos(testUser);

    assertThat(infos).hasSize(1);
    NfsUserPermissions perms = infos.get(0).getUserPermissions();
    assertNotNull(perms);
    assertEquals(true, perms.isCanRead());
    assertEquals(false, perms.isCanWrite());
  }

  @Test
  public void getActiveFileSystemInfos_userNotInAnyList_canReadAndWriteAreFalse() {
    s3FileSystem.setReadAllowlist("alice");
    s3FileSystem.setWriteAllowlist("alice");
    when(nfsDao.getActiveFileSystems()).thenReturn(List.of(s3FileSystem));

    List<NfsFileSystemInfo> infos = nfsManager.getActiveFileSystemInfos(testUser);

    NfsUserPermissions perms = infos.get(0).getUserPermissions();
    assertEquals(false, perms.isCanRead());
    assertEquals(false, perms.isCanWrite());
  }

  @Test
  public void getActiveFileSystemInfos_perUserAuthBackend_isAlwaysReadableAndWritable() {
    NfsFileSystem irods = new NfsFileSystem();
    irods.setId(99L);
    irods.setName("irods");
    irods.setClientType(NfsClientType.IRODS);
    irods.setAuthType(NfsAuthenticationType.PASSWORD);
    // empty allowlists; should be ignored because authType != NONE
    when(nfsDao.getActiveFileSystems()).thenReturn(List.of(irods));

    List<NfsFileSystemInfo> infos = nfsManager.getActiveFileSystemInfos(testUser);

    NfsUserPermissions perms = infos.get(0).getUserPermissions();
    assertEquals(true, perms.isCanRead());
    assertEquals(true, perms.isCanWrite());
  }

  @Test
  public void getFileStoreInfosForUser_populatesUserPermissionsFromUnderlyingFilesystem() {
    s3FileSystem.setReadAllowlist("*");
    s3FileSystem.setWriteAllowlist(null);
    NfsFileStore filestore = new NfsFileStore();
    filestore.setId(42L);
    filestore.setName("staleFilestore");
    filestore.setUser(testUser);
    filestore.setFileSystem(s3FileSystem);
    when(nfsDao.getUserFileStores(testUser.getId())).thenReturn(List.of(filestore));

    List<NfsFileStoreInfo> infos = nfsManager.getFileStoreInfosForUser(testUser);

    assertThat(infos).hasSize(1);
    NfsUserPermissions perms = infos.get(0).getUserPermissions();
    assertNotNull(perms);
    assertEquals(true, perms.isCanRead());
    assertEquals(false, perms.isCanWrite());
  }

  @Test
  public void getFileStoreInfosForUser_orphanedFilestore_marksUserPermissionsInaccessible() {
    // filestore whose filesystem has been deleted: the listing endpoint must still expose
    // explicit canRead=false/canWrite=false so the frontend renders it as inaccessible
    // rather than defaulting to permissive when userPermissions is absent.
    NfsFileStore orphan = new NfsFileStore();
    orphan.setId(99L);
    orphan.setName("orphan");
    orphan.setUser(testUser);
    orphan.setFileSystem(null);
    when(nfsDao.getUserFileStores(testUser.getId())).thenReturn(List.of(orphan));

    List<NfsFileStoreInfo> infos = nfsManager.getFileStoreInfosForUser(testUser);

    NfsUserPermissions perms = infos.get(0).getUserPermissions();
    assertNotNull(perms);
    assertEquals(false, perms.isCanRead());
    assertEquals(false, perms.isCanWrite());
  }

  @Test
  public void s3FileSystem_returnsUsernameOnSubsequentCalls() {
    S3Utilities s3Utilities = mock(S3Utilities.class);
    S3NfsClient s3Client = new S3NfsClient(null, s3Utilities);

    // Pre-populate the session map (simulating a previous successful login)
    Map<Long, NfsClient> nfsClients = new HashMap<>();
    nfsClients.put(FILE_SYSTEM_ID, s3Client);

    String loggedAs =
        nfsManager.getLoggedAsUsernameIfUserLoggedIn(FILE_SYSTEM_ID, nfsClients, testUser);

    assertEquals("(unknown)", loggedAs);
  }

  private static NfsFileSystem irodsFileSystem(Long id, String url, String clientOptions) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setId(id);
    fileSystem.setUrl(url);
    fileSystem.setClientType(NfsClientType.IRODS);
    fileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    fileSystem.setClientOptions(clientOptions);
    return fileSystem;
  }

  private static final String HTTPS = "https://irods.example.org/irods-http-api/0.7.0";
  private static final String HTTP_OPTIONS = "IRODS_HOME_DIR=/z/home/a\nIRODS_CONNECTOR=HTTP\n";
  private static final String JARGON_OPTIONS =
      "IRODS_ZONE=z\nIRODS_HOME_DIR=/z/home/a\nIRODS_AUTH=NATIVE\n";

  private void irodsHttpAvailable(boolean allowed) {
    when(systemPropertyPermissionManager.isPropertyAllowed(
            (User) null, SystemPropertyName.IRODS_HTTP_AVAILABLE))
        .thenReturn(allowed);
  }

  @Test
  void aNewHttpApiFileSystemIsRefusedWhileIrodsHttpAvailableIsOff() {
    irodsHttpAvailable(false);
    NfsFileSystem incoming =
        irodsFileSystem(null, "https://irods.example.org/irods-http-api/0.7.0", HTTP_OPTIONS);

    IllegalArgumentException refused =
        assertThrows(IllegalArgumentException.class, () -> nfsManager.saveNfsFileSystem(incoming));

    assertThat(refused.getMessage()).contains("irods.http.available");
    verify(nfsDao, never()).saveNfsFileSystem(any());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://irods.example.org/irods-http-api/0.7.0",
        "irods.example.org",
        "ftp://irods.example.org",
        "https://",
        "HTTPS-ish://irods.example.org"
      })
  void anHttpApiFileSystemWithoutAnHttpsUrlIsNotSaved(String url) {
    irodsHttpAvailable(true);
    NfsFileSystem incoming = irodsFileSystem(null, url, HTTP_OPTIONS);

    IllegalArgumentException refused =
        assertThrows(IllegalArgumentException.class, () -> nfsManager.saveNfsFileSystem(incoming));

    assertThat(refused.getMessage()).contains("must be a full https:// URL");
    verify(nfsDao, never()).saveNfsFileSystem(any());
  }

  @Test
  void anHttpsUrlIsSavedAndAnHttpOneOnlyWhenTheDeploymentAllowsIt() {
    irodsHttpAvailable(true);
    nfsManager.saveNfsFileSystem(
        irodsFileSystem(null, "https://irods.example.org/irods-http-api/0.7.0", HTTP_OPTIONS));
    ReflectionTestUtils.setField(nfsManager, "irodsHttpApiAllowHttp", true);
    nfsManager.saveNfsFileSystem(
        irodsFileSystem(null, "http://localhost:9000/irods-http-api/0.7.0", HTTP_OPTIONS));

    verify(nfsDao, times(2)).saveNfsFileSystem(any());
  }

  @Test
  void aJargonFileSystemKeepsItsBareHostUrl() {
    nfsManager.saveNfsFileSystem(irodsFileSystem(null, "irods.example.org", JARGON_OPTIONS));

    verify(nfsDao).saveNfsFileSystem(any());
    verifyNoInteractions(systemPropertyPermissionManager);
  }

  @Test
  void anExistingFileSystemKeepsSavingWhenItsConnectorIsUnchanged() {
    when(nfsDao.getNfsFileSystem(7L)).thenReturn(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS));

    nfsManager.saveNfsFileSystem(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS));

    verify(nfsDao).saveNfsFileSystem(any());
    verifyNoInteractions(systemPropertyPermissionManager);
    verifyNoInteractions(credentialsStore);
  }

  private void stored(NfsFileSystem fileSystem) {
    when(nfsDao.getNfsFileSystem(7L)).thenReturn(fileSystem);
  }

  private IllegalArgumentException refusedSave(NfsFileSystem incoming) {
    IllegalArgumentException refused =
        assertThrows(IllegalArgumentException.class, () -> nfsManager.saveNfsFileSystem(incoming));
    verify(nfsDao, never()).saveNfsFileSystem(any());
    verifyNoInteractions(credentialsStore);
    return refused;
  }

  @ParameterizedTest
  @ValueSource(strings = {JARGON_OPTIONS, "IRODS_ZONE=z\nIRODS_HOME_DIR=/z/home/a\n"})
  void anIrodsFileSystemChangesFromJargonToHttpAndItsLoginsAreForgotten(String storedOptions) {
    irodsHttpAvailable(true);
    stored(irodsFileSystem(7L, "irods.example.org", storedOptions));
    NfsFileSystem incoming = irodsFileSystem(7L, HTTPS, HTTP_OPTIONS);

    nfsManager.saveNfsFileSystem(incoming);

    verify(nfsDao).saveNfsFileSystem(incoming);
    verify(credentialsStore).removeCredentialsForFilesystem(7L);
  }

  @Test
  void anIrodsFileSystemChangesFromHttpToJargonEvenWhileTheHttpConnectorIsSwitchedOff() {
    stored(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS));
    NfsFileSystem incoming = irodsFileSystem(7L, "irods.example.org", JARGON_OPTIONS);

    nfsManager.saveNfsFileSystem(incoming);

    verify(nfsDao).saveNfsFileSystem(incoming);
    verify(credentialsStore).removeCredentialsForFilesystem(7L);
    verifyNoInteractions(systemPropertyPermissionManager);
  }

  @Test
  void aChangeToHttpIsRefusedWhileTheHttpConnectorIsSwitchedOff() {
    irodsHttpAvailable(false);
    stored(irodsFileSystem(7L, "irods.example.org", JARGON_OPTIONS));

    assertThat(refusedSave(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS)).getMessage())
        .contains("irods.http.available");
  }

  @Test
  void aChangeToHttpIsRefusedForAFileSystemWithPamPasswords() {
    irodsHttpAvailable(true);
    stored(
        irodsFileSystem(
            7L, "irods.example.org", "IRODS_ZONE=z\nIRODS_HOME_DIR=/z/home/a\nIRODS_AUTH=PAM\n"));

    assertThat(refusedSave(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS)).getMessage())
        .contains("PAM passwords");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/z", "//z/", ""})
  void aChangeToHttpIsRefusedForASearchPathAboveTheZonesHome(String searchPath) {
    irodsHttpAvailable(true);
    stored(irodsFileSystem(7L, "irods.example.org", JARGON_OPTIONS));
    NfsFileSystem incoming =
        irodsFileSystem(7L, HTTPS, "IRODS_HOME_DIR=" + searchPath + "\nIRODS_CONNECTOR=HTTP\n");

    assertThat(refusedSave(incoming).getMessage()).contains("iRODS Search Path");
  }

  @Test
  void aChangeToHttpIsRefusedForAFileSystemWithNoSearchPath() {
    irodsHttpAvailable(true);
    stored(irodsFileSystem(7L, "irods.example.org", JARGON_OPTIONS));

    assertThat(refusedSave(irodsFileSystem(7L, HTTPS, "IRODS_CONNECTOR=HTTP\n")).getMessage())
        .contains("iRODS Search Path");
  }

  @Test
  void aChangeToHttpIsSavedForASearchPathOfTheZonesHome() {
    irodsHttpAvailable(true);
    stored(irodsFileSystem(7L, "irods.example.org", JARGON_OPTIONS));
    NfsFileSystem incoming =
        irodsFileSystem(7L, HTTPS, "IRODS_HOME_DIR=/z/home\nIRODS_CONNECTOR=HTTP\n");

    nfsManager.saveNfsFileSystem(incoming);

    verify(nfsDao).saveNfsFileSystem(incoming);
  }

  @Test
  void aChangeToJargonIsRefusedWhileTheHostIsStillAnAddress() {
    stored(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS));

    assertThat(refusedSave(irodsFileSystem(7L, HTTPS, JARGON_OPTIONS)).getMessage())
        .contains("without http:// or https://");
  }

  private static NfsFileSystem fileSystemOfType(Long id, NfsClientType type, boolean http) {
    NfsFileSystem fileSystem =
        NfsClientType.IRODS.equals(type)
            ? irodsFileSystem(
                id, http ? HTTPS : "irods.example.org", http ? HTTP_OPTIONS : JARGON_OPTIONS)
            : irodsFileSystem(id, "sftp://host", "SFTP_SERVER_PUBLIC_KEY=k");
    fileSystem.setClientType(type);
    return fileSystem;
  }

  @ParameterizedTest
  @CsvSource({
    "SFTP, false, IRODS, false",
    "SFTP, false, IRODS, true",
    "IRODS, false, SFTP, false",
    "IRODS, true, SFTP, false"
  })
  void aFileSystemCannotChangeIntoOrOutOfIrodsOnEdit(
      NfsClientType storedType,
      boolean storedIsHttp,
      NfsClientType incomingType,
      boolean incomingIsHttp) {
    irodsHttpAvailable(true);
    stored(fileSystemOfType(7L, storedType, storedIsHttp));

    assertThat(refusedSave(fileSystemOfType(7L, incomingType, incomingIsHttp)).getMessage())
        .contains("to or from iRODS");
  }

  @Test
  void aFileSystemThatIsNotIrodsStillChangesClientTypeOnEdit() {
    stored(fileSystemOfType(7L, NfsClientType.SFTP, false));
    NfsFileSystem incoming = fileSystemOfType(7L, NfsClientType.SMBJ, false);

    nfsManager.saveNfsFileSystem(incoming);

    verify(nfsDao).saveNfsFileSystem(incoming);
    verifyNoInteractions(credentialsStore, systemPropertyPermissionManager);
  }

  @Test
  void sessionClientsBuiltForAnotherConnectorAreLoggedOut() {
    when(nfsDao.getNfsFileSystem(7L)).thenReturn(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS));
    when(nfsDao.getNfsFileSystem(8L))
        .thenReturn(irodsFileSystem(8L, "irods.example.org", JARGON_OPTIONS));
    when(nfsDao.getNfsFileSystem(9L))
        .thenReturn(irodsFileSystem(9L, "irods.example.org", JARGON_OPTIONS));
    IRODSClient jargonClientOfAnHttpFileSystem = mock(IRODSClient.class);
    IrodsHttpClient httpClientOfAJargonFileSystem = mock(IrodsHttpClient.class);
    IRODSClient jargonClientOfAJargonFileSystem = mock(IRODSClient.class);
    Map<Long, NfsClient> nfsClients = new HashMap<>();
    nfsClients.put(7L, jargonClientOfAnHttpFileSystem);
    nfsClients.put(8L, httpClientOfAJargonFileSystem);
    nfsClients.put(9L, jargonClientOfAJargonFileSystem);
    nfsClients.put(FILE_SYSTEM_ID, mock(NfsClient.class)); // the S3 file system of setUp
    nfsClients.put(99L, mock(IRODSClient.class)); // its file system was deleted

    nfsManager.logoutClientsOfAnotherConnector(nfsClients);

    assertThat(nfsClients).containsOnlyKeys(9L, FILE_SYSTEM_ID, 99L);
    verify(jargonClientOfAnHttpFileSystem).closeSession();
    verify(httpClientOfAJargonFileSystem).closeSession();
    verify(jargonClientOfAJargonFileSystem, never()).closeSession();
  }

  @Test
  void aClientThatAnotherRequestPutInPlaceOfAStaleOneIsKept() {
    when(nfsDao.getNfsFileSystem(7L)).thenReturn(irodsFileSystem(7L, HTTPS, HTTP_OPTIONS));
    IRODSClient stale = mock(IRODSClient.class);
    IrodsHttpClient fresh = mock(IrodsHttpClient.class);
    Map<Long, NfsClient> nfsClients =
        new HashMap<>() {
          @Override
          public NfsClient get(Object key) {
            // another tab logs in again right after this request has read the stale client
            return super.put(7L, fresh);
          }
        };
    nfsClients.put(7L, stale);

    nfsManager.logoutClientsOfAnotherConnector(nfsClients);

    assertThat(nfsClients).containsEntry(7L, fresh);
    verify(fresh, never()).closeSession();
    verify(stale).closeSession();
  }

  @Test
  void aConnectionRefusedForACodedReasonReturnsThatReasonsCode() throws Exception {
    NfsClient client = mock(NfsClient.class);
    doThrow(
            new NfsException(
                "x", new LocalizedIOException("netFileStores.irods.httpApi.unsupportedVersion")))
        .when(client)
        .tryConnectAndReadTarget("");

    assertEquals(
        "netFileStores.irods.httpApi.unsupportedVersion",
        nfsManager.testConnectionToTarget("", FILE_SYSTEM_ID, client));
  }

  @Test
  void aConnectionRefusedWithoutACodedReasonKeepsTheGenericCode() throws Exception {
    NfsClient client = mock(NfsClient.class);
    doThrow(new NfsException("x", new IOException("boom")))
        .when(client)
        .tryConnectAndReadTarget("");

    assertEquals(
        "netFileStores.errors.connection",
        nfsManager.testConnectionToTarget("", FILE_SYSTEM_ID, client));
  }
}
