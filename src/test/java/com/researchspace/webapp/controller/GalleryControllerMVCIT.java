package com.researchspace.webapp.controller;

import static com.researchspace.core.util.MediaUtils.CHEMISTRY_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.DOCUMENT_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.IMAGES_MEDIA_FLDER_NAME;
import static com.researchspace.testutils.RSpaceTestUtils.getAnyPdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.Constants;
import com.researchspace.core.util.MediaUtils;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.dtos.GalleryFilterCriteria;
import com.researchspace.model.field.Field;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.record.Snippet;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.CompositeRecordOperationResult;
import com.researchspace.search.impl.FileIndexSearcher;
import com.researchspace.search.impl.FileIndexer;
import com.researchspace.search.impl.LuceneSearchStrategy;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.EcatChemistryFileManager;
import com.researchspace.service.IntegrationsHandler;
import com.researchspace.service.RecordManager;
import com.researchspace.service.SystemPropertyManager;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.chemistry.ChemistryClient;
import com.researchspace.testutils.RSpaceTestUtils;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.apache.http.entity.ContentType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.ui.ModelMap;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@TestPropertySource(properties = "chemistry.provider=indigo")
public class GalleryControllerMVCIT extends MVCTestBase {

  private @Autowired GalleryController galleryController;
  private @Autowired BaseRecordManager baseRecordMgr;
  private @Autowired EcatChemistryFileManager chemistryFileManager;
  private @Autowired RecordManager recordManager;
  private @Autowired IntegrationsHandler integrationsHandler;
  private @Autowired SystemPropertyManager systemPropertyManager;
  private @Autowired ChemistryClient chemistryClient;
  @TempDir public File tempIndexFolder;
  @Autowired FileIndexSearcher searcher;

  private User owner;
  private PaginationCriteria<BaseRecord> pgcrit = null;
  private String chemistryAvailableBeforeTest;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    owner = createInitAndLoginAnyUser();
    pgcrit = PaginationCriteria.createDefaultForClass(BaseRecord.class);
  }

  @AfterEach
  public void tearDown() throws Exception {
    // Unpublish only what this class published, so the publish-listing MVCITs running later
    // against the same committed database see no leftover shares. Deliberately NOT a
    // `deleteFromTables("RecordGroupSharing")` wipe: that ran after every test in the class,
    // destroyed share rows other fixtures had created, and being raw SQL it removed the
    // sharing row while leaving the corresponding group ACL on the BaseRecord behind.
    // Unsharing through the manager takes the ACL with it.
    unpublishRecordsPublishedByThisTest();
    if (chemistryAvailableBeforeTest != null) {
      systemPropertyManager.save(
          SystemPropertyName.CHEMISTRY_AVAILABLE,
          chemistryAvailableBeforeTest,
          logoutAndLoginAsSysAdmin());
      chemistryAvailableBeforeTest = null;
    }
    super.tearDown();
  }

  private void unpublishRecordsPublishedByThisTest() {
    for (PublishedRecord published : publishedRecords) {
      for (RecordGroupSharing share : sharingMgr.getRecordSharingInfo(published.recordId)) {
        sharingHandler.unshare(share.getId(), published.publisher);
      }
    }
    publishedRecords.clear();
  }

  /** Records published by a test in this class, unpublished again in tearDown. */
  private record PublishedRecord(Long recordId, User publisher) {}

  private final List<PublishedRecord> publishedRecords = new ArrayList<>();

  /** Publishes a document and registers it for teardown, so no share row outlives the test. */
  private void publishAndRegisterForCleanup(User publisher, Long recordId) {
    publishDocumentForUser(publisher, recordId);
    publishedRecords.add(new PublishedRecord(recordId, publisher));
  }

  @Test
  public void testOpeningGalleryOnSpecificFolder() throws Exception {
    Long audioFolderId =
        recordManager
            .getGalleryMediaFolderForUser(MediaUtils.AUDIO_MEDIA_FLDER_NAME, owner)
            .getId();
    MvcResult result =
        mockMvc
            .perform(
                get(String.format("%s/%d", GalleryController.GALLERY_URL, audioFolderId))
                    .principal(owner::getUsername))
            .andExpect(status().isOk())
            .andReturn();
    ModelMap modelMap = result.getModelAndView().getModelMap();
    assertThat(modelMap).containsEntry("currentFolderId", audioFolderId);
    assertThat(modelMap).containsEntry("mediaType", MediaUtils.AUDIO_MEDIA_FLDER_NAME);
    assertNull(result.getResolvedException());
  }

  @Test
  public void testOpeningGalleryOnSpecificFolderFromItem() throws Exception {
    RecordInformation imageInfo = uploadImageToGallery();
    Long imageFolderId =
        recordManager
            .getGalleryMediaFolderForUser(MediaUtils.IMAGES_MEDIA_FLDER_NAME, owner)
            .getId();
    MvcResult result =
        mockMvc
            .perform(
                get(String.format("%s/%d", GalleryController.GALLERY_ITEM_URL, imageInfo.getId()))
                    .principal(owner::getUsername))
            .andExpect(status().isOk())
            .andReturn();

    ModelMap modelMap = result.getModelAndView().getModelMap();
    assertThat(modelMap).containsEntry("currentFolderId", imageFolderId);
    assertThat(modelMap).containsEntry("mediaType", MediaUtils.IMAGES_MEDIA_FLDER_NAME);
    assertNull(result.getResolvedException());
  }

  @Test
  public void uploadToTargetFolder_RSPAC_1703() throws Exception {
    Folder imagesFolder =
        recordManager.getGalleryMediaFolderForUser(IMAGES_MEDIA_FLDER_NAME, owner);
    final long initialCountInImagesFolder = getRecordCountInFolderForUser(imagesFolder.getId());
    Folder target = createSubFolder(imagesFolder, "imagesTarget", owner);
    assertEquals(0, getRecordCountInFolderForUser(target.getId()));
    RecordInformation uploaded = uploadImageToGallery(target.getId());
    assertNotNull(uploaded.getId());
    assertEquals(1, getRecordCountInFolderForUser(target.getId()));

    // this is folder in wrong part of gallery for image file
    Folder docFolder = recordManager.getGalleryMediaFolderForUser(DOCUMENT_MEDIA_FLDER_NAME, owner);
    RecordInformation uploaded2 = uploadImageToGallery(docFolder.getId());
    assertNotNull(uploaded2.getId());
    // it gets uploaded to image root folder instead
    assertEquals(1, getRecordCountInFolderForUser(target.getId()));
    // folder + 2nd image
    assertEquals(
        initialCountInImagesFolder + 2, getRecordCountInFolderForUser(imagesFolder.getId()));
  }

  @Test
  public void testAccessExceptionsOnOpeningGalleryOnSpecificFolder() throws Exception {

    // unexisting folder
    MvcResult unexistingResult =
        mockMvc.perform(get("/gallery/0").principal(owner::getUsername)).andReturn();

    Exception unexistingException = unexistingResult.getResolvedException();
    assertNotNull(unexistingException);
    assertEquals("Access denied", unexistingException.getMessage());

    // other user's images folder
    User other = createAndSaveUser(getRandomAlphabeticString("other"));
    initUser(other);
    Folder otherUsersImagesFolder =
        recordManager.getGalleryMediaFolderForUser(MediaUtils.IMAGES_MEDIA_FLDER_NAME, other);
    MvcResult otherUsersFolderResult =
        mockMvc
            .perform(
                get("/gallery/" + otherUsersImagesFolder.getId()).principal(owner::getUsername))
            .andReturn();

    Exception otherUsersFolderException = otherUsersFolderResult.getResolvedException();
    assertNotNull(otherUsersFolderException);
    assertEquals("Access denied", otherUsersFolderException.getMessage());

    // folder outside othe Gallery
    Folder usersRootFolder = getRootFolderForUser(owner);
    MvcResult notInGalleryResult =
        mockMvc
            .perform(get("/gallery/" + usersRootFolder.getId()).principal(owner::getUsername))
            .andReturn();

    Exception notInGalleryException = notInGalleryResult.getResolvedException();
    assertNotNull(notInGalleryException);
    assertEquals(
        "Provided folder id doesn't point to a Gallery folder", notInGalleryException.getMessage());
  }

  @Test
  public void testGetUploadedFilesFilter() throws Exception {

    // now order by name, should be OK
    AjaxReturnObject<GalleryData> data =
        galleryController.getUploadedFiles(
            MediaUtils.IMAGES_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(data.getData());

    EcatImage image1 = addImageToGallery(owner);
    String newname = getRandomAlphabeticString("image");
    recordMgr.renameRecord(newname, image1.getId(), owner);
    data =
        galleryController.getUploadedFiles(
            MediaUtils.IMAGES_MEDIA_FLDER_NAME,
            0,
            false,
            pgcrit,
            new GalleryFilterCriteria(newname));
    assertEquals(1, data.getData().getItems().getHits().intValue());
  }

  @Test
  public void testGetUploadedFiles() throws Exception {
    // initialiseFileIndexer(false);
    initialiseIndexFolder();
    User subject = createInitAndLoginAnyUser();
    AjaxReturnObject<GalleryData> res =
        galleryController.getUploadedFiles(
            MediaUtils.IMAGES_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(res.getData());

    final int initialImgSize = res.getData().getItems().getHits();

    // assertEquals(4,INITIAL_SIZE);// 3 images + shared folders
    uploadImageToGallery();

    AjaxReturnObject<GalleryData> res2 =
        galleryController.getUploadedFiles(
            MediaUtils.IMAGES_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertEquals(
        initialImgSize + 1,
        res2.getData().getItems().getHits().intValue()); // 3 images + shared folder
    assertTrue(res2.getData().isOnRoot());

    // Assert unknown file format goes to MiscelleaneousDocument Folder
    AjaxReturnObject<GalleryData> miscResult =
        galleryController.getUploadedFiles(
            MediaUtils.MISC_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(miscResult.getData());
    assertTrue(miscResult.getData().isOnRoot());

    final int initialMiscSize = miscResult.getData().getItems().getHits();

    MockMultipartFile mu =
        new MockMultipartFile("file.sh", "file.sh", "sh", getTestResourceFileStream("file.sh"));

    // now we simulate associate with a field (Via Dnd into tinymce)
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(subject, "any");
    Field field = sd.getFields().get(0);
    galleryController.uploadFile(mu, null, null, field.getId());

    AjaxReturnObject<GalleryData> miscResult2 =
        galleryController.getUploadedFiles(
            MediaUtils.MISC_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertEquals(
        initialMiscSize + 1,
        miscResult2.getData().getItems().getHits().intValue()); // 1 file + shared folder
    assertTrue(miscResult.getData().isOnRoot());
    // and assert that association is made. this is lazyloaded so we need
    // to run in in a session
    openTransaction();
    Field updated = fieldMgr.get(field.getId(), subject).get();
    int numAttachments = updated.getLinkedMediaFiles().size();
    commitTransaction(); // commit before assertion in case of failure
    assertEquals(1, numAttachments);

    AjaxReturnObject<GalleryData> audioCount =
        galleryController.getUploadedFiles(
            MediaUtils.AUDIO_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(audioCount.getData());
    final int initialAudioSize = audioCount.getData().getItems().getHits();

    // now we'll upload an audio file and test it appears in the audio media folder
    MockMultipartFile mfAudio =
        new MockMultipartFile(
            "mpthreetest.mp3",
            "mpthreetest.mp3",
            "mp3",
            getTestResourceFileStream("mpthreetest.mp3"));

    galleryController.uploadFile(mfAudio, null, null, null);
    AjaxReturnObject<GalleryData> res3 =
        galleryController.getUploadedFiles(
            MediaUtils.AUDIO_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertEquals(initialAudioSize + 1, res3.getData().getItems().getHits().intValue());

    Long audioFileId = assertAudioFileAdded(res3);

    // let's move audio to the subfolder
    Folder audioFolder =
        recordMgr.getGalleryMediaFolderForUser(MediaUtils.AUDIO_MEDIA_FLDER_NAME, subject);
    final String AUDIOSUBFOLDER_NAME = "subFolderOfAudio";
    Folder newSubfolder = createSubFolder(audioFolder, AUDIOSUBFOLDER_NAME, subject);

    AjaxReturnObject<Boolean> rc =
        galleryController.moveGalleriesElements(
            new Long[] {audioFileId}, MediaUtils.AUDIO_MEDIA_FLDER_NAME, newSubfolder.getId());
    assertTrue(rc.getData());

    // move the audio to the Root folder
    rc =
        galleryController.moveGalleriesElements(
            new Long[] {audioFileId}, MediaUtils.AUDIO_MEDIA_FLDER_NAME, 0L);
    assertTrue(rc.getData());

    /* one more check, let's ensure the controller doesn't allow selectedMediaId and fieldId
     * parameters at the same time - which is not expected, as we either upload new version
     * of existing media/attachment, or attach completely new file to the field */
    final Long audioId = audioFileId;
    var fieldId = field.getId();

    assertThrows(
        IllegalArgumentException.class,
        () -> galleryController.uploadFile(mfAudio, audioId, null, fieldId));
  }

  private void initialiseIndexFolder() throws IOException, Exception {
    fileIndexer = new FileIndexer();
    fileIndexer.setIndexFolderDirectly(tempIndexFolder);
    fileIndexer.init(true);
    getTargetObject(searcher.getFileSearchStrategy(), LuceneSearchStrategy.class)
        .setIndexFolderDirectly(tempIndexFolder);
  }

  private Long assertAudioFileAdded(AjaxReturnObject<GalleryData> res3) {
    Long audioFileId = null;
    for (RecordInformation ri : res3.getData().getItems().getResults()) {
      if (ri.getName().contains("mpthreetest")) {
        audioFileId = ri.getId();
      }
    }
    assertNotNull(audioFileId);
    return audioFileId;
  }

  @Test
  public void uploadNewVersionOfGalleryFile() throws Exception {
    User user = createInitAndLoginAnyUser();
    mockPrincipal = user::getUsername;

    AjaxReturnObject<GalleryData> res =
        galleryController.getUploadedFiles(
            MediaUtils.IMAGES_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(res.getData());
    final int initialImgCount = res.getData().getItems().getHits().intValue();

    // upload first picture file
    MockMultipartFile mf =
        new MockMultipartFile(
            "xfile", "Picture1.png", "png", getTestResourceFileStream("Picture1.png"));
    MvcResult result =
        mockMvc
            .perform(multipart("/gallery/ajax/uploadFile").file(mf).principal(mockPrincipal))
            .andExpect(status().isOk())
            .andReturn();

    RecordInformation imageInfo = getFromJsonAjaxReturnObject(result, RecordInformation.class);
    assertNotNull(imageInfo);
    assertEquals(1, imageInfo.getVersion());

    // upload second picture file, but for the same id
    MockMultipartFile mf2 =
        new MockMultipartFile(
            "xfile", "Picture2.png", "png", getTestResourceFileStream("Picture2.png"));
    MvcResult result2 =
        mockMvc
            .perform(
                multipart("/gallery/ajax/uploadFile")
                    .file(mf2)
                    .param("selectedMediaId", "" + imageInfo.getId())
                    .principal(mockPrincipal))
            .andExpect(status().isOk())
            .andReturn();

    RecordInformation updatedImageInfo =
        getFromJsonAjaxReturnObject(result2, RecordInformation.class);
    assertNotNull(updatedImageInfo);

    // check updated media file details
    assertEquals(imageInfo.getId(), updatedImageInfo.getId());
    assertEquals(imageInfo.getOriginalFileName(), updatedImageInfo.getOriginalFileName());
    assertNotEquals(imageInfo.getSize(), updatedImageInfo.getSize());
    assertEquals(2, updatedImageInfo.getVersion());

    // ensure just one new file in the gallery
    AjaxReturnObject<GalleryData> res2 =
        galleryController.getUploadedFiles(
            MediaUtils.IMAGES_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(res2.getData());
    final int finalImgSize = res2.getData().getItems().getHits().intValue();
    assertEquals(initialImgCount + 1, finalImgSize);
  }

  @Test
  @Tag("chemistry")
  public void testChemistryFileUploadNewVersion() throws Exception {
    User user = createInitAndLoginAnyUser();
    mockPrincipal = user::getUsername;

    AjaxReturnObject<GalleryData> res =
        galleryController.getUploadedFiles(CHEMISTRY_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(res.getData());
    final int initialChemCount = res.getData().getItems().getHits();

    // upload first picture file
    MockMultipartFile mf =
        new MockMultipartFile(
            "xfile",
            "Amfetamine.mol",
            ContentType.DEFAULT_BINARY.getMimeType(),
            getTestResourceFileStream("Amfetamine.mol"));
    MvcResult result =
        mockMvc
            .perform(multipart("/gallery/ajax/uploadFile").file(mf).principal(mockPrincipal))
            .andExpect(status().isOk())
            .andReturn();

    RecordInformation chemInfo = getFromJsonAjaxReturnObject(result, RecordInformation.class);
    assertNotNull(chemInfo);
    assertEquals(1, chemInfo.getVersion());

    List<RSChemElement> chemElements =
        rsChemElementManager.getRSChemElementsLinkedToFile(chemInfo.getId(), user);
    assertThat(chemElements).hasSize(1);

    // upload second picture file, but for the same id
    MockMultipartFile mf2 =
        new MockMultipartFile(
            "xfile",
            "Aminoglutethimide.mol",
            ContentType.DEFAULT_BINARY.getMimeType(),
            getTestResourceFileStream("Aminoglutethimide.mol"));
    MvcResult result2 =
        mockMvc
            .perform(
                multipart("/gallery/ajax/uploadFile")
                    .file(mf2)
                    .param("selectedMediaId", "" + chemInfo.getId())
                    .principal(mockPrincipal))
            .andExpect(status().isOk())
            .andReturn();

    RecordInformation updatedChemInfo =
        getFromJsonAjaxReturnObject(result2, RecordInformation.class);
    assertNotNull(updatedChemInfo);

    List<RSChemElement> chemsAfterNewVersion =
        rsChemElementManager.getRSChemElementsLinkedToFile(chemInfo.getId(), user);
    assertThat(chemsAfterNewVersion).hasSize(1);

    // check updated media file details
    assertEquals(chemInfo.getId(), updatedChemInfo.getId());
    assertEquals(chemInfo.getOriginalFileName(), updatedChemInfo.getOriginalFileName());
    assertNotEquals(chemInfo.getSize(), updatedChemInfo.getSize());
    assertEquals(2, updatedChemInfo.getVersion());

    // ensure just one new file in the gallery
    AjaxReturnObject<GalleryData> res2 =
        galleryController.getUploadedFiles(CHEMISTRY_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertNotNull(res2.getData());
    final int finalChemSize = res2.getData().getItems().getHits();
    assertEquals(initialChemCount + 1, finalChemSize);
  }

  private RecordInformation uploadImageToGallery()
      throws FileNotFoundException, IOException, URISyntaxException {
    return uploadImageToGallery(null);
  }

  private RecordInformation uploadImageToGallery(Long imageSubfolderId)
      throws FileNotFoundException, IOException, URISyntaxException {
    MockMultipartFile mf =
        new MockMultipartFile(
            "image.png", "image.png", "png", getTestResourceFileStream("Picture1.png"));

    AjaxReturnObject<RecordInformation> ri =
        galleryController.uploadFile(mf, null, imageSubfolderId, null);
    return ri.getData();
  }

  private RecordInformation uploadFileToGallery(String fileName, String contentType)
      throws FileNotFoundException, IOException, URISyntaxException {
    return uploadFileToGallery(null, fileName, contentType);
  }

  private RecordInformation uploadFileToGallery(
      Long subfolderId, String fileName, String contentType)
      throws FileNotFoundException, IOException, URISyntaxException {
    MockMultipartFile mf =
        new MockMultipartFile(fileName, fileName, contentType, getTestResourceFileStream(fileName));
    AjaxReturnObject<RecordInformation> ri =
        galleryController.uploadFile(mf, null, subfolderId, null);
    return ri.getData();
  }

  @Test
  public void viewThumbnail() throws Exception {
    RecordInformation imageInfo = uploadImageToGallery();
    byte[] data =
        mockMvc
            .perform(getViewThumbnail(imageInfo).principal(new MockPrincipal(owner.getUsername())))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    BufferedImage image = getImageFromBytes(data);
    assertEquals(76, image.getWidth()); // checking data is not null, this is expected size
    // unauthorised can't view
    User other = createInitAndLoginAnyUser();
    MvcResult result =
        mockMvc
            .perform(getViewThumbnail(imageInfo).principal(new MockPrincipal(other.getUsername())))
            .andExpect(status().isOk())
            .andReturn();
    assertAuthorizationException(result);
  }

  @Test
  public void viewerImages() throws Exception {
    RecordInformation imageInfo = uploadImageToGallery();
    byte[] data =
        mockMvc
            .perform(getViewerImage(imageInfo).principal(owner::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    BufferedImage image = getImageFromBytes(data);
    assertEquals(644, image.getWidth());
    // unauthorised can't view
    User other = createInitAndLoginAnyUser();
    MvcResult result =
        mockMvc
            .perform(getViewerImage(imageInfo).principal(new MockPrincipal(other.getUsername())))
            .andReturn();
    assertAuthorizationException(result);
  }

  @Test
  public void createCopyAndDeleteSnippet_RSPAC_1270() throws Exception {
    User user = createInitAndLoginAnyUser();
    StructuredDocument doc =
        createBasicDocumentInRootFolderWithText(user, "some text to include in snippet");
    Snippet snippet = recordManager.createSnippet("testSnippet", "text", user);
    galleryController.copyGalleries(
        new Long[] {snippet.getId()}, new String[] {"copy"}, new MockPrincipal(user.getUsername()));
    Snippet copy = getMostRecentlyCreatedSnippet();
    CompositeRecordOperationResult result =
        recordDeletionMgr.deleteRecord(copy.getParent().getId(), copy.getId(), user);
    assertEquals(copy, result.getRecords().iterator().next());
  }

  @Test
  public void testCreateCopyDeleteOfFolderWithMediaFileRSPAC2559() throws Exception {
    User user = createInitAndLoginAnyUser();
    // Create folder
    Folder folder = doInTransaction(() -> createImgGallerySubfolder("test-folder", user));
    // Upload image to new folder
    EcatImage originalImage = addImageToGalleryFolder(folder, user);
    // Copy folder
    galleryController.copyGalleries(
        new Long[] {folder.getId()},
        new String[] {"test-folder_copy"},
        new MockPrincipal(user.getUsername()));
    Folder copiedFolder = recordManager.getGalleryMediaFolderForUser("test-folder_copy", user);
    CompositeRecordOperationResult result =
        recordDeletionMgr.deleteFolder(
            copiedFolder.getParent().getId(), copiedFolder.getId(), user);
    assertEquals(copiedFolder, result.getRecords().iterator().next());
  }

  @Test
  // this has to be in 'real transaction' tests so as to be able to add/remove field attachments
  // doing this in single transaction doesn't set associations properly //rspac 1089
  public void testGetLinkedRecords() throws Exception {
    User user = createInitAndLoginAnyUser();
    logoutAndLoginAs(user);

    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "any");
    EcatDocumentFile attachment =
        addAttachmentDocumentToField(getAnyPdf(), doc.getFields().get(0), user);
    assertThat(mediaMgr.getIdsOfLinkedDocuments(attachment.getId(), user)).hasSize(1);
    Field updated = fieldMgr.getWithLoadedMediaLinks(doc.getFields().get(0).getId(), user).get();

    doInTransaction(
        () -> {
          removeAttachmentFromField(attachment, updated, user);
        });
    // don't show linked docs once link deleted from field
    assertThat(mediaMgr.getIdsOfLinkedDocuments(attachment.getId(), user)).isEmpty();

    EcatDocumentFile attachment2 =
        addAttachmentDocumentToField(
            RSpaceTestUtils.getAnyAttachment(), doc.getFields().get(0), user);

    assertThat(mediaMgr.getIdsOfLinkedDocuments(attachment2.getId(), user)).hasSize(1);
    assertEquals(
        doc.getId(), mediaMgr.getIdsOfLinkedDocuments(attachment2.getId(), user).get(0).getId());

    // don't show deleted docs
    recordDeletionMgr.deleteRecord(doc.getParent().getId(), doc.getId(), user);
    assertThat(mediaMgr.getIdsOfLinkedDocuments(attachment.getId(), user)).isEmpty();
  }

  @Test
  public void getGalleryInfoForList() throws Exception {
    User user = createInitAndLoginAnyUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "any");
    EcatDocumentFile attachment =
        addAttachmentDocumentToField(getAnyPdf(), doc.getFields().get(0), user);
    EcatDocumentFile attachment2 =
        addAttachmentDocumentToField(getAnyPdf(), doc.getFields().get(0), user);

    // check single info request
    MvcResult res =
        mockMvc
            .perform(
                get("/gallery/getMediaFileSummaryInfo")
                    .param("id[]", attachment.getId() + "")
                    .param("revision[]", ""))
            .andExpect(MockMvcResultMatchers.status().is2xxSuccessful())
            .andExpect(jsonPath("$.data").exists())
            .andExpect(jsonPath("$.data." + attachment.getId() + "-null").exists())
            .andReturn();
    // check two infos request
    res =
        mockMvc
            .perform(
                get("/gallery/getMediaFileSummaryInfo")
                    .param("id[]", attachment.getId() + "," + attachment2.getId())
                    .param("revision[]", ","))
            .andExpect(jsonPath("$.data").exists())
            .andExpect(jsonPath("$.data." + attachment.getId() + "-null").exists())
            .andExpect(jsonPath("$.data." + attachment2.getId() + "-null").exists())
            .andReturn();

    // handle empty arrays
    res =
        mockMvc
            .perform(
                get("/gallery/getMediaFileSummaryInfo").param("id[]", "").param("revision[]", ""))
            .andExpect(MockMvcResultMatchers.status().is2xxSuccessful())
            .andExpect(jsonPath("$.data").exists())
            .andReturn();
    // IAE  thrown if mismatched array sizes
    res =
        mockMvc
            .perform(
                get("/gallery/getMediaFileSummaryInfo")
                    .param("id[]", attachment.getId() + "," + attachment2.getId())
                    .param("revision[]", ",,,,"))
            .andReturn();
    assertInstanceOf(IllegalArgumentException.class, res.getResolvedException());

    // non existent id + existing ID
    res =
        mockMvc
            .perform(
                get("/gallery/getMediaFileSummaryInfo")
                    .param("id[]", -2L + "," + attachment2.getId())
                    .param("revision[]", ","))
            .andExpect(jsonPath("$.data").exists())
            .andExpect(jsonPath("$.data").isNotEmpty())
            .andExpect(jsonPath("$.error.errorMessages").isNotEmpty())
            .andReturn();
  }

  // Chemistry File Specific Tests
  // 1. Generic test, check file goes in correct "Chemistry" folder
  // 2. Check RsChemElement is generated with a chemId
  @Tag("chemistry")
  @Test
  public void testUploadingChemistryFile() throws IOException, URISyntaxException {
    Folder chemistryFolder =
        recordManager.getGalleryMediaFolderForUser(CHEMISTRY_MEDIA_FLDER_NAME, owner);
    assertEquals(0, getRecordCountInFolderForUser(chemistryFolder.getId()));
    RecordInformation uploaded = uploadFileToGallery("Amfetamine.mol", "application/octet-stream");
    EcatChemistryFile chemistryFile = chemistryFileManager.get(uploaded.getId(), owner);
    assertNotNull(uploaded.getId());
    assertEquals(1, getRecordCountInFolderForUser(chemistryFolder.getId()));
    assertNotNull(chemistryFile);
    assertNotNull(chemistryFile.getChemString());
  }

  @Test
  public void testFoldersOnlyShouldOnlyContainFolders() throws IOException {
    User user = createInitAndLoginAnyUser();
    create5FolderAnd5DocsInGalleryDocFolder(user);
    AjaxReturnObject<GalleryData> data =
        galleryController.getUploadedFiles(DOCUMENT_MEDIA_FLDER_NAME, 0, true, pgcrit, null);
    assertEquals(5, data.getData().getItems().getHits().intValue());
    assertThat(data.getData().getItems().getResults())
        .allMatch(folderItem -> folderItem.getType().equals("Folder"));
  }

  @Test
  public void testFoldersOnlyFalseShouldShowAllItems() throws IOException {
    User user = createInitAndLoginAnyUser();
    create5FolderAnd5DocsInGalleryDocFolder(user);
    AjaxReturnObject<GalleryData> data =
        galleryController.getUploadedFiles(DOCUMENT_MEDIA_FLDER_NAME, 0, false, pgcrit, null);
    assertEquals(10, data.getData().getItems().getHits().intValue());
  }

  private void create5FolderAnd5DocsInGalleryDocFolder(User user) throws IOException {
    Folder parentFolder =
        recordManager.getGalleryMediaFolderForUser(DOCUMENT_MEDIA_FLDER_NAME, user);
    int i = 0;
    while (i < 5) {
      folderMgr.createNewFolder(parentFolder.getId(), "some folder", user);
      mediaMgr.saveNewDocument(
          "some-file.docx", new ByteArrayInputStream(new byte[2]), user, parentFolder, null);
      i++;
    }
  }

  private Snippet getMostRecentlyCreatedSnippet() throws Exception {
    return doInTransaction(
        () ->
            (Snippet)
                sessionFactory
                    .getCurrentSession()
                    .createQuery(
                        "from Snippet s order by s.editInfo.creationDate desc", Snippet.class)
                    .setMaxResults(1)
                    .uniqueResult());
  }

  private MockHttpServletRequestBuilder getVersionHistory(Long mediaFileId) {
    return get("/gallery/ajax/versionHistory/{mediaFileId}", mediaFileId + "");
  }

  /*
   * The pure unit test GalleryVersionHistoryTest mocks AuditManager, so it proves only that the
   * controller copies fields off an AuditedEntity. These exercise the parts it cannot reach: that
   * Envers records a revision per new version at all, and that it audits the name and description.
   */
  @Test
  public void versionHistoryListsEveryVersionOfAGalleryItem() throws Exception {
    EcatImage image = addImageToGallery(owner);
    updateImageInGallery(image.getId(), owner);

    mockMvc
        .perform(getVersionHistory(image.getId()).principal(owner::getUsername))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.revisionsCount").value(2))
        .andExpect(jsonPath("$.data.revisions[0].record.version").value(1))
        .andExpect(jsonPath("$.data.revisions[1].record.version").value(2))
        // the size differs between the two fixture images, so this shows each row is its own state
        .andExpect(jsonPath("$.data.revisions[0].record.size").exists())
        .andExpect(
            jsonPath("$.data.revisions[0].record.modifiedByFullName").value(owner.getFullName()));
  }

  @Test
  public void versionHistoryReportsTheNameAndDescriptionEachRevisionCarried() throws Exception {
    /*
     * The pinned-version view takes both from the audit row. If EditInfo were not audited per
     * revision, every existing test would still pass while the UI silently showed today's name and
     * description beside an older version's bytes: the original reported bug.
     */
    EcatImage image = addImageToGallery(owner);
    recordMgr.renameRecord("second-name.png", image.getId(), owner);
    BaseRecord withDescription = baseRecordMgr.get(image.getId(), owner);
    withDescription.setDescription("the second description");
    baseRecordMgr.save(withDescription, owner);

    mockMvc
        .perform(getVersionHistory(image.getId()).principal(owner::getUsername))
        .andExpect(status().isOk())
        /*
         * The oldest revision must still carry the original values. Were EditInfo not audited, every
         * revision would report the live name and description and these two would fail, which is
         * what makes this test worth having.
         */
        .andExpect(jsonPath("$.data.revisions[0].record.name").value("Picture1.png"))
        .andExpect(jsonPath("$.data.revisions[0].record.description").doesNotExist())
        // and the rename and description edit are recorded as later revisions of the same version
        .andExpect(jsonPath("$.data.revisions[?(@.record.name == 'second-name.png')]").isNotEmpty())
        .andExpect(
            jsonPath("$.data.revisions[?(@.record.description == 'the second description')]")
                .isNotEmpty());
  }

  @Test
  public void versionHistoryIsDeniedForAnotherUsersGalleryItem() throws Exception {
    EcatImage image = addImageToGallery(owner);
    User other = createInitAndLoginAnyUser();

    MvcResult result =
        mockMvc
            .perform(
                getVersionHistory(image.getId()).principal(new MockPrincipal(other.getUsername())))
            .andReturn();

    assertAuthorizationException(result);
  }

  @Test
  public void versionHistoryOfAnUnknownIdIsReportedRatherThanReturnedEmpty() throws Exception {
    /*
     * The frontend distinguishes "no history yet" from "failed to load", so an unknown id must not
     * masquerade as an item with an empty history.
     */
    MvcResult result =
        mockMvc.perform(getVersionHistory(-2L).principal(owner::getUsername)).andReturn();

    assertNotNull(result.getResolvedException());
  }

  private MockHttpServletRequestBuilder getViewThumbnail(RecordInformation imageInfo) {
    return get("/gallery/getThumbnail/{id}/{unused}", imageInfo.getId() + "", "12334");
  }

  private MockHttpServletRequestBuilder getViewerImage(RecordInformation imageInfo) {
    return get("/gallery/getViewerImage/{id}", imageInfo.getId() + "", "12334");
  }

  private BufferedImage getImageFromBytes(byte[] fullImageBytes) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(fullImageBytes));
  }

  @Test
  public void getLinkedDocumentsRequiresReadPermissionOnMediaFile_RSDEV1329() throws Exception {
    setPublishing(HierarchicalPermission.ALLOWED);
    RecordInformation imageInfo = uploadImageToGallery();

    // the endpoint resolves the subject from the Shiro session
    // (userManager.getAuthenticatedUserInSession()), and MockMvc here runs without filters, so a
    // request .principal(...) never reaches it: each leg logs the intended user in explicitly

    // owner can list documents linked to their own media file
    logoutAndLoginAs(owner);
    mockMvc
        .perform(get("/gallery/ajax/getLinkedDocuments/" + imageInfo.getId()))
        .andExpect(status().isOk());

    // a logged-in user without READ permission on the media file is refused
    createInitAndLoginAnyUser();
    MvcResult result =
        mockMvc.perform(get("/gallery/ajax/getLinkedDocuments/" + imageInfo.getId())).andReturn();
    assertAuthorizationException(result);

    // the session-less /public/** route is refused via the manager's null-user branch
    logoutCurrentUser();
    MvcResult anonResult =
        mockMvc
            .perform(get("/public/publicView/gallery/ajax/getLinkedDocuments/" + imageInfo.getId()))
            .andReturn();
    assertAuthorizationException(anonResult);
    // the isAnonymousGuestAccount() branch is covered by
    // getLinkedDocumentsRefusesPublishedViewGuest_RSDEV1329, with the guest genuinely logged in
  }

  @Test
  public void getLinkedDocumentsRefusesPublishedViewGuest_RSDEV1329() throws Exception {
    setPublishing(HierarchicalPermission.ALLOWED);
    // The route a real anonymous visitor takes: the published view logs in the anonymous guest
    // account, and the guest gains READ on media embedded in the published document (via
    // isPermittedViaMediaLinksToRecords). The linked-documents list must still be refused, and
    // only the manager's isAnonymousGuestAccount() branch can do that here.
    GroupSetUp setup =
        setUpGroupCreateDocumentAndUserWithUserHavingRole(
            "standardUser", Constants.USER_ROLE, false, 1);
    StructuredDocument doc =
        createBasicDocumentInRootFolderWithText(setup.user, "published text with image");
    EcatImage image = addImageToField(doc.getFields().get(0), setup.user);
    publishAndRegisterForCleanup(setup.user, doc.getId());

    logoutCurrentUser();
    PublicDocumentsUtilities.loginAnonymousUser();

    // sanity: the guest really can READ the media file through the published document, so the
    // refusal below cannot be a plain missing-READ denial — deleting the guest guard from
    // MediaManagerImpl.getIdsOfLinkedDocuments turns the assertion after this one red
    mockMvc
        .perform(get("/public/publicView/gallery/getViewerImage/" + image.getId()))
        .andExpect(status().is2xxSuccessful());

    MvcResult guestResult =
        mockMvc
            .perform(get("/public/publicView/gallery/ajax/getLinkedDocuments/" + image.getId()))
            .andReturn();
    assertAuthorizationException(guestResult);
  }

  @Test
  public void chemistryFileTheServiceRejectsIsNotAddedWhenUploadedIntoField() throws Exception {
    Field field = createFieldWithChemistry(true);
    int initialChemCount = countChemistryGalleryItems();

    MvcResult result =
        withChemistryServiceThrowing(
            conversionError("Unable to perform conversion to mol."),
            () -> uploadIntoField("a<b&c.mol", field));

    assertNull(getFromJsonAjaxReturnObject(result, RecordInformation.class));
    jsonPath("$.chemistryRejected").value(true).match(result);
    jsonPath("$.error.errorMessages[0]")
        .value("a&lt;b&amp;c.mol was not added: Chemistry service couldn't convert the chemical.")
        .match(result);
    assertEquals(initialChemCount, countChemistryGalleryItems());
    assertEquals(0, countLinkedMediaFiles(field));
  }

  @Test
  public void chemistryFileTheServiceRejectsIsAddedWhenUserHasChemistryOff() throws Exception {
    Field field = createFieldWithChemistry(false);

    MvcResult result =
        withChemistryServiceThrowing(
            conversionError("Unable to perform conversion to mol."),
            () -> uploadIntoField("Amfetamine.mol", field));

    assertNotNull(getFromJsonAjaxReturnObject(result, RecordInformation.class));
    assertEquals(1, countLinkedMediaFiles(field));
  }

  static Stream<RestClientException> chemistryServiceErrorsThatKeepTheFile() {
    return Stream.of(
        conversionError("Problem while converting."),
        conversionError("Unable to perform conversion to mol"),
        new ResourceAccessException("Connection refused"),
        new ResourceAccessException(
            "Read timed out", new SocketTimeoutException("Read timed out")));
  }

  @ParameterizedTest
  @MethodSource("chemistryServiceErrorsThatKeepTheFile")
  public void chemistryFileIsAddedWhenTheServiceFailsOtherwise(RestClientException serviceError)
      throws Exception {
    Field field = createFieldWithChemistry(true);
    int initialChemCount = countChemistryGalleryItems();

    MvcResult result =
        withChemistryServiceThrowing(serviceError, () -> uploadIntoField("Amfetamine.mol", field));

    assertNotNull(getFromJsonAjaxReturnObject(result, RecordInformation.class));
    assertEquals(initialChemCount + 1, countChemistryGalleryItems());
    assertEquals(1, countLinkedMediaFiles(field));
  }

  private static HttpServerErrorException conversionError(String body) {
    return HttpServerErrorException.create(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Internal Server Error",
        HttpHeaders.EMPTY,
        body.getBytes(StandardCharsets.UTF_8),
        StandardCharsets.UTF_8);
  }

  private Field createFieldWithChemistry(boolean enabled) throws Exception {
    User sysadmin = logoutAndLoginAsSysAdmin();
    chemistryAvailableBeforeTest =
        systemPropertyManager.findByName(SystemPropertyName.CHEMISTRY_AVAILABLE).getValue();
    systemPropertyManager.save(
        SystemPropertyName.CHEMISTRY_AVAILABLE, HierarchicalPermission.ALLOWED, sysadmin);
    logoutAndLoginAs(owner);
    mockPrincipal = owner::getUsername;
    IntegrationInfo info = integrationsHandler.getIntegration(owner, Preference.CHEMISTRY.name());
    info.setEnabled(enabled);
    integrationsHandler.updateIntegrationInfo(owner, info);
    return createBasicDocumentInRootFolderWithText(owner, "any").getFields().get(0);
  }

  private MvcResult uploadIntoField(String fileName, Field field) throws Exception {
    MockMultipartFile mf =
        new MockMultipartFile(
            "xfile",
            fileName,
            ContentType.DEFAULT_BINARY.getMimeType(),
            getTestResourceFileStream("Amfetamine.mol"));
    return mockMvc
        .perform(
            multipart("/gallery/ajax/uploadFile")
                .file(mf)
                .param("fieldId", field.getId().toString())
                .principal(mockPrincipal))
        .andExpect(status().isOk())
        .andReturn();
  }

  private interface Upload {
    MvcResult run() throws Exception;
  }

  private MvcResult withChemistryServiceThrowing(RestClientException error, Upload upload)
      throws Exception {
    RestTemplate restTemplate = Mockito.mock(RestTemplate.class);
    when(restTemplate.postForEntity(anyString(), any(), eq(String.class))).thenThrow(error);
    Object original = ReflectionTestUtils.getField(chemistryClient, "restTemplate");
    Object originalBounded = ReflectionTestUtils.getField(chemistryClient, "boundedRestTemplate");
    ReflectionTestUtils.setField(chemistryClient, "restTemplate", restTemplate);
    ReflectionTestUtils.setField(chemistryClient, "boundedRestTemplate", restTemplate);
    try {
      return upload.run();
    } finally {
      ReflectionTestUtils.setField(chemistryClient, "restTemplate", original);
      ReflectionTestUtils.setField(chemistryClient, "boundedRestTemplate", originalBounded);
    }
  }

  private int countChemistryGalleryItems() {
    return galleryController
        .getUploadedFiles(CHEMISTRY_MEDIA_FLDER_NAME, 0, false, pgcrit, null)
        .getData()
        .getItems()
        .getHits();
  }

  private int countLinkedMediaFiles(Field field) {
    openTransaction();
    int count = fieldMgr.get(field.getId(), owner).get().getLinkedMediaFiles().size();
    commitTransaction();
    return count;
  }
}
