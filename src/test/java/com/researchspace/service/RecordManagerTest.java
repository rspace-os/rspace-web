package com.researchspace.service;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static com.researchspace.core.util.MediaUtils.IMAGES_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.core.util.TransformerUtils.toSet;
import static com.researchspace.model.record.BaseRecord.DEFAULT_VARCHAR_LENGTH;
import static com.researchspace.testutils.RSpaceTestUtils.login;
import static com.researchspace.testutils.RSpaceTestUtils.logoutCurrUserAndLoginAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiListOfMaterials;
import com.researchspace.api.v1.model.ApiMaterialUsage;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.archive.ArchivalDocument;
import com.researchspace.archive.elninventory.ArchivalMaterialUsage;
import com.researchspace.archive.model.ArchiveModelFactory;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.core.util.IPagination;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.MediaUtils;
import com.researchspace.core.util.SortOrder;
import com.researchspace.core.util.TransformerUtils;
import com.researchspace.dao.FieldDao;
import com.researchspace.dao.FormDao;
import com.researchspace.linkedelements.FieldContents;
import com.researchspace.linkedelements.FieldElementLinkPairs;
import com.researchspace.linkedelements.FieldParser;
import com.researchspace.model.EcatComment;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatImageAnnotation;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.EditStatus;
import com.researchspace.model.FieldAttachment;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.RSMath;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.Version;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dtos.GalleryFilterCriteria;
import com.researchspace.model.dtos.WorkspaceFilters;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.TextField;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.permissions.ACLElement;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.model.record.DeltaType;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.ImportOverride;
import com.researchspace.model.record.LinkedFieldsToMediaRecordInitPolicy;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.RecordToFolder;
import com.researchspace.model.record.Snippet;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.FolderRecordPair;
import com.researchspace.model.views.RSpaceDocView;
import com.researchspace.model.views.RecordCopyResult;
import com.researchspace.model.views.RecordTypeFilter;
import com.researchspace.model.views.ServiceOperationResult;
import com.researchspace.service.impl.ContentInitializerForDevRunManager;
import com.researchspace.service.inventory.InventoryIdentifierApiManager;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import com.researchspace.testutils.TestGroup;
import com.researchspace.webapp.integrations.datacite.DataCiteConnectorDummy;
import java.io.IOException;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectRetrievalFailureException;

/**
 * This test case uses real objects and a rollbacked transaction - it is an acceptance test for the
 * service layer but doesn't actually commit to the DB. A test executes within a single hibernate
 * session.
 */
public class RecordManagerTest extends SpringTransactionalTest {

  private @Autowired RecordDeletionManager deletionManager;
  private @Autowired EcatCommentManager commentManager;
  private @Autowired BaseRecordAdaptable baseRecordAdapter;
  private @Autowired FieldDao fieldDao;
  private @Autowired FieldParser fieldParser;
  private @Autowired FormDao formDao;
  private @Autowired InventoryIdentifierApiManager inventoryIdentifierApiMgr;
  private @Autowired IPermissionUtils permissionUtils;
  private @Autowired SharingHandler sharingHandler;

  private RSForm anyForm;
  private User user;
  private User anotherUser;
  private PaginationCriteria<BaseRecord> pgCrit =
      PaginationCriteria.createDefaultForClass(BaseRecord.class);

  private Folder parent = null;
  private Notebook notebook = null;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    user = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    initialiseContentWithExampleContent(user);
    assertTrue(user.isContentInitialized());

    anotherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("anotherUser"));
    initialiseContentWithEmptyContent(anotherUser);
    assertTrue(anotherUser.isContentInitialized());

    logoutAndLoginAs(user);
    parent = TestFactory.createAFolder("parent", user);
    parent.setId(1L);
    notebook = TestFactory.createANotebook("notebook", user);
    notebook.setId(2L);

    inventoryIdentifierApiMgr.setDataCiteConnector(new DataCiteConnectorDummy());
  }

  @AfterEach
  public void tearDown() throws Exception {
    RSpaceTestUtils.logout();
    super.tearDown();
  }

  @Test
  public void testInitialSetup() throws Exception {
    final int galleryFolders = 8;
    Folder mediaRecord = folderDao.getGalleryRootFolderForUser(user);
    assertTrue(mediaRecord.isSystemFolder());
    assertThat(folderDao.getChildren(mediaRecord)).hasSize(galleryFolders);
    assertThat(folderDao.getSubFolders(mediaRecord)).allMatch(subF -> subF.isSystemFolder());

    Folder imges = recordMgr.getGalleryMediaFolderForUser(IMAGES_MEDIA_FLDER_NAME, user);
    List<BaseRecord> imgGalleryContent = folderDao.getChildren(imges);
    assertThat(imgGalleryContent).hasSize(2); // 'examples' folder + apifolder only

    Folder examplesGallery =
        (Folder)
            imgGalleryContent.stream()
                .filter(f -> f.getName().equals(MediaUtils.IMAGES_EXAMPLES_MEDIA_FLDER_NAME))
                .findFirst()
                .get();
    assertThat(folderDao.getChildren(examplesGallery)).hasSizeGreaterThan(1);
  }

  @Test
  public void testAllGallerySubfoldersHaveSystemType() {
    Folder galleryRoot = folderDao.getGalleryRootFolderForUser(user);
    for (BaseRecord child : folderDao.getChildren(galleryRoot)) {
      assertTrue(child.hasType(RecordType.SYSTEM));
      if (child.isFolder()) {
        assertTrue(((Folder) child).isSystemFolder());
      }
    }
  }

  @Test
  public void searchResultsBasic() throws Exception {
    final int defPag = IPagination.DEFAULT_RESULTS_PERPAGE;
    Folder root = user.getRootFolder();
    anyForm = formDao.getAll().get(0);
    long numb4InDB =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    // add page full of folders
    addNFoldersAndMRecords(root, defPag, 4, user, anyForm);
    long totalRecordNumber = defPag + 4 + numb4InDB;
    ISearchResults<BaseRecord> res =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION);
    assertEquals((int) totalRecordNumber, res.getTotalHits().intValue());

    assertThat(res.getResults()).hasSize(IPagination.DEFAULT_RESULTS_PERPAGE);
    assertEquals((res.getTotalHits().intValue() / defPag) + 1, res.getTotalPages().intValue());

    // last page should have less elements
    pgCrit.setPageNumber((long) (totalRecordNumber / IPagination.DEFAULT_RESULTS_PERPAGE));
    ISearchResults<BaseRecord> res2 = recordMgr.listFolderRecords(root.getId(), pgCrit, null);
    assertEquals(totalRecordNumber % IPagination.DEFAULT_RESULTS_PERPAGE, res2.getResults().size());
  }

  @Test
  public void searchResultsByRecordTypeFilter() throws Exception {
    Folder root = user.getRootFolder();
    anyForm = formDao.getAll().get(0);
    EnumSet<RecordType> foldersOnly = EnumSet.of(RecordType.FOLDER);
    RecordTypeFilter foldersOnlyFilter = new RecordTypeFilter(foldersOnly, true);

    EnumSet<RecordType> recordsOnly = EnumSet.of(RecordType.NORMAL);
    RecordTypeFilter recordsOnlyFilter = new RecordTypeFilter(recordsOnly, true);

    long numFolders4InDB =
        recordMgr
            .listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION, foldersOnlyFilter)
            .getTotalHits();
    long numRecords4InDB =
        recordMgr
            .listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION, recordsOnlyFilter)
            .getTotalHits();
    final int numFolders = 2;
    final int numRecords = 3;
    addNFoldersAndMRecords(root, numFolders, numRecords, user, anyForm);

    ISearchResults<BaseRecord> res2 =
        recordMgr.listFolderRecords(root.getId(), pgCrit, foldersOnlyFilter);
    assertEquals((int) (numFolders4InDB + numFolders), res2.getTotalHits().intValue());

    ISearchResults<BaseRecord> res3 =
        recordMgr.listFolderRecords(root.getId(), pgCrit, recordsOnlyFilter);
    assertEquals(numRecords4InDB + numRecords, res3.getTotalHits().intValue());
  }

  @Test
  public void searchResultsWithSortCriteria() throws Exception {
    final int n = 10, m = 4;
    Folder root = user.getRootFolder();
    anyForm = formDao.getAll().get(0);
    recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();

    // add 10 folders & 4 docs
    addNFoldersAndMRecords(root, n, m, user, anyForm);
    PaginationCriteria<BaseRecord> pgCrit =
        PaginationCriteria.createDefaultForClass(BaseRecord.class);
    pgCrit.setResultsPerPage(2);
    assertEquals(2L, recordMgr.listFolderRecords(root.getId(), pgCrit).getHits().longValue());

    pgCrit.setResultsPerPage(20);
    pgCrit.setOrderBy("name");
    pgCrit.setSortOrder(SortOrder.DESC);
    List<BaseRecord> rc = recordMgr.listFolderRecords(root.getId(), pgCrit).getResults();
    assertSortedNameDesc(rc);
    pgCrit.setSortOrder(SortOrder.ASC);
    List<BaseRecord> rc2 = recordMgr.listFolderRecords(root.getId(), pgCrit).getResults();
    assertSortedNameAsc(rc2);

    // use a different form to see if sort working
    anyForm = formDao.getAll().get(0);
    recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    flushDatabaseState();
    pgCrit.setResultsPerPage(20);
    pgCrit.setSortOrder(SortOrder.DESC);
    pgCrit.setOrderBy("template");
    recordMgr.listFolderRecords(root.getId(), pgCrit).getResults();
  }

  @Test
  public void addNewStructuredDocument() throws Exception {
    Folder root = user.getRootFolder();
    flushDatabaseState();
    long numb4InDB =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    anyForm = formDao.getAll().get(0);
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    assertColumnIndicesAreTheSameForFieldsAndFormss(child);
    assertNotNull(recordMgr.get(child.getId()));
    assertNotNull(child.getId());
    flushDatabaseState();
    ISearchResults<BaseRecord> results =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION);

    assertEquals(numb4InDB + 1, results.getTotalHits().intValue());
    // check search results are parsed properly into objects
    assertTrue(BaseRecord.class.isAssignableFrom(results.getResults().get(0).getClass()));
  }

  @Test
  public void createRetrieveNewSnippet() {
    final String snippetName = "name2";
    final String snippetContent = "test snippet content for retrieve test";

    flushDatabaseState();

    Snippet child = recordMgr.createSnippet(snippetName, snippetContent, user);
    Long createdId = child.getId();
    Snippet retrievedSnippet = recordMgr.getAsSubclass(createdId, Snippet.class);

    assertEquals(createdId, retrievedSnippet.getId());
    assertEquals(snippetName, retrievedSnippet.getName());
    assertEquals(snippetContent, retrievedSnippet.getContent());
  }

  @Test
  public void creatingNewSnippetWithEmptyNameThrowsIAE() {
    assertThrows(IllegalArgumentException.class, () -> recordMgr.createSnippet("", "b", user));
  }

  @Test
  public void creatingNewSnippetWithNullContentThrowsNPE() {
    assertThrows(NullPointerException.class, () -> recordMgr.createSnippet("a", null, user));
  }

  @Test
  public void copyFolder() throws Exception {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    Folder root = folderDao.getRootRecordForUser(user);
    int numberb4 = folderDao.getChildren(root).size();
    flushDatabaseState();
    long numb4InDB =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    anyForm = formDao.getAll().get(0);
    Folder cf1 = folderDao.getSystemSubFolderByName(root, Folder.SHARED_FOLDER_NAME);
    String newName = "newname";
    Folder copied = folderMgr.copy(cf1.getId(), user, newName).getParentCopy();
    flushDatabaseState();
    assertThat(folderDao.getChildren(copied)).hasSize(folderDao.getChildren(cf1).size());
    assertEquals(newName, copied.getName());

    Folder f = folderDao.getRootRecordForUser(user);
    // original + copy
    assertThat(folderDao.getChildren(f)).hasSize(numberb4 + 1);
    assertEquals(
        numb4InDB + 1,
        recordMgr
            .listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION)
            .getTotalHits()
            .intValue());
  }

  @Test
  public void RSPAC_676CopyStructuredDocumentWithFieldAttachments() throws Exception {
    // set up group with 2 users
    User u1 = createAndSaveRandomUser();
    User u2 = createAndSaveRandomUser();
    User pi = createAndSaveAPi();
    initialiseContentWithEmptyContent(u1, u2, pi);
    Group gp = createGroup("anyGroup", pi);
    addUsersToGroup(pi, gp, u1, u2);
    logoutAndLoginAs(u1);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u1, "text1");
    Field field = doc.getFields().get(0);
    EcatImage image1 = addImageToField(field, u1);
    EcatDocumentFile attachment =
        addAttachmentDocumentToField(RSpaceTestUtils.getAnyAttachment(), field, u1);

    // sanity check u2 can't see image1/attachment yet
    logoutAndLoginAs(u2);

    assertFalse(
        permissionUtils.isPermitted(
            baseRecordAdapter.getAsBaseRecord(image1).get(), PermissionType.READ, u2));
    assertFalse(
        permissionUtils.isPermitted(
            baseRecordAdapter.getAsBaseRecord(doc).get(), PermissionType.READ, u2));

    // now login as u1 and copy and share doc
    logoutAndLoginAs(u1);
    RecordCopyResult result = recordMgr.copy(doc.getId(), "U1copy", u1, u1.getRootFolder().getId());
    StructuredDocument copy = result.getCopy(doc).asStrucDoc();
    shareRecordWithGroup(u1, gp, copy);

    logoutAndLoginAs(u2);
    assertTrue(permissionUtils.isPermitted(copy, PermissionType.READ, u2));
    // reload and assert are viewable
    image1 = (EcatImage) recordDao.get(image1.getId());
    attachment = (EcatDocumentFile) recordDao.get(attachment.getId());
    Set<EcatMediaFile> shared = TransformerUtils.toSet(image1, attachment);
    for (BaseRecord sharedAttachment : shared) {
      Set<BaseRecord> linked = baseRecordAdapter.getAsBaseRecord(sharedAttachment, true);
      boolean isOK = false;
      for (BaseRecord br : linked) {
        if (permissionUtils.isPermitted(br, PermissionType.READ, u2)) {
          isOK = true;
          break;
        }
      }
      assertTrue(isOK);
    }
  }

  @Test
  public void mediaFilesCopiedProperlyWithSnippets() throws IOException {

    // create document being a source for a snippet
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text1");
    Field field = doc.getFields().get(0);
    EcatImage image = addImageToField(field, user);

    // create snippet
    Snippet snippet = recordMgr.createSnippet("testSnip", field.getFieldData(), user);
    // check record attachment was created
    assertThat(snippet.getLinkedMediaFiles()).hasSize(1);

    // create new document
    StructuredDocument targetDoc = createBasicDocumentInRootFolderWithText(user, "text1");
    Field targetField = targetDoc.getFields().get(0);
    // check record attachments are initially empty
    assertThat(targetField.getLinkedMediaFiles()).isEmpty();

    // insert snippet
    recordMgr.copySnippetIntoField(snippet.getId(), targetField.getId(), user);

    // check correct field attachments are created
    Field updatedTargetField = fieldDao.get(targetField.getId());
    Set<FieldAttachment> targetLinkedMedia = updatedTargetField.getLinkedMediaFiles();
    assertThat(targetLinkedMedia).hasSize(1);

    FieldAttachment firstTargetAttachment = (FieldAttachment) targetLinkedMedia.toArray()[0];
    EcatMediaFile firstTargetMediaFile = firstTargetAttachment.getMediaFile();
    assertTrue(
        firstTargetMediaFile instanceof EcatImage,
        "retrieved linked media: " + firstTargetMediaFile);
    assertEquals(image.getId(), ((EcatImage) firstTargetMediaFile).getId());
  }

  @Test
  public void insertSnippetChecksPermissions() throws Exception {

    logoutAndLoginAs(user);

    // create a snippet
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text1");
    final Field field = doc.getFields().get(0);
    final Snippet snippet = recordMgr.createSnippet("testSnip", field.getFieldData(), user);

    // user can insert their snippet fine
    recordMgr.copySnippetIntoField(snippet.getId(), field.getId(), user);

    // other user
    final User otherUser = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(otherUser);
    logoutAndLoginAs(otherUser);

    // create other snippet
    StructuredDocument otherDoc = createBasicDocumentInRootFolderWithText(otherUser, "text1");
    final Field otherField = otherDoc.getFields().get(0);
    final Snippet otherSnippet =
        recordMgr.createSnippet("otherTestSnip", otherField.getFieldData(), otherUser);

    // other user can insert their snippet fine
    recordMgr.copySnippetIntoField(otherSnippet.getId(), otherField.getId(), otherUser);

    // other user can't use user's snippet
    Long snippetId = snippet.getId();
    Long otherFieldId = otherField.getId();
    assertThrows(
        AuthorizationException.class,
        () -> recordMgr.copySnippetIntoField(snippetId, otherFieldId, otherUser));
    // other user can't insert snippet into user's field
    Long otherSnippetId = otherSnippet.getId();
    Long fieldId = field.getId();
    assertThrows(
        AuthorizationException.class,
        () -> recordMgr.copySnippetIntoField(otherSnippetId, fieldId, otherUser));
  }

  @Test // RSPAC-1126
  public void copySharedDocument() {

    // set up group with just a pi
    User pi = createAndSaveAPi();
    initialiseContentWithEmptyContent(pi);
    Group gp = createGroup("anyGroup", pi);
    addUsersToGroup(pi, gp);
    logoutAndLoginAs(pi);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(pi, "text1");
    assertThat(doc.getParents()).hasSize(1);
    assertEquals(pi.getRootFolder().getId(), doc.getParent().getId());

    // share a document with group
    doc = shareRecordWithGroup(pi, gp, doc).getShared().asStrucDoc();
    assertThat(doc.getParents()).hasSize(2);

    // copy the doc and assert it's in the right folder
    RecordCopyResult result = recordMgr.copy(doc.getId(), "PIcopy", pi, null);
    StructuredDocument copy = result.getCopy(doc).asStrucDoc();
    assertEquals(
        pi.getRootFolder(), copy.getParent(), "copied record should end up in the same folder");
  }

  @Test
  public void annotationsCopiedProperlyWithSnippets() throws IOException {

    // create document being a source for a snippet
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text1");
    Field field = doc.getFields().get(0);
    EcatImageAnnotation imageAnnotation = addImageAnnotationToField(field, user);
    EcatImageAnnotation sketch = addSketchToField(field, user);
    assertNotNull(sketch.getAnnotations());

    // create snippet
    Snippet snippet = recordMgr.createSnippet("testSnip", field.getFieldData(), user);
    // check there is single record attachment for image that is annotated
    assertThat(snippet.getLinkedMediaFiles()).hasSize(1);

    // create new document
    StructuredDocument targetDoc = createBasicDocumentInRootFolderWithText(user, "text1");
    Field targetField = targetDoc.getFields().get(0);

    // check no annotations linked yet
    List<EcatImageAnnotation> initialAnnotations =
        imageAnnotationDao.getAllImageAnnotationsFromField(targetField.getId());
    assertThat(initialAnnotations).isEmpty();

    // insert snippet
    recordMgr.copySnippetIntoField(snippet.getId(), targetField.getId(), user);

    // check the sketch was also copied fine
    List<EcatImageAnnotation> finalAnnotations =
        imageAnnotationDao.getAllImageAnnotationsFromField(targetField.getId());
    assertThat(finalAnnotations).hasSize(2);

    EcatImageAnnotation copiedImageAnnotation = finalAnnotations.get(0);
    assertNotEquals(imageAnnotation.getId(), copiedImageAnnotation.getId());
    assertEquals(imageAnnotation.getAnnotations(), copiedImageAnnotation.getAnnotations());

    EcatImageAnnotation copiedSketch = finalAnnotations.get(1);
    assertNotEquals(sketch.getId(), copiedSketch.getId());
    assertEquals(sketch.getAnnotations(), copiedSketch.getAnnotations());

    // check that field attachment is created for image
    Field updatedTargetField = fieldDao.get(targetField.getId());
    Set<FieldAttachment> targetLinkedMedia = updatedTargetField.getLinkedMediaFiles();
    assertThat(targetLinkedMedia).hasSize(1);
  }

  @Test
  public void elementsDuplicatedOnContentCopy() throws IOException {

    // create content with some elements
    StructuredDocument sourceDoc = createBasicDocumentInRootFolderWithText(user, "text1");
    Field sourceField = sourceDoc.getFields().get(0);
    RSChemElement sourceChem = addChemStructureToField(sourceField, user);
    EcatImageAnnotation sourceSketch = addSketchToField(sourceField, user);
    RSMath sourceMath = addMathToField(sourceField, user);
    String contentForCopy = sourceField.getFieldData();

    // create new document - so target field id is different
    StructuredDocument targetDoc = createBasicDocumentInRootFolderWithText(user, "text2");
    Long targetFieldId = targetDoc.getFields().get(0).getId();

    // copy content
    String copiedContent =
        recordMgr.copyRSpaceContentIntoField(contentForCopy, targetFieldId, user);

    // verify copied content points to new elements, not to old ones
    FieldContents elementsFromCopiedContent = fieldParser.findFieldElementsInContent(copiedContent);
    FieldElementLinkPairs<RSChemElement> chemsInCopiedContent =
        elementsFromCopiedContent.getElements(RSChemElement.class);
    assertEquals(1, chemsInCopiedContent.size());
    assertTrue(chemsInCopiedContent.getElements().get(0).getId() > sourceChem.getId());
    FieldElementLinkPairs<EcatImageAnnotation> sketchesInCopiedContent =
        elementsFromCopiedContent.getSketches();
    assertEquals(1, sketchesInCopiedContent.size());
    assertTrue(sketchesInCopiedContent.getElements().get(0).getId() > sourceSketch.getId());
    FieldElementLinkPairs<RSMath> mathsInCopiedContent =
        elementsFromCopiedContent.getElements(RSMath.class);
    assertEquals(1, mathsInCopiedContent.size());
    assertTrue(mathsInCopiedContent.getElements().get(0).getId() > sourceMath.getId());
  }

  @Test
  public void deleteStructuredDocumentTest() {
    // final int numFields = 7;
    anyForm = formDao.getAll().get(0);
    final int numFields = anyForm.getNumActiveFields();
    Folder root = user.getRootFolder();
    flushDatabaseState();
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);

    assertThat(fieldDao.getFieldFromStructuredDocument(child.getId()))
        .hasSize(anyForm.getNumActiveFields());
    EcatComment commnt = createCommentWithItem();
    commnt.setParentId(child.getId());
    commnt.setRecord(child);
    commentManager.addComment(commnt);
    // mgr.requestRecordEdit(child.getId(), TESTUSER,
    // Collections.EMPTY_SET);
    assertThat(commentManager.getCommentAll(child.getId())).hasSize(1);

    flushDatabaseState();
    long numAfterInDB =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    long numFormsB4Delete = formDao.getAll().size();
    child.getParents().iterator().next().markRecordInFolderDeleted(true);
    recordDao.save(child);
    flushDatabaseState();
    // search is unaffected, does not find deleted records
    long numAfterDelete =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    assertEquals(1, numAfterInDB - numAfterDelete);

    try {
      // these are not globally flagged as deleted, only from a folder,
      // since a record can belong to multiple folders, if it is shared
      StructuredDocument childDeleted = (StructuredDocument) recordMgr.get(child.getId());
      assertFalse(childDeleted.isDeleted());
      assertThat(childDeleted.getParents()).hasSize(1);
      RecordToFolder rtf = childDeleted.getParents().iterator().next();
      assertEquals(root, rtf.getFolder());
      assertTrue(rtf.isRecordInFolderDeleted());

    } catch (ObjectRetrievalFailureException e) {
      fail(child.getId() + " was actually deleted!");
    }

    // check comments are NOT deleted too
    assertThat(commentManager.getCommentAll(child.getId())).hasSize(1);
    // check fields NOT deleted too.

    assertThat(fieldDao.getFieldFromStructuredDocument(child.getId())).hasSize(numFields);

    // check form is NOT deleted
    long numFormsAfterDelete = formDao.getAll().size();
    assertEquals(numFormsB4Delete, numFormsAfterDelete);
  }

  @Test
  public void createDocumentAndListOfMaterialsWithIgsn() {
    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(user, "Igns in lom test");
    Field basicField = basicDoc.getFields().get(0);

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(user);

    ApiInventoryRecordInfo sampleRecord =
        inventoryIdentifierApiMgr.registerNewIdentifier(basicSample.getOid(), user);
    inventoryIdentifierApiMgr.publishIdentifier(basicSample.getOid(), user);
    String expectedSampleDoi = "https://doi.org/" + sampleRecord.getIdentifiers().get(0).getDoi();

    ApiSubSample basicApiSubSample =
        (ApiSubSample)
            inventoryIdentifierApiMgr.registerNewIdentifier(
                basicSample.getSubSamples().get(0).getOid(), user);

    ApiMaterialUsage subSampleUsage = new ApiMaterialUsage(basicApiSubSample, null);
    ApiMaterialUsage sampleUsage = new ApiMaterialUsage(sampleRecord, null);
    createBasicListOfMaterialsForUserAndDocField(
        user, basicField, List.of(subSampleUsage, sampleUsage));

    basicDoc = recordMgr.getRecordWithFields(basicDoc.getId(), user).asStrucDoc();
    ArchiveModelFactory factory = new ArchiveModelFactory();
    ArchivalDocument archivalDocument = factory.createArchivalDocument(basicDoc);
    List<ArchivalMaterialUsage> materials =
        archivalDocument.getListFields().get(0).getListsOfMaterials().get(0).getMaterials();
    // a draft DOI does not resolve, so the subsample's draft is exported without a link
    assertNull(materials.get(0).getIgsn());
    assertEquals(expectedSampleDoi, materials.get(1).getIgsn());
  }

  @Test
  public void createDocumentAndListOfMaterials() {

    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(user, "lom test");
    Field basicField = basicDoc.getFields().get(0);

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(user);
    ApiSubSample basicApiSubSumple =
        (ApiSubSample)
            inventoryIdentifierApiMgr.registerNewIdentifier(
                basicSample.getSubSamples().get(0).getOid(), user);
    String expectedDoi = basicApiSubSumple.getIdentifiers().get(0).getDoi();
    ApiMaterialUsage subSampleUsage = new ApiMaterialUsage(basicApiSubSumple, null);

    // create list of materials through lomManager
    ApiListOfMaterials basicLom =
        createBasicListOfMaterialsForUserAndDocField(user, basicField, List.of(subSampleUsage));

    // retrieve latest doc/field
    Field latestField =
        recordMgr.getRecordWithFields(basicDoc.getId(), user).asStrucDoc().getFields().get(0);
    assertThat(latestField.getListsOfMaterials()).hasSize(1);
    assertEquals("basic list of materials", latestField.getListsOfMaterials().get(0).getName());
    assertEquals(
        "mySubSample",
        latestField
            .getListsOfMaterials()
            .get(0)
            .getMaterials()
            .get(0)
            .getInventoryRecord()
            .getName());
    assertEquals( // verify the identifier is copied to the list of materials
        expectedDoi,
        latestField
            .getListsOfMaterials()
            .get(0)
            .getMaterials()
            .get(0)
            .getInventoryRecord()
            .getActiveIdentifiers()
            .get(0)
            .getIdentifier());

    // update list of materials
    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    lomUpdate.setId(basicLom.getId());
    lomUpdate.setName("updated");
    listOfMaterialsApiMgr.updateListOfMaterials(lomUpdate, user);

    // retrieve latest doc/field again
    latestField =
        recordMgr.getRecordWithFields(basicDoc.getId(), user).asStrucDoc().getFields().get(0);
    assertThat(latestField.getListsOfMaterials()).hasSize(1);
    assertEquals("updated", latestField.getListsOfMaterials().get(0).getName());

    // now delete list of materials
    listOfMaterialsApiMgr.deleteListOfMaterials(basicLom.getId(), user);

    // retrieve latest doc/field again
    latestField =
        recordMgr.getRecordWithFields(basicDoc.getId(), user).asStrucDoc().getFields().get(0);
    assertThat(latestField.getListsOfMaterials()).isEmpty();
  }

  @Test
  public void copyingFolderSkipsRemovedDocumentsAndKeepsOrderRSPAC916()
      throws IOException, IllegalAddChildOperation, DocumentAlreadyEditedException {

    // create folder with 3 documents
    Folder root = folderMgr.getRootFolderForUser(user);
    Folder folder = TestFactory.createAFolder("folder916", user);
    folderMgr.addChild(root.getId(), folder, user);

    StructuredDocument doc1 = createBasicDocumentInFolder(user, folder, "doc1");
    createBasicDocumentInFolder(user, folder, "doc2");
    createBasicDocumentInFolder(user, folder, "doc3");
    createBasicDocumentInFolder(user, folder, "doc4");
    createBasicDocumentInFolder(user, folder, "doc5");
    createBasicDocumentInFolder(user, folder, "doc6");

    // copy the folder
    Folder copied = (Folder) folderMgr.copy(folder.getId(), user, "916copy").getParentCopy();
    ISearchResults<BaseRecord> res =
        recordMgr.listFolderRecords(copied.getId(), DEFAULT_RECORD_PAGINATION);
    assertEquals(6, res.getHits().intValue());

    // check the order of new entries match original entries
    assertEquals("doc6", res.getResults().get(0).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc5", res.getResults().get(1).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc4", res.getResults().get(2).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc3", res.getResults().get(3).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc2", res.getResults().get(4).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc1", res.getResults().get(5).asStrucDoc().getFields().get(0).getFieldData());

    // delete one document, copy the folder again
    deletionManager.deleteRecord(folder.getId(), doc1.getId(), user);

    Folder copied2 = (Folder) folderMgr.copy(folder.getId(), user, "916copy2").getParentCopy();
    ISearchResults<BaseRecord> res2 =
        recordMgr.listFolderRecords(copied2.getId(), DEFAULT_RECORD_PAGINATION);
    assertEquals(5, res2.getHits().intValue());
    assertEquals("doc6", res2.getResults().get(0).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc5", res2.getResults().get(1).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc4", res2.getResults().get(2).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc3", res2.getResults().get(3).asStrucDoc().getFields().get(0).getFieldData());
    assertEquals("doc2", res2.getResults().get(4).asStrucDoc().getFields().get(0).getFieldData());
  }

  @Test
  public void recursiveFolderCopy() throws IOException {
    Folder root = folderMgr.getRootFolderForUser(user);

    Folder t1 = TestFactory.createAFolder("level1", user);
    Folder t2 = TestFactory.createAFolder("level2", user);
    Folder t3 = TestFactory.createAFolder("level3", user);

    folderMgr.addChild(root.getId(), t1, user);
    folderMgr.addChild(t1.getId(), t2, user);
    folderMgr.addChild(t2.getId(), t3, user);
    StructuredDocument doc = recordMgr.createBasicDocument(t3.getId(), user);

    // assert the copied record exists in the nested folder
    Folder copied = (Folder) folderMgr.copy(t1.getId(), user, "newname").getParentCopy();
    Folder t3Copy = folderDao.getSubFolders(folderDao.getSubFolders(copied).get(0)).get(0);
    ISearchResults<BaseRecord> res =
        recordMgr.listFolderRecords(t3Copy.getId(), DEFAULT_RECORD_PAGINATION);
    assertEquals(1, res.getHits().intValue());

    // now let's test that content is copied in a recursive folder copy:
    Field txtFld = doc.getTextFields().get(0);
    EcatImageAnnotation ann = addImageAnnotationToField(doc, txtFld, user);

    // do the copy
    Folder copied2 = (Folder) folderMgr.copy(t1.getId(), user, "newname").getParentCopy();
    Folder t3Copy2 = folderDao.getSubFolders(folderDao.getSubFolders(copied2).get(0)).get(0);
    StructuredDocument copiedDoc =
        (StructuredDocument)
            recordMgr
                .listFolderRecords(t3Copy2.getId(), DEFAULT_RECORD_PAGINATION)
                .getResults()
                .get(0);
    Field txtFldCpy = copiedDoc.getTextFields().get(0);

    // copied document should point to copied annotation, not the original one
    List<EcatImageAnnotation> anns =
        imageAnnotationDao.getAllImageAnnotationsFromField(txtFldCpy.getId());
    assertThat(anns).hasSize(1);
    assertNotEquals(ann.getId(), anns.get(0).getId());
    assertNotEquals(txtFld.getFieldData(), txtFldCpy.getFieldData());
  }

  private EcatComment createCommentWithItem() {
    EcatComment cm1 = new EcatComment();
    cm1.setComName("image1");
    cm1.setAuthor("someone1");

    EcatCommentItem itm11 = new EcatCommentItem();
    itm11.setItemContent("This is a comment 1 item 1");
    itm11.setLastUpdater("sunny1");
    cm1.addCommentItem(itm11);
    return cm1;
  }

  @Test
  public void addFolder() {
    Folder root = user.getRootFolder();
    int numberb4 = folderDao.getChildren(root).size();
    Folder child = folderMgr.createNewFolder(root.getId(), "", user);
    assertNotNull(folderMgr.getFolder(child.getId(), user));
    assertNotNull(child.getId());
    // check handles empty names OK
    assertEquals(Folder.DEFAULT_FOLDER_NAME, child.getName());
    assertNotNull(folderMgr.getFolder(child.getId(), user));

    Folder child2 = folderMgr.createNewFolder(root.getId(), "xxx", user);
    assertEquals("xxx", child2.getName());

    assertThat(folderDao.getChildren(root)).hasSize(numberb4 + 2);

    ISearchResults<BaseRecord> noChildrens =
        recordMgr.listFolderRecords(child.getId(), DEFAULT_RECORD_PAGINATION);
    assertThat(noChildrens.getResults()).isEmpty();
  }

  @Test
  public void addStructuredDocumentArgumentCheckingNoNulls() {
    user.getRootFolder();
    flushDatabaseState();
    Long userId = user.getId();
    assertThrows(
        NullPointerException.class,
        () -> recordMgr.createNewStructuredDocument(userId, null, null));
  }

  @Test
  public void createBasicDocumentWithContent() {
    Folder rootF = user.getRootFolder();
    flushDatabaseState();
    StructuredDocument basic =
        recordMgr.createBasicDocumentWithContent(rootF.getId(), "newdoc", user, "<p>Content</p>");
    StructuredDocument persisted = (StructuredDocument) recordMgr.get(basic.getId());
    assertEquals("newdoc", persisted.getName());
    assertEquals("<p>Content</p>", persisted.getFields().get(0).getFieldData());
  }

  @Test
  public void createBasicDocument() {
    Folder rootF = user.getRootFolder();
    flushDatabaseState();
    StructuredDocument basic = recordMgr.createBasicDocument(rootF.getId(), user);
    assertTrue(basic.getFieldCount() == 1);
    assertTrue(basic.isBasicDocument());

    // get persisted
    StructuredDocument persisted = (StructuredDocument) recordMgr.get(basic.getId());
    assertTrue(persisted.getFieldCount() == 1);
    assertTrue(persisted.isBasicDocument());
    // assert ACL acuired from parent...
    assertEquals(persisted.getSharingACL().getString(), rootF.getSharingACL().getString());
    flushDatabaseState();

    // now check we can set a long delta String
    persisted.notifyDelta(DeltaType.FIELD_CHG, CoreTestUtils.getRandomName(2000));
    persisted = (StructuredDocument) recordMgr.save(persisted, user);
  }

  @Test
  public void sysAdminCanViewOtherUsersDocuments() {
    logoutAndLoginAs(user);
    StructuredDocument any = createBasicDocumentInRootFolderWithText(user, "any");
    User sysadmin = logoutAndLoginAsSysAdmin();
    // read, but not edit permission
    assertTrue(permissionUtils.isPermitted(any, PermissionType.READ, sysadmin));
    assertFalse(permissionUtils.isPermitted(any, PermissionType.WRITE, sysadmin));
  }

  @Test
  public void addStructuredDocumentArgumentUnpublishedFormReturnsNull() {
    Folder root = user.getRootFolder();
    flushDatabaseState();
    anyForm = formDao.getAll().stream().filter(form -> !form.isSystemForm()).findFirst().get();

    anyForm.unpublish();
    anyForm = formDao.save(anyForm);
    try {
      assertNull(recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user));
      // tidy up
    } finally {
      anyForm.publish();
      formDao.save(anyForm);
    }
  }

  @Test
  public void addStructuredDocumentIgnoresUnpublishedFormWhenImporting() {
    anyForm = formDao.getAll().stream().filter(form -> !form.isSystemForm()).findFirst().get();
    anyForm.unpublish();
    try {
      formDao.save(anyForm);
      Folder root = user.getRootFolder();
      StructuredDocument child =
          recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
      assertNull(child);
      child =
          recordMgr.createNewStructuredDocument(
              root.getId(),
              anyForm.getId(),
              user,
              new ImportContext(),
              new ImportOverride(Instant.now(), Instant.now(), "someone"));
      assertNotNull(child);
      // restore in all cases, so that future tests work.
    } finally {
      anyForm.publish();
      formDao.save(anyForm);
    }
  }

  @Test
  public void fieldDefaultValueSanitizedWhenCreatingDocFromForm() {

    final String TEST_XSS_CONTENT = "<p>test content with script <script>alert(1)</script></p>";
    final String TEST_CLEAN_CONTENT = "<p>test content with script</p>";

    RSForm form = createAnyForm(user);
    TextFieldForm formField = (TextFieldForm) form.getFieldForms().get(0);
    formField.setDefaultValue(TEST_XSS_CONTENT);
    form.publish();
    form = formMgr.save(form, user);

    StructuredDocument doc =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), form.getId(), user);
    Field docField = doc.getFields().get(0);

    assertEquals(TEST_CLEAN_CONTENT, docField.getFieldData());
  }

  @Test
  public void addStructuredDocument() {
    flushDatabaseState();
    Folder root = user.getRootFolder();

    int numberb4 = getFolderAndRecordCount(root);

    anyForm = formDao.getAll().get(0);
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);

    Record child2 = recordMgr.get(child.getId());
    assertNotNull(child2);

    assertNotNull(child.getId());
    assertEquals(numberb4 + 1, getFolderAndRecordCount(root));
    flushDatabaseState();

    long numAfterInDB =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    assertEquals(numberb4 + 1, numAfterInDB);
  }

  private int getFolderAndRecordCount(Folder f) {
    return folderDao.getChildren(f).size();
  }

  @Test
  public void moveSearchResultsAsPI() {
    User pi = createAndSaveAPi();
    User grpMember = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, grpMember);
    logoutAndLoginAs(grpMember);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(grpMember, "quiop");
    Group g = createGroup("any", pi);
    addUsersToGroup(pi, g, grpMember);

    // check PI's permission to record
    logoutAndLoginAs(pi);
    assertTrue(permissionUtils.isPermitted(doc, PermissionType.READ, pi)); // PI can always read
    assertFalse(permissionUtils.isPermitted(doc, PermissionType.WRITE, pi)); // cannot write
    assertFalse(permissionUtils.isPermitted(doc, PermissionType.SEND, pi)); // cannot move
    // cannot move from group members folder into pi's folder
    assertFalse(
        recordMgr
            .move(doc.getId(), pi.getRootFolder().getId(), grpMember.getRootFolder().getId(), pi)
            .isSucceeded());

    // now share the document, with 'read' permission
    logoutAndLoginAs(grpMember);
    doc = shareRecordWithGroup(grpMember, g, doc).getShared().asStrucDoc();
    // re-check PI's permissions
    logoutAndLoginAs(pi);
    assertTrue(permissionUtils.isPermitted(doc, PermissionType.READ, pi)); // PI can always read
    assertFalse(permissionUtils.isPermitted(doc, PermissionType.WRITE, pi)); // cannot write
    assertTrue(permissionUtils.isPermitted(doc, PermissionType.SEND, pi)); // can move now
    // PI's move permission should be limited to shared folder, cannot move into pi's own folder
    assertFalse(
        recordMgr
            .move(doc.getId(), pi.getRootFolder().getId(), grpMember.getRootFolder().getId(), pi)
            .isSucceeded());
    // attempt to move into pi's own folder triggered from within a shared folder should also fail
    assertFalse(
        recordMgr
            .move(doc.getId(), pi.getRootFolder().getId(), g.getCommunalGroupFolderId(), pi)
            .isSucceeded());
    // attempt to move from shared folder into pi's private notebook should also fail
    Notebook privateNotebook =
        folderMgr.createNewNotebook(
            pi.getRootFolder().getId(), "private notebook", new DefaultRecordContext(), pi);
    assertFalse(
        recordMgr
            .move(doc.getId(), privateNotebook.getId(), g.getCommunalGroupFolderId(), pi)
            .isSucceeded());
    // sharing the notebook with another group must not make it a valid target
    Group otherGroup = createGroup("other", pi);
    addUsersToGroup(pi, otherGroup, anotherUser);
    Notebook otherGroupNotebook =
        folderMgr.createNewNotebook(
            pi.getRootFolder().getId(), "other group notebook", new DefaultRecordContext(), pi);
    assertTrue(shareNotebookWithGroup(pi, otherGroupNotebook, otherGroup, "write").isPresent());
    assertFalse(
        recordMgr
            .move(doc.getId(), otherGroupNotebook.getId(), g.getCommunalGroupFolderId(), pi)
            .isSucceeded());
    // attempt to move from shared folder into shared subfolder should be fine though
    Folder sharedSubfolder =
        folderMgr.createNewFolder(g.getCommunalGroupFolderId(), "sharedSubfolder", pi);
    assertTrue(sharedSubfolder.isSharedFolder());
    assertTrue(
        recordMgr
            .move(doc.getId(), sharedSubfolder.getId(), g.getCommunalGroupFolderId(), pi)
            .isSucceeded());
    // and from there into a notebook shared with the same lab group
    Notebook groupNotebook =
        folderMgr.createNewNotebook(
            pi.getRootFolder().getId(), "group notebook", new DefaultRecordContext(), pi);
    assertTrue(shareNotebookWithGroup(pi, groupNotebook, g, "write").isPresent());
    assertTrue(
        recordMgr
            .move(doc.getId(), groupNotebook.getId(), sharedSubfolder.getId(), pi)
            .isSucceeded());
  }

  @Test
  public void moveDocumentIntoNotebookWithinProjectGroupFolder() throws Exception {
    User projectOwner = createAndSaveAPi();
    User projectMember = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(projectOwner, projectMember);
    Group projectGroup =
        createProjectGroupForUsers(
            projectOwner, projectOwner.getUsername(), "", projectOwner, projectMember);

    logoutAndLoginAs(projectOwner);
    Folder sharedFolder =
        folderMgr.getFolder(projectGroup.getCommunalGroupFolderId(), projectOwner);
    Notebook sharedNotebook =
        folderMgr.createNewNotebook(
            sharedFolder.getId(), "project notebook", new DefaultRecordContext(), projectOwner);
    assertFalse(sharedNotebook.isShared());

    StructuredDocument doc =
        createBasicDocumentInRootFolderWithText(projectOwner, "project document");
    assertTrue(doc.unsafeMove(projectOwner.getRootFolder(), sharedFolder, projectOwner));

    assertTrue(
        recordMgr
            .move(doc.getId(), sharedNotebook.getId(), sharedFolder.getId(), projectOwner)
            .isSucceeded());
  }

  @Test
  public void moveIndividuallySharedDocumentOnlyIntoNotebookSharedWithRecipient() throws Exception {
    User owner = createAndSaveAPi();
    User recipient = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner, recipient);
    Group group = createGroup("individual sharing", owner);
    addUsersToGroup(owner, group, recipient);

    logoutAndLoginAs(owner);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(owner, "shared document");
    shareRecordWithUser(owner, doc, recipient);
    Folder individualSharedFolder =
        folderDao.getIndividualSharedFolderForUsers(owner, recipient, null);

    Notebook privateNotebook =
        folderMgr.createNewNotebook(
            owner.getRootFolder().getId(), "private notebook", new DefaultRecordContext(), owner);
    assertFalse(
        recordMgr
            .move(doc.getId(), privateNotebook.getId(), individualSharedFolder.getId(), owner)
            .isSucceeded());

    Notebook sharedNotebook =
        folderMgr.createNewNotebook(
            owner.getRootFolder().getId(), "shared notebook", new DefaultRecordContext(), owner);
    assertTrue(shareNotebookWithGroupMember(owner, sharedNotebook, recipient).isPresent());
    assertTrue(
        recordMgr
            .move(doc.getId(), sharedNotebook.getId(), individualSharedFolder.getId(), owner)
            .isSucceeded());
  }

  @Test
  public void move() throws Exception {
    Folder root = user.getRootFolder();
    anyForm = formDao.getAll().get(0);
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    Folder target = TestFactory.createAFolder("target", user);
    target = folderMgr.save(target, user);
    root.addChild(target, user);
    folderDao.save(target);
    root = folderMgr.save(root, user);
    recordDao.save(child);
    flushDatabaseState();
    long numberb4 =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    // move
    assertTrue(recordMgr.move(child.getId(), target.getId(), root.getId(), user).isSucceeded());
    flushDatabaseState();
    long numbAfter =
        recordMgr.listFolderRecords(root.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    assertEquals(1, numberb4 - numbAfter);

    long numAfterInTarget =
        recordMgr.listFolderRecords(target.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    StructuredDocument child2 = (StructuredDocument) recordMgr.get(child.getId());
    assertThat(child2.getFolders()).contains(target);
    assertThat(child2.getFolders()).doesNotContain(root);
    assertEquals(1, numAfterInTarget);
  }

  @Test
  public void cannotMoveEntryOutOfNotebook() throws Exception {
    Folder root = folderMgr.getRootFolderForUser(user);
    Notebook nbook = createNotebookWithNEntries(root.getId(), "nbook", 1, user);
    BaseRecord entry = (BaseRecord) folderDao.getChildren(nbook).toArray()[0];

    ServiceOperationResult<BaseRecord> moveResult =
        recordMgr.move(entry.getId(), root.getId(), nbook.getId(), user);
    assertTrue(moveResult.isSucceeded());
  }

  @Test
  public void saveTemporaryDocument() throws Exception {

    Folder root = folderMgr.getRootFolderForUser(user);
    anyForm = formDao.getAll().get(0);
    // set this as example for this tempalte
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);

    Field field = child.getFields().get(0);
    int fieldsb4 = fieldDao.getAll().size();
    int rcordsb4 = recordDao.getAll().size();
    // create new temp doc
    recordMgr.saveTemporaryDocument(field, user, "new data");

    // now load
    StructuredDocument child2 = (StructuredDocument) recordMgr.get(child.getId());

    // it has a temp field associated with it
    assertNotNull(child2.getTempRecord());
    // temp record has current user as an owner
    assertEquals(user, child2.getTempRecord().getOwner());
    // autosave should not increment version

    Field temp = child2.getFields().get(0).getTempField();
    assertNotNull(temp);
    assertNull(temp.getStructuredDocument()); // not linked to original
    assertNull(temp.getTempField()); // no temp field for a temp field.
    // the temp record doesn't have a parent
    assertNull(child2.getTempRecord().getParent());
    int fieldsafter = fieldDao.getAll().size();
    assertEquals(fieldsafter, fieldsb4 + 1);
    int rcordsafter = recordDao.getAll().size();
    assertEquals(rcordsafter, rcordsb4 + 1);
  }

  @Test
  public void autosaveLoadsOnlyTheEditedField() {
    Long fieldOfOne = createDocumentWithTextFields(1).getFields().get(0).getId();
    Long fieldOfTwenty = createDocumentWithTextFields(20).getFields().get(0).getId();

    AutosaveCost firstOfOne = autosaveCost(fieldOfOne, "first edit");
    AutosaveCost firstOfTwenty = autosaveCost(fieldOfTwenty, "first edit");
    AutosaveCost nextOfOne = autosaveCost(fieldOfOne, "second edit");
    AutosaveCost nextOfTwenty = autosaveCost(fieldOfTwenty, "second edit");

    assertEquals(firstOfOne, firstOfTwenty);
    assertEquals(nextOfOne, nextOfTwenty);
    // the edited field, plus its draft once one exists
    assertEquals(1, firstOfTwenty.fieldsLoaded());
    assertEquals(2, nextOfTwenty.fieldsLoaded());
  }

  @Test
  public void autosaveKeepsDraftsThroughFieldIdAndFieldPaths() {
    StructuredDocument doc = createDocumentWithTextFields(2);
    Field savedById = doc.getFields().get(0);
    Field savedAsField = doc.getFields().get(1);
    String original = savedById.getFieldData();

    recordMgr.saveTemporaryDocument(savedById.getId(), user, "first by id");
    recordMgr.saveTemporaryDocument(savedAsField, user, "first as field");
    recordMgr.saveTemporaryDocument(savedById.getId(), user, "second by id");
    recordMgr.saveTemporaryDocument(savedAsField, user, "second as field");
    flushDatabaseState();
    clearSessionAndEvictAll();

    StructuredDocument reloaded = recordMgr.get(doc.getId()).asStrucDoc();
    Record draft = reloaded.getTempRecord();
    assertNotNull(draft);
    assertEquals(user.getUsername(), draft.getModifiedBy());
    Field byId = reloaded.getFields().get(0);
    Field asField = reloaded.getFields().get(1);
    assertEquals(original, byId.getFieldData());
    assertEquals("second by id", byId.getTempField().getFieldData());
    assertEquals("second as field", asField.getTempField().getFieldData());
    assertEquals(draft.getModificationDate(), asField.getTempField().getModificationDate());
  }

  @Test
  public void autosaveRemovesInternalLinkOnlyWhenNoFieldStillHasIt() {
    StructuredDocument target = createBasicDocumentInRootFolderWithText(user, "target");
    StructuredDocument doc = createDocumentWithTextFields(2);
    addInternalLinkToField(doc.getFields().get(0), target);
    addInternalLinkToField(doc.getFields().get(1), target);
    Long firstField = doc.getFields().get(0).getId();
    Long secondField = doc.getFields().get(1).getId();
    flushDatabaseState();
    clearSessionAndEvictAll();

    recordMgr.saveTemporaryDocument(firstField, user, "link removed");
    flushDatabaseState();
    assertThat(internalLinkDao.getLinksFromRecordContent(doc.getId())).hasSize(1);

    clearSessionAndEvictAll();
    recordMgr.saveTemporaryDocument(secondField, user, "link removed too");
    flushDatabaseState();
    assertThat(internalLinkDao.getLinksFromRecordContent(doc.getId())).isEmpty();
  }

  @Test
  public void autosaveOfUnchangedContentStillLogsAndStampsTheDraft() {
    StructuredDocument target = createBasicDocumentInRootFolderWithText(user, "target");
    StructuredDocument doc = createDocumentWithTextFields(1);
    Field field = doc.getFields().get(0);
    addInternalLinkToField(field, target);
    String content = field.getFieldData() + " edited";
    flushDatabaseState();
    clearSessionAndEvictAll();
    long logRowsBefore = autosaveLogRowCount(field.getId());

    recordMgr.saveTemporaryDocument(field.getId(), user, content);
    flushDatabaseState();
    clearSessionAndEvictAll();
    Long firstSaveTime = fieldDao.get(field.getId()).getTempField().getModificationDate();

    recordMgr.saveTemporaryDocument(field.getId(), user, content);
    flushDatabaseState();
    clearSessionAndEvictAll();

    assertEquals(logRowsBefore + 2, autosaveLogRowCount(field.getId()));
    StructuredDocument reloaded = recordMgr.get(doc.getId()).asStrucDoc();
    Long secondSaveTime = reloaded.getFields().get(0).getTempField().getModificationDate();
    assertEquals(reloaded.getTempRecord().getModificationDate(), secondSaveTime);
    assertTrue(secondSaveTime >= firstSaveTime);
    assertThat(internalLinkDao.getLinksFromRecordContent(doc.getId())).hasSize(1);
  }

  private long autosaveLogRowCount(Long fieldId) {
    return ((Number)
            sessionFactory
                .getCurrentSession()
                .createNativeQuery("select count(*) from FieldAutosaveLog where fieldId = :fieldId")
                .setParameter("fieldId", fieldId)
                .uniqueResult())
        .longValue();
  }

  private record AutosaveCost(long statements, long fieldsLoaded) {}

  private AutosaveCost autosaveCost(Long fieldId, String data) {
    Statistics stats = statisticsFor(() -> recordMgr.saveTemporaryDocument(fieldId, user, data));
    return new AutosaveCost(
        stats.getPrepareStatementCount(),
        stats.getEntityStatistics(TextField.class.getName()).getLoadCount());
  }

  private StructuredDocument createDocumentWithTextFields(int count) {
    RSForm form = recordFactory.createBasicDocumentForm(user);
    for (int i = 1; i < count; i++) {
      TextFieldForm fieldForm = new TextFieldForm("Data " + i);
      fieldForm.setColumnIndex(i);
      form.addFieldForm(fieldForm);
    }
    form = formMgr.save(form, user);
    Folder root = folderMgr.getRootFolderForUser(user);
    return recordMgr.createNewStructuredDocument(root.getId(), form.getId(), user);
  }

  @Test
  public void saveTemporaryDocumentRequiresWriteAccess() {
    User pi = createAndSaveAPi();
    User reader = createAndSaveRandomUser();
    User editor = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, reader, editor);
    Group group = createGroup("anyGroup", pi);
    addUsersToGroup(pi, group, reader, editor);
    logoutAndLoginAs(pi);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(pi, "original");
    shareRecordWithUser(pi, doc, reader);
    shareRecordWithUserForEdit(pi, doc, editor);
    Field field = doc.getFields().get(0);

    logoutAndLoginAs(reader);
    assertThrows(
        AuthorizationException.class,
        () -> recordMgr.saveTemporaryDocument(field, reader, "refused edit"));
    assertNull(((StructuredDocument) recordMgr.get(doc.getId())).getTempRecord());

    logoutAndLoginAs(editor);
    recordMgr.saveTemporaryDocument(field, editor, "shared edit");
    assertNotNull(((StructuredDocument) recordMgr.get(doc.getId())).getTempRecord());
  }

  @Test
  public void cancelStructuredDocument() throws Exception {
    Folder root = folderMgr.getRootFolderForUser(user);
    anyForm = formDao.getAll().get(0);
    // set this as example for this tempalte
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    child.addType(RecordType.NORMAL);
    recordMgr.save(child, user);
    int fieldsb4 = fieldDao.getAll().size();

    Version b4 = child.getUserVersion();

    Field field = child.getFields().get(0);
    // create new temp doc ( e.g., from autosave)
    recordMgr.saveTemporaryDocument(field, user, "new data");
    // and now make sure we can edit
    recordMgr.requestRecordEdit(child.getId(), user, anySessionTracker());

    BaseRecord container =
        recordMgr.cancelStructuredDocumentAutosavedEdits(child.getId(), user.getUsername());
    assertEquals(root, container);

    // check temp fields removed
    int fieldsafter = fieldDao.getAll().size();
    assertEquals(fieldsafter, fieldsb4);

    field = child.getFields().get(0);
    assertThat(field.getData()).doesNotContain("new data");

    StructuredDocument child2 = (StructuredDocument) recordMgr.get(child.getId());
    logoutAndLoginAs(user);
    checkPermissions(child2);

    // check version not incremented
    // and temp fields removed
    assertNull(child2.getTempRecord());
    assertNull(child2.getFields().get(0).getTempField());
    assertEquals(b4, child2.getUserVersion());
  }

  @Test
  public void cancelAutosaveDoesNotLinkGalleryFileTheUserCannotRead() throws Exception {
    User owner = createAndSaveRandomUser();
    User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner, other);
    logoutAndLoginAs(owner);
    EcatImage ownersImage = addImageToGallery(owner);

    logoutAndLoginAs(other);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(other, "text");
    Field field = doc.getFields().get(0);
    addImageToFieldButNoFieldAttachment(field, other, ownersImage);
    recordMgr.saveTemporaryDocument(field, other, "text");
    recordMgr.requestRecordEdit(doc.getId(), other, anySessionTracker());

    recordMgr.cancelStructuredDocumentAutosavedEdits(doc.getId(), other.getUsername());

    assertNull(field.getTempField());
    assertThat(field.getLinkedMediaFiles()).isEmpty();
    assertFalse(
        permissionUtils.isPermittedViaMediaLinksToRecords(ownersImage, PermissionType.READ, other));
  }

  @Test
  public void cancelAutosaveRestoresRemovedLinkToReadableGalleryFile() throws Exception {
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text");
    Field field = doc.getFields().get(0);
    EcatImage image = addImageToField(field, user);
    recordMgr.saveTemporaryDocument(field, user, "text");
    recordMgr.requestRecordEdit(doc.getId(), user, anySessionTracker());

    recordMgr.cancelStructuredDocumentAutosavedEdits(doc.getId(), user.getUsername());

    assertOnlyLiveLinkIs(field, image);
  }

  @Test
  public void cancelAutosaveRestoresRemovedLinkForEditorWhoReadsFileOnlyViaTheDocument()
      throws Exception {
    User pi = createAndSaveAPi();
    User editor = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, editor);
    Group group = createGroup("anyGroup", pi);
    addUsersToGroup(pi, group, editor);
    logoutAndLoginAs(pi);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(pi, "text");
    Field field = doc.getFields().get(0);
    EcatImage image = addImageToField(field, pi);
    shareRecordWithUserForEdit(pi, doc, editor);

    logoutAndLoginAs(editor);
    assertFalse(permissionUtils.isPermitted(image, PermissionType.READ, editor));
    recordMgr.saveTemporaryDocument(field, editor, "text");
    recordMgr.requestRecordEdit(doc.getId(), editor, anySessionTracker());

    recordMgr.cancelStructuredDocumentAutosavedEdits(doc.getId(), editor.getUsername());

    assertOnlyLiveLinkIs(field, image);
  }

  @Test
  public void cancelAutosaveRestoresRemovedLinkForEditorWhoLostEditAccess() throws Exception {
    User pi = createAndSaveAPi();
    User editor = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, editor);
    Group group = createGroup("anyGroup", pi);
    addUsersToGroup(pi, group, editor);
    logoutAndLoginAs(pi);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(pi, "text");
    Field field = doc.getFields().get(0);
    EcatImage image = addImageToField(field, pi);
    RecordGroupSharing share = shareRecordWithUserForEdit(pi, doc, editor);

    logoutAndLoginAs(editor);
    recordMgr.saveTemporaryDocument(field, editor, "text");
    recordMgr.requestRecordEdit(doc.getId(), editor, anySessionTracker());
    logoutAndLoginAs(pi);
    sharingMgr.updatePermissionForRecord(share.getId(), "read", pi.getUsername());

    logoutAndLoginAs(editor);
    assertFalse(permissionUtils.isPermitted(doc, PermissionType.WRITE, editor));
    recordMgr.cancelStructuredDocumentAutosavedEdits(doc.getId(), editor.getUsername());

    assertNull(field.getTempField());
    assertOnlyLiveLinkIs(field, image);
  }

  private void assertOnlyLiveLinkIs(Field field, EcatMediaFile mediaFile) {
    assertThat(field.getLinkedMediaFiles())
        .singleElement()
        .satisfies(
            fa -> {
              assertEquals(mediaFile, fa.getMediaFile());
              assertFalse(fa.isDeleted());
            });
  }

  @Test
  public void saveStructuredDocumentOnlyIncrementsVersionOncePerSave() {
    Folder root = folderMgr.getRootFolderForUser(user);
    anyForm = formDao.getAll().get(0);
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    child.addType(RecordType.NORMAL);
    recordMgr.save(child, user);
    // will be v1
    StructuredDocument child2 = (StructuredDocument) recordMgr.get(child.getId());
    child2.setName("new1");
    child2.setName("new2");
    // multiple edits
    recordMgr.save(child2, user);

    StructuredDocument child3 = (StructuredDocument) recordMgr.get(child.getId());
    assertEquals(new Version(2L), child3.getUserVersion());
  }

  @Test
  public void renameThrowsIAEIfInvalidName() {
    assertThrows(IllegalArgumentException.class, () -> recordMgr.renameRecord(" ", 1L, user));
  }

  @Test
  public void rename() throws Exception {
    anyForm = formDao.getAll().get(0);

    final Record doc =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), anyForm.getId(), user);

    // same as original name, no effect.
    assertTrue(recordMgr.renameRecord(doc.getName(), doc.getId(), user));

    // can't rename system Folder
    Folder f = folderDao.getCollaborationGroupsSharedFolderForUser(user);
    String origName = f.getName();
    assertTrue(f.hasType(RecordType.SYSTEM)); // sanity check
    assertFalse(recordMgr.renameRecord("XXX", f.getId(), user));
    // and check has not been renamed
    Folder f2 = folderDao.getCollaborationGroupsSharedFolderForUser(user);
    assertEquals(origName, f2.getName());

    // owner can rename.
    login(user.getUsername(), TESTPASSWD);
    recordMgr.renameRecord("newname23", doc.getId(), user);
    assertEquals("newname23", recordMgr.get(doc.getId()).getName());

    final User other = createAndSaveUserIfNotExists("OTHERU");
    logoutCurrUserAndLoginAs(other.getUsername(), TESTPASSWD);
    // other user doesn't have permission to rename 'users' record
    Long recordId = doc.getId();
    assertThrows(
        AuthorizationException.class,
        () -> recordMgr.renameRecord("newnameOTHER", recordId, other));

    // new names are abbreviated
    assertTrue(
        recordMgr.renameRecord(getRandomName(DEFAULT_VARCHAR_LENGTH + 10), doc.getId(), user));

    StructuredDocument doc2 = recordMgr.get(doc.getId()).asStrucDoc();
    String newName = doc2.getName();
    assertThat(newName).hasSize(DEFAULT_VARCHAR_LENGTH);
    // newlines removed
    assertTrue(recordMgr.renameRecord("a\nb", doc.getId(), user));
    newName = "a b";
    assertEquals(newName, recordMgr.get(doc.getId()).getName());

    // rename fails if doc is signed: RSPAC-642
    doc2.setSigned(true);
    recordMgr.save(doc2, user);
    assertFalse(recordMgr.renameRecord("newnameFailsAsIsSigned", doc2.getId(), user));
    assertEquals(
        newName, recordMgr.get(doc2.getId()).getName(), "Doc should not be renamed, but was ");
  }

  @Test
  public void accessPolicy() throws Exception {
    anyForm = formDao.getAll().get(0);

    Record record =
        recordMgr.createNewStructuredDocument(user.getRootFolder().getId(), anyForm.getId(), user);
    final Long unknownId = 1234567L;
    // assert that the error is returned if the record doesn't exist,
    assertEquals(
        EditStatus.ACCESS_DENIED,
        recordMgr.requestRecordEdit(unknownId, user, anySessionTracker()));
    // owner can edit
    assertEquals(
        EditStatus.EDIT_MODE,
        recordMgr.requestRecordEdit(record.getId(), user, anySessionTracker()));

    // but can't access if record is deleted
    deletionManager.deleteRecord(record.getParent().getId(), record.getId(), user);
    assertEquals(
        EditStatus.ACCESS_DENIED,
        recordMgr.requestRecordEdit(record.getId(), user, anySessionTracker()));
  }

  @Test
  public void fieldOrder() throws Exception {
    Folder root = folderMgr.getRootFolderForUser(user);
    List<RSForm> forms = formDao.getAllVisibleNormalForms();
    for (RSForm form : forms) {
      if (form.getName().equals("Experiment")) {
        StructuredDocument child =
            recordMgr.createNewStructuredDocument(root.getId(), form.getId(), user);
        recordMgr.save(child, user);
        StructuredDocument child2 = (StructuredDocument) recordMgr.get(child.getId());
        for (int i = 0; i < child2.getFieldCount(); i++) {
          assertEquals(i, child2.getFields().get(i).getFieldForm().getColumnIndex());
        }
      }
    }
  }

  @Test
  public void saveStructuredDocument() throws Exception {
    Folder root = folderMgr.getRootFolderForUser(user);
    anyForm = formDao.getAll().get(0);
    // set this as example for this template
    final StructuredDocument doc =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    doc.addType(RecordType.NORMAL);
    recordMgr.save(doc, user);
    Long docId = doc.getId();
    int fieldsb4 = fieldDao.getAll().size();

    Version b4 = doc.getUserVersion();
    ErrorList warnings = new ErrorList();

    Field field = doc.getFields().get(0);
    // create new temp doc (e.g. from autosave)
    recordMgr.saveTemporaryDocument(field, user, "new data");
    // and now make sure we can edit
    recordMgr.requestRecordEdit(docId, user, anySessionTracker());
    FolderRecordPair savedPair =
        recordMgr.saveStructuredDocument(docId, user.getUsername(), true, warnings);
    assertEquals(root, savedPair.getParent());
    assertFalse(warnings.hasErrorMessages());
    // check temp fields removed
    int fieldsafter = fieldDao.getAll().size();
    assertEquals(fieldsafter, fieldsb4);

    StructuredDocument child2 = (StructuredDocument) recordMgr.get(docId);
    logoutAndLoginAs(user);
    checkPermissions(child2);
    // check version incremented and temp fields removed
    assertNull(child2.getTempRecord());
    assertNull(child2.getFields().get(0).getTempField());
    assertEquals(b4.increment(), child2.getUserVersion());

    // try another save - without temporary document being created
    recordMgr.requestRecordEdit(docId, user, anySessionTracker());
    recordMgr.saveStructuredDocument(docId, user.getUsername(), false, warnings);
    assertTrue(warnings.hasErrorMessages());
    assertThat(warnings.getErrorMessages()).hasSize(1);
    assertEquals("content.not.changed", warnings.getErrorMessages().get(0));

    // try another save - with temporary field being created, but content unchanged
    recordMgr.saveTemporaryDocument(child2.getFields().get(0), user, "new data");
    recordMgr.saveStructuredDocument(docId, user.getUsername(), true, warnings);
    assertThat(warnings.getErrorMessages()).hasSize(2);
    assertEquals("content.not.changed", warnings.getErrorMessages().get(1));

    // check requires authorisation
    final User other = createAndSaveUserIfNotExists("OTHERU");
    logoutAndLoginAs(other);
    String otherUsername = other.getUsername();
    assertThrows(
        AuthorizationException.class,
        () -> recordMgr.saveStructuredDocument(docId, otherUsername, true, null));
  }

  @Test
  public void folderMgerCopySetsOwners() throws Exception {
    BaseRecord otherData =
        folderDao.getChildren(user.getRootFolder()).stream()
            .filter(
                r -> r.getName().equals(ContentInitializerForDevRunManager.OTHER_DATA_FOLDER_NAME))
            .findFirst()
            .orElseThrow();
    Folder copy = folderMgr.copy(otherData.getId(), user, "newname").getParentCopy();

    List<BaseRecord> copied = folderDao.getChildren(copy);
    assertThat(copied).isNotEmpty();
    assertThat(copied).allMatch(record -> user.equals(record.getOwner()));
  }

  private void checkPermissions(StructuredDocument child2) {

    boolean ispermittedRead =
        permissionUtils.isPermitted(child2, PermissionType.READ, child2.getOwner());
    assertTrue(ispermittedRead);

    boolean ispermittedEdit =
        permissionUtils.isPermitted(child2, PermissionType.WRITE, child2.getOwner());
    assertTrue(ispermittedEdit);

    boolean ispermittedDelete =
        permissionUtils.isPermitted(child2, PermissionType.DELETE, child2.getOwner());
    assertTrue(ispermittedDelete);
  }

  @Test
  public void forceRefresh() throws Exception {
    Folder root = folderMgr.getRootFolderForUser(user);
    anyForm = formDao.getAll().get(0);
    // set this as example for this template
    StructuredDocument child =
        recordMgr.createNewStructuredDocument(root.getId(), anyForm.getId(), user);
    final Version originalVersion = child.getUserVersion();
    // can be any delta type
    recordMgr.forceVersionUpdate(child.getId(), DeltaType.COMMENT, " a message", user);
    StructuredDocument updated = (StructuredDocument) recordMgr.get(child.getId());
    // check version is incremented
    assertTrue(updated.getUserVersion().compareTo(originalVersion) > 0);
  }

  @Test
  public void getParentFolderOfOwner() throws Exception {
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(user, "any");
    assertEquals(user.getRootFolder(), recordMgr.getParentFolderOfRecordOwner(sd.getId(), user));

    // now add another parent folder belonging to another user.
    User other = createAndSaveUserIfNotExists(getRandomAlphabeticString("other"));
    initialiseContentWithEmptyContent(other);
    other.getRootFolder().addChild(sd, other);
    assertThat(sd.getParentFolders()).hasSize(2);
    // but owner folder still returned.
    assertEquals(user.getRootFolder(), recordMgr.getParentFolderOfRecordOwner(sd.getId(), user));
  }

  @Test
  public void getAll() throws Exception {
    Record r1 = createBasicDocumentInRootFolderWithText(user, "r1");
    Record r2 = createBasicDocumentInRootFolderWithText(user, "r2");
    List<RSpaceDocView> hits = recordMgr.getAllFrom(toSet(r1.getId(), r2.getId()));
    assertThat(hits).hasSize(2);
    // check no hits handled OK
    List<RSpaceDocView> hits2 = recordMgr.getAllFrom(toSet(-123456l)); // unknown
    assertThat(hits2).isEmpty();
    // no search terms?

    assertThrows(IllegalArgumentException.class, () -> recordMgr.getAllFrom(Collections.EMPTY_SET));

    // folders are returned as well!
    Folder f1 = createFolder("any2", user.getRootFolder(), user);
    List<RSpaceDocView> hits4 = recordMgr.getAllFrom(toSet(f1.getId(), r1.getId(), r2.getId()));
    assertThat(hits4).hasSize(3);
  }

  @Test
  public void ignorPermissionsInLazyLoadProperties() throws Exception {
    final User newUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    initialiseContentWithEmptyContent(newUser);
    logoutAndLoginAs(newUser);
    StructuredDocument anyDoc = createBasicDocumentInRootFolderWithText(newUser, "text");
    logoutAndLoginAs(user);
    // allows unauthorised access
    final StructuredDocument anyDoc2 =
        recordMgr
            .getRecordWithLazyLoadedProperties(
                anyDoc.getId(), newUser, new LinkedFieldsToMediaRecordInitPolicy(), true)
            .asStrucDoc();
    assertNotNull(anyDoc);

    // now we do check permissions, so this should throw AuthException as wrong user is logged in in
    Long recordId = anyDoc2.getId();
    LinkedFieldsToMediaRecordInitPolicy policy = new LinkedFieldsToMediaRecordInitPolicy();
    assertThrows(
        AuthorizationException.class,
        () -> recordMgr.getRecordWithLazyLoadedProperties(recordId, user, policy, false));
  }

  @Test
  public void createFromTemplateHappyCase() throws Exception {
    User newUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    initialiseContentWithEmptyContent(newUser);
    logoutAndLoginAs(newUser);

    // create document
    StructuredDocument doc1 = createBasicDocumentInRootFolderWithText(newUser, "text");

    // create template from document
    final int EXPECTED_FORMS = formDao.getAll().size();
    StructuredDocument template1 =
        createTemplateFromDocumentAndAddtoTemplateFolder(doc1.getId(), newUser);
    assertTrue(template1.hasType(RecordType.TEMPLATE));
    assertFalse(template1.isInvisible());
    assertEquals(doc1.getForm(), template1.getForm());
    assertThat(formDao.getAll()).hasSize(EXPECTED_FORMS);

    // create new document from template
    Long targetFolderId = newUser.getRootFolder().getId();
    String newName = "fromTemplate";
    RecordCopyResult fromTemplateResult =
        recordMgr.createFromTemplate(template1.getId(), newName, newUser, targetFolderId);
    StructuredDocument doc2FromTemplate1 = (StructuredDocument) fromTemplateResult.getUniqueCopy();
    assertThat(doc2FromTemplate1.getDeltaStr()).contains(template1.getGlobalIdentifier());
    assertThat(doc2FromTemplate1.getDeltaStr()).contains(DeltaType.CREATED_FROM_TEMPLATE.name());
    assertTrue(doc2FromTemplate1.hasType(RecordType.NORMAL));
    assertFalse(doc2FromTemplate1.hasType(RecordType.TEMPLATE));
    assertEquals(newName, doc2FromTemplate1.getName());
    assertThat(formDao.getAll()).hasSize(EXPECTED_FORMS);
    assertEquals(doc1.getForm(), doc2FromTemplate1.getForm());
    assertThat(doc2FromTemplate1.getParentFolders()).hasSize(1);
    assertEquals(targetFolderId, doc2FromTemplate1.getParent().getId());
    assertEquals(template1, doc2FromTemplate1.getTemplate());

    // create new template from  from doc2FromTemplate RSPAC-163
    StructuredDocument template2 =
        createTemplateFromDocumentAndAddtoTemplateFolder(doc2FromTemplate1.getId(), newUser);
    // this is not null. Allows reconstruction of provenance of templates
    assertEquals(template1, template2.getTemplate());

    //  create new document from template2
    StructuredDocument doc3FromTemplate2 =
        recordMgr
            .createFromTemplate(template2.getId(), newName, newUser, targetFolderId)
            .getUniqueCopy()
            .asStrucDoc();
    // check that document references the template it is immediately created from, not the original
    // template.
    assertEquals(template2, doc3FromTemplate2.getTemplate());
  }

  @Test
  public void createFromSharedTemplateAttributesCreatorToUserNotTemplateOwner() throws Exception {
    // RSDEV-1144: doc from another user's shared template is attributed to the creator.
    TestGroup testGroup = createTestGroup(1);
    User templateOwner = testGroup.getPi();
    User creator = testGroup.u1();

    logoutAndLoginAs(templateOwner);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(templateOwner, "text");
    StructuredDocument template =
        createTemplateFromDocumentAndAddtoTemplateFolder(doc.getId(), templateOwner);
    shareRecordWithUser(templateOwner, template, creator);

    logoutAndLoginAs(creator);
    StructuredDocument fromTemplate = createFromTemplate(creator, template, "fromSharedTemplate");

    assertEquals(creator, fromTemplate.getOwner());
    assertEquals(creator.getUsername(), fromTemplate.getCreatedBy());
    assertEquals(creator.getUsername(), fromTemplate.getModifiedBy());
  }

  @Test
  public void filterGalleryItems() throws IOException {
    // add 3 images with defined name to Gallery
    final int TOTAL_NUM_IMAGES = 3;
    final int IMAGES_PER_PAGE = 2;

    EcatImage[] images = new EcatImage[TOTAL_NUM_IMAGES];
    for (int i = 0; i < TOTAL_NUM_IMAGES; i++) {
      images[i] = addImageToGallery(user);
      recordMgr.renameRecord(i + "_name", images[i].getId(), user);
    }
    pgCrit.setResultsPerPage(IMAGES_PER_PAGE); // will get 2 pages
    ISearchResults<BaseRecord> results = listGallery(images, null, user);
    assertEquals(IMAGES_PER_PAGE, results.getHitsPerPage(), "should get paginated list of results");

    // now search by name:
    GalleryFilterCriteria filter = new GalleryFilterCriteria("0_name");
    results = listGallery(images, filter, user);
    assertThat(results.getResults()).as("should get single search hit").hasSize(1);
    assertEquals(images[0], results.getFirstResult(), "should match with image of same name");

    filter = new GalleryFilterCriteria("0_na");
    results = listGallery(images, filter, user);
    assertThat(results.getResults()).as("should get single search hit for partial term").hasSize(1);
    assertEquals(images[0], results.getFirstResult(), "should match with image of same name");

    // search by gallery global Id
    filter = new GalleryFilterCriteria(images[0].getGlobalIdentifier());
    results = listGallery(images, filter, user);
    assertThat(results.getResults()).as("should get single search hit for global Id").hasSize(1);

    // search by non-gallery global id fails gracefully
    filter = new GalleryFilterCriteria("SD12345");
    results = listGallery(images, filter, user);
    assertThat(results.getResults()).as("should get no hits").isEmpty();

    //		// now add tiff file to gallery and check uploaded OK
    // for unknown reason this works in application but not intest....
    //		addTiffImageToGallery(user);
    //		assertEquals(TOTAL_NUM_IMAGES + 1, listGallery(images, null).getTotalHits().intValue());
  }

  protected void assertSortedNameDesc(List<BaseRecord> rc) {
    for (int i = 0; i < rc.size() - 1; i++) {
      assertTrue(rc.get(i).getName().compareTo(rc.get(i + 1).getName()) >= 0);
    }
  }

  protected void assertSortedNameAsc(List<BaseRecord> rc) {
    for (int i = 0; i < rc.size() - 1; i++) {
      assertTrue(rc.get(i).getName().compareTo(rc.get(i + 1).getName()) <= 0);
    }
  }

  private ISearchResults<BaseRecord> listGallery(
      EcatImage[] images, GalleryFilterCriteria filter, User user) {
    return recordMgr.getGalleryItems(
        images[0].getParent().getId(), pgCrit, filter, RecordTypeFilter.GALLERY_FILTER, user);
  }

  @Test
  public void editStatusForOpenedAndEditedDocs() {

    User pi = createAndSaveAPi();
    User grpMember = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, grpMember);
    Group g = createGroup("any", pi);
    addUsersToGroup(pi, g, grpMember);

    logoutAndLoginAs(grpMember);

    // pi will be able to see the status of unshared doc
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(grpMember, "text3");
    UserSessionTracker users = anySessionTracker();

    EditStatus memberViewStatus = recordMgr.requestRecordView(doc.getId(), grpMember);
    assertEquals(EditStatus.VIEW_MODE, memberViewStatus);
    EditStatus piViewStatus = recordMgr.requestRecordView(doc.getId(), pi);
    assertEquals(EditStatus.VIEW_MODE, piViewStatus);

    // user starts editing
    EditStatus memberEditStatus = recordMgr.requestRecordEdit(doc.getId(), grpMember, users);
    assertEquals(EditStatus.EDIT_MODE, memberEditStatus);
    // they can see the document being edited by themselves
    EditStatus memberViewStatus2 = recordMgr.requestRecordView(doc.getId(), grpMember);
    assertEquals(EditStatus.EDIT_MODE, memberViewStatus2);
    // pi sees document as edited
    EditStatus piEditStatus = recordMgr.requestRecordView(doc.getId(), pi);
    assertEquals(EditStatus.CANNOT_EDIT_OTHER_EDITING, piEditStatus);
  }

  @Test
  public void adminUserCantSeeDeletedDocs_RSPAC1285()
      throws AuthorizationException, DocumentAlreadyEditedException {
    User any = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(any);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(any, "text3");
    recordDeletionMgr.deleteRecord(doc.getParent().getId(), doc.getId(), any);
    UserSessionTracker otherUsers = anySessionTracker();
    assertEquals(EditStatus.ACCESS_DENIED, recordMgr.requestRecordView(doc.getId(), any));
    User sysadmin = logoutAndLoginAsSysAdmin();
    assertEquals(EditStatus.ACCESS_DENIED, recordMgr.requestRecordView(doc.getId(), sysadmin));
  }

  @Test
  public void filteringMediaFiles() throws IOException {

    User newUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    initialiseContentWithEmptyContent(newUser);
    logoutAndLoginAs(newUser);

    WorkspaceFilters filters = new WorkspaceFilters();
    filters.setMediaFilesFilter(true);
    PaginationCriteria<BaseRecord> pgCrit =
        PaginationCriteria.createDefaultForClass(BaseRecord.class);

    ISearchResults<BaseRecord> mediaFiles = recordMgr.getFilteredRecords(filters, pgCrit, newUser);
    assertEquals(0, mediaFiles.getHits().intValue());

    addImageToGallery(newUser);
    mediaFiles = recordMgr.getFilteredRecords(filters, pgCrit, newUser);
    assertEquals(1, mediaFiles.getHits().intValue());
  }

  @Test
  public void transitiveSharingNotListedinWorkspace_RSPAC1122() {
    TestGroup mainGrp = createTestGroup(3);
    TestGroup otherGrp = createTestGroup(2);
    // main-u1 is in both groups
    Group other =
        grpMgr.addUserToGroup(
            mainGrp.getUserByPrefix("u1").getUsername(),
            otherGrp.getGroup().getId(),
            RoleInGroup.DEFAULT);
    // login as another user in otherGroup and share a docu with group ( and hence main-u1)
    User inOtherGrp = otherGrp.getUserByPrefix("u2");
    logoutAndLoginAs(inOtherGrp);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(inOtherGrp, "any");
    shareRecordWithGroup(inOtherGrp, other, doc);

    // now login as mainGrpPI and list documents shouldn't see doc
    logoutAndLoginAs(mainGrp.getPi());
    WorkspaceFilters filteres = new WorkspaceFilters();
    filteres.setViewableItemsFilter(true);
    List<BaseRecord> hits = recordMgr.getFilteredRecordsList(filteres, mainGrp.getPi());
    assertThat(hits).noneMatch(br -> br.getId().equals(doc.getId()));
  }

  // rspac-2084
  @Test
  public void viewAllFilterShouldNotEnableListingsOfOtherPisInGroup() {
    User piOfGroupUser = createAndSaveAPi();
    User otherPiGroupMember = createAndSaveAPi();
    User otherGrpMember = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(piOfGroupUser, otherGrpMember, otherPiGroupMember);
    User admin = logoutAndLoginAsSysAdmin();
    Group labGroup =
        createGroupForUsers(
            admin,
            piOfGroupUser.getUsername(),
            otherPiGroupMember.getUsername(),
            piOfGroupUser,
            otherPiGroupMember,
            otherGrpMember);

    // create 1 doc each.
    logoutAndLoginAs(piOfGroupUser);
    createBasicDocumentInRootFolderWithText(piOfGroupUser, "created by pi");
    logoutAndLoginAs(otherPiGroupMember);
    createBasicDocumentInRootFolderWithText(otherPiGroupMember, "created by other  pi");
    logoutAndLoginAs(otherGrpMember);
    createBasicDocumentInRootFolderWithText(otherGrpMember, "created by group member");

    WorkspaceFilters filters = new WorkspaceFilters();
    filters.setViewableItemsFilter(true);
    List<BaseRecord> hitsSeenByPi = recordMgr.getFilteredRecordsList(filters, piOfGroupUser);
    // should not be able to see any records belonging to other PI, but can see other user
    assertThat(hitsSeenByPi).hasSize(2);
    assertThat(hitsSeenByPi).noneMatch(br -> br.getOwner().equals(otherPiGroupMember));

    // other group member just sees their own documents
    logoutAndLoginAs(otherGrpMember);
    List<BaseRecord> hitsSeenByOtherMember =
        recordMgr.getFilteredRecordsList(filters, otherGrpMember);
    assertThat(hitsSeenByOtherMember).hasSize(1);
    // should not be able to see any records belonging to anyone else
    assertTrue(hitsSeenByOtherMember.get(0).getOwner().equals(otherGrpMember));

    // the pi can see the same number of otherMember's documents as otherMember himself can
    long hitsSize = hitsSeenByOtherMember.size();
    assertEquals(
        hitsSize, hitsSeenByPi.stream().filter(br -> br.getOwner().equals(otherGrpMember)).count());
  }

  @Test
  public void getSafeNull() {
    assertThat(recordMgr.getSafeNull(Long.MIN_VALUE)).isNotPresent();
  }

  @Test
  public void exists() {
    assertFalse(recordMgr.exists(Long.MIN_VALUE));
  }

  @Test
  public void getAuthorisedRecordsById() throws IOException {
    User any = createInitAndLoginAnyUser();
    StructuredDocument basic1 = recordMgr.createBasicDocument(any.getRootFolder().getId(), any);
    EcatMediaFile emf = addImageToGallery(any);
    List<Long> anyUserIds = TransformerUtils.transform(toList(basic1, emf), r -> r.getId());
    List retrieved = recordMgr.getAuthorisedRecordsById(anyUserIds, any, PermissionType.READ);
    assertThat(retrieved).hasSize(2);
    assertThat(retrieved).contains(basic1);
    assertThat(retrieved).contains(emf);

    // empty list handled
    assertThat(
            recordMgr.getAuthorisedRecordsById(Collections.emptyList(), any, PermissionType.READ))
        .isEmpty();

    // unauthorised not included
    logoutAndLoginAs(user);
    assertThat(recordMgr.getAuthorisedRecordsById(anyUserIds, user, PermissionType.READ)).isEmpty();
  }

  @Test
  public void testCreateNewStructuredDocumentIntoSharedFolder() {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group group = new Group(CoreTestUtils.getRandomName(10), admin);
    group.addMember(user, RoleInGroup.DEFAULT);
    group.addMember(admin, RoleInGroup.DEFAULT);
    group = grpMgr.saveGroup(group, admin);
    initialiseContentWithEmptyContent(user, admin);
    grpMgr.createSharedCommunalGroupFolders(group.getId(), admin.getUsername());

    Long sharedFolderId = group.getCommunalGroupFolderId();
    Folder rootFolder = user.getRootFolder();

    flushDatabaseState();

    long initialCountRootFolder =
        recordMgr.listFolderRecords(rootFolder.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    anyForm = formDao.getAll().get(0);
    StructuredDocument newCreatedDocument =
        recordMgr.createNewStructuredDocument(sharedFolderId, anyForm.getId(), user);
    assertColumnIndicesAreTheSameForFieldsAndFormss(newCreatedDocument);
    assertNotNull(recordMgr.get(newCreatedDocument.getId()));
    assertNotNull(newCreatedDocument.getId());
    assertEquals(initialCountRootFolder + 1, folderDao.getChildren(rootFolder).size());
  }

  @Test
  public void testCreateNewStructuredDocumentIntoSharedNotebook() throws InterruptedException {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group group = new Group(CoreTestUtils.getRandomName(10), admin);
    group.addMember(user, RoleInGroup.DEFAULT);
    group.addMember(admin, RoleInGroup.DEFAULT);
    group = grpMgr.saveGroup(group, admin);
    initialiseContentWithEmptyContent(user, admin);
    grpMgr.createSharedCommunalGroupFolders(group.getId(), admin.getUsername());

    Long sharedFolderId = group.getCommunalGroupFolderId();
    Folder rootFolder = user.getRootFolder();
    Folder sharedGroupFolder = folderMgr.getFolder(sharedFolderId, admin);

    flushDatabaseState();

    long initialCountRootFolder =
        recordMgr.listFolderRecords(rootFolder.getId(), DEFAULT_RECORD_PAGINATION).getTotalHits();
    anyForm = formDao.getAll().get(0);

    long notebookId = createNotebookWithNEntries(sharedFolderId, "notebook", 0, admin).getId();
    flushDatabaseState();

    sharingHandler.shareIntoSharedFolderOrNotebook(admin, sharedGroupFolder, notebookId, null);
    flushDatabaseState();

    final Notebook sharedNotebook = folderMgr.getNotebook(notebookId);
    assertTrue(sharedNotebook.isShared());
    assertThat(folderDao.getChildren(sharedNotebook)).isEmpty();

    StructuredDocument newCreatedDocument =
        recordMgr.createNewStructuredDocument(notebookId, anyForm.getId(), user);

    assertColumnIndicesAreTheSameForFieldsAndFormss(newCreatedDocument);
    assertNotNull(recordMgr.get(newCreatedDocument.getId()));
    assertNotNull(newCreatedDocument.getId());
    assertEquals(initialCountRootFolder + 1, folderDao.getChildren(rootFolder).size());
  }

  @Test
  public void RSDEV_613_getParentPreferNonSharedHandlesDocSharedIntoNotebook() throws Exception {

    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), "ROLE_PI");
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("u1"));
    initialiseContentWithEmptyContent(pi, user);
    Group labGroup = createGroup("g1", pi);
    addUsersToGroup(pi, labGroup, user);

    // pi creates a notebook and shares it with groups for edit
    logoutAndLoginAs(pi);
    Long piRootId = pi.getRootFolder().getId();
    Notebook sharedNotebook = createNotebookWithNEntries(piRootId, "shared nbook", 1, pi);
    assertEquals(1, sharedNotebook.getEntryCount());
    StructuredDocument entryInSharedNotebook =
        folderDao.getChildren(sharedNotebook).iterator().next().asStrucDoc();
    shareNotebookWithGroup(pi, sharedNotebook, labGroup, "write");

    // user creates a document and shares it into pi's notebook
    logoutAndLoginAs(user);
    BaseRecord doc = createBasicDocumentInRootFolderWithText(user, "any");
    assertThat(doc.getParents()).hasSize(1);

    shareRecordIntoGroupNotebook(doc, sharedNotebook, labGroup, user).get().getShared();
    // user's doc know understand it has two parents now
    doc = recordMgr.get(doc.getId());
    assertThat(doc.getParents()).hasSize(2);
    // shared notebook should show two entries now
    sharedNotebook = folderMgr.getNotebook(sharedNotebook.getId());
    assertEquals(2, sharedNotebook.getEntryCount());

    // check that when asked for non-shared parent, user's doc shared into notebook returns user's
    // workspace
    Folder nonSharedParentForDocSharedIntoNotebook =
        recordMgr.getRecordParentPreferNonShared(user, doc);
    assertEquals(user.getUsername(), nonSharedParentForDocSharedIntoNotebook.getName());

    /* confirm that when asked for non-shared parent, pi's entry which wasn't explicitly shared (just a part of PI's shared notebook)
     * returns a notebook (it is both shared and exists on PI workspace) */
    Folder nonSharedParentForImplicitlySharedEntry =
        recordMgr.getRecordParentPreferNonShared(user, entryInSharedNotebook);
    assertEquals("shared nbook", nonSharedParentForImplicitlySharedEntry.getName());
  }

  @Test
  public void testIsSharedFolderOrSharedNotebookWithoutCreatePermssison_whenSharedFolder() {
    // when is NOT shared folder && NOT shared notebook
    assertFalse(recordMgr.isSharedFolderOrSharedNotebookWithoutCreatePermission(user, parent));

    // when is shared folder and NOT shared notebook
    parent.addType(RecordType.SHARED_FOLDER);
    Assertions.assertTrue(parent.isSharedFolder());
    assertTrue(recordMgr.isSharedFolderOrSharedNotebookWithoutCreatePermission(user, parent));
  }

  @Test
  public void testIsSharedFolderOrSharedNotebookWithoutCreatePermssison_whenSharedNotebook() {
    notebook
        .getSharingACL()
        .addACLElement(new ACLElement("userGroup1", new ConstraintBasedPermission()));
    notebook
        .getSharingACL()
        .addACLElement(new ACLElement("userGroup2", new ConstraintBasedPermission()));
    notebook
        .getSharingACL()
        .addACLElement(
            new ACLElement(
                user.getUniqueName(),
                new ConstraintBasedPermission(PermissionDomain.USER, PermissionType.CREATE)));
    Assertions.assertTrue(notebook.isShared());

    // when is shared Notebook with CREATE permission
    assertFalse(recordMgr.isSharedFolderOrSharedNotebookWithoutCreatePermission(user, notebook));

    logoutAndLoginAs(anotherUser);
    // when is shared Notebook and NO CREATE permission
    assertTrue(
        recordMgr.isSharedFolderOrSharedNotebookWithoutCreatePermission(anotherUser, notebook));
  }
}
