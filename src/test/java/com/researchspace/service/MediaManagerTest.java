package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.EcatComment;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.Group;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.RSMath;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.ChemicalDataDTO;
import com.researchspace.model.dtos.chemistry.ChemicalImageDTO;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.impl.EcatMediaFactory;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.coobird.thumbnailator.Thumbnails;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.test.util.AopTestUtils;

public class MediaManagerTest extends SpringTransactionalTest {

  private @Autowired IPermissionUtils permissionUtils;
  private @Autowired RSMathManager mathMgr;
  private @Autowired IMediaFactory mediaFactory;
  private @Autowired ResourceLoader resourceLoader;

  /** Resolves application paths against the webapp folder, as the servlet context does. */
  private static final ResourceLoader WEBAPP_RESOURCES =
      new DefaultResourceLoader() {
        @Override
        protected Resource getResourceByPath(String path) {
          return new FileSystemResource("src/main/webapp" + path);
        }
      };

  @Test
  public void saveChemElementRequiresPermissionOnParentRecord() throws Exception {
    User newUser = createAndSaveRandomUser();
    final User other = createAndSaveRandomUser();
    logoutAndLoginAs(newUser);
    initialiseContentWithEmptyContent(newUser);
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(newUser, "any");

    // now lets create a new Chem element
    final Field field = sd.getFields().iterator().next();
    final String newChemElementMolString = RSpaceTestUtils.getExampleChemString();
    final String imageBase64 = RSpaceTestUtils.getChemImage();
    ChemicalDataDTO chemicalData =
        ChemicalDataDTO.builder()
            .chemElements(newChemElementMolString)
            .imageBase64(imageBase64)
            .fieldId(field.getId())
            .chemElementsFormat(ChemElementsFormat.MOL.getLabel())
            .build();
    RSChemElement rsChemElement = rsChemElementManager.saveChemElement(chemicalData, newUser);
    Long rsChemElemId = rsChemElement.getId();
    assertNotNull(rsChemElemId);
    assertEquals(field.getId(), (Long) rsChemElement.getParentId());
    chemicalData.setRsChemElementId(rsChemElemId);
    // now we'll save it; this checks read permission since we need to load an existing chem element
    rsChemElement = rsChemElementManager.saveChemElement(chemicalData, newUser);
    assertNotNull(rsChemElement);

    ChemicalImageDTO chemicalImageDTO = new ChemicalImageDTO(rsChemElemId, imageBase64);
    rsChemElement = rsChemElementManager.saveChemImage(chemicalImageDTO, newUser);
    assertNotNull(rsChemElement);
    assertNotNull(rsChemElement.getImageFileProperty());

    logoutAndLoginAs(other);
    assertThrows(
        AuthorizationException.class,
        () -> rsChemElementManager.saveChemElement(chemicalData, other));
    assertThrows(
        AuthorizationException.class,
        () -> rsChemElementManager.saveChemImage(chemicalImageDTO, other));
  }

  @Test
  public void testSaveGetMathElement() throws Exception {
    // happy case save a math element
    User newUser = createAndSaveRandomUser();
    User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(newUser, other);
    logoutAndLoginAs(newUser);
    RSMath anyMath = TestFactory.createAMathElement();
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(newUser, "any");
    RSMath savedMath =
        mediaMgr.saveMath(
            svgAsString(anyMath), sd.getFields().get(0).getId(), anyMath.getLatex(), null, newUser);
    assertNotNull(savedMath.getId());
    assertThat(savedMath.getMathSvg().getData()).hasSameSizeAs(anyMath.getMathSvg().getData());

    // update existing math element
    String newLatex = "\\sqrt(x)";
    RSMath updatedMath =
        mediaMgr.saveMath(
            svgAsString(anyMath),
            sd.getFields().get(0).getId(),
            newLatex,
            savedMath.getId(),
            newUser);
    assertEquals(newLatex, updatedMath.getLatex());
    assertEquals(savedMath.getId(), updatedMath.getId(), "The ids should be the same");

    logoutAndLoginAs(other);
    String svg = svgAsString(anyMath);
    Long fieldId = sd.getFields().get(0).getId();
    Long mathId = savedMath.getId();
    assertThrows(
        AuthorizationException.class,
        () -> mediaMgr.saveMath(svg, fieldId, newLatex, mathId, other));
  }

  @Test
  public void saveMathCannotOverwriteEquationInRecordCallerCannotEdit() throws Exception {
    User owner = createAndSaveRandomUser();
    User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner, other);
    RSMath anyMath = TestFactory.createAMathElement();
    String svg = svgAsString(anyMath);

    logoutAndLoginAs(owner);
    StructuredDocument ownerDoc = createBasicDocumentInRootFolderWithText(owner, "any");
    Long ownerMathId =
        mediaMgr.saveMath(svg, ownerDoc.getFields().get(0).getId(), "owner", null, owner).getId();

    logoutAndLoginAs(other);
    StructuredDocument otherDoc = createBasicDocumentInRootFolderWithText(other, "any");
    Long otherFieldId = otherDoc.getFields().get(0).getId();
    assertThrows(
        AuthorizationException.class,
        () -> mediaMgr.saveMath(svg, otherFieldId, "other", ownerMathId, other));

    logoutAndLoginAs(owner);
    assertEquals("owner", mathMgr.get(ownerMathId, null, owner, false).getLatex());
  }

  @Test
  public void saveMathOnSharedEquationNeedsEditAccessToItsRecord() throws Exception {
    User pi = createAndSaveAPi();
    User reader = createAndSaveRandomUser();
    User editor = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, reader, editor);
    Group group = createGroup("mathGroup", pi);
    addUsersToGroup(pi, group, reader, editor);
    String svg = svgAsString(TestFactory.createAMathElement());

    logoutAndLoginAs(pi);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(pi, "any");
    Long mathId = mediaMgr.saveMath(svg, doc.getFields().get(0).getId(), "pi", null, pi).getId();
    shareRecordWithUser(pi, doc, reader);
    shareRecordWithUserForEdit(pi, doc, editor);

    logoutAndLoginAs(reader);
    Long readerFieldId =
        createBasicDocumentInRootFolderWithText(reader, "any").getFields().get(0).getId();
    assertThrows(
        AuthorizationException.class,
        () -> mediaMgr.saveMath(svg, readerFieldId, "reader", mathId, reader));

    logoutAndLoginAs(editor);
    Long editorFieldId =
        createBasicDocumentInRootFolderWithText(editor, "any").getFields().get(0).getId();
    assertEquals(
        "editor", mediaMgr.saveMath(svg, editorFieldId, "editor", mathId, editor).getLatex());
  }

  private String svgAsString(RSMath anyMath) {
    return new String(anyMath.getMathSvg().getData(), StandardCharsets.UTF_8);
  }

  @Test
  public void gettingImage() throws IOException {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);
    EcatImage img = addImageToGallery(user);
    clearSessionAndEvictAll();

    assertNotNull(img.getWorkingImageFP());
    assertNotNull(img.getThumbnailImageFP());
    assertNull(img.getWorkingImage());

    assertNull(img.getImageThumbnailed());
  }

  @Test
  public void saveImageCheckOrientationMaintained() throws IOException {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);
    EcatImage img = addImageToGallery(user, "testimages/imageWithOrientationData.JPG");
    clearSessionAndEvictAll();
    assertNotNull(img.getWorkingImageFP());
    assertNotNull(img.getThumbnailImageFP());
    assertNull(img.getWorkingImage());
    assertNull(img.getImageThumbnailed());

    BufferedImage original =
        Thumbnails.of(fileStore.retrieve(img.getFileProperty()).get()).scale(1).asBufferedImage();
    BufferedImage scaled =
        Thumbnails.of(fileStore.retrieve(img.getWorkingImageFP()).get()).scale(1).asBufferedImage();

    double originalAspectRatio = (double) original.getWidth() / (double) original.getHeight();
    double workingImgAspectRatio = (double) scaled.getWidth() / (double) scaled.getHeight();

    assertThat(workingImgAspectRatio).isCloseTo(originalAspectRatio, within(0.1));
  }

  @Test
  public void malformedImageUploadAndReplaceBehaveAsToday() throws Exception {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);
    byte[] jpeg =
        IOUtils.toByteArray(RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("spray.jpg"));
    byte[] headerOnly = Arrays.copyOf(jpeg, indexOfFirstScan(jpeg));
    byte[] half = Arrays.copyOf(jpeg, jpeg.length / 2);

    EcatMediaFactory factory = AopTestUtils.getTargetObject(mediaFactory);
    factory.setResourceLoader(WEBAPP_RESOURCES);
    try {
      // the size is read, the missing pixels can't be scaled, so the 128 px jpg icon is used
      EcatImage headerOnlyImage =
          mediaMgr.saveNewImage("headerOnly.jpg", new ByteArrayInputStream(headerOnly), user, null);
      assertEquals(2000, headerOnlyImage.getWidth());
      assertEquals(1908, headerOnlyImage.getHeight());
      assertEquals(128, headerOnlyImage.getWidthResized());
      assertEquals(128, headerOnlyImage.getHeightResized());
      assertNotNull(headerOnlyImage.getWorkingImageFP());
      assertNotNull(headerOnlyImage.getThumbnailImageFP());

      EcatImage original =
          mediaMgr.saveNewImage("spray.jpg", new ByteArrayInputStream(jpeg), user, null);
      EcatImage replaced =
          (EcatImage)
              mediaMgr.updateMediaFile(
                  original.getId(), new ByteArrayInputStream(half), "half.jpg", user, null);
      assertEquals(2, replaced.getVersion());
      assertEquals(2000, replaced.getWidth());
      assertEquals(1908, replaced.getHeight());
      assertNotNull(replaced.getWorkingImageFP());
      assertNotNull(replaced.getThumbnailImageFP());
    } finally {
      factory.setResourceLoader(resourceLoader);
    }
  }

  private static int indexOfFirstScan(byte[] jpeg) {
    for (int i = 2; i < jpeg.length - 1; i++) {
      if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == 0xDA) {
        return i;
      }
    }
    throw new IllegalArgumentException("no SOS marker");
  }

  @Test
  public void insertOrAddCommentRequiresPermissionOnParentRecord() throws Exception {
    User anyUser = createAndSaveRandomUser();
    final User otherUser = createAndSaveRandomUser();
    logoutAndLoginAs(anyUser);
    initialiseContentWithEmptyContent(anyUser);
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(anyUser, "any");

    // now lets create a new comment
    final long fieldId = sd.getFields().iterator().next().getId();
    final EcatComment comm = mediaMgr.insertEcatComment(fieldId + "", "A comment", anyUser);
    assertNotNull(comm);
    mediaMgr.addEcatComment(fieldId + "", comm.getComId() + "", "comm1", anyUser);

    logoutAndLoginAs(otherUser);
    assertThrows(
        AuthorizationException.class,
        () -> mediaMgr.insertEcatComment(fieldId + "", "A comment", otherUser));
    String commentId = comm.getComId() + "";
    assertThrows(
        AuthorizationException.class,
        () -> mediaMgr.addEcatComment(fieldId + "", commentId, "A comment", otherUser));
  }

  @Test
  public void savingNewVersionOfEcatImage() throws IOException {

    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    InputStream picture1InputStream =
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("Picture1.png");
    EcatImage image = mediaMgr.saveNewImage("Picture1.png", picture1InputStream, user, null);
    assertNotNull(image.getId());
    assertEquals(1, image.getVersion());

    // Capture state before the update. In Hibernate 6 with persist()-based save(), the entity
    // returned from saveNewImage is the same managed 1st-level-cache instance that
    // updateMediaFile will later modify in-place, so comparing image.getXxx() after the update
    // would see new values.
    String imageNameBefore = image.getName();
    Date imageModDateBefore = image.getEditInfo().getModificationDate();
    Long imageSizeBefore = image.getSize();
    String imageFileNameBefore = image.getFileName();
    Long imageWorkingFPIdBefore = image.getWorkingImageFP().getId();
    Long imageThumbnailFPIdBefore = image.getThumbnailImageFP().getId();

    EcatImage updatedImage = updateImageInGallery(image.getId(), user);
    assertNotNull(updatedImage.getId());
    assertEquals(2, updatedImage.getVersion());

    // check that media file details are updated
    assertEquals(image.getId(), updatedImage.getId());
    assertEquals(image.getCreationDate(), updatedImage.getCreationDate());
    assertNotEquals(imageNameBefore, updatedImage.getName());
    assertNotEquals(imageModDateBefore, updatedImage.getEditInfo().getModificationDate());
    assertNotEquals(imageSizeBefore, (Object) updatedImage.getSize());

    // check that image details are updated
    assertNotEquals(imageFileNameBefore, updatedImage.getFileName());
    assertNotEquals(imageWorkingFPIdBefore, updatedImage.getWorkingImageFP().getId());
    assertNotEquals(imageThumbnailFPIdBefore, updatedImage.getThumbnailImageFP().getId());
  }

  @Test
  public void checkFilePropertyFilenameTruncationWhenSavingUnknownDoc() throws Exception {

    /* when saving a file with very long name the generated file property filename
     * may require truncation so it fits db column */

    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    // very long name scenario
    String longNameShortExtension =
        StringUtils.repeat("a", BaseRecord.DEFAULT_VARCHAR_LENGTH - 5) + ".docx";
    EcatDocumentFile doc =
        mediaMgr.saveNewDocument(
            longNameShortExtension,
            IOUtils.toInputStream("testInputStream", "UTF-8"),
            user,
            null,
            null);
    assertNotNull(doc);
    assertEquals(longNameShortExtension, doc.getName());
    String savedFPFilename = doc.getFileProperty().getFileName();
    assertThat(savedFPFilename).hasSize(BaseRecord.DEFAULT_VARCHAR_LENGTH);
    String expectedFPFilenameRegex =
        "a{" + (BaseRecord.DEFAULT_VARCHAR_LENGTH - 22) + "}\\.\\.\\._(\\d){13}\\.docx";
    assertThat(savedFPFilename)
        .as("unexpected filename: " + savedFPFilename)
        .matches(expectedFPFilenameRegex);

    // very long extension (filename part after last .) scenario
    String shorNameLongExtension =
        "test." + StringUtils.repeat("a", BaseRecord.DEFAULT_VARCHAR_LENGTH - 5);
    EcatDocumentFile doc2 =
        mediaMgr.saveNewDocument(
            shorNameLongExtension,
            IOUtils.toInputStream("testInputStream2", "UTF-8"),
            user,
            null,
            null);
    assertNotNull(doc2);
    assertEquals(shorNameLongExtension, doc2.getName());
    String savedFPFilename2 = doc2.getFileProperty().getFileName();
    assertThat(savedFPFilename2).hasSize(BaseRecord.DEFAULT_VARCHAR_LENGTH);
    String expectedFPFilename2Regex =
        "test_(\\d){13}\\.a{" + (BaseRecord.DEFAULT_VARCHAR_LENGTH - 19) + "}";
    assertThat(savedFPFilename2)
        .as("unexpected filename: " + savedFPFilename)
        .matches(expectedFPFilename2Regex);
  }

  @Test
  public void uploadNewVersionEnforceSameExtension() throws Exception {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    InputStream docInputStream =
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("MSattachment.doc");
    EcatDocumentFile doc =
        mediaMgr.saveNewDocument("MSattachment.doc", docInputStream, user, null, null);
    assertNotNull(doc.getId());
    assertEquals(1, doc.getVersion());

    InputStream csvInputStream = RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("csv.csv");
    Long documentId = doc.getId();
    assertThrows(
        IllegalArgumentException.class,
        () -> mediaMgr.updateMediaFile(documentId, csvInputStream, "csv.csv", user, null));

    // still, uploading legacy ms office formats (e.g. doc->docx) should be allowed
    InputStream docxInputStream =
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("PowerPasteTesting_RSpace.docx");
    EcatMediaFile updatedDoc =
        mediaMgr.updateMediaFile(
            doc.getId(), docxInputStream, "MSattachment_converted.docx", user, null);
    assertEquals(doc.getId(), updatedDoc.getId());
    assertEquals(2, updatedDoc.getVersion());

    // extension check should be case-insensitive; the first update closed its stream
    InputStream secondDocxInputStream =
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("PowerPasteTesting_RSpace.docx");
    EcatMediaFile updatedAgainDoc =
        mediaMgr.updateMediaFile(doc.getId(), secondDocxInputStream, "NEW_NAME.DOCX", user, null);
    assertEquals(doc.getId(), updatedAgainDoc.getId());
    assertEquals(3, updatedAgainDoc.getVersion());
  }

  @Test
  public void uploadRejectsNonImageContentWithImageExtension() throws Exception {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    byte[] jspContent = "<% out.println(\"jsp-probe\"); %>".getBytes(StandardCharsets.UTF_8);
    AtomicBoolean rejectedStreamClosed = new AtomicBoolean();
    InputStream rejectedStream =
        new FilterInputStream(new ByteArrayInputStream(jspContent)) {
          @Override
          public void close() throws IOException {
            rejectedStreamClosed.set(true);
            super.close();
          }
        };
    assertThrows(
        MediaContentMismatchException.class,
        () -> mediaMgr.saveNewImage("image.jpg", rejectedStream, user, null));
    assertTrue(rejectedStreamClosed.get());

    AtomicBoolean failingStreamClosed = new AtomicBoolean();
    InputStream failingStream =
        new FilterInputStream(new ByteArrayInputStream(jspContent)) {
          @Override
          public int read(byte[] bytes, int offset, int length) throws IOException {
            throw new IOException("simulated upload read failure");
          }

          @Override
          public void close() throws IOException {
            failingStreamClosed.set(true);
            super.close();
          }
        };
    assertThrows(
        IOException.class, () -> mediaMgr.saveNewImage("image.jpg", failingStream, user, null));
    assertTrue(failingStreamClosed.get());

    // updating an existing image with non-image content is also rejected
    InputStream pictureIS = RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("Picture1.png");
    EcatImage image = mediaMgr.saveNewImage("Picture1.png", pictureIS, user, null);
    Long imageId = image.getId();
    ByteArrayInputStream replacementContent = new ByteArrayInputStream(jspContent);
    assertThrows(
        MediaContentMismatchException.class,
        () -> mediaMgr.updateMediaFile(imageId, replacementContent, "Picture1.png", user, null));
  }

  @Test
  public void uploadNewVersionChecksMsOfficeLock() throws Exception {

    MediaFileLockHandler lockHandler = mediaMgr.getLockHandler();
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    InputStream pictureIS = RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("Picture1.png");
    EcatImage image = mediaMgr.saveNewImage("Picture1.png", pictureIS, user, null);
    assertNotNull(image.getId());
    assertEquals(1, image.getVersion());

    // lock the file for MS Office operations
    String lockId = "testLock";
    lockHandler.lock(image.getGlobalIdentifier(), lockId);

    // doesn't work if file is locked and no lock is provided
    Long imageId = image.getId();
    assertThrows(
        IllegalStateException.class,
        () -> mediaMgr.updateMediaFile(imageId, pictureIS, "Picture1.png", user, null));

    // works if correct lock is provided
    InputStream pictureIS2 =
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("Picture1.png");
    EcatMediaFile image2 =
        mediaMgr.updateMediaFile(image.getId(), pictureIS2, "Picture1.png", user, lockId);
    assertEquals(2, image2.getVersion());

    // works again after unlocking
    lockHandler.unlock(image.getGlobalIdentifier(), lockId);
    InputStream pictureIS3 =
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("Picture1.png");
    EcatMediaFile image3 =
        mediaMgr.updateMediaFile(image.getId(), pictureIS3, "Picture1.png", user, null);
    assertEquals(3, image3.getVersion());
  }

  @Test
  public void uploadNewVersionOfAttachmentInSharedDocument() throws Exception {

    User owner = createAndSaveAPi();
    User otherUser = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner, otherUser);

    Group group = createGroup("mediaGroup", owner);
    addUsersToGroup(owner, group, otherUser);

    // create document with attachment
    logoutAndLoginAs(owner);
    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(owner, "any");
    Field field = basicDoc.getFields().iterator().next();

    File txtFile = RSpaceTestUtils.getAnyAttachment();
    EcatDocumentFile docFile = addAttachmentDocumentToField(txtFile, field, owner);
    assertNotNull(docFile);
    assertEquals(1, docFile.getVersion());

    // confirm other user has no permissions to attachment
    logoutAndLoginAs(otherUser);
    assertFalse(
        permissionUtils.isPermittedViaMediaLinksToRecords(docFile, PermissionType.READ, otherUser));
    assertFalse(
        permissionUtils.isPermittedViaMediaLinksToRecords(
            docFile, PermissionType.WRITE, otherUser));

    // owner shares doc with read permission
    logoutAndLoginAs(owner);
    shareRecordWithGroup(owner, group, basicDoc);
    List<RecordGroupSharing> sharingInfos = sharingMgr.getRecordSharingInfo(basicDoc.getId());
    assertThat(sharingInfos).hasSize(1);
    RecordGroupSharing basicDocSharingInfo = sharingInfos.get(0);

    // owner can upload new version of attachment
    EcatMediaFile updatedDocFile =
        mediaMgr.updateMediaFile(
            docFile.getId(), new FileInputStream(txtFile), txtFile.getName(), owner, null);
    assertNotNull(updatedDocFile);
    assertEquals(2, updatedDocFile.getVersion());

    // otherUser should get read permission to attachment
    logoutAndLoginAs(otherUser);
    assertTrue(
        permissionUtils.isPermittedViaMediaLinksToRecords(docFile, PermissionType.READ, otherUser));
    assertFalse(
        permissionUtils.isPermittedViaMediaLinksToRecords(
            docFile, PermissionType.WRITE, otherUser));

    // otherUser can't upload new version, as have only read permission
    Long documentId = docFile.getId();
    String fileName = txtFile.getName();
    try (FileInputStream replacementContent = new FileInputStream(txtFile)) {
      assertThrows(
          AuthorizationException.class,
          () ->
              mediaMgr.updateMediaFile(documentId, replacementContent, fileName, otherUser, null));
    }

    // owner shares with edit permission
    logoutAndLoginAs(owner);
    sharingMgr.updatePermissionForRecord(basicDocSharingInfo.getId(), "write", owner.getUsername());

    // otherUser should get read permission to attachment
    logoutAndLoginAs(otherUser);
    assertTrue(
        permissionUtils.isPermittedViaMediaLinksToRecords(docFile, PermissionType.READ, otherUser));
    assertTrue(
        permissionUtils.isPermittedViaMediaLinksToRecords(
            docFile, PermissionType.WRITE, otherUser));

    // otherUser can upload new version of attachment shared for edit
    EcatMediaFile docFileUpdatedByOtherUser =
        mediaMgr.updateMediaFile(
            docFile.getId(), new FileInputStream(txtFile), txtFile.getName(), otherUser, null);
    assertNotNull(docFileUpdatedByOtherUser);
    assertEquals(3, docFileUpdatedByOtherUser.getVersion());
  }
}
