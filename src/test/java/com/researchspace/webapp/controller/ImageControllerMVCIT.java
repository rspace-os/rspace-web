package com.researchspace.webapp.controller;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.Constants;
import com.researchspace.dao.EcatImageAnnotationDao;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatImageAnnotation;
import com.researchspace.model.FieldAttachment;
import com.researchspace.model.Group;
import com.researchspace.model.ImageBlob;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.AuditManager;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@TestPropertySource(
    properties = {"sample.png=src/test/resources/TestResources/GalleryThumbnail54x76.png"})
public class ImageControllerMVCIT extends MVCTestBase {

  private User testUser, other;
  private @Autowired EcatImageAnnotationDao imageAnnotationDao;
  private @Autowired AuditManager auditManager;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    final int n = 10;
    testUser = createAndSaveUser(getRandomName(n));
    other = createAndSaveUser(getRandomName(n));
    initUsers(testUser, other);
    logoutAndLoginAs(testUser);
  }

  @AfterEach
  public void tearDown() throws Exception {
    unpublishRecordsPublishedByThisTest();
    super.tearDown();
    RSpaceTestUtils.logout();
  }

  private record PublishedRecord(Long recordId, User publisher) {}

  private final List<PublishedRecord> publishedRecords = new ArrayList<>();

  private void publishAndRegisterForCleanup(User publisher, Long recordId) {
    publishDocumentForUser(publisher, recordId);
    publishedRecords.add(new PublishedRecord(recordId, publisher));
  }

  private void unpublishRecordsPublishedByThisTest() {
    for (PublishedRecord published : publishedRecords) {
      for (RecordGroupSharing share : sharingMgr.getRecordSharingInfo(published.recordId)) {
        unPublishDocumentForUser(published.publisher, share.getId());
      }
    }
    publishedRecords.clear();
  }

  @Test
  public void saveLoadImage() throws Exception {
    // Load the initial dimensions of our image
    Image testImage = null;
    try (InputStream imageInputStream = getTestResourceFileStream("Picture1.png")) {
      testImage = ImageIO.read(imageInputStream);
    }

    int testImageWidth = testImage.getWidth(null);
    MockMultipartFile mf = getTestImage();
    MvcResult result =
        mockMvc
            .perform(
                multipart("/gallery/ajax/uploadFile")
                    .file(mf)
                    .principal(new MockPrincipal(testUser.getUsername())))
            .andExpect(status().isOk())
            .andReturn();

    Map<String, Object> json = parseJSONObjectFromResponseStream(result);
    assertNotNull(json.get("data"));
    Map<String, Object> data = (Map<String, Object>) json.get("data");
    Integer id = (Integer) data.get("id");
    assertNotNull(id);

    // Now retrieve using parsed id:
    // simulate parent id not being a field id, i.e., it's jsut an image in
    // the gallery
    assertNotNull(
        mockMvc
            .perform(
                get("/image/getImage/{id}/{unused}", "1234-" + id, "1234")
                    .principal(new MockPrincipal(testUser.getUsername())))
            .andReturn()
            .getResponse()
            .getContentAsByteArray());

    // Calling without fullImage parameter should return working copy since
    // Picture1.png's width exceeds our maximum of 644 pixels
    byte[] workingCopyBytes =
        mockMvc
            .perform(
                get("/image/getImage/{id}/{unused}", "1234-" + id, "1234")
                    .principal(new MockPrincipal(testUser.getUsername())))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    Image workingCopy = getImageFromBytes(workingCopyBytes);

    assertEquals(EcatImage.MAX_PAGE_DISPLAY_WIDTH, workingCopy.getWidth(null));

    // Calling with fullImage parameter=true should return working copy as
    // well
    workingCopyBytes =
        mockMvc
            .perform(
                get("/image/getImage/{id}/{unused}?fullImage=false", "1234-" + id, "1234")
                    .principal(new MockPrincipal(testUser.getUsername())))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    workingCopy = getImageFromBytes(workingCopyBytes);

    assertEquals(EcatImage.MAX_PAGE_DISPLAY_WIDTH, workingCopy.getWidth(null));

    // Calling with fullImage parameter=true should return our full image
    // equal to when we loaded it from the test resource folder directly
    byte[] fullImageBytes =
        mockMvc
            .perform(
                get("/image/getImage/{id}/{unused}?fullImage=true", "1234-" + id, "1234")
                    .principal(new MockPrincipal(testUser.getUsername())))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    Image fullImage = getImageFromBytes(fullImageBytes);

    assertEquals(testImageWidth, fullImage.getWidth(null));

    // now check that exception thrown if id does not match correct format
    assertTrue(
        mockMvc
                .perform(
                    get("/image/getImage/{id}/{unused}?fullImage=true", "WRONGIDSYNTAX", "1234")
                        .principal(new MockPrincipal(testUser.getUsername())))
                .andReturn()
                .getResolvedException()
            instanceof IllegalArgumentException);
  }

  private BufferedImage getImageFromBytes(byte[] fullImageBytes) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(fullImageBytes));
  }

  private MockMultipartFile getTestImage() throws IOException, FileNotFoundException {
    MockMultipartFile mf =
        new MockMultipartFile(
            "xfile", "image.png", "png", getTestResourceFileStream("Picture1.png"));
    return mf;
  }

  @Test
  public void getUploadedImageInfo() throws Exception {
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(testUser, "any");
    final Field fld = doc.getFields().get(0);
    EcatImage image = addImageToField(fld, testUser);

    MvcResult response =
        mockMvc
            .perform(
                get("/image/ajax/imageInfo?ids[]=" + image.getId())
                    .principal(new MockPrincipal(testUser.getUsername())))
            .andExpect(status().is2xxSuccessful())
            .andReturn();

    List<Map> imageInfoList = getFromJsonResponseBody(response, List.class);
    assertNotNull(imageInfoList);
    assertThat(imageInfoList).hasSize(1);

    Map imageInfo = imageInfoList.get(0);
    assertEquals(image.getId() + "", imageInfo.get("id") + "");
    assertThat(imageInfo).containsEntry("width", image.getWidth());
    assertThat(imageInfo).containsEntry("height", image.getHeight());
    assertThat(imageInfo).containsEntry("name", image.getName());
    assertThat(imageInfo).containsEntry("description", image.getDescription());
  }

  @Test
  public void galleryListsSharedDocumentAfterImageIsAnnotatedBetweenAutosaves() throws Exception {
    Group group = createGroupForUsersWithDefaultPi(testUser, other);
    logoutAndLoginAs(testUser);
    StructuredDocument document = createBasicDocumentInRootFolderWithText(testUser, "");
    Field field = document.getFields().get(0);
    EcatImage source = addImageToGallery(testUser);
    doAutosaveMVC(
        field, richTextUpdater.generateRawImageElement(source, field.getId().toString()), testUser);

    EcatImageAnnotation annotation = importImageAnnotation(source, field);
    String annotatedImage =
        richTextUpdater.generateAnnotatedImageElement(annotation, field.getId().toString());
    doAutosaveAndSaveMVC(field, annotatedImage, testUser);
    shareRecordWithGroup(testUser, group, document);

    mockMvc
        .perform(
            get("/workspace/getRecordInformation")
                .param("recordId", source.getId().toString())
                .principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value(source.getName()));
    mockMvc
        .perform(
            get("/gallery/ajax/getLinkedDocuments/{mediaId}", source.getId())
                .principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.data[0].id").value(document.getId().intValue()));

    List<FieldAttachment> sourceLinks =
        fieldMgr.getFieldAttachments(field.getId()).stream()
            .filter(link -> source.getId().equals(link.getMediaFile().getId()))
            .toList();
    assertEquals(1, sourceLinks.size());
    assertFalse(sourceLinks.get(0).isDeleted());

    logoutAndLoginAs(other);
    mockMvc
        .perform(getAnnotatedImageURL(annotation).principal(new MockPrincipal(other.getUsername())))
        .andExpect(status().isOk())
        .andExpect(result -> assertNull(result.getResolvedException()));
  }

  @Test
  public void annotatingOneImageWhileRemovingAnotherUnlinksOnlyTheRemovedImage() throws Exception {
    logoutAndLoginAs(testUser);
    StructuredDocument document = createBasicDocumentInRootFolderWithText(testUser, "");
    Field field = document.getFields().get(0);
    String fieldId = field.getId().toString();
    EcatImage annotated = addImageToGallery(testUser);
    EcatImage removed = addImageToGallery(testUser);
    doAutosaveAndSaveMVC(
        field,
        richTextUpdater.generateRawImageElement(annotated, fieldId)
            + richTextUpdater.generateRawImageElement(removed, fieldId),
        testUser);

    EcatImageAnnotation annotation = importImageAnnotation(annotated, field);
    doAutosaveMVC(
        field, richTextUpdater.generateAnnotatedImageElement(annotation, fieldId), testUser);

    mockMvc
        .perform(
            get("/gallery/ajax/getLinkedDocuments/{mediaId}", annotated.getId())
                .principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.data[0].id").value(document.getId().intValue()));
    mockMvc
        .perform(
            get("/gallery/ajax/getLinkedDocuments/{mediaId}", removed.getId())
                .principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(0));

    // the removed image was in the saved field, so its link is kept for revision history
    List<FieldAttachment> links = fieldMgr.getFieldAttachments(field.getId());
    assertFalse(linkTo(links, annotated).isDeleted());
    assertTrue(linkTo(links, removed).isDeleted());
  }

  private FieldAttachment linkTo(List<FieldAttachment> links, EcatImage image) {
    List<FieldAttachment> matching =
        links.stream().filter(link -> image.getId().equals(link.getMediaFile().getId())).toList();
    assertEquals(1, matching.size());
    return matching.get(0);
  }

  @Test
  public void loadRevisionAfterCancelRSPAC_939() throws Exception {
    // follow steps of this bug report and check revision can be retrieved
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(testUser, "any");
    final Field field = doc.getFields().get(0);
    // create 1st annotation, autosave and do real save
    EcatImage img = addImageToGallery(testUser);

    EcatImageAnnotation ann = importImageAnnotation(img, field);
    String annotationLink = richTextUpdater.generateAnnotatedImageElement(ann, field.getId() + "");
    doAutosaveAndSaveMVC(field, annotationLink, testUser);

    // create 2nd annotation, autosave and cancel
    EcatImage img2 = addImageToGallery(testUser);
    EcatImageAnnotation an2 = importImageAnnotation(img2, field);
    annotationLink = richTextUpdater.generateAnnotatedImageElement(an2, field.getId() + "");
    String currContent = fieldMgr.get(field.getId(), testUser).get().getFieldData();
    doAutosaveAndCancelMVC(field, currContent + " " + annotationLink, testUser);

    String revisionNumber = getRevisionNumberofAnnotation(field);
    mockMvc
        .perform(
            getAnnotatedImageURL(ann)
                .param("revision", revisionNumber)
                .principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().isOk())
        .andExpect(result -> assertNull(result.getResolvedException()));
  }

  @Test
  public void annotatedImageAtRevisionBeforeAnnotationExistedShowsGalleryImage() throws Exception {
    Field field = createBasicDocumentInRootFolderWithText(testUser, "any").getFields().get(0);
    EcatImage image = addImageToGallery(testUser);
    EcatImageAnnotation annotation = importImageAnnotation(image, field);
    String beforeAnnotation = revisionBeforeCreation(annotation);

    Field unannotatedField =
        createBasicDocumentInRootFolderWithText(testUser, "any").getFields().get(0);
    byte[] galleryImage =
        fetchBytes(
            get(
                "/image/getImage/{id}/{unused}",
                unannotatedField.getId() + "-" + image.getId(),
                "1"));
    assertThat(galleryImage).isNotEmpty();
    assertArrayEquals(
        galleryImage,
        fetchBytes(getAnnotatedImageURL(annotation).param("revision", beforeAnnotation)));
    assertArrayEquals(
        galleryImage,
        fetchBytes(getImageURL(field, annotation).param("revision", beforeAnnotation)));
  }

  @Test
  public void sketchAtRevisionBeforeSketchExistedShowsCurrentSketch() throws Exception {
    Field field = createBasicDocumentInRootFolderWithText(testUser, "any").getFields().get(0);
    EcatImageAnnotation sketch = addSketchToField(field, testUser);
    assertArrayEquals(
        doInTransaction(() -> imageAnnotationDao.get(sketch.getId()).getData()),
        fetchBytes(
            getSketchURL(sketch.getId().intValue())
                .param("revision", revisionBeforeCreation(sketch))));
  }

  private String revisionBeforeCreation(EcatImageAnnotation annotation) {
    int created =
        auditManager.getRevisionsForEntity(EcatImageAnnotation.class, annotation.getId()).stream()
            .mapToInt(revision -> revision.getRevision().intValue())
            .min()
            .getAsInt();
    // Envers revision numbers are global and increasing, so the one before an entity's first
    // revision predates it
    return (created - 1) + "";
  }

  private byte[] fetchBytes(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(request.principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().is2xxSuccessful())
        .andReturn()
        .getResponse()
        .getContentAsByteArray();
  }

  private String getRevisionNumberofAnnotation(final Field fld) {
    String currContent;
    currContent = fieldMgr.get(fld.getId(), testUser).get().getFieldData();
    Pattern revision = Pattern.compile("revision=(\\d+)");
    Matcher m = revision.matcher(currContent);
    assertTrue(m.find());
    String revisionNumber = m.group(1);
    return revisionNumber;
  }

  @Test
  public void loadAnnotatedImage() throws Exception {

    StructuredDocument doc = createBasicDocumentInRootFolderWithText(testUser, "any");
    final Field fld = doc.getFields().get(0);
    EcatImageAnnotation ann = addImageAnnotationToField(fld, testUser);

    // check getting annotated image through getImage url (used before 1.28)
    byte[] dataOldUrl =
        mockMvc
            .perform(getImageURL(fld, ann).principal(new MockPrincipal(testUser.getUsername())))
            .andExpect(status().is2xxSuccessful())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    // check getting annotated image through getAnnotation url (used from 1.29)
    byte[] dataNewUrl =
        mockMvc
            .perform(getAnnotatedImageURL(ann).principal(new MockPrincipal(testUser.getUsername())))
            .andExpect(status().is2xxSuccessful())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    assertThat(dataNewUrl).containsExactly(dataOldUrl);
    Image fullImage = getImageFromBytes(dataNewUrl);

    // expected width of annotated image, asserts that it was created OK
    assertEquals(171, fullImage.getWidth(null));

    logoutAndLoginAs(other);
    MvcResult result =
        mockMvc
            .perform(getImageURL(fld, ann).principal(new MockPrincipal(other.getUsername())))
            .andReturn();
    assertAuthorizationException(result);
  }

  MockHttpServletRequestBuilder getImageURL(Field fld, EcatImageAnnotation ann) {
    return get("/image/getImage/{id}/{unused}", fld.getId() + "-" + ann.getImageId(), "1234");
  }

  MockHttpServletRequestBuilder getAnnotatedImageURL(EcatImageAnnotation ann) {
    return get("/image/getAnnotation/{id}/{unused}", ann.getId(), "1234");
  }

  MockHttpServletRequestBuilder getSketchURL(Integer id) {
    return get("/image/getImageSketch/{id}/{unused}", id, "1234");
  }

  @Test
  public void testGetAlreadySetThumbnail() throws Exception {
    byte[] b = testThumbnail(false);
    assertTrue(b.length > 0, "byte array was " + b.length);
  }

  @Test
  public void testGeneratedThumbnail() throws Exception {
    byte[] b = testThumbnail(true);
    assertTrue(b.length > 0, "byte array was " + b.length);
  }

  @Test
  public void testGeneratedThumbnailFromPDF() throws Exception {
    StructuredDocument dpc = createBasicDocumentInRootFolderWithText(testUser, "any");
    EcatDocumentFile docFile =
        addAttachmentDocumentToField(RSpaceTestUtils.getAnyPdf(), dpc.getFields().get(0), testUser);
    MvcResult res = doGetThumbnail(docFile, testUser);
    byte[] b = res.getResponse().getContentAsByteArray();
    assertEquals(HttpStatus.OK.value(), res.getResponse().getStatus());
    assertTrue(b.length > 0, "byte array was " + b.length);
  }

  @Test
  public void testGetUnsupportedThumbnailReturnsDefault() throws Exception {
    logoutAndLoginAs(testUser);
    EcatDocumentFile doc = TestFactory.createEcatDocument(null, testUser);
    // excel currently not supported, so should default icon not a 404
    doc.setName("document.xls");
    doc.setContentType("application/msexcel");
    doc.setOwner(piUser);
    folderMgr.addChild(getRootFolderForUser(testUser).getId(), doc, testUser);
    MvcResult res = doGetThumbnail(doc, testUser);
    assertEquals(HttpStatus.OK.value(), res.getResponse().getStatus());
  }

  private MvcResult doGetThumbnail(EcatDocumentFile doc, User user) throws Exception {
    MvcResult res =
        mockMvc
            .perform(
                get("/image/docThumbnail/{id}/0", doc.getId())
                    .principal(new MockPrincipal(user.getUsername())))
            .andReturn();
    return res;
  }

  private byte[] testThumbnail(boolean isGenerated) throws Exception {
    logoutAndLoginAs(testUser);
    EcatDocumentFile doc = TestFactory.createEcatDocument(null, testUser);
    doc.setOwner(piUser);
    if (isGenerated) {
      InputStream is = RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("tester.png");
      byte[] data = IOUtils.toByteArray(is);
      doc.setThumbNail(new ImageBlob(data));
    }
    folderMgr.addChild(getRootFolderForUser(testUser).getId(), doc, testUser);
    MvcResult res = doGetThumbnail(doc, testUser);
    assertNull(res.getResolvedException(), "exception thrown :" + res.getResolvedException());
    byte[] b = res.getResponse().getContentAsByteArray();
    return b;
  }

  @Test
  public void loadSketch() throws Exception {
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(testUser, "any");
    EcatImageAnnotation sketch = addSketchToField(doc.getFields().get(0), testUser);
    mockMvc
        .perform(
            getSketchURL(sketch.getId().intValue())
                .principal(new MockPrincipal(testUser.getUsername())))
        .andExpect(status().isOk())
        .andExpect(result -> assertNull(result.getResolvedException()));

    logoutAndLoginAs(other);
    MvcResult result =
        mockMvc
            .perform(
                getSketchURL(sketch.getId().intValue())
                    .principal(new MockPrincipal(other.getUsername())))
            .andReturn();
    assertAuthorizationException(result);
  }

  /** A plain user can't publish; a group member can. */
  private User createPublisher() throws Exception {
    return setUpGroupCreateDocumentAndUserWithUserHavingRole(
            "publisher", Constants.USER_ROLE, false, 1)
        .user;
  }

  private EcatImageAnnotation createPublishedDocumentWithSketch() throws Exception {
    User owner = createPublisher();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(owner, "any");
    EcatImageAnnotation sketch = addSketchToField(doc.getFields().get(0), owner);
    publishAndRegisterForCleanup(owner, doc.getId());
    return sketch;
  }

  @Test
  public void otherUserCanViewPublishedSketch() throws Exception {
    EcatImageAnnotation sketch = createPublishedDocumentWithSketch();
    logoutAndLoginAs(other);

    mockMvc
        .perform(getSketchURL(sketch.getId().intValue()))
        .andExpect(status().isOk())
        .andExpect(result -> assertNull(result.getResolvedException()));
  }

  @Test
  public void guestCanViewPublishedSketch() throws Exception {
    setPublishing(HierarchicalPermission.ALLOWED);
    EcatImageAnnotation sketch = createPublishedDocumentWithSketch();
    logoutCurrentUser();
    PublicDocumentsUtilities.loginAnonymousUser();

    mockMvc
        .perform(get("/public/publicView/image/getImageSketch/{id}/{unused}", sketch.getId(), "1"))
        .andExpect(status().isOk())
        .andExpect(result -> assertNull(result.getResolvedException()));
  }
}
