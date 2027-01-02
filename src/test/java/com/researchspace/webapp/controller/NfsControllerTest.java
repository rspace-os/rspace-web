package com.researchspace.webapp.controller;

import static com.researchspace.model.netfiles.NfsFileSystemOption.USER_DIRS_REQUIRED;
import static com.researchspace.webapp.controller.NfsController.NEED_LOG_IN_MSG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileStoreInfo;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.netfiles.NfsFileSystemInfo;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.netfiles.NfsViewProperty;
import com.researchspace.service.NfsManager;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;

public class NfsControllerTest extends SpringTransactionalTest {

  @Autowired private NfsController controller;

  private User testUser;
  private String testUsername;
  private Principal principalStub;

  private Model model;
  private HttpServletRequest request;
  private MockHttpServletResponse response;

  private static final long TEST_FILE_STORE_ID = 10L;
  private static final String TEST_FILE_STORE_NAME = "testFileStoreName";
  private static final String TEST_FILE_STORE_PATH = "testFileStorePath";

  private static final long TEST_FILE_SYSTEM_ID = 11L;
  private static final String TEST_FILE_SYSTEM_NAME = "testFileSystem";
  private static final String TEST_FILE_SYSTEM_URL = "smb://test.com";

  private NfsFileStore testNfsFileStore;
  private ArrayList<NfsFileStoreInfo> testNfsFileStoreInfoList;

  private NfsFileSystem testNfsFileSystem;
  private ArrayList<NfsFileSystemInfo> testNfsFileSystemInfoList;

  private NfsManager nfsManagerMock;
  private NfsClient nfsClientMock;

  @BeforeEach
  public void setUp() throws IllegalAddChildOperation {

    model = new ExtendedModelMap();
    request = new MockHttpServletRequest();
    response = new MockHttpServletResponse();

    testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("nfs"));
    testUsername = testUser.getUsername();

    initialiseContentWithExampleContent(testUser);
    assertTrue(testUser.isContentInitialized());
    principalStub = new MockPrincipal(testUsername);

    testNfsFileSystem = new NfsFileSystem();
    testNfsFileSystem.setId(TEST_FILE_SYSTEM_ID);
    testNfsFileSystem.setName(TEST_FILE_SYSTEM_NAME);
    testNfsFileSystem.setClientType(NfsClientType.SAMBA);
    testNfsFileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    testNfsFileSystem.setUrl(TEST_FILE_SYSTEM_URL);

    testNfsFileSystemInfoList = new ArrayList<>();
    testNfsFileSystemInfoList.add(testNfsFileSystem.toFileSystemInfo());

    testNfsFileStore = new NfsFileStore();
    testNfsFileStore.setId(TEST_FILE_STORE_ID);
    testNfsFileStore.setName(TEST_FILE_STORE_NAME);
    testNfsFileStore.setPath(TEST_FILE_STORE_PATH);
    testNfsFileStore.setUser(testUser);
    testNfsFileStore.setFileSystem(testNfsFileSystem);

    testNfsFileStoreInfoList = new ArrayList<>();
    testNfsFileStoreInfoList.add(testNfsFileStore.toFileStoreInfo());

    nfsClientMock = mock(NfsClient.class);
    when(nfsClientMock.isUserLoggedIn()).thenReturn(true);
    when(nfsClientMock.getUsername()).thenReturn(testUsername);

    nfsManagerMock = mock(NfsManager.class);
    when(nfsManagerMock.getNfsFileStore(TEST_FILE_STORE_ID)).thenReturn(testNfsFileStore);
    when(nfsManagerMock.getFileSystem(TEST_FILE_SYSTEM_ID)).thenReturn(testNfsFileSystem);

    controller.setNfsManager(nfsManagerMock);
  }

  @Test
  public void getNetFilesLoginViewUserDirsRequiredTest() {
    testNfsFileSystem.setClientOptions(USER_DIRS_REQUIRED + "=true");
    testNfsFileSystemInfoList.clear();
    testNfsFileSystemInfoList.add(testNfsFileSystem.toFileSystemInfo());

    when(nfsManagerMock.getFileStoreInfosForUser(testUser)).thenReturn(testNfsFileStoreInfoList);
    when(nfsManagerMock.getActiveFileSystemInfos(testUser)).thenReturn(testNfsFileSystemInfoList);
    controller.getNetFilesLoginView(model, principalStub);

    // filesystem json double-escaped (RSPAC-2360)
    String filesystemJson =
        "{\"id\":11,\"name\":\"testFileSystem\",\"url\":\"smb://test.com\","
            + "\"clientType\":\"SAMBA\",\"authType\":\"PASSWORD\",\"options\":{\"USER_DIRS_REQUIRED\":\"true\"},\"loggedAs\":null}";
    String expectedFilesystemJson = StringEscapeUtils.escapeEcmaScript(filesystemJson);
    assertThat(model.asMap())
        .containsEntry(
            NfsViewProperty.FILE_SYSTEMS_JSON.toString(), "[" + expectedFilesystemJson + "]");
  }

  @Test
  public void testLoginToNfs() {
    // before stubbing manager.loginToNfs the call returns NEED_LOG_IN_MSG
    String loginResult =
        controller.loginToNfs(
            TEST_FILE_SYSTEM_ID, "username", "password", "target_dir", request, principalStub);
    assertEquals(NEED_LOG_IN_MSG, loginResult);
    when(nfsManagerMock.loginToNfs(
            eq(TEST_FILE_SYSTEM_ID),
            eq("username"),
            eq("password"),
            anyMap(),
            any(),
            eq("target_dir")))
        .thenReturn("logged.as.username");
    loginResult =
        controller.loginToNfs(
            TEST_FILE_SYSTEM_ID, "username", "password", "target_dir", request, principalStub);
    assertEquals("logged.as.username", loginResult);
    loginResult =
        controller.loginToNfs(
            TEST_FILE_SYSTEM_ID, "username", "password", "/target_dir", request, principalStub);
    assertEquals("No paths in directory name", loginResult);
    loginResult =
        controller.loginToNfs(
            TEST_FILE_SYSTEM_ID, "username", "password", "\\target_dir", request, principalStub);
    assertEquals("No paths in directory name", loginResult);
  }

  @Test
  public void prepareNfsFileForDownload_codedFailure_returnsItsText() throws IOException {
    loginTestUserToTestFileSystem();
    when(nfsClientMock.queryNfsFileForDownload(any(NfsTarget.class)))
        .thenThrow(new LocalizedIOException("netFileStores.irods.httpApi.plusInPath"));

    String answer =
        controller.prepareNfsFileForDownload(
            TEST_FILE_STORE_ID + ":a+b.txt", null, request, principalStub);

    assertThat(answer).contains("with a + in its name or path");
  }

  @Test
  public void testHappyNfsFileDownload() throws IOException {

    final String testDownlodaFileName = "testDownloadFileName";
    final String testDownloadFileContent = "testDownloadFileContent";
    final String testFilePath = TEST_FILE_STORE_ID + ":" + testDownlodaFileName;
    final NfsTarget testTarget = new NfsTarget(testDownlodaFileName, null);

    String unloggedResult =
        controller.prepareNfsFileForDownload(
            testFilePath, testTarget.getNfsId(), request, principalStub);
    assertEquals(getMsgFromResourceBundler("need.log.in", TEST_FILE_SYSTEM_NAME), unloggedResult);

    loginTestUserToTestFileSystem();

    NfsFileDetails testFileDetails = new NfsFileDetails(testDownlodaFileName);
    testFileDetails.setRemoteInputStream(
        new ByteArrayInputStream(testDownloadFileContent.getBytes()));
    when(nfsClientMock.queryNfsFileForDownload(any(NfsTarget.class))).thenReturn(testFileDetails);

    String loggedResult =
        controller.prepareNfsFileForDownload(
            testFilePath, testTarget.getNfsId(), request, principalStub);
    assertEquals(NfsController.SUCCESS_MSG, loggedResult);

    String downloadPath =
        (String) request.getSession().getAttribute(NfsController.SESSION_NFS_DOWNLOAD_PATH);
    assertNotNull(downloadPath);

    File tempFile = new File(downloadPath);
    File tempParentFolder = tempFile.getParentFile();
    assertThat(tempFile).as("download path should point to temp file").exists();
    assertThat(tempFile).hasName(testDownlodaFileName);

    controller.downloadNfsFile(request, response);
    assertEquals("application/octet-stream", response.getContentType());
    assertEquals(
        "attachment; filename=\"testDownloadFileName\"", response.getHeader("Content-Disposition"));
    assertEquals(testDownloadFileContent, response.getContentAsString());

    assertFalse(tempFile.exists(), "after download file should be deleted");
    assertFalse(tempParentFolder.exists(), "temp parent folder should be deleted");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/runs/run:01.dat", "/a:b/c:d.txt"})
  public void prepareNfsFileForDownload_pathWithColons_downloadsFullPath(String path)
      throws IOException {
    loginTestUserToTestFileSystem();
    NfsFileDetails details = new NfsFileDetails("downloaded.dat");
    details.setRemoteInputStream(new ByteArrayInputStream("content".getBytes()));
    when(nfsClientMock.queryNfsFileForDownload(any(NfsTarget.class))).thenReturn(details);

    String result =
        controller.prepareNfsFileForDownload(
            TEST_FILE_STORE_ID + ":" + path, null, request, principalStub);

    assertEquals(NfsController.SUCCESS_MSG, result);
    verify(nfsClientMock).queryNfsFileForDownload(new NfsTarget(TEST_FILE_STORE_PATH + path, null));
    controller.downloadNfsFile(request, response); // streams and deletes the temp file
  }

  @ParameterizedTest
  @ValueSource(strings = {"/runs/run:01.dat", "/a:b/c:d.txt"})
  public void getCurrentPath_pathWithColons_queriesFullPath(String path) {
    loginTestUserToTestFileSystem();
    when(nfsClientMock.queryForNfsFile(any(NfsTarget.class)))
        .thenReturn(new NfsFileDetails("resolved.dat"));

    controller.getCurrentPath(TEST_FILE_STORE_ID + ":" + path, null, request, principalStub);

    // getCurrentPath passes the relative path, unlike download
    verify(nfsClientMock).queryForNfsFile(new NfsTarget(path, null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"10", "10:", "abc:/x"})
  public void prepareNfsFileForDownload_malformedNamePath_throwsInvalidFormat(String namePath) {
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> controller.prepareNfsFileForDownload(namePath, null, request, principalStub));
    assertEquals(
        getMsgFromResourceBundler("netFileStores.errors.invalidNamePathFormat", namePath),
        ex.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"10", "10:", "abc:/x"})
  public void getCurrentPath_malformedNamePath_throwsInvalidFormat(String namePath) {
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> controller.getCurrentPath(namePath, null, request, principalStub));
    assertEquals(
        getMsgFromResourceBundler("netFileStores.errors.invalidNamePathFormat", namePath),
        ex.getMessage());
  }

  @Test
  public void loginToNfsWithJson_userNotOnReadAllowlistForNoneAuth_throwsAuthorizationException() {
    // ACL check should fire before nfsManager.loginToNfs for NONE-auth filesystems
    testNfsFileSystem.setAuthType(NfsAuthenticationType.NONE);
    testNfsFileSystem.setReadAllowlist("someoneElse");
    testNfsFileSystem.setWriteAllowlist(null);
    controller.setAclChecker(GalleryFilestoreTestUtils.filestoreAclCheckerForTest());

    NfsController.NfsLoginData data =
        new NfsController.NfsLoginData(TEST_FILE_SYSTEM_ID, "u", "p", null);
    try {
      controller.loginToNfsWithJson(data, request, principalStub);
      Assertions.fail("expected AuthorizationException");
    } catch (AuthorizationException expected) {
      // expected
    }
  }

  @Test
  public void getNfsFileStoreInfo() {
    AjaxReturnObject<NfsFileStoreInfo> fileStoreResp =
        controller.getNfsFileStoreInfo(TEST_FILE_STORE_ID);
    NfsFileStoreInfo fileStoreInfo = fileStoreResp.getData();

    assertEquals(TEST_FILE_STORE_ID, fileStoreInfo.getId().longValue());
    assertEquals(TEST_FILE_STORE_NAME, fileStoreInfo.getName());
    assertEquals(TEST_FILE_STORE_PATH, fileStoreInfo.getPath());
    assertEquals(TEST_FILE_SYSTEM_ID, fileStoreInfo.getFileSystem().getId().longValue());
    assertEquals(TEST_FILE_SYSTEM_NAME, fileStoreInfo.getFileSystem().getName());
    assertEquals(TEST_FILE_SYSTEM_URL, fileStoreInfo.getFileSystem().getUrl());
  }

  @Test
  public void prepareNfsFileForDownload_fileSystemDisabled_returnsDisabledMessage() {
    // a disabled file system must surface a clear message rather than need.log.in
    testNfsFileSystem.setDisabled(true);
    String filePath = TEST_FILE_STORE_ID + ":someFile";

    String result = controller.prepareNfsFileForDownload(filePath, null, request, principalStub);

    assertEquals(getMsgFromResourceBundler("netFileStores.errors.disabled"), result);
  }

  private void loginTestUserToTestFileSystem() {
    // mock session and manager as if user logged in
    Map<Long, NfsClient> nfsClients = new HashMap<>();
    nfsClients.put(TEST_FILE_SYSTEM_ID, nfsClientMock);
    request.getSession().setAttribute(NfsController.SESSION_NFS_CLIENTS, nfsClients);

    when(nfsManagerMock.checkIfUserLoggedIn(TEST_FILE_SYSTEM_ID, nfsClients, testUser))
        .thenReturn(true);
  }

  @Test
  @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows file names cannot hold \" or \\")
  public void downloadEscapesQuotesAndBackslashesInTheFileName() throws IOException {
    File file =
        Files.writeString(Files.createTempDirectory("nfsDownload").resolve("a\\b\"c.txt"), "x")
            .toFile();
    request.getSession().setAttribute(NfsController.SESSION_NFS_DOWNLOAD_PATH, file.getPath());

    controller.downloadNfsFile(request, response);

    assertEquals(
        "attachment; filename=\"a\\\\b\\\"c.txt\"", response.getHeader("Content-Disposition"));
  }

  @Test
  public void sessionClientsAreCheckedAgainstTheirFileSystemsConnectorWhenRead() {
    Map<Long, NfsClient> nfsClients = new HashMap<>();
    nfsClients.put(TEST_FILE_SYSTEM_ID, nfsClientMock);
    request.getSession().setAttribute(NfsController.SESSION_NFS_CLIENTS, nfsClients);

    Map<Long, NfsClient> read = controller.retrieveNfsClientsMapFromSession(request);

    assertSame(nfsClients, read);
    verify(nfsManagerMock).logoutClientsOfAnotherConnector(nfsClients);
  }
}
