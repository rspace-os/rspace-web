package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.core.util.PaginationObject;
import com.researchspace.core.util.PaginationUtil;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.EditStatus;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedRecord;
import com.researchspace.model.audittrail.AuditTrailService;
import com.researchspace.model.audittrail.RestoreEvent;
import com.researchspace.model.dtos.RevisionSearchCriteria;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.AuditManager;
import com.researchspace.service.FieldManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MediaManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RSChemElementManager;
import com.researchspace.service.RecordManager;
import com.researchspace.service.RestoreDeletedItemResult;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import java.io.IOException;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;

@ExtendWith(MockitoExtension.class)
public class RevisionHistoryControllerTest {

  @Mock private UserManager userMgr;
  @Mock private RecordManager recordMgr;
  @Mock private MediaManager mediaMgr;
  @Mock private AuditTrailService auditTrail;
  @Mock private AuditManager auditMgr;
  @Mock private IPermissionUtils permissionUtils;
  @Mock private FieldManager fieldManager;
  @Mock private RSChemElementManager chemMgr;

  private RevisionHistoryController revisionHistoryCtrller;
  private Principal mockPrincipal;
  private User user;
  private MockServletContext context;

  @BeforeEach
  public void setUp() {
    revisionHistoryCtrller = new RevisionHistoryController();
    revisionHistoryCtrller.setUserManager(userMgr);
    revisionHistoryCtrller.setRecordManager(recordMgr);
    revisionHistoryCtrller.setAuditService(auditTrail);
    revisionHistoryCtrller.setAuditManager(auditMgr);
    revisionHistoryCtrller.setFieldManager(fieldManager);
    revisionHistoryCtrller.setMessageSource(new MessageSourceUtils(new JsonMessageSource()));
    revisionHistoryCtrller.setPermissionUtils(permissionUtils);
    context = new MockServletContext();
    revisionHistoryCtrller.setServletContext(context);
    user = TestFactory.createAnyUser("user");
    mockPrincipal = user::getUsername;
  }

  @AfterEach
  public void tearDown() {}

  @Test
  public void restoreRevisionRequiresEditPermission() {
    // no permission
    Mockito.when(userMgr.getUserByUsername(user.getUsername())).thenReturn(user);
    Mockito.when(recordMgr.requestRecordEdit(1L, user, null))
        .thenReturn(EditStatus.CANNOT_EDIT_NO_PERMISSION);

    AjaxReturnObject<String> result =
        revisionHistoryCtrller.restoreVersion(1L, 2, false, mockPrincipal);
    Mockito.verify(recordMgr).unlockRecord(1L, user.getUsername());
    assertNotNull(result.getErrorMsg());
    assertNull(result.getData());

    // with permission
    Mockito.when(recordMgr.requestRecordEdit(1L, user, null)).thenReturn(EditStatus.EDIT_MODE);

    result = revisionHistoryCtrller.restoreVersion(1L, 2, false, mockPrincipal);
    Mockito.verify(auditTrail).notify(Mockito.any(RestoreEvent.class));
    Mockito.verify(auditMgr).restoreRevisionAsCurrent(2, 1L);
    assertNull(result.getErrorMsg());
    assertNotNull(result.getData());
  }

  @Test
  public void restoreDeletedDocument() {
    final StructuredDocument sd = TestFactory.createAnySD();
    sd.setOwner(user);
    sd.setId(1L);
    final int ANY_REVISION = 2;
    generalExpectations();
    setupAssertions(sd);
    AjaxReturnObject<String> result =
        revisionHistoryCtrller.restoreVersion(1L, ANY_REVISION, true, mockPrincipal);
    verifyPostRestore();
    assertNull(result.getErrorMsg());
    assertNotNull(result.getData());
    assertEquals("1", result.getData());
    // restore a media record
    final EcatMediaFile media = TestFactory.createEcatAudio(2L, user);
    setupAssertions(media);
    result = revisionHistoryCtrller.restoreVersion(2L, ANY_REVISION, true, mockPrincipal);
    verifyPostRestore();
    assertNull(result.getErrorMsg());
    assertEquals("Media:2", result.getData());
    // restore a folder
    final Folder folder = TestFactory.createAFolder("any", user);
    folder.setId(3L);
    setupAssertions(folder);
    result = revisionHistoryCtrller.restoreVersion(3L, ANY_REVISION, true, mockPrincipal);
    verifyPostRestore();
    assertNull(result.getErrorMsg());
    assertEquals("Folder:3", result.getData());
  }

  private void verifyPostRestore() {
    Mockito.verify(auditTrail).notify(Mockito.any(RestoreEvent.class));
    Mockito.verify(recordMgr).unlockRecord(Mockito.any(Long.class), Mockito.any(String.class));
  }

  private void setupAssertions(final BaseRecord toRestore) {
    Mockito.reset(auditMgr, auditTrail, recordMgr);
    Mockito.when(auditMgr.fullRestore(toRestore.getId(), user))
        .thenReturn(new RestoreDeletedItemResult(toRestore));
  }

  @Test
  public void restoreDeletedNotebook() {
    generalExpectations();
    final Notebook nb = TestFactory.createANotebook("any", user);
    nb.setId(1L);
    Mockito.when(auditMgr.fullRestore(nb.getId(), user))
        .thenReturn(new RestoreDeletedItemResult(nb));

    AjaxReturnObject<String> result =
        revisionHistoryCtrller.restoreVersion(1L, 2, true, mockPrincipal);
    Mockito.verify(auditTrail).notify(Mockito.any(RestoreEvent.class));
    assertNull(result.getErrorMsg());
    assertNotNull(result.getData());
  }

  @Test
  public void restoreDeletedFolder() {
    // restore notebook
    generalExpectations();
    final Folder toRestore = TestFactory.createAFolder("any", user);
    toRestore.setId(1L);
    Mockito.when(auditMgr.fullRestore(toRestore.getId(), user))
        .thenReturn(new RestoreDeletedItemResult(toRestore));
    AjaxReturnObject<String> result =
        revisionHistoryCtrller.restoreVersion(1L, 2, true, mockPrincipal);
    Mockito.verify(auditTrail).notify(Mockito.any(RestoreEvent.class));
    assertNull(result.getErrorMsg());
    assertNotNull(result.getData());
  }

  @Test
  public void listRevisions() throws IOException {

    final StructuredDocument sd1 = TestFactory.createAnySD();
    sd1.setOwner(user);
    sd1.setId(1L);

    final StructuredDocument sd2 = sd1.copy();
    sd2.setId(1L);
    sd2.setUserVersion(sd1.getUserVersion().increment());

    AuditedRecord auditedSD1 = new AuditedRecord(sd1, 11L);
    AuditedRecord auditedSD2 = new AuditedRecord(sd2, 12L);
    List<AuditedRecord> auditList = Arrays.asList(auditedSD1, auditedSD2);

    generalExpectations();
    Mockito.when(recordMgr.get(1L)).thenReturn(sd2);
    Mockito.when(permissionUtils.isPermitted(sd2, PermissionType.READ, user)).thenReturn(true);
    Mockito.when(auditMgr.getHistory(sd2, null)).thenReturn(auditList);

    AjaxReturnObject<List<RecordInformation>> revisionsResponse =
        revisionHistoryCtrller.getRevisionsJson(sd2.getId(), mockPrincipal);
    assertNotNull(revisionsResponse);
    List<RecordInformation> revisions = revisionsResponse.getData();
    assertThat(revisions).hasSize(2);
    assertEquals(Long.valueOf(11), revisions.get(0).getRevision());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = "abcdeFGHij")
  public void paginationLinksKeepRecordIdPathAndSettingsKeyQuery(String settingsKey) {
    StructuredDocument doc = TestFactory.createAnySD();
    doc.setOwner(user);
    doc.setId(1L);
    generalExpectations();
    Mockito.when(recordMgr.get(1L)).thenReturn(doc);
    Mockito.when(permissionUtils.isPermitted(doc, PermissionType.READ, user)).thenReturn(true);
    Mockito.when(auditMgr.getNumRevisionsForDocument(Mockito.eq(1L), Mockito.any())).thenReturn(25);
    Model model = new ExtendedModelMap();
    RevisionSearchCriteria search = new RevisionSearchCriteria();
    search.setModifiedBy("someone");

    revisionHistoryCtrller.getListOfVersionsAjax(
        1L,
        model,
        settingsKey,
        mockPrincipal,
        PaginationCriteria.createDefaultForClass(AuditedRecord.class),
        search);

    List<PaginationObject> pages =
        (List<PaginationObject>) model.getAttribute(PaginationUtil.PAGINATION_LIST_MODEL_ATTR_NAME);
    List<String> links =
        pages.stream().map(PaginationObject::getLink).filter(link -> !"#".equals(link)).toList();
    assertThat(links).isNotEmpty();
    for (String link : links) {
      assertThat(link)
          .startsWith("/workspace/revisionHistory/ajax/list/1?")
          .contains("modifiedBy=someone");
      if (settingsKey == null || settingsKey.isEmpty()) {
        assertThat(link).doesNotContain("settingsKey");
      } else {
        assertThat(link).contains("&settingsKey=" + settingsKey);
      }
    }
  }

  private void generalExpectations() {
    Mockito.when(userMgr.getUserByUsername(user.getUsername())).thenReturn(user);
  }
}
