package com.researchspace.webapp.controller;

import static com.researchspace.webapp.controller.ExportControllerTest.createExportArchiveConfigForUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsExportLinkScanner;
import com.researchspace.netfiles.NfsExportPlan;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFolderDetails;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.service.NfsExportManager;
import com.researchspace.service.NfsManager;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

public class NfsExportControllerMVCIT extends MVCTestBase {

  @Autowired private NfsExportController controller;

  @Autowired private com.researchspace.service.MessageSourceUtils messageSource;

  @Autowired private NfsController nfsController;

  @Autowired private NfsExportManager nfsExportManager;

  @Autowired private NfsManager nfsManager;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
  }

  @AfterEach
  public void restoreNfsControllerAndManager() {
    controller.setNfsController(nfsController);
    setNfsManagerOfExportManager(nfsManager);
  }

  private void setNfsManagerOfExportManager(NfsManager manager) {
    Object exportManager = AopTestUtils.getTargetObject(nfsExportManager);
    ReflectionTestUtils.setField(exportManager, "nfsManager", manager);
  }

  @Test
  public void getQuickAndFullPlanForUserNfsExport() throws Exception {
    User u = createAndSaveUser(getRandomAlphabeticString("nfsTest"));
    initUser(u);
    logoutAndLoginAs(u);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any text");
    NfsElement nfsFileElem = addNfsFileStoreAndLink(doc.getFields().get(0), u, "/test.txt");
    NfsFileStore fileStore = nfsMgr.getNfsFileStore(nfsFileElem.getFileStoreId());
    NfsElement nfsFolderElem =
        addNfsFileStoreLink(doc.getFields().get(0), u, fileStore.getId(), "/otherDocs", true);

    ObjectMapper mapper = new ObjectMapper();
    String requestContent =
        mapper.writeValueAsString(createExportArchiveConfigForUser(u.getUsername()));
    log.info(requestContent);

    MockHttpSession mockSession = new MockHttpSession();
    MvcResult quickPlanResult =
        mockMvc
            .perform(
                post("/nfsExport/ajax/createQuickExportPlan")
                    .principal(new MockPrincipal(u.getUsername()))
                    .session(mockSession)
                    .content(requestContent)
                    .contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andReturn();

    NfsExportPlan quickPlan = getFromJsonResponseBody(quickPlanResult, NfsExportPlan.class);
    assertNotNull(quickPlan);
    assertThat(quickPlan.getFoundFileSystems()).hasSize(1);
    assertEquals(1, quickPlan.countFileSystemsRequiringLogin());
    assertThat(quickPlan.getFoundNfsLinks()).hasSize(2);
    assertThat(quickPlan.getFoundFileSystems().get(0).getFoundNfsLinks()).hasSize(2);
    assertThat(quickPlan.getCheckedNfsLinks()).isEmpty();
    assertThat(quickPlan.getFoundFileSystems().get(0).getCheckedNfsLinks()).isEmpty();

    // now let's mock the nfs client as if it was logged in, and ask for full scan
    NfsController mockNfsController = Mockito.mock(NfsController.class);
    NfsClient mockNfsClient = Mockito.mock(NfsClient.class);
    Mockito.when(mockNfsClient.isUserLoggedIn()).thenReturn(true);
    Map<Long, NfsClient> clientMap =
        Collections.singletonMap(fileStore.getFileSystem().getId(), mockNfsClient);
    Mockito.when(mockNfsController.retrieveNfsClientsMapFromSession(any())).thenReturn(clientMap);
    controller.setNfsController(mockNfsController);

    // let's mock the responses for file and folder links
    NfsFileDetails testFile = new NfsFileDetails("test.txt");
    testFile.setFileSystemFullPath(fileStore.getAbsolutePath(nfsFileElem.getPath()));
    Mockito.when(mockNfsClient.queryForNfsFile(new NfsTarget(testFile.getFileSystemFullPath())))
        .thenReturn(testFile);

    // let's have a folder with another file and subfolder
    NfsFolderDetails testFolder = new NfsFolderDetails("otherDocs");
    NfsFileDetails testFileInFolder = new NfsFileDetails("subfolderDoc.txt");
    testFolder.getContent().add(testFileInFolder);
    testFolder.setFileSystemFullPath(fileStore.getAbsolutePath(nfsFolderElem.getPath()));
    NfsFolderDetails testSubfolder = new NfsFolderDetails("subfolderWithMoreDocs");
    testSubfolder.setFileSystemFullPath(
        testFolder.getFileSystemFullPath() + "/subfolderWithMoreDocs");
    testFolder.getContent().add(testSubfolder);
    Mockito.when(mockNfsClient.queryForNfsFolder(new NfsTarget(testFolder.getFileSystemFullPath())))
        .thenReturn(testFolder);

    MvcResult fullPlanResult =
        mockMvc
            .perform(
                post("/nfsExport/ajax/createFullExportPlan?planId=" + quickPlan.getPlanId())
                    .principal(new MockPrincipal(u.getUsername()))
                    .session(mockSession)
                    .content(requestContent)
                    .contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andReturn();

    NfsExportPlan fullPlan = getFromJsonResponseBody(fullPlanResult, NfsExportPlan.class);
    assertNotNull(fullPlan);
    assertThat(fullPlan.getFoundFileSystems()).hasSize(1);
    assertEquals(0, fullPlan.countFileSystemsRequiringLogin());
    assertThat(fullPlan.getFoundNfsLinks()).hasSize(2); // file link + folder links
    assertThat(fullPlan.getFoundFileSystems().get(0).getFoundNfsLinks()).hasSize(2);
    assertThat(fullPlan.getCheckedNfsLinks()).hasSize(2); // file elem + folder elem
    assertThat(fullPlan.getFoundFileSystems().get(0).getCheckedNfsLinks()).hasSize(2);
    assertThat(fullPlan.getCheckedNfsLinks()).containsValue(testFile);
    assertThat(fullPlan.getCheckedNfsLinks()).containsValue(testFolder);
    assertThat(fullPlan.getCheckedNfsLinkMessages()).hasSize(1); // from skipped subfolder
    assertThat(fullPlan.getFoundFileSystems().get(0).getCheckedNfsLinkMessages())
        .hasSize(1); // from skipped subfolder
    assertEquals(
        messageSource.getMessage(NfsExportLinkScanner.SUBFOLDER_NOT_INCLUDED_MSG_KEY),
        fullPlan.getCheckedNfsLinkMessages().values().iterator().next());

    // let's re-generate full export plan and ensure the results are the same
    MvcResult fullPlanRegeneratedResult =
        mockMvc
            .perform(
                post("/nfsExport/ajax/createFullExportPlan?planId=" + quickPlan.getPlanId())
                    .principal(new MockPrincipal(u.getUsername()))
                    .session(mockSession)
                    .content(requestContent)
                    .contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andReturn();
    NfsExportPlan fullPlanRegenerated =
        getFromJsonResponseBody(fullPlanRegeneratedResult, NfsExportPlan.class);
    assertNotNull(fullPlanRegenerated);
    assertThat(fullPlanRegenerated.getFoundFileSystems())
        .hasSameSizeAs(fullPlan.getFoundFileSystems());
    assertThat(fullPlanRegenerated.getFoundNfsLinks()).hasSameSizeAs(fullPlan.getFoundNfsLinks());
    assertThat(fullPlanRegenerated.getFoundFileSystems().get(0).getFoundNfsLinks())
        .hasSameSizeAs(fullPlan.getFoundFileSystems().get(0).getFoundNfsLinks());
    assertThat(fullPlanRegenerated.getCheckedNfsLinks())
        .hasSameSizeAs(fullPlan.getCheckedNfsLinks());
    assertThat(fullPlanRegenerated.getFoundFileSystems().get(0).getCheckedNfsLinks())
        .hasSameSizeAs(fullPlan.getFoundFileSystems().get(0).getCheckedNfsLinks());
  }

  @Test
  @SuppressWarnings("unchecked")
  public void fullPlanForEvictedQuickPlanIsGoneUntilNewQuickPlanIsCreated() throws Exception {
    User u = createAndSaveUser(getRandomAlphabeticString("nfsTest"));
    initUser(u);
    logoutAndLoginAs(u);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any text");
    addNfsFileStoreAndLink(doc.getFields().get(0), u, "/test.txt");
    String requestContent =
        new ObjectMapper().writeValueAsString(createExportArchiveConfigForUser(u.getUsername()));

    NfsController mockNfsController = Mockito.mock(NfsController.class);
    Mockito.when(mockNfsController.retrieveNfsClientsMapFromSession(any()))
        .thenReturn(Collections.emptyMap());
    controller.setNfsController(mockNfsController);

    MockHttpSession mockSession = new MockHttpSession();
    NfsExportPlan evictedPlan = createQuickPlan(u, mockSession, requestContent);
    Map<String, NfsExportPlan> sessionPlans =
        (Map<String, NfsExportPlan>)
            mockSession.getAttribute(NfsExportController.SESSION_NFS_EXPORT_PLANS);
    for (int i = 0; i < NfsExportController.NfsExportPlans.MAX_PLANS_PER_SESSION; i++) {
      sessionPlans.put("newer" + i, new NfsExportPlan());
    }

    mockMvc
        .perform(fullPlanRequest(u, mockSession, requestContent, evictedPlan.getPlanId()))
        .andExpect(status().isGone());

    NfsExportPlan freshPlan = createQuickPlan(u, mockSession, requestContent);
    MvcResult fullPlanResult =
        mockMvc
            .perform(fullPlanRequest(u, mockSession, requestContent, freshPlan.getPlanId()))
            .andExpect(status().isOk())
            .andReturn();
    NfsExportPlan fullPlan = getFromJsonResponseBody(fullPlanResult, NfsExportPlan.class);
    assertEquals(freshPlan.getPlanId(), fullPlan.getPlanId());
    assertThat(fullPlan.getFoundNfsLinks()).hasSize(1);
  }

  @Test
  public void fullPlanWithDeniedExporterSendsNoQueries_sessionClient() throws Exception {
    User u = createAndLoginUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any text");
    NfsElement link = addNfsFileStoreAndLink(doc.getFields().get(0), u, "/test.txt");
    NfsFileSystem fileSystem = gateFileSystemOfLink(link, "someoneElse");
    NfsClient sessionClient = useLoggedInSessionClient(fileSystem.getId());
    String requestContent = exportConfigJson(u);
    MockHttpSession mockSession = new MockHttpSession();

    NfsExportPlan quickPlan = createQuickPlan(u, mockSession, requestContent);
    NfsExportPlan fullPlan = createFullPlan(u, mockSession, requestContent, quickPlan);

    assertLinkNotAccessible(fullPlan);
    assertNoRemoteQueries(sessionClient);
  }

  @Test
  public void fullPlanWithDeniedExporterSendsNoQueries_emptyClientMap() throws Exception {
    User u = createAndLoginUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any text");
    NfsElement link = addNfsFileStoreAndLink(doc.getFields().get(0), u, "/test.txt");
    NfsFileSystem fileSystem = gateFileSystemOfLink(link, "someoneElse");
    NfsController mockNfsController = Mockito.mock(NfsController.class);
    Mockito.when(mockNfsController.retrieveNfsClientsMapFromSession(any()))
        .thenReturn(new HashMap<>());
    controller.setNfsController(mockNfsController);
    NfsManager loginProbe = Mockito.mock(NfsManager.class);
    setNfsManagerOfExportManager(loginProbe);
    String requestContent = exportConfigJson(u);
    MockHttpSession mockSession = new MockHttpSession();

    NfsExportPlan quickPlan = createQuickPlan(u, mockSession, requestContent);
    NfsExportPlan fullPlan = createFullPlan(u, mockSession, requestContent, quickPlan);

    assertLinkNotAccessible(fullPlan);
    verify(loginProbe, never())
        .getLoggedAsUsernameIfUserLoggedIn(eq(fileSystem.getId()), any(), any());
  }

  @Test
  public void revocationBetweenQuickAndFullPlan() throws Exception {
    User u = createAndLoginUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any text");
    NfsElement link = addNfsFileStoreAndLink(doc.getFields().get(0), u, "/test.txt");
    NfsFileSystem fileSystem = gateFileSystemOfLink(link, u.getUsername());
    NfsClient sessionClient = useLoggedInSessionClient(fileSystem.getId());
    String requestContent = exportConfigJson(u);
    MockHttpSession mockSession = new MockHttpSession();

    NfsExportPlan quickPlan = createQuickPlan(u, mockSession, requestContent);
    assertEquals(0, quickPlan.countFileSystemsRequiringLogin());
    gateFileSystemOfLink(link, "someoneElse");
    NfsExportPlan fullPlan = createFullPlan(u, mockSession, requestContent, quickPlan);

    assertLinkNotAccessible(fullPlan);
    assertNull(fullPlan.getFoundFileSystems().get(0).getLoggedAs());
    assertNoRemoteQueries(sessionClient);
  }

  @Test
  @SuppressWarnings("unchecked")
  public void fullPlansForSamePlanIdKeepIndependentResultsAcrossRevocation() throws Exception {
    User u = createAndLoginUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any text");
    NfsElement link = addNfsFileStoreAndLink(doc.getFields().get(0), u, "/test.txt");
    NfsFileSystem fileSystem = gateFileSystemOfLink(link, u.getUsername());
    NfsClient sessionClient = useLoggedInSessionClient(fileSystem.getId());
    NfsFileStore fileStore = nfsMgr.getNfsFileStore(link.getFileStoreId());
    NfsFileDetails testFile = new NfsFileDetails("test.txt");
    testFile.setFileSystemFullPath(fileStore.getAbsolutePath(link.getPath()));
    Mockito.when(sessionClient.queryForNfsFile(new NfsTarget(testFile.getFileSystemFullPath())))
        .thenReturn(testFile);
    MockHttpSession mockSession = new MockHttpSession();
    NfsExportPlan quickPlan = createQuickPlan(u, mockSession, exportConfigJson(u));

    // call the controller directly, to keep the objects returned to each request
    NfsExportPlan allowedPlan = createFullPlanDirectly(u, mockSession, quickPlan.getPlanId());
    gateFileSystemOfLink(link, "someoneElse");
    NfsExportPlan deniedPlan = createFullPlanDirectly(u, mockSession, quickPlan.getPlanId());

    assertThat(allowedPlan.getCheckedNfsLinks()).containsValue(testFile);
    assertThat(allowedPlan.getCheckedNfsLinkMessages()).isEmpty();
    assertLinkNotAccessible(deniedPlan);
    assertThat(deniedPlan.getCheckedNfsLinks()).doesNotContainValue(testFile);
    assertThat(deniedPlan.getFoundFileSystems().get(0).getCheckedNfsLinks())
        .doesNotContain(testFile);
    NfsExportPlan sessionPlan =
        ((Map<String, NfsExportPlan>)
                mockSession.getAttribute(NfsExportController.SESSION_NFS_EXPORT_PLANS))
            .get(quickPlan.getPlanId());
    assertThat(sessionPlan.getCheckedNfsLinks()).isEmpty();
    assertThat(sessionPlan.getFoundFileSystems().get(0).getCheckedNfsLinks()).isEmpty();
  }

  private NfsExportPlan createFullPlanDirectly(User u, MockHttpSession session, String planId) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setSession(session);
    ResponseEntity<?> response =
        controller.createFullExportPlan(
            planId,
            createExportArchiveConfigForUser(u.getUsername()),
            request,
            new MockPrincipal(u.getUsername()));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    return (NfsExportPlan) response.getBody();
  }

  private User createAndLoginUser() throws Exception {
    User u = createAndSaveUser(getRandomAlphabeticString("nfsTest"));
    initUser(u);
    logoutAndLoginAs(u);
    return u;
  }

  private String exportConfigJson(User u) throws Exception {
    return new ObjectMapper().writeValueAsString(createExportArchiveConfigForUser(u.getUsername()));
  }

  /** Makes the link's file system one whose read access is limited to the given allow-list. */
  private NfsFileSystem gateFileSystemOfLink(NfsElement link, String readAllowlist) {
    NfsFileSystem fileSystem = nfsMgr.getNfsFileStore(link.getFileStoreId()).getFileSystem();
    fileSystem.setAuthType(NfsAuthenticationType.NONE);
    fileSystem.setReadAllowlist(readAllowlist);
    fileSystem.setWriteAllowlist(null);
    nfsMgr.saveNfsFileSystem(fileSystem);
    return fileSystem;
  }

  private NfsClient useLoggedInSessionClient(Long fileSystemId) {
    NfsClient sessionClient = Mockito.mock(NfsClient.class);
    Mockito.when(sessionClient.isUserLoggedIn()).thenReturn(true);
    NfsController mockNfsController = Mockito.mock(NfsController.class);
    Mockito.when(mockNfsController.retrieveNfsClientsMapFromSession(any()))
        .thenReturn(Collections.singletonMap(fileSystemId, sessionClient));
    controller.setNfsController(mockNfsController);
    return sessionClient;
  }

  private NfsExportPlan createFullPlan(
      User u, MockHttpSession mockSession, String requestContent, NfsExportPlan quickPlan)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(fullPlanRequest(u, mockSession, requestContent, quickPlan.getPlanId()))
            .andExpect(status().isOk())
            .andReturn();
    return getFromJsonResponseBody(result, NfsExportPlan.class);
  }

  private void assertLinkNotAccessible(NfsExportPlan fullPlan) {
    assertThat(fullPlan.getCheckedNfsLinkMessages())
        .containsValue(
            messageSource.getMessage(NfsExportLinkScanner.RESOURCE_NOT_ACCESSIBLE_MSG_KEY));
  }

  private void assertNoRemoteQueries(NfsClient sessionClient) throws Exception {
    verify(sessionClient, never()).queryForNfsFile(any());
    verify(sessionClient, never()).queryForNfsFolder(any());
    verify(sessionClient, never()).tryConnectAndReadTarget(anyString());
  }

  private NfsExportPlan createQuickPlan(User u, MockHttpSession mockSession, String requestContent)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post("/nfsExport/ajax/createQuickExportPlan")
                    .principal(new MockPrincipal(u.getUsername()))
                    .session(mockSession)
                    .content(requestContent)
                    .contentType(MediaType.APPLICATION_JSON_UTF8))
            .andExpect(status().isOk())
            .andReturn();
    return getFromJsonResponseBody(result, NfsExportPlan.class);
  }

  private MockHttpServletRequestBuilder fullPlanRequest(
      User u, MockHttpSession mockSession, String requestContent, String planId) {
    return post("/nfsExport/ajax/createFullExportPlan?planId=" + planId)
        .principal(new MockPrincipal(u.getUsername()))
        .session(mockSession)
        .content(requestContent)
        .contentType(MediaType.APPLICATION_JSON_UTF8);
  }
}
