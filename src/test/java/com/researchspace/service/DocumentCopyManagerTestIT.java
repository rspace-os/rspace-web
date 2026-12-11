package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.MediaUtils;
import com.researchspace.dao.EcatImageAnnotationDao;
import com.researchspace.dao.FormDao;
import com.researchspace.dao.NfsDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.dao.RSMathDao;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.EcatComment;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatImageAnnotation;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.RSMath;
import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.StoichiometryDTO;
import com.researchspace.model.field.Field;
import com.researchspace.model.netfiles.NfsFieldLink;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.stoichiometry.Stoichiometry;
import com.researchspace.model.views.RecordCopyResult;
import com.researchspace.service.archive.export.StoichiometryReader;
import com.researchspace.testutils.SpringTransactionalTest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.commons.io.IOUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class DocumentCopyManagerTestIT extends SpringTransactionalTest {

  private User user;

  @Autowired private RichTextUpdater updater;
  @Autowired private EcatImageAnnotationDao imageAnnotationDao;
  @Autowired private RSChemElementDao chemDao;
  @Autowired private RSMathDao mathDao;
  @Autowired private FormDao formDao;
  @Autowired private DocumentCopyManager documentCopyManager;
  @Autowired private StoichiometryManager stoichiometryMgr;
  @Autowired private StoichiometryService stoichiometryService;
  @Autowired private NfsDao nfsDao;

  @BeforeEach
  public void setUp() throws IllegalAddChildOperation {
    user = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    flushDatabaseState();
    initialiseContentWithExampleContent(user);
    assertTrue(user.isContentInitialized());
    logoutAndLoginAs(user);
  }

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  public void copyKeepsAnnotatedAndRawCopiesOfOneImageSeparate() throws Exception {
    StructuredDocument document = createBasicDocumentInRootFolderWithText(user, "any");
    EcatImageAnnotation original =
        addAnnotatedAndRawCopiesOfImageToField(document.getFields().get(0), user);

    StructuredDocument copy =
        (StructuredDocument) documentCopyManager.copy(document, "copy", user, null).getUniqueCopy();

    Field copiedField = copy.getFields().get(0);
    List<EcatImageAnnotation> copiedAnnotations =
        imageAnnotationDao.getAllImageAnnotationsFromField(copiedField.getId());
    assertThat(copiedAnnotations).hasSize(1);
    EcatImageAnnotation copiedAnnotation = copiedAnnotations.get(0);
    assertNotEquals(original.getId(), copiedAnnotation.getId());
    assertEquals(original.getAnnotations(), copiedAnnotation.getAnnotations());
    Elements images = Jsoup.parse(copiedField.getFieldData()).select("img.imageDropped");
    assertThat(images).hasSize(2);
    assertEquals(copiedAnnotation.getId() + "", images.get(0).attr("data-id"));
    assertEquals(images.get(0).id(), images.get(1).id());
    assertFalse(images.get(1).hasAttr("data-id"));
    assertThat(images.get(1).attr("src"))
        .startsWith("/thumbnail/data")
        .contains("sourceId=" + original.getImageId() + "&")
        .contains("sourceParentId=" + copiedField.getId() + "&");
  }

  @Test
  public void copiedLegacyLinkShowsTheCopyOfTheAnnotationItShowedBefore() throws Exception {
    StructuredDocument document = createBasicDocumentInRootFolderWithText(user, "any");
    Field field = document.getFields().get(0);
    EcatImage image = addImageToGallery(user);
    EcatImageAnnotation older = importAnnotation(field, image, "older");
    EcatImageAnnotation newer = importAnnotation(field, image, "newer");
    String compositeId = field.getId() + "-" + image.getId();
    // the newer annotation's explicit link comes first, so the parser lists it first
    field.setFieldData(
        updater.generateAnnotatedImageElement(newer, field.getId() + "")
            + "<img id=\""
            + compositeId
            + "\" class=\"imageDropped\" src=\"/image/getImage/"
            + compositeId
            + "/1\" alt=\"image\" />");
    recordMgr.save(document, user);

    StructuredDocument copy =
        (StructuredDocument) documentCopyManager.copy(document, "copy", user, null).getUniqueCopy();

    Field copiedField = copy.getFields().get(0);
    Elements images = Jsoup.parse(copiedField.getFieldData()).select("img.imageDropped");
    assertEquals(newer.getAnnotations(), annotationShownBy(images.get(0)).getAnnotations());
    EcatImageAnnotation copyOfOlder = annotationShownBy(images.get(1));
    assertEquals(copiedField.getId(), copyOfOlder.getParentId());
    assertEquals(older.getAnnotations(), copyOfOlder.getAnnotations());
  }

  @Test
  public void pastedLegacyLinkShowsTheCopyOfItsDrawingBesideAnotherDrawingOfTheImage()
      throws Exception {
    EcatImage image = addImageToGallery(user);
    StructuredDocument destination = createBasicDocumentInRootFolderWithText(user, "any");
    Field destinationField = destination.getFields().get(0);
    EcatImageAnnotation destinationDrawing = importAnnotation(destinationField, image, "existing");
    destinationField.setFieldData(
        updater.generateAnnotatedImageElement(destinationDrawing, destinationField.getId() + ""));
    recordMgr.save(destination, user);
    StructuredDocument source = createBasicDocumentInRootFolderWithText(user, "any");
    Field sourceField = source.getFields().get(0);
    EcatImageAnnotation sourceDrawing = importAnnotation(sourceField, image, "pasted");
    String compositeId = sourceField.getId() + "-" + image.getId();
    String legacyLink =
        "<img id=\""
            + compositeId
            + "\" class=\"imageDropped\" src=\"/image/getImage/"
            + compositeId
            + "/1\" alt=\"image\" />";

    String pasted =
        recordMgr.copyRSpaceContentIntoField(legacyLink, destinationField.getId(), user);

    EcatImageAnnotation shown = annotationShownBy(Jsoup.parse(pasted).selectFirst("img"));
    assertNotEquals(sourceDrawing.getId(), shown.getId());
    assertEquals(destinationField.getId(), shown.getParentId());
    assertEquals(sourceDrawing.getAnnotations(), shown.getAnnotations());
    Element existingLink =
        Jsoup.parse(fieldMgr.get(destinationField.getId(), user).get().getFieldData())
            .selectFirst("img");
    assertEquals(destinationDrawing.getId(), annotationShownBy(existingLink).getId());
  }

  /** The annotation an image link shows, resolved as the field parser resolves it. */
  private EcatImageAnnotation annotationShownBy(Element image) {
    if (image.hasAttr("data-id")) {
      return imageAnnotationDao.get(Long.valueOf(image.attr("data-id")));
    }
    String[] fieldAndImage = image.id().split("-");
    return imageAnnotationDao.getFromParentIdAndImageId(
        Long.valueOf(fieldAndImage[0]), Long.valueOf(fieldAndImage[1]));
  }

  private EcatImageAnnotation importAnnotation(Field field, EcatImage image, String drawing)
      throws IOException {
    return mediaMgr.importImageAnnotation(
        getPngImageStream(),
        getTestZwibblerAnnotationString(drawing),
        field.getId(),
        field.getStructuredDocument(),
        image.getId());
  }

  @Test
  public void copyCopiesAnAnnotationSharedByTwoLinksOnce() throws Exception {
    StructuredDocument document = createBasicDocumentInRootFolderWithText(user, "any");
    Field field = document.getFields().get(0);
    EcatImageAnnotation annotation = importImageAnnotation(addImageToGallery(user), field);
    String link = updater.generateAnnotatedImageElement(annotation, field.getId() + "");
    field.setFieldData(link + link);
    recordMgr.save(document, user);

    StructuredDocument copy =
        (StructuredDocument) documentCopyManager.copy(document, "copy", user, null).getUniqueCopy();

    Field copiedField = copy.getFields().get(0);
    List<EcatImageAnnotation> copiedAnnotations =
        imageAnnotationDao.getAllImageAnnotationsFromField(copiedField.getId());
    assertThat(copiedAnnotations).hasSize(1);
    Elements images = Jsoup.parse(copiedField.getFieldData()).select("img.imageDropped");
    assertThat(images).hasSize(2);
    for (Element image : images) {
      assertEquals(copiedAnnotations.get(0).getId() + "", image.attr("data-id"));
    }
  }

  @Test
  public void testCopyStructuredDocument() throws Exception {
    Folder root = user.getRootFolder();
    int numberb4 = folderMgr.getFolderChildrenIds(root).size();
    flushDatabaseState();
    long numb4InDB =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    RSForm anyForm = formDao.getAll().get(0);
    StructuredDocument document =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);

    Field txtFld = document.getTextFields().get(0);

    // two types of annotation
    EcatImageAnnotation ann = addImageAnnotationToField(document, txtFld, user);
    EcatImageAnnotation sketch = addSketchToField(document, txtFld);

    String commentText = "comment";
    addCommentToTextField(document, txtFld, commentText);

    StructuredDocument linkTarget = createBasicDocumentInRootFolderWithText(user, "linkTargetDoc");
    addInternalLinkToField(txtFld, linkTarget);
    assertThat(internalLinkDao.getLinksPointingToRecord(linkTarget.getId())).hasSize(1);

    InputStream molInput = getClass().getResourceAsStream("/TestResources/Amfetamine.mol");
    String chemElementMolString = IOUtils.toString(molInput, StandardCharsets.UTF_8);
    molInput.close();

    RSChemElement origChemElement = addChemElementToField(document, txtFld, chemElementMolString);
    final String originalChemString = origChemElement.getChemElements();
    int originalChemEls = chemDao.getAll().size();

    RSMath origMath = addMathToField(txtFld, user);
    final int originalMathEls = mathDao.getAll().size();

    // now actually do the copy
    String copyName = "newcopy";
    StructuredDocument copy =
        (StructuredDocument)
            documentCopyManager.copy(document, copyName, user, null).getUniqueCopy();
    assertEquals(copyName, copy.getName());
    assertEquals(document.getIconId(), copy.getIconId());

    Field txtFldCpy = copy.getTextFields().get(0);
    List<EcatImageAnnotation> anns =
        imageAnnotationDao.getAllImageAnnotationsFromField(txtFldCpy.getId());
    assertThat(anns).hasSize(2);
    // annotation points to new field and record
    assertEquals(txtFldCpy.getId(), anns.get(0).getParentId());
    assertEquals(copy, anns.get(0).getRecord());
    // sketch should not contain original ID
    assertNotEquals(txtFldCpy.getId(), sketch.getId());
    // internal link entity should be copied
    assertThat(internalLinkDao.getLinksPointingToRecord(linkTarget.getId())).hasSize(2);

    // now we'll alter the original, and check that the copy is unaffected.
    final String originalAnnotation = ann.getAnnotations();
    ann.setTextAnnotations("NEW_ANNOTATIONS");
    imageAnnotationDao.save(ann);

    // reload copy
    EcatImageAnnotation copyAnnotation = imageAnnotationDao.get(anns.get(1).getId());
    // sanity check that we've not loaded the original annotation again
    assertNotEquals(copyAnnotation.getId(), ann.getId());
    // copy is unaffected.
    assertEquals(originalAnnotation, copyAnnotation.getAnnotations());

    // check chem element was copied
    assertThat(chemDao.getAll()).hasSize(originalChemEls + 1);
    List<RSChemElement> copiedEls = chemDao.getAllChemElementsFromField(txtFldCpy.getId());
    assertThat(copiedEls).hasSize(1);
    assertEquals(copy, copiedEls.get(0).getRecord());
    assertNotEquals(copiedEls.get(0).getId(), origChemElement.getId());

    // now alter the copy
    copiedEls.get(0).setChemElements("Changed");
    chemDao.save(copiedEls.get(0));
    // now reload the original, check is unaffected by altering the copy
    RSChemElement origChemElementReloaded = chemDao.get(origChemElement.getId());
    assertEquals(originalChemString, origChemElement.getChemElements());

    // check math element was copied
    assertThat(mathDao.getAll()).hasSize(originalMathEls + 1);
    List<RSMath> mathCopiedEls = mathDao.getAllMathElementsFromField(txtFldCpy.getId());
    assertThat(mathCopiedEls).hasSize(1);
    assertEquals(copy, mathCopiedEls.get(0).getRecord());
    assertNotSame(mathCopiedEls.get(0).getId(), origMath.getId());

    // now alter copy:
    mathCopiedEls.get(0).setLatex("23 +45");
    mathDao.save(mathCopiedEls.get(0));
    RSMath originalReloaded = mathDao.get(origMath.getId());
    assertEquals(origMath.getLatex(), originalReloaded.getLatex());

    // check the comment was copied
    List<EcatComment> copiedComments = commentsDao.getCommentAll(txtFldCpy.getId());
    assertThat(copiedComments).hasSize(1);
    assertEquals(copy, copiedComments.get(0).getRecord());
    assertEquals(commentText, copiedComments.get(0).getItems().get(0).getItemContent());

    // now add new item to copied comment...
    EcatComment copied = copiedComments.get(0);
    EcatCommentItem item2 = new EcatCommentItem();
    item2.setItemContent("new text in copy");
    copied.addCommentItem(item2);
    commentsDao.save(copied);
    // now, update comment and check original comment still unchanged.
    List<EcatComment> originalComments = commentsDao.getCommentAll(txtFld.getId());
    EcatComment comment1 = originalComments.get(0);
    assertThat(comment1.getItems()).hasSize(1);
    assertEquals(commentText, comment1.getItems().get(0).getItemContent());

    flushDatabaseState();
    int numberAfter = folderMgr.getFolderChildrenIds(root).size();
    // original + copy + linkTarget
    assertEquals(numberb4 + 2, numberAfter);
    assertEquals(
        numb4InDB + 2,
        recordMgr
            .listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION)
            .getTotalHits()
            .intValue());

    assertColumnIndicesAreTheSameForFieldsAndFormss(copy);
  }

  @Test
  public void testCopyStructuredDocumentUpdatesReactionLinkedStoichiometryReference()
      throws Exception {
    RSForm anyForm = formDao.getAll().get(0);
    StructuredDocument document =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), anyForm.getId(), user);
    Field textField = document.getTextFields().get(0);

    InputStream molInput = getClass().getResourceAsStream("/TestResources/Amfetamine.mol");
    String chemElementMolString = IOUtils.toString(molInput, StandardCharsets.UTF_8);
    molInput.close();

    RSChemElement originalChem = addChemElementToField(document, textField, chemElementMolString);
    Stoichiometry originalStoichiometry = createReactionLinkedStoichiometry(document, originalChem);
    Long originalRevision = 5L;
    textField.setFieldData(
        createReactionLinkedStoichiometryHtml(
            originalChem.getId(), originalStoichiometry.getId(), originalRevision));
    fieldMgr.save(textField, user);

    StructuredDocument copy =
        (StructuredDocument) documentCopyManager.copy(document, "copy", user, null).getUniqueCopy();
    Field copiedField = copy.getTextFields().get(0);
    List<RSChemElement> copiedChemElements =
        chemDao.getAllChemElementsFromField(copiedField.getId());
    assertThat(copiedChemElements).hasSize(1);

    List<StoichiometryDTO> copiedRefs =
        new StoichiometryReader()
            .extractStoichiometriesFromFieldContents(copiedField.getFieldData());
    assertThat(copiedRefs).hasSize(1);
    assertNotEquals(originalStoichiometry.getId(), copiedRefs.get(0).getId());
    assertNull(copiedRefs.get(0).getRevision());

    Stoichiometry copiedStoichiometry = stoichiometryMgr.get(copiedRefs.get(0).getId());
    assertEquals(copy.getId(), copiedStoichiometry.getRecord().getId());
    assertEquals(
        copiedChemElements.get(0).getId(), copiedStoichiometry.getParentReaction().getId());
  }

  @Test
  public void testCopyStructuredDocumentUpdatesStandaloneStoichiometryReference() throws Exception {
    RSForm anyForm = formDao.getAll().get(0);
    StructuredDocument document =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), anyForm.getId(), user);
    Field textField = document.getTextFields().get(0);

    Stoichiometry originalStoichiometry = stoichiometryService.createEmpty(document.getId(), user);
    Long originalRevision = 2L;
    textField.setFieldData(
        createStandaloneStoichiometryHtml(originalStoichiometry.getId(), originalRevision));
    fieldMgr.save(textField, user);

    StructuredDocument copy =
        (StructuredDocument) documentCopyManager.copy(document, "copy", user, null).getUniqueCopy();
    Field copiedField = copy.getTextFields().get(0);

    List<StoichiometryDTO> copiedRefs =
        new StoichiometryReader()
            .extractStoichiometriesFromFieldContents(copiedField.getFieldData());
    assertThat(copiedRefs).hasSize(1);
    assertNotEquals(originalStoichiometry.getId(), copiedRefs.get(0).getId());
    assertNull(copiedRefs.get(0).getRevision());

    Stoichiometry copiedStoichiometry = stoichiometryMgr.get(copiedRefs.get(0).getId());
    assertEquals(copy.getId(), copiedStoichiometry.getRecord().getId());
    assertNull(copiedStoichiometry.getParentReaction());
  }

  @Test
  public void copyingADocumentIndexesTheCopysFilestoreLinks() throws Exception {
    NfsFileStore store = savedS3Store(user);
    StructuredDocument original =
        createBasicDocumentInRootFolderWithText(user, nfsLink(store, "/XRD/run.dat"));
    // the original was written directly, so only the copy hook can produce a row
    assertThat(nfsDao.getFieldLinks(original.getFields().get(0).getId())).isEmpty();

    RecordCopyResult result = recordMgr.copy(original.getId(), "copy", user, null);
    StructuredDocument copy = (StructuredDocument) result.getCopy(original);

    List<NfsFieldLink> rows = nfsDao.getFieldLinks(copy.getTextFields().get(0).getId());
    assertThat(rows).hasSize(1);
    assertEquals("data/XRD/run.dat", rows.get(0).getAbsolutePath());
  }

  @Test
  public void templateFromADocumentHasNoRowsForTheFieldsItLeavesOut() throws Exception {
    NfsFileStore store = savedS3Store(user);
    StructuredDocument doc =
        createBasicDocumentInRootFolderWithText(user, nfsLink(store, "/run.dat"));

    StructuredDocument template =
        recordMgr.createTemplateFromDocument(doc.getId(), List.of(), user, "template");

    assertThat(nfsDao.getFieldLinks(template.getTextFields().get(0).getId())).isEmpty();
  }

  @Test
  public void templateFromADocumentKeepsTheRowsOfTheFieldsItKeeps() throws Exception {
    NfsFileStore store = savedS3Store(user);
    StructuredDocument doc =
        createBasicDocumentInRootFolderWithText(user, nfsLink(store, "/run.dat"));

    StructuredDocument template =
        recordMgr.createTemplateFromDocument(
            doc.getId(), List.of(doc.getFields().get(0).getId()), user, "template");

    assertThat(nfsDao.getFieldLinks(template.getTextFields().get(0).getId())).hasSize(1);
  }

  @Test
  public void pastingIntoAFieldKeepsTheFieldsFilestoreLinkRows() throws Exception {
    NfsFileStore store = savedS3Store(user);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text");
    Long fieldId = doc.getFields().get(0).getId();
    recordMgr.saveTemporaryDocument(fieldId, user, nfsLink(store, "/run.dat"));
    assertThat(nfsDao.getFieldLinks(fieldId)).hasSize(1);

    recordMgr.copyRSpaceContentIntoField("<p>pasted</p>", fieldId, user);

    assertThat(nfsDao.getFieldLinks(fieldId)).hasSize(1);
  }

  private RSChemElement addChemElementToField(StructuredDocument record, Field field, String mol) {
    RSChemElement chem = new RSChemElement();
    chem.setChemElements(mol);
    chem.setParentId(field.getId());
    chem.setRecord(record);
    chem.setSmilesString("smiles");
    chem.setChemElementsFormat(ChemElementsFormat.MOL);
    chemDao.save(chem);

    String chemContent =
        updater.generateURLStringForRSChemElementLink(chem.getId(), field.getId(), 50, 50);
    field.setFieldData(field.getFieldData() + " and chem " + chemContent);
    recordDao.save(record); // with updated field

    return chem;
  }

  private Stoichiometry createReactionLinkedStoichiometry(
      StructuredDocument document, RSChemElement originalChem) {
    Stoichiometry stoichiometry = stoichiometryMgr.createEmpty(document, user);
    stoichiometry.setParentReaction(originalChem);
    return stoichiometryMgr.save(stoichiometry);
  }

  private String createReactionLinkedStoichiometryHtml(
      Long chemElementId, Long stoichiometryId, Long stoichiometryRevision) {
    return "<img id=\""
        + chemElementId
        + "\" class=\"chem\" src=\"/chemical/getImageChem/"
        + chemElementId
        + "/1\" data-stoichiometry-table='{\"id\":"
        + stoichiometryId
        + ",\"revision\":"
        + stoichiometryRevision
        + "}' alt=\"image\"/>";
  }

  private String createStandaloneStoichiometryHtml(
      Long stoichiometryId, Long stoichiometryRevision) {
    return "<div data-stoichiometry-table-only=\"true\" data-stoichiometry-table='{\"id\":"
        + stoichiometryId
        + ",\"revision\":"
        + stoichiometryRevision
        + "}'>placeholder</div>";
  }

  private EcatImageAnnotation addSketchToField(StructuredDocument parent, Field txtFld) {
    EcatImageAnnotation sketch = new EcatImageAnnotation();
    sketch.setParentId(txtFld.getId());
    sketch.setRecord(txtFld.getStructuredDocument());
    assertTrue(sketch.isSketch());
    imageAnnotationDao.save(sketch);

    String sketchContent = updater.generateImgLinkForSketch(sketch);
    txtFld.setFieldData(txtFld.getFieldData() + " and sketch " + sketchContent);
    recordDao.save(parent); // with updated field
    return sketch;
  }

  private void addCommentToTextField(StructuredDocument parent, Field txtFld, String commentText) {
    EcatComment ecatCmmnt = new EcatComment();
    EcatCommentItem item = new EcatCommentItem();
    item.setItemContent(commentText);
    ecatCmmnt.addCommentItem(item);
    ecatCmmnt.setParentId(txtFld.getId());
    ecatCmmnt.setRecord(parent);
    commentsDao.addComment(ecatCmmnt);

    String commentContent = updater.generateURLStringForCommentLink("" + ecatCmmnt.getId());
    txtFld.setFieldData(txtFld.getFieldData() + " and comment " + commentContent);
    recordDao.save(parent); // with updated field
  }

  @Test
  public void testCopyFolderWithMediaFiles() throws IOException {
    // Create sub folder in gallery folder
    Folder originalFolder = createImgGallerySubfolder("images-folder-test", user);
    Folder imageGalleryFolder =
        recordMgr.getGalleryMediaFolderForUser(MediaUtils.IMAGES_MEDIA_FLDER_NAME, user);
    // Add media files to new folder
    addImageToGalleryFolder(originalFolder, user);
    // Copy folder
    RecordCopyResult copyResult =
        folderMgr.copy(originalFolder.getId(), user, "images-folder-test_copy");
    // assert copied folder contains correct files/copies are intact
    Folder copiedFolder = (Folder) copyResult.getCopy(originalFolder);
    assertEquals("images-folder-test_copy", copiedFolder.getName());
    assertEquals(1, getRecordCountInFolderForUser(copiedFolder.getId()));
  }
}
