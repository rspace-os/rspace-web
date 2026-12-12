package com.researchspace.api.v1.controller;

import static com.researchspace.api.v1.controller.ApiDocSearchConfig.MAX_QUERY_LENGTH;
import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.testutils.RSpaceTestUtils.logout;
import static org.apache.commons.lang3.RandomStringUtils.randomAlphabetic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.api.v1.model.ApiDocumentField;
import com.researchspace.api.v1.model.ApiDocumentSearchResult;
import com.researchspace.api.v1.model.ApiField.ApiFieldType;
import com.researchspace.api.v1.model.ApiFile;
import com.researchspace.api.v1.model.ApiFolder;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiLinkItem;
import com.researchspace.api.v1.model.ApiListOfMaterials;
import com.researchspace.api.v1.model.ApiMaterialUsage;
import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSearchQuery;
import com.researchspace.api.v1.model.ApiSearchTerm;
import com.researchspace.api.v1.model.DocumentShares;
import com.researchspace.api.v1.model.GroupSharePostItem;
import com.researchspace.api.v1.model.MoveRequest;
import com.researchspace.api.v1.model.SharePost;
import com.researchspace.api.v1.service.RecordApiManager;
import com.researchspace.apiutils.ApiError;
import com.researchspace.core.util.JacksonUtil;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatAudio;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EditStatus;
import com.researchspace.model.FileProperty;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.FormState;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.units.RSUnitDef;
import com.researchspace.service.AuditManager;
import com.researchspace.service.InternalLinkManager;
import com.researchspace.service.chemistry.ApiChemElementPreparer;
import com.researchspace.service.chemistry.RecordingChemistryProvider;
import com.researchspace.service.chemistry.RecordingChemistryProvider.Call;
import com.researchspace.service.chemistry.RecordingChemistryProvider.IndexWrite;
import com.researchspace.service.impl.RecordEditorTracker;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestGroup;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@TestPropertySource(properties = "chemistry.provider=indigo")
public class DocumentsApiControllerMVCIT extends API_MVC_TestBase {

  @Autowired DocumentsApiController docApiCtrller;
  @Autowired RecordEditorTracker tracker;
  @Autowired InternalLinkManager internalLinkMgr;
  @Autowired ApiChemElementPreparer apiChemElementPreparer;
  @Autowired RecordApiManager recordApiManager;
  @Autowired AuditManager auditManager;

  @Autowired
  @Qualifier("compositeFileStore")
  FileStore fileStore;

  MockServletContext mockServletCtxt = null;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    mockServletCtxt = new MockServletContext();
    mockServletCtxt.setAttribute(UserSessionTracker.USERS_KEY, anySessionTracker());
    docApiCtrller.setServletContext(mockServletCtxt);
  }

  @Test
  public void searchForDocumentsInvalidPaginationIsHandled() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    createBasicDocumentInRootFolderWithText(anyUser, "test");

    MvcResult invalidQuery1 =
        this.mockMvc
            .perform(
                createBuilderForGet(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .param("pageSize", "-1"))
            .andExpect(status().is4xxClientError())
            .andReturn();
    ApiError error = getErrorFromJsonResponseBody(invalidQuery1, ApiError.class);
    assertEquals("pageSize: Page size must be between 1 and 100.", error.getErrors().get(0));

    MvcResult invalidQuery2 =
        this.mockMvc
            .perform(
                createBuilderForGet(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .param("query", randomAlphabetic(MAX_QUERY_LENGTH + 1)))
            .andExpect(status().is4xxClientError())
            .andReturn();
    error = getErrorFromJsonResponseBody(invalidQuery2, ApiError.class);
    assertEquals("query: Max query length is 2000.", error.getErrors().get(0));

    MvcResult invalidQuery3 =
        this.mockMvc
            .perform(
                createBuilderForGet(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .param("pageNumber", "-1"))
            .andExpect(status().is4xxClientError())
            .andReturn();
    error = getErrorFromJsonResponseBody(invalidQuery3, ApiError.class);
    assertEquals("pageNumber: Page number must be 0 or greater.", error.getErrors().get(0));

    MvcResult invalidQuery4 =
        this.mockMvc
            .perform(
                createBuilderForGet(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .param("pageNumber", "11"))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    ApiDocumentSearchResult noDocs =
        getFromJsonResponseBody(invalidQuery4, ApiDocumentSearchResult.class);
    assertThat(noDocs.getDocuments()).isEmpty(); // 11th page is empty
  }

  @Test
  public void searchForDocuments() throws Exception {

    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    StructuredDocument testDoc = createBasicDocumentInRootFolderWithText(anyUser, "first test");
    createBasicDocumentInRootFolderWithText(anyUser, "second test");
    createBasicDocumentInRootFolderWithText(anyUser, "third one");

    // no search term - should return all documents
    MvcResult noSearchTermResult =
        this.mockMvc
            .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/documents", anyUser))
            .andExpect(status().isOk())
            .andReturn();
    assertNull(noSearchTermResult.getResolvedException());

    ApiDocumentSearchResult allDocs =
        getFromJsonResponseBody(noSearchTermResult, ApiDocumentSearchResult.class);
    assertNotNull(allDocs);
    assertEquals(3, allDocs.getTotalHits().intValue());

    // simple search for word 'test', should return first two docs
    MvcResult simpleSearchResult =
        this.mockMvc
            .perform(
                get("/api/v1/documents")
                    .param("query", "test")
                    .principal(anyUser::getUsername)
                    .header("apiKey", apiKey))
            .andExpect(status().isOk())
            .andReturn();
    assertNull(simpleSearchResult.getResolvedException());

    ApiDocumentSearchResult simpleSearchDocs =
        getFromJsonResponseBody(simpleSearchResult, ApiDocumentSearchResult.class);
    assertNotNull(simpleSearchDocs);
    assertEquals(2, simpleSearchDocs.getTotalHits().intValue());

    // advanced searching for 'apiTest' in text, should return testDoc
    String queryJson = "{ \"terms\":[ { \"query\": \"first\", \"queryType\": \"fullText\" } ]}";
    MvcResult result =
        this.mockMvc
            .perform(
                get("/api/v1/documents")
                    .param("orderBy", "lastModified asc")
                    .param("advancedQuery", queryJson)
                    .principal(anyUser::getUsername)
                    .header("apiKey", apiKey))
            .andExpect(status().isOk())
            .andReturn();
    assertNull(result.getResolvedException());

    log.info(result.getResponse().getContentAsString());
    ApiDocumentSearchResult apiDocs =
        getFromJsonResponseBody(result, ApiDocumentSearchResult.class);
    assertNotNull(apiDocs);
    assertEquals(1, apiDocs.getTotalHits().intValue());
    apiModelTestUtils.assertApiDocumentInfoMatchSDoc(apiDocs.getDocuments().get(0), testDoc);
  }

  @Test
  public void searchForDocumentsByRecord() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    StructuredDocument otherDocument =
        createBasicDocumentInRootFolderWithText(anyUser, "targetText");
    Folder targetFolder =
        doInTransaction(() -> createFolder(getRootFolderForUser(anyUser), anyUser, "target"));
    // search empty folder
    ApiSearchQuery query = new ApiSearchQuery();
    query.addTermsItem(
        new ApiSearchTerm(targetFolder.getGlobalIdentifier(), ApiSearchTerm.QueryTypeEnum.RECORDS));
    query.addTermsItem(new ApiSearchTerm("targetText", ApiSearchTerm.QueryTypeEnum.FULLTEXT));

    String queryJson = JacksonUtil.toJson(query);
    assertSearchHits(apiKey, queryJson, 0);

    // now there is one doc in folder
    logoutAndLoginAs(anyUser);
    StructuredDocument document = createBasicDocumentInFolder(anyUser, targetFolder, "targetText");
    assertSearchHits(apiKey, queryJson, 1);

    // search for a doc outside the folder, should miss it now
    query.getTerms().get(1).setQuery(otherDocument.getName() + "");
    assertSearchHits(apiKey, JacksonUtil.toJson(query), 0);
  }

  @Test
  public void foldersNotReturned() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    Folder targetFolder =
        doInTransaction(() -> createFolder(getRootFolderForUser(anyUser), anyUser, "target"));

    MvcResult result =
        this.mockMvc
            .perform(get("/api/v1/documents").header("apiKey", apiKey))
            .andExpect(status().isOk())
            .andReturn();
  }

  @Test
  public void searchForDocumentsByDate() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    StructuredDocument testDoc = createBasicDocumentInRootFolderWithText(anyUser, "target");
    String queryFormat =
        "{ \"operator\": \"and\", \"terms\":[ { \"query\": \"%s\", \"queryType\": \"%s\" },"
            + " { \"query\": \"%s\", \"queryType\": \"name\" } ]}";
    String previousTimeString = "2014-01-01";
    String futureTimeString = "2087-01-01";
    // from date success
    String queryJson =
        String.format(queryFormat, previousTimeString + ";", "created", testDoc.getName());
    assertSearchHits(apiKey, queryJson, 1);

    // from date no results
    queryJson = String.format(queryFormat, futureTimeString + ";", "created", testDoc.getName());
    assertSearchHits(apiKey, queryJson, 0);

    // to date success
    queryJson = String.format(queryFormat, ";" + futureTimeString, "created", testDoc.getName());
    assertSearchHits(apiKey, queryJson, 1);

    // to date no results
    queryJson = String.format(queryFormat, ";" + previousTimeString, "created", testDoc.getName());
    assertSearchHits(apiKey, queryJson, 0);

    // other formats:
    queryJson = String.format(queryFormat, ";" + "2007-12-12Z", "created", testDoc.getName());

    // date range
    queryJson =
        String.format(
            queryFormat, previousTimeString + ";" + futureTimeString, "created", testDoc.getName());
    assertSearchHits(apiKey, queryJson, 1);
  }

  private void assertSearchHits(String apiKey, String queryJson, int expectedResults)
      throws Exception {
    MvcResult result =
        this.mockMvc
            .perform(
                get("/api/v1/documents").header("apiKey", apiKey).param("advancedQuery", queryJson))
            .andExpect(status().isOk())
            .andReturn();
    ApiDocumentSearchResult apiDocs =
        getFromJsonResponseBody(result, ApiDocumentSearchResult.class);
    assertEquals(expectedResults, apiDocs.getTotalHits().intValue());
  }

  @Test
  public void getDocumentCSVById() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(anyUser, "apiTest");

    MvcResult result =
        this.mockMvc
            .perform(
                getDocById(anyUser, apiKey, doc.getId())
                    // set Accept to drive CSV creation
                    .accept(BaseApiController.CSV))
            .andReturn();
    assertNull(result.getResolvedException());
    String csv = result.getResponse().getContentAsString();
    // single field + header = 2 rows; 6 properties of Field
    API_ModelTestUtils.assertRowAndColumnCount(csv, 2, 6);
  }

  @Test
  public void getDocumentById() throws Exception {
    TestGroup tg1 = createTestGroup(2);
    User anyUser = tg1.getUserByPrefix("u1");
    String apiKey = createNewApiKeyForUser(anyUser);
    logoutAndLoginAs(anyUser);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(anyUser, "apiTest");

    shareRecordWithGroup(anyUser, tg1.getGroup(), doc);
    Field textField = doc.getFields().get(0);
    addAttachmentDocumentToField(RSpaceTestUtils.getAnyAttachment(), textField, anyUser);

    MvcResult result = this.mockMvc.perform(getDocById(anyUser, apiKey, doc.getId())).andReturn();
    assertNull(result.getResolvedException());

    ApiDocument apiDoc = getFromJsonResponseBody(result, ApiDocument.class);
    assertNotNull(apiDoc);
    assertNotNull(apiDoc.getParentFolderId());
    assertEquals(1, getMediaFileCount(apiDoc));
    ApiFile file = apiDoc.getFields().get(0).getFiles().get(0);
    assertThat(file.getLinks())
        .as("No self link for file " + file.getId())
        .anyMatch(link -> link.getRel().equals(ApiLinkItem.SELF_REL));
    assertThat(file.getLinks())
        .as("No self link for file " + file.getId())
        .anyMatch(link -> link.getRel().equals(ApiLinkItem.ENCLOSURE_REL));
    apiModelTestUtils.assertApiDocumentMatchSDoc(apiDoc, doc);

    // now simulate user deleting the attachment in UI
    logoutAndLoginAs(anyUser);
    doAutosaveAndSaveMVC(textField, "", anyUser);
    RSpaceTestUtils.logout();
    // now retrieve again
    result =
        this.mockMvc
            .perform(getDocById(anyUser, apiKey, doc.getId()))
            .andExpect(status().isOk())
            .andReturn();
    apiDoc = getFromJsonResponseBody(result, ApiDocument.class);
    assertEquals(0, getMediaFileCount(apiDoc));

    // now login as u2. Can get document, but parentFolder is null, as they are not the owner.
    User user2 = tg1.getUserByPrefix("u2");
    String apiKey2 = createNewApiKeyForUser(user2);
    MvcResult result2 = this.mockMvc.perform(getDocById(user2, apiKey2, doc.getId())).andReturn();
    apiDoc = getFromJsonResponseBody(result2, ApiDocument.class);
    assertNull(apiDoc.getParentFolderId());
  }

  @Test
  public void getDocumentWithListOfMaterials() throws Exception {

    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    logoutAndLoginAs(anyUser);

    StructuredDocument doc = createBasicDocumentInRootFolderWithText(anyUser, "apiTest");
    Field docField = doc.getFields().get(0);
    ApiContainer invContainer = createBasicContainerForUser(anyUser);
    ApiMaterialUsage containerUsage = new ApiMaterialUsage(invContainer, null);
    ApiSampleWithFullSubSamples invBasicSample = createBasicSampleForUser(anyUser);
    ApiMaterialUsage basicSampleUsage = new ApiMaterialUsage(invBasicSample, null);
    ApiSampleWithFullSubSamples invComplexSample = createComplexSampleForUser(anyUser);
    ApiMaterialUsage complexSubSampleUsage =
        new ApiMaterialUsage(
            invComplexSample.getSubSamples().get(0),
            new ApiQuantityInfo(BigDecimal.ONE, RSUnitDef.MILLI_LITRE));
    ApiSampleWithFullSubSamples customSample = createBasicSampleTemplateAndSample(anyUser);
    ApiMaterialUsage customSampleUsage = new ApiMaterialUsage(customSample, null);

    List<ApiMaterialUsage> usedItems =
        List.of(containerUsage, basicSampleUsage, complexSubSampleUsage, customSampleUsage);
    createBasicListOfMaterialsForUserAndDocField(anyUser, docField, usedItems);

    MvcResult result = this.mockMvc.perform(getDocById(anyUser, apiKey, doc.getId())).andReturn();
    assertNull(result.getResolvedException());

    ApiDocument apiDoc = getFromJsonResponseBody(result, ApiDocument.class);
    assertNotNull(apiDoc);
    assertNotNull(apiDoc.getParentFolderId());
    List<ApiListOfMaterials> lomInApiDoc = apiDoc.getFields().get(0).getListsOfMaterials();
    assertThat(lomInApiDoc).hasSize(1);
    assertThat(lomInApiDoc.get(0).getMaterials()).hasSize(4);
    ApiInventoryRecordInfo usedContainer = lomInApiDoc.get(0).getMaterials().get(0).getRecord();
    assertEquals("listContainer", usedContainer.getName());
    ApiInventoryRecordInfo usedSample = lomInApiDoc.get(0).getMaterials().get(1).getRecord();
    assertEquals("mySample", usedSample.getName());
    ApiInventoryRecordInfo usedSubSample = lomInApiDoc.get(0).getMaterials().get(2).getRecord();
    assertEquals("mySubSample", usedSubSample.getName());
    assertEquals("1 ml", usedSubSample.getQuantity().toQuantityInfo().toPlainString());
    ApiInventoryRecordInfo usedCustomSample = lomInApiDoc.get(0).getMaterials().get(3).getRecord();
    assertEquals("sample from junit test template", usedCustomSample.getName());

    // RSDEV-127, ensure that LoM item that was moved between containers doesn't cause problems
    ApiContainer otherInvContainer1 = createBasicContainerForUser(anyUser);
    ApiContainer otherInvContainer2 = createBasicContainerForUser(anyUser);
    moveContainerIntoListContainer(invContainer.getId(), otherInvContainer1.getId(), anyUser);
    moveContainerIntoListContainer(invContainer.getId(), otherInvContainer2.getId(), anyUser);

    result = this.mockMvc.perform(getDocById(anyUser, apiKey, doc.getId())).andReturn();
    assertNull(result.getResolvedException());
  }

  private MockHttpServletRequestBuilder getDocById(User anyUser, String apiKey, Long docId) {
    return createBuilderForGet(API_VERSION.ONE, apiKey, "/documents/{id}", anyUser, docId);
  }

  private int getMediaFileCount(ApiDocument apiDoc) {
    return apiDoc.getFields().get(0).getFiles().size();
  }

  @Test
  public void notFoundExceptionThrownIfResourceNotExistsOrNotAuthorised() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    User otherUser = createInitAndLoginAnyUser();
    logoutAndLoginAs(otherUser);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(otherUser, "apiTest");
    EcatDocumentFile galleryFile = addDocumentToGallery(otherUser);
    logout();
    String apiKey = createNewApiKeyForUser(anyUser);
    // not-existent
    this.mockMvc
        .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/documents/12345", anyUser))
        .andExpect(status().isNotFound())
        .andReturn();
    // not permitted
    this.mockMvc
        .perform(createBuilderForGet(API_VERSION.ONE, apiKey, "/documents/" + doc.getId(), anyUser))
        .andExpect(status().isNotFound())
        .andReturn();
    // exists, but wrong type: RSPAC1141
    this.mockMvc
        .perform(
            createBuilderForGet(
                API_VERSION.ONE, apiKey, "/documents/" + galleryFile.getId(), anyUser))
        .andExpect(status().isNotFound())
        .andReturn();
    // authentication failure returned in preference to 404 if apikey wrong:
    this.mockMvc
        .perform(
            createBuilderForGet(
                API_VERSION.ONE, "WRONG KEY", "/documents/" + galleryFile.getId(), anyUser))
        .andExpect(status().isUnauthorized())
        .andReturn();
  }

  @Test
  public void createUpdateDeleteBasicDocument() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    RSpaceTestUtils.logout();
    String emptyDocJSON = "{}";
    MvcResult result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, emptyDocJSON))
            .andExpect(status().isCreated())
            .andReturn();
    ApiDocument docFromEmptyRequest = getFromJsonResponseBody(result, ApiDocument.class);
    Long emptyDocId = docFromEmptyRequest.getId();
    assertNotNull(emptyDocId);
    assertEquals(StructuredDocument.DEFAULT_NAME, docFromEmptyRequest.getName());
    assertEquals("Basic Document", docFromEmptyRequest.getForm().getName());

    String newNameJSON = "{ \"name\": \"updatedName\"}";
    result =
        this.mockMvc
            .perform(
                createBuilderForPut(API_VERSION.ONE, apiKey, "/documents/{id}", anyUser, emptyDocId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(newNameJSON))
            .andExpect(status().isOk())
            .andReturn();
    ApiDocument docFromRenameRequest = getFromJsonResponseBody(result, ApiDocument.class);
    assertEquals(emptyDocId, docFromRenameRequest.getId());
    assertEquals("updatedName", docFromRenameRequest.getName());

    String simpleDocJSON =
        "{ \"name\": \"My Experiment\", \"tags\": \"API\", \"fields\": [  { \"content\": \"<p> Add"
            + " 2ul 50uM EDTA to Xenopus egg extract. <p> See <a"
            + " href=\\\"https://a.b.com\\\">here</a>\" } ] }";

    result =
        this.mockMvc
            .perform(
                createBuilderForPost(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(simpleDocJSON))
            .andExpect(status().isCreated())
            .andReturn();
    ApiDocument docFromSimpleRequest = getFromJsonResponseBody(result, ApiDocument.class);
    Long simpleDocId = docFromSimpleRequest.getId();
    assertNotNull(simpleDocId);
    assertEquals("My Experiment", docFromSimpleRequest.getName());
    assertEquals("API", docFromSimpleRequest.getTags());
    assertEquals("Basic Document", docFromSimpleRequest.getForm().getName());
    assertEquals(
        "<p>Add 2ul 50uM EDTA to Xenopus egg extract.</p>\n"
            + "<p>See <a href=\"https://a.b.com\">here</a></p>",
        docFromSimpleRequest.getFields().get(0).getContent());

    String newContentJSON =
        "{ \"fields\": [ { \"type\": \"text\", \"content\": \"updatedContent\" } ] }";
    result =
        this.mockMvc
            .perform(
                createBuilderForPut(
                        API_VERSION.ONE, apiKey, "/documents/{id}", anyUser, simpleDocId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(newContentJSON))
            .andExpect(status().isOk())
            .andReturn();
    ApiDocument docFromUpdateRequest = getFromJsonResponseBody(result, ApiDocument.class);
    assertEquals(simpleDocId, docFromUpdateRequest.getId());
    assertEquals("My Experiment", docFromUpdateRequest.getName());
    assertEquals("API", docFromUpdateRequest.getTags());
    assertEquals("updatedContent", docFromUpdateRequest.getFields().get(0).getContent());

    // now delete it:
    this.mockMvc
        .perform(createBuilderForDelete(apiKey, "/documents/{id}", anyUser, simpleDocId))
        .andExpect(status().isNoContent());
    // assert is deleted.
    Boolean deleted = doInTransaction(() -> documentIsDeleted(simpleDocId));
    assertTrue(deleted);
    // and no edit lock:
    assertThat(tracker.isEditing(recordMgr.get(simpleDocId))).isNotPresent();
    // and can't retrieve:
    this.mockMvc.perform(getDocById(anyUser, apiKey, simpleDocId)).andExpect(status().isNotFound());
  }

  private boolean documentIsDeleted(Long simpleDocId) {
    return sessionFactory
        .getCurrentSession()
        .createQuery("from StructuredDocument where id =:id", StructuredDocument.class)
        .setParameter("id", simpleDocId)
        .uniqueResult()
        .isDeleted();
  }

  @Test
  public void createAllFieldTypesDocument() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    RSForm apiForm =
        recordFactory.createFormForSeleniumTests("API all fields form", "for API tests", anyUser);
    apiForm.getAccessControl().setWorldPermissionType(PermissionType.READ);
    formMgr.save(apiForm, anyUser);

    String emptyDocJSON = String.format("{ \"form\" : { \"id\": \"%s\"} }", apiForm.getId());
    MvcResult result =
        this.mockMvc
            .perform(
                createBuilderForPost(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(emptyDocJSON))
            .andExpect(status().isCreated())
            .andReturn();
    ApiDocument docFromEmptyRequest = getFromJsonResponseBody(result, ApiDocument.class);
    assertNotNull(docFromEmptyRequest.getId());
    assertEquals("API all fields form", docFromEmptyRequest.getForm().getName());
    assertThat(docFromEmptyRequest.getFields()).hasSize(7);
    for (int i = 0; i < 7; i++) {
      if (i == 1) {
        // field 1 is choice field, and its value is passed to api client in simplified format
        assertEquals("a,c", docFromEmptyRequest.getFields().get(i).getContent());
      } else {
        assertEquals(
            apiForm.getFieldForms().get(i).getDefault(),
            docFromEmptyRequest.getFields().get(i).getContent());
      }
    }

    String formDocJSON =
        String.format(
            "{ \"form\" : { \"globalId\" : \"FM%s\" }, \"fields\": [ {}, {}, {}, {}, {}, {"
                + " \"type\": \"text\", \"content\": \"<p> Add 2ul 50uM EDTA to Xenopus egg"
                + " extract. <p> See <a href=\\\"https://a.b.com\\\">here</a>\" }, {} ] }",
            apiForm.getId());
    result =
        this.mockMvc
            .perform(
                createBuilderForPost(API_VERSION.ONE, apiKey, "/documents", anyUser)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(formDocJSON))
            .andExpect(status().isCreated())
            .andReturn();
    ApiDocument docFromSimpleRequest = getFromJsonResponseBody(result, ApiDocument.class);
    assertNotNull(docFromSimpleRequest.getId());
    assertThat(docFromEmptyRequest.getFields()).hasSize(7);
    for (int i = 0; i < 7; i++) {
      if (i == 1) {
        assertEquals("a,c", docFromEmptyRequest.getFields().get(i).getContent());
      } else if (i == 5) {
        assertEquals(
            "<p>Add 2ul 50uM EDTA to Xenopus egg extract.</p>\n"
                + "<p>See <a href=\"https://a.b.com\">here</a></p>",
            docFromSimpleRequest.getFields().get(5).getContent());
      } else {
        assertEquals(
            apiForm.getFieldForms().get(i).getDefault(),
            docFromSimpleRequest.getFields().get(i).getContent());
      }
    }
  }

  @Test
  public void createFolderDocLinks() throws Exception {

    User anyUser = createInitAndLoginAnyUser();
    Folder anyFolder = createSubFolder(getRootFolderForUser(anyUser), "subfolder", anyUser);
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(anyUser, "linkTarget");
    String content =
        String.format(
            "<p> protocol <docId=%d> EDTA to Xenopus  extract see: folder <docId=%d>",
            sd.getId(), anyFolder.getId());
    ApiDocument post = createDefaultOKBasicDocumentPost();
    post.getFields().get(0).setContent(content);
    String apiKey = createNewApiKeyForUser(anyUser);
    MvcResult result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, post))
            .andReturn();
    ApiDocument created = getFromJsonResponseBody(result, ApiDocument.class);
    // assert link to SD is made.
    assertThat(internalLinkMgr.getLinksPointingToRecord(sd.getId())).hasSize(1);
  }

  @Test
  public void createNewDocumentErrorMessages() throws Exception {

    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    // problem with validating ApiDocument model (name too long)
    String tooLongName = StringUtils.leftPad("test", 256, '*');
    String json = "{ \"name\": \"" + tooLongName + "\" }";
    MvcResult result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isBadRequest())
            .andReturn();
    Exception exception = result.getResolvedException();
    assertThat(exception.getMessage()).contains("Name cannot be longer than 255 characters");

    // basic doc with field provided, but content pointing to unaccessible attachment
    json = "{ \"fields\" : [ { \"content\": \"my attachment <fileId=1234567890>\" } ] }";
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals(
        "Attachment with fileId=1234567890 from field 1 cannot be accessed",
        exception.getMessage());

    // content pointing to audio/video attachment, but linking av is not currently supported
    EcatAudio audio = addAudioFileToGallery(anyUser);
    json = "{ \"fields\" : [ { \"content\": \"my attachment <fileId=" + audio.getId() + ">\" } ] }";
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals(
        "Linking to audio/video attachments is not supported in current version of RSpace API "
            + "(fileId "
            + audio.getId()
            + ")",
        exception.getMessage());

    // create all fields form to test other errors
    RSForm apiForm =
        recordFactory.createFormForSeleniumTests("API all fields form", "for API tests", anyUser);
    apiForm.getAccessControl().setWorldPermissionType(PermissionType.READ);
    formMgr.save(apiForm, anyUser);

    // wrong form id
    json = "{ \"form\" : { \"id\": \"-11\"} }";
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals(
        "Form with id [-11] could not be retrieved - possibly it has been deleted, "
            + "does not exist, or you do not have permission to access it.",
        exception.getMessage());

    // wrong format of form globalId
    json = "{ \"form\" : { \"globalId\": \"11\"} }";
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals("Wrong format of provided form.globalId [11]", exception.getMessage());

    // form id and globalId passed, but they don't match
    json = "{ \"form\" : { \"id\": \"11\", \"globalId\": \"FM12\"} } }";
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals("form.id [11] doesn't match form.globalId [FM12]", exception.getMessage());

    // fields provided, but wrong number
    json = String.format("{ \"form\" : { \"id\": \"%s\"}, \"fields\" : [ {} ] }", apiForm.getId());
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals("\"fields\" array should have 7 fields, but had 1", exception.getMessage());

    // field type provided, but wrong
    json =
        String.format(
            "{ \"form\" : { \"id\": \"%s\"}, \"fields\" : [ { \"type\":\"time\", \"content\":"
                + " \"12:15\" }, {}, {}, {}, {}, {}, {} ] }",
            apiForm.getId());
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals(
        "Mismatched field type in field 1: \"date\" type expected, but was \"time\"",
        exception.getMessage());

    // field name provided, but wrong
    json =
        String.format(
            "{ \"form\" : { \"id\": \"%s\"}, \"fields\" : [ { \"name\":\"field1\", \"content\":"
                + " \"12:15\" }, {}, {}, {}, {}, {}, {} ] }",
            apiForm.getId());
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals(
        "Mismatched field name in field 1 \"field1\": \"MyDate\" name expected, but was \"field1\"",
        exception.getMessage());

    // field provided, but content not valid
    json =
        String.format(
            "{ \"form\" : { \"id\": \"%s\"}, \"fields\" : [ { \"type\": \"date\", \"content\":"
                + " \"12:15\" }, {}, {}, {}, {}, {}, {} ] }",
            apiForm.getId());
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();
    exception = result.getResolvedException();
    assertEquals(
        "Validation problem with field 1: Invalid date format [12:15]", exception.getMessage());

    EcatImage image = addImageToGallery(anyUser);
    // finally, a correct call
    int initialLinkCount = mediaMgr.getIdsOfLinkedDocuments(image.getId(), anyUser).size();

    json =
        String.format(
            "{ \"form\" : { \"id\": \"%s\"}, \"fields\" : [ { \"type\": \"date\", \"content\":"
                + " \"12-07-2017\" }, {}, {}, {}, {},  { \"type\": \"text\", \"content\":"
                + " \"<fileId=%s>\"}, {} ] }",
            apiForm.getId(), image.getId());
    result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andExpect(status().isCreated())
            .andReturn();
    // assert that media-field link is established
    assertThat(mediaMgr.getIdsOfLinkedDocuments(image.getId(), anyUser))
        .hasSize(initialLinkCount + 1);
  }

  @Test
  public void createNewDocumentInApiFolder() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    ApiDocument doc = createDefaultOKBasicDocumentPost();

    String json = JacksonUtil.toJson(doc);
    final long initialAPiFolderCount = getApiFolderCountForUser(anyUser);
    assertApiFolderForUserPresent(
        anyUser, true); // may need to fix this when not created by default
    this.mockMvc
        .perform(
            createBuilderForPost(API_VERSION.ONE, apiKey, "/documents", anyUser)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json))
        .andExpect(status().isCreated())
        .andReturn();
    // may need to fix this when not created by default
    final long finalApiFolderCount = getApiFolderCountForUser(anyUser);
    assertEquals(initialAPiFolderCount, finalApiFolderCount);
  }

  @Test
  public void createNewDocumentInChosenTargetFolder() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    Folder newTarget = createSubFolder(getRootFolderForUser(anyUser), "subfolder", anyUser);
    assertEquals(0, getRecordCountInFolderForUser(newTarget.getId()));
    ApiDocument doc = createDefaultOKBasicDocumentPost();
    doc.setParentFolderId(newTarget.getId());
    MvcResult result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, doc))
            .andReturn();
    ApiDocument created = getFromJsonResponseBody(result, ApiDocument.class);
    assertEquals(1, getRecordCountInFolderForUser(newTarget.getId()));
    assertEquals(newTarget.getId(), created.getParentFolderId());
  }

  private Long getApiFolderCountForUser(User anyUser) throws Exception {
    return doInTransaction(() -> getApiFolderCount(anyUser));
  }

  private Long getApiFolderCount(User anyUser) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "select count(f) from Folder f where f.editInfo.name = :name and f.owner = :owner",
            Long.class)
        .setParameter("name", Folder.API_INBOX_FOLDER_NAME)
        .setParameter("owner", anyUser)
        .getSingleResult();
  }

  private void assertApiFolderForUserPresent(User anyUser, boolean present) throws Exception {
    if (!present) {
      doInTransaction(
          () ->
              assertThat(folderDao.getApiFolderForContentType(anyUser.getUsername(), anyUser))
                  .isNotPresent());
    } else {
      doInTransaction(
          () ->
              assertThat(folderDao.getApiFolderForContentType(anyUser.getUsername(), anyUser))
                  .isPresent());
    }
  }

  private ApiDocument createDefaultOKBasicDocumentPost() {
    ApiDocument doc = new ApiDocument();
    doc.setName("anyDoc");
    ApiDocumentField field = new ApiDocumentField();
    field.setType(ApiFieldType.TEXT);
    field.setContent("anyContent");
    doc.setFields(toList(field));
    return doc;
  }

  @Test
  public void editDocumentErrorMessages() throws Exception {

    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(anyUser, "testDoc1");

    // problem with validating ApiDocument model (tags too long)
    String tooLongTags = StringUtils.leftPad("tag", 8001, '*');
    String json = "{ \"tags\": \"" + tooLongTags + "\" }";
    MvcResult result =
        this.mockMvc
            .perform(
                createBuilderForPut(
                        API_VERSION.ONE, apiKey, "/documents/{id}", anyUser, doc.getId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json))
            .andExpect(status().isBadRequest())
            .andReturn();
    Exception exception = result.getResolvedException();
    assertThat(exception.getMessage())
        .contains("Document tags cannot be longer than 8000 characters");

    // create a document and request edit lock
    EditStatus editStatus = recordMgr.requestRecordEdit(doc.getId(), anyUser, activeUsers);
    assertEquals(EditStatus.EDIT_MODE, editStatus);

    // api user shoudn't be able to update when anyone holds edit lock
    String newNameJSON = "{ \"name\": \"updatedName\"}";
    result =
        this.mockMvc
            .perform(
                createBuilderForPut(
                        API_VERSION.ONE, apiKey, "/documents/{id}", anyUser, doc.getId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(newNameJSON))
            .andExpect(status().isConflict())
            .andReturn();
    exception = result.getResolvedException();
    assertNotNull(exception);
    assertEquals(
        "Document " + doc.getId() + " is currently edited by " + anyUser.getUsername(),
        exception.getMessage());
  }

  @Tag("chemistry")
  @Test
  public void testInsertingChemistryFileViaAPI() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    EcatChemistryFile chemistryFile = addChemistryFileToGallery("Aminoglutethimide.mol", anyUser);
    // basic doc with field provided, but content pointing to unaccessible attachment
    String json =
        String.format(
            "{ \"fields\" : [ { \"content\": \"my attachment <fileId=%d>\" } ] }",
            chemistryFile.getId());
    MvcResult result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", anyUser, json))
            .andReturn();
    ApiDocument created = getFromJsonResponseBody(result, ApiDocument.class);
    assertNotNull(created.getId());
    assertThat(created.getFields()).hasSize(1);
    String actual = created.getFields().get(0).getContent();
    Document doc = Jsoup.parse(actual);
    Elements elements = doc.select("img.chem");
    assertThat(elements)
        .as("unexpected number of chem replacements, actual content: \n" + actual)
        .hasSize(1);
    assertTrue(elements.first().select("img.chem").hasAttr("data-chemfileid"));
  }

  @Test
  public void moveDocToSameFolderThrows422() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    StructuredDocument doc = createBasicDocumentInRootFolderWithText(anyUser, "anytext");
    Long rootId = getRootFolderForUser(anyUser).getId();

    // attempt to move from root to root
    MoveRequest moveReq = new MoveRequest();
    moveReq.setDocId(doc.getId());
    moveReq.setSourceFolderId(rootId);
    moveReq.setTargetFolderId(rootId);

    MvcResult result =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents/move", anyUser, moveReq))
            .andExpect(status().isUnprocessableEntity())
            .andReturn();

    Exception ex = result.getResolvedException();
    assertEquals("Source and target folder are the same. Id: " + rootId, ex.getMessage());
  }

  @Test
  public void moveDocFromOneSharedFolderToAnother() throws Exception {
    TestGroup group = createTestGroup(3, new TestGroupConfig(true));
    User sharer = group.getUserByPrefix("u1");
    User pi = group.getPi();

    logoutAndLoginAs(sharer);
    StructuredDocument toShare = createBasicDocumentInRootFolderWithText(sharer, "anytext");
    String sharerApiKey = createNewApiKeyForUser(sharer);

    Long communalGroupFolderId = group.getGroup().getCommunalGroupFolderId();

    ApiFolder subfolderA =
        createSharedSubfolder(sharer, sharerApiKey, communalGroupFolderId, "sharedA");
    ApiFolder subfolderB =
        createSharedSubfolder(sharer, sharerApiKey, communalGroupFolderId, "sharedB");

    shareDocumentToGroupFolder(sharer, sharerApiKey, group, toShare, subfolderA.getId(), "EDIT");

    assertGroupShareLocation(toShare.getId(), sharerApiKey, subfolderA.getId());

    logoutAndLoginAs(pi);
    String piApiKey = createNewApiKeyForUser(pi);

    MoveRequest moveReq = new MoveRequest();
    moveReq.setDocId(toShare.getId());
    moveReq.setSourceFolderId(subfolderA.getId());
    moveReq.setTargetFolderId(subfolderB.getId());

    this.mockMvc
        .perform(createBuilderForPostWithJSONBody(piApiKey, "/documents/move", pi, moveReq))
        .andExpect(status().isNoContent())
        .andReturn();

    assertGroupShareLocation(toShare.getId(), sharerApiKey, subfolderB.getId());
  }

  @Test
  public void moveDocAttemptFailsWithWhenNotAuthorised() throws Exception {
    TestGroup group = createTestGroup(3, new TestGroupConfig(true));
    User sharer = group.getUserByPrefix("u1");

    logoutAndLoginAs(sharer);
    StructuredDocument toShare = createBasicDocumentInRootFolderWithText(sharer, "anytext");
    String sharerApiKey = createNewApiKeyForUser(sharer);

    Long communalGroupFolderId = group.getGroup().getCommunalGroupFolderId();

    ApiFolder subfolderA =
        createSharedSubfolder(sharer, sharerApiKey, communalGroupFolderId, "sharedA");
    ApiFolder subfolderB =
        createSharedSubfolder(sharer, sharerApiKey, communalGroupFolderId, "sharedB");

    shareDocumentToGroupFolder(sharer, sharerApiKey, group, toShare, subfolderA.getId(), "EDIT");

    MoveRequest moveReq = new MoveRequest();
    moveReq.setDocId(toShare.getId());
    moveReq.setSourceFolderId(subfolderA.getId());
    moveReq.setTargetFolderId(subfolderB.getId());

    this.mockMvc
        .perform(createBuilderForPostWithJSONBody(sharerApiKey, "/documents/move", sharer, moveReq))
        .andExpect(status().isUnauthorized())
        .andReturn();

    assertGroupShareLocation(toShare.getId(), sharerApiKey, subfolderA.getId());
  }

  @Test
  public void moveNotebookFromOneSharedFolderToAnother() throws Exception {
    TestGroup group = createTestGroup(3, new TestGroupConfig(true));
    User sharer = group.getUserByPrefix("u1");
    User pi = group.getPi();

    // create a notebook owned by sharer
    logoutAndLoginAs(sharer);
    String sharerApiKey = createNewApiKeyForUser(sharer);
    Long sharerRootId = getRootFolderForUser(sharer).getId();
    Notebook notebook = createNotebookWithNEntries(sharerRootId, "anyNotebook", 1, sharer);

    Long communalGroupFolderId = group.getGroup().getCommunalGroupFolderId();

    ApiFolder subfolderA =
        createSharedSubfolder(sharer, sharerApiKey, communalGroupFolderId, "sharedA");
    ApiFolder subfolderB =
        createSharedSubfolder(sharer, sharerApiKey, communalGroupFolderId, "sharedB");

    // share the notebook to subfolder A with EDIT permission
    SharePost sharePost =
        SharePost.builder()
            .itemToShare(notebook.getId())
            .groupSharePostItem(
                GroupSharePostItem.builder()
                    .id(group.getGroup().getId())
                    .permission("EDIT")
                    .sharedFolderId(subfolderA.getId())
                    .build())
            .build();

    this.mockMvc
        .perform(createBuilderForPostWithJSONBody(sharerApiKey, "/share", sharer, sharePost))
        .andExpect(status().isCreated())
        .andReturn();

    assertGroupShareLocation(notebook.getId(), sharerApiKey, subfolderA.getId());

    // PI moves the notebook from subfolder A to subfolder B
    logoutAndLoginAs(pi);
    String piApiKey = createNewApiKeyForUser(pi);

    MoveRequest moveReq = new MoveRequest();
    moveReq.setDocId(notebook.getId());
    moveReq.setSourceFolderId(subfolderA.getId());
    moveReq.setTargetFolderId(subfolderB.getId());

    this.mockMvc
        .perform(createBuilderForPostWithJSONBody(piApiKey, "/documents/move", pi, moveReq))
        .andExpect(status().isNoContent())
        .andReturn();

    assertGroupShareLocation(notebook.getId(), sharerApiKey, subfolderB.getId());
  }

  @Test
  public void moveNotebookEntryFromOneNotebookToAnother() throws Exception {
    // create a user and log in
    User user = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(user);

    Long rootId = getRootFolderForUser(user).getId();

    // create 2 notebooks
    Notebook notebookA = createNotebookWithNEntries(rootId, "nbA", 0, user);
    Notebook notebookB = createNotebookWithNEntries(rootId, "nbB", 0, user);

    // create an entry in notebook A via API and capture its id
    ApiDocument newEntry = createDefaultOKBasicDocumentPost();
    newEntry.setParentFolderId(notebookA.getId());
    MvcResult createResult =
        this.mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", user, newEntry))
            .andExpect(status().isCreated())
            .andReturn();
    ApiDocument createdEntry = getFromJsonResponseBody(createResult, ApiDocument.class);

    // verify via API that parent is notebook A
    MvcResult beforeMove =
        this.mockMvc
            .perform(
                createBuilderForGet(
                    API_VERSION.ONE, apiKey, "/documents/{id}", user, createdEntry.getId()))
            .andExpect(status().isOk())
            .andReturn();
    ApiDocument beforeDoc = getFromJsonResponseBody(beforeMove, ApiDocument.class);
    assertEquals(notebookA.getId(), beforeDoc.getParentFolderId());

    // move entry from notebook A to notebook B
    MoveRequest moveReq = new MoveRequest();
    moveReq.setDocId(createdEntry.getId());
    moveReq.setSourceFolderId(notebookA.getId());
    moveReq.setTargetFolderId(notebookB.getId());

    this.mockMvc
        .perform(createBuilderForPostWithJSONBody(apiKey, "/documents/move", user, moveReq))
        .andExpect(status().isNoContent())
        .andReturn();

    // verify via API that parent is now notebook B
    MvcResult afterMove =
        this.mockMvc
            .perform(
                createBuilderForGet(
                    API_VERSION.ONE, apiKey, "/documents/{id}", user, createdEntry.getId()))
            .andExpect(status().isOk())
            .andReturn();
    ApiDocument afterDoc = getFromJsonResponseBody(afterMove, ApiDocument.class);
    assertEquals(notebookB.getId(), afterDoc.getParentFolderId());
  }

  private ApiFolder createSharedSubfolder(
      User user, String apiKey, Long parentFolderId, String name) throws Exception {
    ApiFolder folder = new ApiFolder();
    folder.setParentFolderId(parentFolderId);
    folder.setName(name);
    MvcResult result = this.mockMvc.perform(folderCreate(user, apiKey, folder)).andReturn();
    return getFromJsonResponseBody(result, ApiFolder.class);
  }

  private void shareDocumentToGroupFolder(
      User sharer,
      String apiKey,
      TestGroup group,
      StructuredDocument doc,
      Long sharedFolderId,
      String permission)
      throws Exception {
    SharePost sharePost =
        SharePost.builder()
            .itemToShare(doc.getId())
            .groupSharePostItem(
                GroupSharePostItem.builder()
                    .id(group.getGroup().getId())
                    .permission(permission)
                    .sharedFolderId(sharedFolderId)
                    .build())
            .build();

    this.mockMvc
        .perform(createBuilderForPostWithJSONBody(apiKey, "/share", sharer, sharePost))
        .andExpect(status().isCreated())
        .andReturn();
  }

  private void assertGroupShareLocation(Long docId, String apiKey, Long expectedParentId)
      throws Exception {
    MvcResult getSharesForDocResult =
        this.mockMvc
            .perform(get("/api/v1/share/document/" + docId).header("apiKey", apiKey))
            .andExpect(status().isOk())
            .andReturn();

    DocumentShares shares =
        new ObjectMapper()
            .readValue(
                getSharesForDocResult.getResponse().getContentAsString(), new TypeReference<>() {});

    DocumentShares.Share groupShare =
        shares.getDirectShares().stream()
            .filter(s -> s.getRecipientType().equals(DocumentShares.RecipientType.GROUP))
            .findFirst()
            .orElse(null);

    assertEquals(expectedParentId, groupShare.getParentId());
  }

  // ---- RSDEV-1966: all fields of an API write in one transaction ----

  private RecordingChemistryProvider recordingProvider;
  private final List<FileProperty> writtenPngs = new ArrayList<>();

  private static Object target(Object bean) {
    return AopTestUtils.getUltimateTargetObject(bean);
  }

  /**
   * Production's DocumentsApiController uses the servlet-context RecordApiManagerImpl, which no
   * transaction advice wraps (dispatcher-servlet.xml scans com.researchspace.api again; the
   * root-context advisors don't reach it). This test context hands the controller the advised
   * root-context bean instead, so the whole call would run in one outer transaction. Use the
   * unadvised target, as production does; {@link #restore} undoes it.
   */
  private void useProductionApiManagerWiring() {
    ReflectionTestUtils.setField(docApiCtrller, "recordApiMgr", target(recordApiManager));
  }

  /** Swaps in a recording provider and a recording file store; {@link #restore} undoes it. */
  private void useRecordingChemistry() {
    recordingProvider = new RecordingChemistryProvider();
    Object chemManager = target(rsChemElementManager);
    ReflectionTestUtils.setField(chemManager, "chemistryProvider", recordingProvider);
    ReflectionTestUtils.setField(
        target(apiChemElementPreparer), "chemistryProvider", recordingProvider);
    FileStore recordingStore =
        mock(
            FileStore.class,
            invocation -> {
              try {
                Object result = invocation.getMethod().invoke(fileStore, invocation.getArguments());
                if (invocation.getMethod().getName().equals("createAndSaveFileProperty")) {
                  writtenPngs.add((FileProperty) result);
                }
                return result;
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
    ReflectionTestUtils.setField(chemManager, "fileStore", recordingStore);
  }

  @AfterEach
  void restore() {
    ReflectionTestUtils.setField(docApiCtrller, "recordApiMgr", recordApiManager);
    if (recordingProvider != null) {
      Object chemManager = target(rsChemElementManager);
      ReflectionTestUtils.setField(chemManager, "chemistryProvider", chemistryProvider);
      ReflectionTestUtils.setField(chemManager, "fileStore", fileStore);
      ReflectionTestUtils.setField(
          target(apiChemElementPreparer), "chemistryProvider", chemistryProvider);
    }
    ReflectionTestUtils.setField(target(recordMgr), "tracker", tracker);
  }

  private EcatChemistryFile saveChemistryFile(User user) throws IOException {
    File chemFile = RSpaceTestUtils.getResource("Aminoglutethimide.mol");
    return mediaMgr.saveNewChemFile(
        chemFile.getName(), new FileInputStream(chemFile), user, null, null);
  }

  /** Saves an element for the file with its own PNG, through the file store. */
  private void saveElementWithPng(EcatChemistryFile file, Long parentId, User user)
      throws IOException {
    RSChemElement element =
        rsChemElementManager.save(
            RSChemElement.builder()
                .ecatChemFileId(file.getId())
                .parentId(parentId)
                .chemElements(parentId == null ? "gallery" : "linked")
                .chemElementsFormat(recordingProvider.defaultFormat())
                .build(),
            user);
    rsChemElementManager.saveChemImagePng(
        element, new ByteArrayInputStream(new byte[] {7, 7, 7}), user);
  }

  private EcatChemistryFile chemistryFileWithGalleryElement(User user) throws IOException {
    EcatChemistryFile file = saveChemistryFile(user);
    saveElementWithPng(file, null, user);
    return file;
  }

  private EcatChemistryFile chemistryFileWithLinkedElement(User user, long otherFieldId)
      throws IOException {
    EcatChemistryFile file = saveChemistryFile(user);
    saveElementWithPng(file, otherFieldId, user);
    return file;
  }

  private static Path pathOf(FileProperty fileProperty) {
    return Path.of(URI.create(fileProperty.getAbsolutePathUri().replace('\\', '/')));
  }

  private static List<Long> fieldIds(StructuredDocument doc) {
    return doc.getFields().stream().map(Field::getId).toList();
  }

  private String fieldsJson(List<Long> fieldIds, String... contents) throws Exception {
    List<Map<String, Object>> fields = new ArrayList<>();
    for (int i = 0; i < contents.length; i++) {
      Map<String, Object> field = new LinkedHashMap<>();
      field.put("id", fieldIds.get(i));
      field.put("content", contents[i]);
      fields.add(field);
    }
    return new ObjectMapper().writeValueAsString(Map.of("fields", fields));
  }

  private MvcResult putFields(String apiKey, User user, StructuredDocument doc, String... contents)
      throws Exception {
    return putFields(apiKey, user, doc.getId(), fieldIds(doc), contents);
  }

  private MvcResult putFields(
      String apiKey, User user, long docId, List<Long> fieldIds, String... contents)
      throws Exception {
    return mockMvc
        .perform(
            createBuilderForPut(API_VERSION.ONE, apiKey, "/documents/{id}", user, docId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(fieldsJson(fieldIds, contents)))
        .andReturn();
  }

  private StructuredDocument createDocumentWithTextFields(User user, int fieldCount) {
    RSForm form = new RSForm("fields" + fieldCount, "", user);
    form.setCurrent(true);
    for (int i = 0; i < fieldCount; i++) {
      TextFieldForm fieldForm = new TextFieldForm("text" + i);
      fieldForm.setColumnIndex(i);
      form.addFieldForm(fieldForm);
    }
    form.setPublishingState(FormState.PUBLISHED);
    form.getAccessControl().setWorldPermissionType(PermissionType.READ);
    form = formMgr.save(form, user);
    return recordMgr.createNewStructuredDocument(
        getRootFolderForUser(user).getId(), form.getId(), user);
  }

  @Test
  public void apiPrepareCallsProviderWithNoTransaction() throws Exception {
    User user = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(user);
    useProductionApiManagerWiring();
    useRecordingChemistry();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text");
    StructuredDocument other = createBasicDocumentInRootFolderWithText(user, "other");
    EcatChemistryFile gallery = chemistryFileWithGalleryElement(user);
    EcatChemistryFile linked =
        chemistryFileWithLinkedElement(user, other.getFields().get(0).getId());
    EcatChemistryFile fresh = saveChemistryFile(user);
    Map<EcatChemistryFile, List<String>> expectedCalls = new LinkedHashMap<>();
    expectedCalls.put(gallery, List.of());
    expectedCalls.put(linked, List.of("convertToDefaultFormat"));
    expectedCalls.put(fresh, List.of("convertToDefaultFormat", "exportToImage", "convert"));
    Thread requestThread = Thread.currentThread();

    for (Map.Entry<EcatChemistryFile, List<String>> expected : expectedCalls.entrySet()) {
      recordingProvider.clear();
      // one marker, so the one-element parallel stream prepares on the request thread
      MvcResult result =
          putFields(apiKey, user, doc, "chem <fileId=" + expected.getKey().getId() + ">");

      assertEquals(
          200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
      List<Call> calls = recordingProvider.conversionCalls();
      assertEquals(expected.getValue(), calls.stream().map(Call::method).toList());
      for (Call call : calls) {
        assertSame(requestThread, call.thread(), call.method());
        assertFalse(call.inTransaction(), call.method());
      }
    }
  }

  /** Persisted state of a document's fields that a rejected PUT must leave unchanged. */
  private Map<String, Object> fieldWriteState(StructuredDocument doc) {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    long fieldId = doc.getFields().get(0).getId();
    Map<String, Object> state = new LinkedHashMap<>();
    state.put(
        "content",
        jdbc.queryForObject("select rtfData from Field where id = ?", String.class, fieldId));
    state.put(
        "attachments",
        jdbc.queryForList(
            "select mediafile_id from FieldAttachment where field_id = ? and deleted = 0 order by"
                + " mediafile_id",
            Long.class,
            fieldId));
    state.put(
        "chemElements",
        jdbc.queryForObject(
            "select count(*) from RSChemElement where parentId = ?", Long.class, fieldId));
    state.put(
        "chemImages",
        jdbc.queryForObject(
            "select count(*) from FileProperty where relPath like '%chemImages%'", Long.class));
    state.put(
        "history",
        jdbc.queryForObject(
            "select count(*) from StructuredDocument_AUD where id = ?", Long.class, doc.getId()));
    return state;
  }

  @Test
  public void rejectedPutWithChemistryLeavesNoWrites() throws Exception {
    User user = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(user);
    useProductionApiManagerWiring();
    useRecordingChemistry();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "original");
    StructuredDocument other = createBasicDocumentInRootFolderWithText(user, "other");
    EcatChemistryFile gallery = chemistryFileWithGalleryElement(user);
    EcatChemistryFile linked =
        chemistryFileWithLinkedElement(user, other.getFields().get(0).getId());
    EcatChemistryFile fresh = saveChemistryFile(user);
    Map<Path, byte[]> sourcePngs = new LinkedHashMap<>();
    for (FileProperty source : writtenPngs) {
      sourcePngs.put(pathOf(source), Files.readAllBytes(pathOf(source)));
    }
    String content =
        String.format(
            "chem <fileId=%d> <fileId=%d> <fileId=%d>",
            gallery.getId(), linked.getId(), fresh.getId());
    Map<String, Object> before = fieldWriteState(doc);

    // early: the lock check at the start of the field transaction fails;
    // late: it passes and the second check, when the document is saved, fails
    for (boolean lateOnly : new boolean[] {false, true}) {
      RecordEditorTracker lockSpy = spy(tracker);
      if (lateOnly) {
        doReturn(Optional.empty())
            .doReturn(Optional.of("someoneElse"))
            .when(lockSpy)
            .isEditing(any());
      } else {
        doReturn(Optional.of("someoneElse")).when(lockSpy).isEditing(any());
      }
      ReflectionTestUtils.setField(target(recordMgr), "tracker", lockSpy);
      writtenPngs.clear();
      recordingProvider.clear();

      MvcResult result = putFields(apiKey, user, doc, content);

      assertEquals(409, result.getResponse().getStatus(), "late only: " + lateOnly);
      assertEquals(before, fieldWriteState(doc), "late only: " + lateOnly);
      // nothing reaches the chemical search index for the rolled-back elements
      assertEquals(List.of(), recordingProvider.indexWrites(), "late only: " + lateOnly);
      if (lateOnly) {
        // the new conversion's PNG was written and then deleted on rollback
        assertEquals(1, writtenPngs.size());
        assertFalse(Files.exists(pathOf(writtenPngs.get(0))));
      } else {
        // the first lock check fails before any chemistry is persisted
        assertTrue(writtenPngs.isEmpty());
      }
      // the gallery and copied elements' shared PNGs are untouched
      for (Map.Entry<Path, byte[]> source : sourcePngs.entrySet()) {
        assertArrayEquals(source.getValue(), Files.readAllBytes(source.getKey()));
      }
    }
  }

  /** True when another connection sees the element attached to the field, i.e. committed. */
  private boolean committedOnField(long elementId, long fieldId) {
    try (Connection connection = dataSource.getConnection();
        PreparedStatement query =
            connection.prepareStatement(
                "select count(*) from RSChemElement where id = ? and parentId = ?")) {
      query.setLong(1, elementId);
      query.setLong(2, fieldId);
      try (ResultSet rows = query.executeQuery()) {
        return rows.next() && rows.getLong(1) == 1;
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  public void successfulPutIndexesChemElementsAfterCommit() throws Exception {
    User user = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(user);
    useProductionApiManagerWiring();
    useRecordingChemistry();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "original");
    StructuredDocument other = createBasicDocumentInRootFolderWithText(user, "other");
    EcatChemistryFile gallery = chemistryFileWithGalleryElement(user);
    EcatChemistryFile linked =
        chemistryFileWithLinkedElement(user, other.getFields().get(0).getId());
    EcatChemistryFile fresh = saveChemistryFile(user);
    long fieldId = doc.getFields().get(0).getId();
    recordingProvider.clear();
    recordingProvider.setCommittedCheck(elementId -> committedOnField(elementId, fieldId));

    MvcResult result =
        putFields(
            apiKey,
            user,
            doc,
            String.format(
                "chem <fileId=%d> <fileId=%d> <fileId=%d>",
                gallery.getId(), linked.getId(), fresh.getId()));

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    List<Long> fieldElementIds =
        new JdbcTemplate(dataSource)
            .queryForList(
                "select id from RSChemElement where parentId = ? order by id", Long.class, fieldId);
    assertEquals(3, fieldElementIds.size());
    // each element of the field is indexed once, after the field transaction committed it
    assertEquals(
        fieldElementIds.stream().map(id -> new IndexWrite(id, true)).toList(),
        recordingProvider.indexWrites().stream()
            .sorted(Comparator.comparing(IndexWrite::elementId))
            .toList());
  }

  @Test
  public void twoFieldsReferencingOneFileMatchMainWithNoConversionInTheTransaction()
      throws Exception {
    User user = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(user);
    useProductionApiManagerWiring();
    useRecordingChemistry();
    EcatChemistryFile gallery = chemistryFileWithGalleryElement(user);
    EcatChemistryFile fresh = saveChemistryFile(user);
    // each file is prepared once; the second field's copy is converted before the transaction
    Map<EcatChemistryFile, List<String>> expectedCalls = new LinkedHashMap<>();
    expectedCalls.put(gallery, List.of("convertToDefaultFormat"));
    expectedCalls.put(
        fresh,
        List.of("convertToDefaultFormat", "exportToImage", "convert", "convertToDefaultFormat"));
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);

    for (Map.Entry<EcatChemistryFile, List<String>> expected : expectedCalls.entrySet()) {
      EcatChemistryFile file = expected.getKey();
      StructuredDocument doc = createDocumentWithTextFields(user, 2);
      String marker = "chem <fileId=" + file.getId() + ">";
      recordingProvider.clear();
      int pngsBefore = writtenPngs.size();

      MvcResult result = putFields(apiKey, user, doc, marker, marker);

      assertEquals(
          200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
      List<Call> calls = recordingProvider.conversionCalls();
      assertEquals(expected.getValue(), calls.stream().map(Call::method).toList(), file.getName());
      for (Call call : calls) {
        assertFalse(call.inTransaction(), call.method());
      }
      List<Map<String, Object>> elements =
          jdbc.queryForList(
              "select parentId, imageFileProperty_id from RSChemElement where ecatChemFileId = ?"
                  + " order by id",
              file.getId());
      // recorded on main: field 1 gets the gallery or a new element, field 2 a copy sharing its PNG
      assertEquals(2, elements.size());
      assertEquals(
          List.of(doc.getFields().get(0).getId(), doc.getFields().get(1).getId()),
          elements.stream().map(row -> ((Number) row.get("parentId")).longValue()).toList());
      assertEquals(
          elements.get(0).get("imageFileProperty_id"), elements.get(1).get("imageFileProperty_id"));
      int newPngs = file == fresh ? 1 : 0;
      assertEquals(pngsBefore + newPngs, writtenPngs.size());
      if (newPngs == 1) {
        assertTrue(Files.exists(pathOf(writtenPngs.get(writtenPngs.size() - 1))));
      }
    }
  }

  /** Audit rows written by one API call, split into the document and its fields vs the rest. */
  private Map<String, Long> auditRowsSince(long revision, long docId, List<Long> fieldIds) {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    String fieldIdList = StringUtils.join(fieldIds, ",");
    Map<String, Long> rows = new LinkedHashMap<>();
    rows.put(
        "document",
        jdbc.queryForObject(
            "select count(*) from StructuredDocument_AUD where REV > ? and id = ?",
            Long.class,
            revision,
            docId));
    rows.put(
        "tempRecords",
        jdbc.queryForObject(
            "select count(*) from StructuredDocument_AUD where REV > ? and temporaryDoc = 1",
            Long.class,
            revision));
    rows.put(
        "fields",
        jdbc.queryForObject(
            "select count(*) from Field_AUD where REV > ? and id in (" + fieldIdList + ")",
            Long.class,
            revision));
    rows.put(
        "tempFields",
        jdbc.queryForObject(
            "select count(*) from Field_AUD where REV > ? and id not in (" + fieldIdList + ")",
            Long.class,
            revision));
    return rows;
  }

  private long maxRevision() {
    return new JdbcTemplate(dataSource)
        .queryForObject("select coalesce(max(REV), 0) from REVINFO", Long.class);
  }

  @Test
  public void apiCreateAndUpdateRevisionHistory() throws Exception {
    User user = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(user);
    useProductionApiManagerWiring();
    StructuredDocument template = createDocumentWithTextFields(user, 3);
    List<String> published = new ArrayList<>();
    List<Map<String, Long>> auditRows = new ArrayList<>();

    long revision = maxRevision();
    String post =
        String.format(
            "{\"name\":\"history\",\"form\":{\"id\":%d},"
                + "\"fields\":[{\"content\":\"a1\"},{\"content\":\"b1\"},{\"content\":\"c1\"}]}",
            template.getForm().getId());
    MvcResult created =
        mockMvc
            .perform(createBuilderForPostWithJSONBody(apiKey, "/documents", user, post))
            .andExpect(status().isCreated())
            .andReturn();
    ApiDocument createdDoc = getFromJsonResponseBody(created, ApiDocument.class);
    long docId = createdDoc.getId();
    List<Long> fieldIds = createdDoc.getFields().stream().map(field -> field.getId()).toList();
    auditRows.add(auditRowsSince(revision, docId, fieldIds));
    published.add(publishedState(docId));

    revision = maxRevision();
    assertEquals(
        200, putFields(apiKey, user, docId, fieldIds, "a2", "b2", "c2").getResponse().getStatus());
    auditRows.add(auditRowsSince(revision, docId, fieldIds));
    published.add(publishedState(docId));

    revision = maxRevision();
    assertEquals(200, putFields(apiKey, user, docId, fieldIds, "a3").getResponse().getStatus());
    auditRows.add(auditRowsSince(revision, docId, fieldIds));
    published.add(publishedState(docId));

    // (a) published versions: the same as main, recorded there first
    assertEquals(List.of("2:[a1, b1, c1]", "3:[a2, b2, c2]", "4:[a3, b2, c2]"), published);
    // and each one read back through the revision history after the final PUT
    assertEquals(
        List.of("2:[a1, b1, c1]", "3:[a2, b2, c2]", "4:[a3, b2, c2]"),
        List.of(historicalState(docId, 2), historicalState(docId, 3), historicalState(docId, 4)));
    // (b) intermediate audit rows per call, recorded on main first: main audits no temp record
    // or temp field revision, so none may disappear and the rows must match exactly
    assertEquals(
        List.of(auditRowMap(2, 0, 6, 0), auditRowMap(1, 0, 3, 0), auditRowMap(1, 0, 1, 0)),
        auditRows);
  }

  private static Map<String, Long> auditRowMap(
      long document, long tempRecords, long fields, long tempFields) {
    Map<String, Long> rows = new LinkedHashMap<>();
    rows.put("document", document);
    rows.put("tempRecords", tempRecords);
    rows.put("fields", fields);
    rows.put("tempFields", tempFields);
    return rows;
  }

  private String historicalState(long docId, int userVersion) throws Exception {
    return doInTransaction(
        () -> {
          StructuredDocument current = recordMgr.get(docId).asStrucDoc();
          StructuredDocument version =
              auditManager
                  .getDocumentRevisionOrVersion(current, null, userVersion)
                  .getRecordAsDocument();
          return version.getUserVersion().getVersion()
              + ":"
              + version.getFields().stream().map(Field::getFieldData).toList();
        });
  }

  private String publishedState(long docId) throws Exception {
    return doInTransaction(
        () -> {
          StructuredDocument doc = recordMgr.get(docId).asStrucDoc();
          return doc.getUserVersion().getVersion()
              + ":"
              + doc.getFields().stream().map(Field::getFieldData).toList();
        });
  }
}
