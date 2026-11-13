package com.researchspace.api.v1.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.researchspace.api.v1.model.ApiExtraField;
import com.researchspace.api.v1.model.ApiExtraField.ExtraFieldTypeEnum;
import com.researchspace.api.v1.model.ApiGalleryFilestoreLinkedDocument;
import com.researchspace.api.v1.model.ApiInventoryLink;
import com.researchspace.api.v1.model.ApiInventoryLinkFilestoreTarget;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileStoreInfo;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.netfiles.NfsFileSystemInfo;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.netfiles.ApiNfsCredentials;
import com.researchspace.netfiles.NfsAuthentication;
import com.researchspace.netfiles.NfsClient;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.service.NfsManager;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;

@WebAppConfiguration
@TestPropertySource(properties = {"netfilestores.enabled=true"})
public class GalleryFilestoresApiControllerMVCIT extends API_MVC_TestBase {

  User anyUser;
  String apiKey;

  @Autowired private NfsManager nfsManager;

  @Autowired private GalleryFilestoresCredentialsStore credentialsStore;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    anyUser = createInitAndLoginAnyUser();
    apiKey = createNewApiKeyForUser(anyUser);
    credentialsStore.removeAllCachedCredentials();
  }

  @Test
  public void testGetFilesystems() throws Exception {

    // initially no filesystems - expected empty array response
    MvcResult result =
        mockMvc
            .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/gallery/filesystems", anyUser))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    List<NfsFileSystemInfo> initialFilesystems =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
    assertEquals(List.of(), initialFilesystems);

    // add test filesystem
    NfsFileSystem iRodsFileSystem = GalleryFilestoreTestUtils.createIrodsFileSystem();
    nfsManager.saveNfsFileSystem(iRodsFileSystem);

    result =
        mockMvc
            .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/gallery/filesystems", anyUser))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    List<NfsFileSystemInfo> retrievedFilesystems =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
    assertNotNull(retrievedFilesystems);
    assertThat(retrievedFilesystems).hasSize(1);
    assertEquals("irods_test_instance", retrievedFilesystems.get(0).getName());
  }

  @Test
  public void testCreateReadDeleteFilestore() throws Exception {

    // add test filesystem
    NfsFileSystem testFilesystem = GalleryFilestoreTestUtils.createIrodsFileSystem();
    nfsManager.saveNfsFileSystem(testFilesystem);

    // initial call - no filestores expected
    MvcResult result =
        mockMvc
            .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/gallery/filestores", anyUser))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    List<NfsFileStoreInfo> retrievedFilestoreInfos =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
    assertThat(retrievedFilestoreInfos).isEmpty();

    // try creating new filestore without required params
    result =
        this.mockMvc
            .perform(createBuilderForPost(API_VERSION.ONE, apiKey, "/gallery/filestores", anyUser))
            .andExpect(status().is4xxClientError())
            .andReturn();
    assertNotNull(result.getResolvedException());
    assertEquals(
        "Required request parameter 'filesystemId' for method parameter type "
            + "Long is not present",
        result.getResolvedException().getMessage());

    // create new filestore with all params
    result =
        this.mockMvc
            .perform(
                createBuilderForPost(API_VERSION.ONE, apiKey, "/gallery/filestores", anyUser)
                    .param("filesystemId", "" + testFilesystem.getId())
                    .param("name", "testNewFS")
                    .param("pathToSave", "testNewFilestorePath"))
            .andExpect(status().isCreated())
            .andReturn();

    NfsFileStoreInfo createdFilestoreInfo =
        mvcUtils.getFromJsonResponseBody(result, NfsFileStoreInfo.class);
    assertNotNull(createdFilestoreInfo);
    assertEquals(testFilesystem.getName(), createdFilestoreInfo.getFileSystem().getName());
    assertEquals("testNewFS", createdFilestoreInfo.getName());
    assertEquals("testNewFilestorePath", createdFilestoreInfo.getPath());

    // check new filestore is returned by listing
    result =
        mockMvc
            .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/gallery/filestores", anyUser))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    retrievedFilestoreInfos =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
    assertThat(retrievedFilestoreInfos).hasSize(1);
    assertEquals(createdFilestoreInfo, retrievedFilestoreInfos.get(0));

    // assert other user cannot delete user's filestore
    User sysAdminUser = getSysAdminUser();
    String sysAdminApiKey = createNewSysAdminApiKey();
    this.mockMvc
        .perform(
            createBuilderForDelete(
                sysAdminApiKey,
                "/gallery/filestores/{id}",
                sysAdminUser,
                createdFilestoreInfo.getId()))
        .andExpect(status().isNotFound());

    // user deletes their filestore
    this.mockMvc
        .perform(
            createBuilderForDelete(
                apiKey, "/gallery/filestores/{id}", anyUser, createdFilestoreInfo.getId()))
        .andExpect(status().isNoContent());

    // check no filestores listed after deletion
    result =
        mockMvc
            .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/gallery/filestores", anyUser))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    retrievedFilestoreInfos =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
    assertThat(retrievedFilestoreInfos).isEmpty();
  }

  @Test
  public void testLoginDownloadDummyFile() throws Exception {

    // add test filesystem
    NfsFileSystem testFilesystem = GalleryFilestoreTestUtils.createIrodsFileSystem();
    nfsManager.saveNfsFileSystem(testFilesystem);

    // add test filestore
    NfsFileStore testFilestore =
        GalleryFilestoreTestUtils.createFileStore("test", anyUser, testFilesystem);
    nfsManager.saveNfsFileStore(testFilestore);

    // try downloading without authenticating to filesystem
    MvcResult result =
        mockMvc
            .perform(
                createBuilderForGet(
                        API_VERSION.ONE,
                        apiKey,
                        "/gallery/filestores/" + testFilestore.getId() + "/download",
                        anyUser)
                    .param("remotePath", "testResource"))
            .andExpect(status().is4xxClientError())
            .andReturn();
    assertNotNull(result.getResolvedException());
    assertEquals(
        "User not logged to filesystem [irods_test_instance]. Call '/login' " + "endpoint first?",
        result.getResolvedException().getMessage());

    // set mocked nfsAuthenticator to allow login with dummy credentials,
    // and to return mocked nfsClient that will return a test content on download attempt
    NfsAuthentication mockNfsAuthentication = Mockito.mock(NfsAuthentication.class);
    credentialsStore.setNfsAuthentication(mockNfsAuthentication);
    NfsClient mockNfsClient = Mockito.mock(NfsClient.class);

    // mock calls used by login flow
    ApiNfsCredentials dummyCredentials = new ApiNfsCredentials(anyUser, "testuser", TESTPASSWD);
    when(mockNfsAuthentication.validateCredentials(
            dummyCredentials.getUsername(), dummyCredentials.getPassword(), anyUser))
        .thenReturn(null);
    when(mockNfsAuthentication.login(
            dummyCredentials.getUsername(),
            dummyCredentials.getPassword(),
            testFilesystem,
            anyUser))
        .thenReturn(mockNfsClient);
    when(mockNfsClient.isUserLoggedIn()).thenReturn(true);

    // login with dummy credentials
    assertThat(credentialsStore.getCredentialsMapCache()).isEmpty();
    result =
        this.mockMvc
            .perform(
                createBuilderForPostWithJSONBody(
                    apiKey,
                    "/gallery/filesystems/" + testFilesystem.getId() + "/login",
                    anyUser,
                    dummyCredentials))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    assertThat(credentialsStore.getCredentialsMapCache()).hasSize(1);

    // mock calls used by download flow
    NfsTarget dummyTarget = new NfsTarget("testResourcePath");
    NfsFileDetails dummyFileDetails = new NfsFileDetails();
    String dummyFileContent = "testContent";
    dummyFileDetails.setName("testFile");
    dummyFileDetails.setRemoteInputStream(new ByteArrayInputStream(dummyFileContent.getBytes()));
    when(mockNfsClient.queryNfsFileForDownload(dummyTarget)).thenReturn(dummyFileDetails);

    // try downloading now
    result =
        mockMvc
            .perform(
                createBuilderForGet(
                        API_VERSION.ONE,
                        apiKey,
                        "/gallery/filestores/" + testFilestore.getId() + "/download",
                        anyUser)
                    .param("remotePath", dummyTarget.getPath()))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    assertNull(result.getResolvedException());
    assertEquals("application/octet-stream", result.getResponse().getContentType());
    byte[] responseBytes = result.getResponse().getContentAsByteArray();
    assertThat(responseBytes).hasSize(11);
    assertEquals(dummyFileContent, new String(responseBytes));
  }

  @Test
  public void linkedDocuments_listsTheDocumentWhoseFieldLinksTheItem() throws Exception {
    NfsFileSystem fs = GalleryFilestoreTestUtils.createS3FileSystem(null);
    nfsManager.saveNfsFileSystem(fs);
    try {
      NfsFileStore store = nfsManager.createAndSaveNewFileStore(fs.getId(), "s3", "/data", anyUser);
      StructuredDocument doc = createBasicDocumentInRootFolderWithText(anyUser, "v1");
      Field field = doc.getFields().get(0);
      recordMgr.saveTemporaryDocument(
          field.getId(),
          anyUser,
          richTextUpdater.generateURLStringForNfs(store.getId(), "/XRD/run.dat", false));
      recordMgr.saveStructuredDocument(doc.getId(), anyUser.getUsername(), true, null);

      MvcResult result =
          mockMvc
              .perform(
                  createBuilderForGet(
                          API_VERSION.ONE,
                          apiKey,
                          "/gallery/filestores/" + store.getId() + "/linkedDocuments",
                          anyUser)
                      .param("remotePath", "/XRD/run.dat"))
              .andExpect(status().isOk())
              .andReturn();

      assertNull(result.getResolvedException());
      List<ApiGalleryFilestoreLinkedDocument> rows =
          mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
      assertThat(rows)
          .extracting(ApiGalleryFilestoreLinkedDocument::getGlobalId)
          .containsExactly(doc.getGlobalIdentifier());
    } finally {
      // the database is cleaned only after the class, and testGetFilesystems expects no active one
      fs.setDisabled(true);
      nfsManager.saveNfsFileSystem(fs);
    }
  }

  @Test
  public void linkedDocuments_alsoListsTheInventoryItemWhoseLinkFieldTargetsTheItem()
      throws Exception {
    NfsFileSystem fs = GalleryFilestoreTestUtils.createS3FileSystem(null);
    nfsManager.saveNfsFileSystem(fs);
    try {
      NfsFileStore store = nfsManager.createAndSaveNewFileStore(fs.getId(), "s3", "/data", anyUser);
      ApiSampleWithFullSubSamples sample = createBasicSampleForUser(anyUser);
      ApiInventoryLink link = new ApiInventoryLink();
      link.setRelationType("IsSourceOf");
      link.setFilestoreTarget(new ApiInventoryLinkFilestoreTarget(store.getId(), "/XRD/run.dat"));
      ApiExtraField field = new ApiExtraField(ExtraFieldTypeEnum.LINK);
      field.setName("Raw data");
      field.setNewFieldRequest(true);
      field.setLink(link);
      ApiInventoryLink citing = new ApiInventoryLink();
      citing.setRelationType("References");
      citing.setFilestoreTarget(new ApiInventoryLinkFilestoreTarget(store.getId(), "/XRD/run.dat"));
      ApiExtraField citedData = new ApiExtraField(ExtraFieldTypeEnum.LINK);
      citedData.setName("Cited data");
      citedData.setNewFieldRequest(true);
      citedData.setLink(citing);
      ApiSample update = new ApiSample();
      update.setId(sample.getId());
      update.setExtraFields(List.of(field, citedData));
      sampleApiMgr.updateApiSample(update, anyUser);

      MvcResult result =
          mockMvc
              .perform(
                  createBuilderForGet(
                          API_VERSION.ONE,
                          apiKey,
                          "/gallery/filestores/" + store.getId() + "/linkedDocuments",
                          anyUser)
                      .param("remotePath", "/XRD/run.dat"))
              .andExpect(status().isOk())
              .andReturn();

      assertNull(result.getResolvedException());
      List<ApiGalleryFilestoreLinkedDocument> rows =
          mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<>() {});
      // one row per relation the item's Link fields hold towards the file
      assertThat(rows)
          .extracting(ApiGalleryFilestoreLinkedDocument::getRelationType)
          .containsExactly("IsSourceOf", "References");
      assertThat(rows)
          .extracting(ApiGalleryFilestoreLinkedDocument::getGlobalId)
          .containsOnly(sample.getGlobalId());
      assertEquals("SAMPLE", rows.get(0).getType());
      assertEquals(sample.getName(), rows.get(0).getName());
    } finally {
      // the database is cleaned only after the class, and testGetFilesystems expects no active one
      fs.setDisabled(true);
      nfsManager.saveNfsFileSystem(fs);
    }
  }
}
