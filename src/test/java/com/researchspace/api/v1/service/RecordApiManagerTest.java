package com.researchspace.api.v1.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.api.v1.model.ApiDocumentField;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.dao.InternalLinkDao;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.FieldAttachment;
import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.AuditTrailService;
import com.researchspace.model.audittrail.RenameAuditEvent;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.DocumentAlreadyEditedException;
import com.researchspace.service.WorkspaceService;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

public class RecordApiManagerTest extends SpringTransactionalTest {

  @Autowired private RecordApiManager recordApiMgr;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InternalLinkDao internalLinkDao;
  @Autowired private RichTextUpdater richTextUpdater;
  @Autowired private IPermissionUtils permissionUtils;
  @Mock private AuditTrailService auditTrailService;

  private User testUser;

  @BeforeEach
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    recordApiMgr.setAuditTrailService(auditTrailService);
    testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser);
    assertTrue(testUser.isContentInitialized());
  }

  @Test
  public void testCreateDocumentIntoSharedFolder() {
    RSForm anyForm = formMgr.getBasicDocumentForm();

    User admin = createAndSaveAPi();
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group group = new Group(CoreTestUtils.getRandomName(10), admin);
    group = grpMgr.saveGroup(group, user);
    initialiseContentWithEmptyContent(user, admin);

    group = grpMgr.addUserToGroup(admin.getUsername(), group.getId(), RoleInGroup.PI);
    Folder sharedFolder =
        grpMgr.createSharedCommunalGroupFolders(group.getId(), admin.getUsername());
    flushDatabaseState();

    ApiDocument apiDoc = new ApiDocument();
    apiDoc.setParentFolderId(sharedFolder.getId());
    apiDoc.setName("NewDoc-SharedFolder");

    Long docId = recordApiMgr.createNewDocument(apiDoc, anyForm, admin);
    StructuredDocument newCreatedDoc = (StructuredDocument) recordMgr.get(docId);

    assertThat(newCreatedDoc.getParentFolders()).hasSize(2);
    assertThat(newCreatedDoc.getParentFolders()).anyMatch(f -> f.equals(sharedFolder));
    assertThat(newCreatedDoc.getParentFolders()).anyMatch(f -> f.getName().equals("Api Inbox"));
  }

  @Test
  public void testCreateDocumentIntoSharedNotebook() {
    RSForm anyForm = formMgr.getBasicDocumentForm();

    User admin = createAndSaveAPi();
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group group = new Group(CoreTestUtils.getRandomName(10), admin);
    group.setDisplayName(group.getUniqueName());
    group = grpMgr.saveGroup(group, user);
    initialiseContentWithEmptyContent(user, admin);

    group = grpMgr.addUserToGroup(admin.getUsername(), group.getId(), RoleInGroup.PI);
    Folder sharedGroupFolder =
        grpMgr.createSharedCommunalGroupFolders(group.getId(), admin.getUsername());
    flushDatabaseState();

    long notebookId =
        workspaceService
            .createNotebook(
                "notebook", sharedGroupFolder.getId(), sharedGroupFolder.getParent().getId(), admin)
            .getNotebookId();
    final Notebook sharedNotebook = folderMgr.getNotebook(notebookId);
    assertTrue(sharedNotebook.isShared());

    ApiDocument apiDoc = new ApiDocument();
    apiDoc.setParentFolderId(sharedNotebook.getId());
    apiDoc.setName("NewDoc-into-SharedNotebook");

    Long docId = recordApiMgr.createNewDocument(apiDoc, anyForm, admin);
    StructuredDocument newCreatedDoc = (StructuredDocument) recordMgr.get(docId);

    assertThat(newCreatedDoc.getParentFolders()).hasSize(1);
    assertThat(newCreatedDoc.getParentFolders()).anyMatch(f -> f.equals(sharedNotebook));
    assertThat(newCreatedDoc.getParentFolders()).anyMatch(f -> f.getName().equals("notebook"));
  }

  @Test
  public void testApiRequestsCreateCorrectNumberOfRevisions()
      throws DocumentAlreadyEditedException {

    RSForm basicDocForm = formMgr.getBasicDocumentForm();

    // create empty doc with a name, should be one revision
    ApiDocument apiDoc = new ApiDocument();
    apiDoc.setName("myName");

    Long emptyDocId = recordApiMgr.createNewDocument(apiDoc, basicDocForm, testUser);
    StructuredDocument emptyDoc = recordMgr.get(emptyDocId).asStrucDoc();
    assertEquals("myName", emptyDoc.getName());
    assertEquals(1L, emptyDoc.getUserVersion().getVersion().longValue());
    verifyNoInteractions(auditTrailService);

    // update empty doc tag and field content will create second revision
    apiDoc.setTags("myTag");
    ApiDocumentField field = new ApiDocumentField();
    field.setContent("content");
    apiDoc.getFields().add(field);

    recordApiMgr.createNewRevision(emptyDoc, apiDoc, testUser);
    StructuredDocument updatedDoc = recordMgr.get(emptyDocId).asStrucDoc();
    assertEquals("myName", updatedDoc.getName());
    assertEquals("myTag", updatedDoc.getDocTag());
    assertEquals("content", updatedDoc.getFields().get(0).getFieldData());
    assertEquals(2L, updatedDoc.getUserVersion().getVersion().longValue());
    verifyNoInteractions(auditTrailService);

    // updating name, tag, and content, will create two extra revisions
    apiDoc.setName("myName2");
    apiDoc.setTags("myTag2");
    apiDoc.getFields().get(0).setContent("content2");

    recordApiMgr.createNewRevision(updatedDoc, apiDoc, testUser);
    StructuredDocument updatedDoc2 = recordMgr.get(emptyDocId).asStrucDoc();
    assertEquals("myName2", updatedDoc2.getName());
    assertEquals("myTag2", updatedDoc2.getDocTag());
    assertEquals("content2", updatedDoc2.getFields().get(0).getFieldData());
    assertEquals(4L, updatedDoc2.getUserVersion().getVersion().longValue());
    ArgumentCaptor<RenameAuditEvent> renameEventCaptor =
        ArgumentCaptor.forClass(RenameAuditEvent.class);
    verify(auditTrailService).notify(renameEventCaptor.capture());
    // RSDEV-1124: the audited object must carry the new name, as the audit
    // trail snapshots its current state for the document name column
    StructuredDocument auditedDoc =
        (StructuredDocument) renameEventCaptor.getValue().getAuditedObject();
    assertEquals("myName2", auditedDoc.getName());

    // create another doc with name, tag and fields
    Long basicDocId = recordApiMgr.createNewDocument(apiDoc, basicDocForm, testUser);
    StructuredDocument basicDoc = recordMgr.get(basicDocId).asStrucDoc();
    assertEquals("myName2", basicDoc.getName());
    assertEquals("myTag2", basicDoc.getDocTag());
    assertEquals("content2", basicDoc.getFields().get(0).getFieldData());
    assertEquals(2L, basicDoc.getUserVersion().getVersion().longValue());
    verify(auditTrailService).notify(any(RenameAuditEvent.class));
  }

  private RSForm saveExperimentForm() {
    return formMgr.save(recordFactory.createExperimentForm("exp", "", testUser), testUser);
  }

  private static ApiDocument apiDocWithFields(String... contents) {
    ApiDocument apiDoc = new ApiDocument();
    apiDoc.setName("api doc");
    for (String content : contents) {
      ApiDocumentField field = new ApiDocumentField();
      field.setContent(content);
      apiDoc.getFields().add(field);
    }
    return apiDoc;
  }

  private long autosaveLogRows(StructuredDocument doc) {
    List<Long> fieldIds = doc.getFields().stream().map(Field::getId).toList();
    return ((Number)
            sessionFactory
                .getCurrentSession()
                .createNativeQuery(
                    "select count(*) from FieldAutosaveLog where fieldID in (:ids)", Object.class)
                .setParameter("ids", fieldIds)
                .getSingleResult())
        .longValue();
  }

  @Test
  public void apiCreateWritesNoTempFieldsOrAutosaveLog() {
    Long docId =
        recordApiMgr.createNewDocument(
            apiDocWithFields("one", "two", "three"), saveExperimentForm(), testUser);
    flushDatabaseState();

    StructuredDocument doc = recordMgr.get(docId).asStrucDoc();
    assertNull(doc.getTempRecord());
    doc.getFields().forEach(field -> assertNull(field.getTempField()));
    assertEquals(
        List.of("one", "two", "three"),
        doc.getFields().subList(0, 3).stream().map(Field::getFieldData).toList());
    assertEquals(0, autosaveLogRows(doc));
  }

  /** Internal link targets of the document and gallery attachments per field. */
  private List<Object> linkAndAttachmentState(long docId) {
    flushDatabaseState();
    sessionFactory.getCurrentSession().clear();
    StructuredDocument doc = recordMgr.get(docId).asStrucDoc();
    Set<Long> linkTargets =
        internalLinkDao.getLinksFromRecordContent(docId).stream()
            .map(link -> link.getTarget().getId())
            .collect(Collectors.toSet());
    List<Object> state = new ArrayList<>();
    state.add(linkTargets);
    for (Field field : doc.getFields().subList(0, 2)) {
      state.add(
          field.getLinkedMediaFiles().stream()
              .filter(attachment -> !attachment.isDeleted())
              .map(FieldAttachment::getMediaFile)
              .map(media -> media.getId())
              .collect(Collectors.toSet()));
    }
    return state;
  }

  private void browserSave(StructuredDocument doc, String... contents)
      throws DocumentAlreadyEditedException {
    for (int i = 0; i < contents.length; i++) {
      recordMgr.saveTemporaryDocument(doc.getFields().get(i).getId(), testUser, contents[i]);
    }
    recordMgr.saveStructuredDocument(doc.getId(), testUser.getUsername(), true, null);
  }

  @Test
  public void apiUpdateKeepsLinkAndAttachmentSync() throws Exception {
    RSForm form = saveExperimentForm();
    StructuredDocument linkTarget = createBasicDocumentInRootFolderWithText(testUser, "target");
    EcatDocumentFile attachment = addDocumentToGallery(testUser);
    String link = richTextUpdater.generateURLStringForInternalLink(linkTarget);
    String attachmentHtml = richTextUpdater.generateURLString(attachment);
    StructuredDocument apiDoc =
        recordMgr
            .get(recordApiMgr.createNewDocument(apiDocWithFields("a", "b"), form, testUser))
            .asStrucDoc();
    StructuredDocument browserDoc =
        recordMgr
            .get(recordApiMgr.createNewDocument(apiDocWithFields("a", "b"), form, testUser))
            .asStrucDoc();

    // the browser autosave and save path is the oracle for each step
    String attached = "attached " + attachmentHtml;
    String[][] steps = {
      {"link " + link, "attached <fileId=" + attachment.getId() + ">"},
      {"no link", attached},
      {"link again " + link, attached},
      // the link moves from field 1 to field 2 in one request
      {"no link", attached + " moved " + link}
    };
    String[][] browserSteps = {{"link " + link, attached}, steps[1], steps[2], steps[3]};
    for (int i = 0; i < steps.length; i++) {
      recordApiMgr.createNewRevision(
          recordMgr.get(apiDoc.getId()).asStrucDoc(), apiDocWithFields(steps[i]), testUser);
      browserSave(recordMgr.get(browserDoc.getId()).asStrucDoc(), browserSteps[i]);

      List<Object> expected = linkAndAttachmentState(browserDoc.getId());
      assertEquals(expected, linkAndAttachmentState(apiDoc.getId()), "step " + i);
    }
    // the moved link's row survives, and so does the attachment
    assertEquals(
        List.of(Set.of(linkTarget.getId()), Set.of(), Set.of(attachment.getId())),
        linkAndAttachmentState(apiDoc.getId()));
  }

  @Test
  public void partialPutPreservesDraftDatesAndVersions() throws Exception {
    StructuredDocument doc =
        recordMgr
            .get(
                recordApiMgr.createNewDocument(
                    apiDocWithFields("one", "two", "three"), saveExperimentForm(), testUser))
            .asStrucDoc();
    Field second = doc.getFields().get(1);
    Field third = doc.getFields().get(2);
    // a browser draft of field 2, left unsaved
    recordMgr.saveTemporaryDocument(second.getId(), testUser, "draft");
    flushDatabaseState();
    doc = recordMgr.get(doc.getId()).asStrucDoc();
    Long draftDate = doc.getFields().get(1).getTempField().getModificationDate();
    Long thirdDate = third.getModificationDate();
    long versionBefore = doc.getUserVersion().getVersion();
    long beforePut = System.currentTimeMillis();

    recordApiMgr.createNewRevision(doc, apiDocWithFields("put"), testUser);
    StructuredDocument saved = recordMgr.get(doc.getId()).asStrucDoc();

    assertEquals(
        1,
        Arrays.stream(saved.getDeltaStr().split(","))
            .filter(delta -> delta.contains("FIELD_CHG-" + saved.getFields().get(0).getName()))
            .count());
    flushDatabaseState();
    sessionFactory.getCurrentSession().clear();
    StructuredDocument reloaded = recordMgr.get(doc.getId()).asStrucDoc();
    Field first = reloaded.getFields().get(0);
    assertEquals("put", first.getFieldData());
    assertTrue(first.getModificationDate() >= beforePut);
    // saving the document publishes the draft, as main does
    assertEquals("draft", reloaded.getFields().get(1).getFieldData());
    assertEquals(draftDate, reloaded.getFields().get(1).getModificationDate());
    assertEquals("three", reloaded.getFields().get(2).getFieldData());
    assertEquals(thirdDate, reloaded.getFields().get(2).getModificationDate());
    assertNull(reloaded.getTempRecord());
    assertEquals(versionBefore + 1, reloaded.getUserVersion().getVersion().longValue());
    assertEquals(testUser.getUsername(), reloaded.getModifiedBy());
  }

  @Test
  public void partialPutWhileOperatingAsRecordsTheSysadminAsModifier() throws Exception {
    StructuredDocument doc =
        recordMgr
            .get(
                recordApiMgr.createNewDocument(
                    apiDocWithFields("one"), saveExperimentForm(), testUser))
            .asStrucDoc();
    logoutAndLoginAsSysAdmin();
    try {
      permissionUtils.doRunAs(new MockHttpSession(), getSysAdminUser(), testUser);

      recordApiMgr.createNewRevision(doc, apiDocWithFields("operated"), testUser);
    } finally {
      RSpaceTestUtils.logout();
    }

    flushDatabaseState();
    sessionFactory.getCurrentSession().clear();
    StructuredDocument reloaded = recordMgr.get(doc.getId()).asStrucDoc();
    assertEquals("operated", reloaded.getFields().get(0).getFieldData());
    // main sets the same: the temp record's modifier, resolved with CHECK_OPERATE_AS
    assertEquals(getSysAdminUser().getUsername(), reloaded.getModifiedBy());
  }
}
