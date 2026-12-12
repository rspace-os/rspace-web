package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.axiope.webapp.taglib.RecordPermissionTag;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedRecord;
import com.researchspace.model.dtos.RevisionSearchCriteria;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import jakarta.servlet.jsp.tagext.TagSupport;
import java.util.Date;
import java.util.List;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.hibernate.envers.AuditReaderFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockPageContext;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.ui.ExtendedModelMap;

@WebAppConfiguration
public class RevisionHistoryControllerIT extends RealTransactionSpringTestBase {

  @Autowired private RevisionHistoryController revisionHistoryController;

  @Autowired private StructuredDocumentController structuredDocumentController;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  public void testExceptionThrownForUnauthorisedRevisionListAccess() throws Exception {
    StructuredDocument sd = setUpLoginAsPIUserAndCreateADocument();
    User other = createAndSaveUser(getRandomAlphabeticString("revHistory"));
    Long documentId = sd.getId();
    revisionHistoryController.getListOfVersions(
        documentId,
        model,
        "",
        mockPrincipal,
        createDefaultAuditedRecordListPagCrit(),
        createSearchCriteria());

    logoutAndLoginAs(other);
    MockPrincipal otherPrincipal = new MockPrincipal(other.getUsername());
    var pagination = createDefaultAuditedRecordListPagCrit();
    RevisionSearchCriteria searchCriteria = createSearchCriteria();

    assertThrows(
        AuthorizationException.class,
        () ->
            revisionHistoryController.getListOfVersions(
                documentId, model, "", otherPrincipal, pagination, searchCriteria));
  }

  protected RevisionSearchCriteria createSearchCriteria() {
    return new RevisionSearchCriteria();
  }

  @Test
  public void testExceptionThrownForUnauthorisedRevisionViewAccess() throws Exception {
    StructuredDocument sd = setUpLoginAsPIUserAndCreateADocument();
    User other = createAndSaveUser(getRandomAlphabeticString("revHistory"));
    Long documentId = sd.getId();
    revisionHistoryController.getListOfVersions(
        documentId,
        model,
        "",
        mockPrincipal,
        createDefaultAuditedRecordListPagCrit(),
        createSearchCriteria());
    List<AuditedRecord> audits = (List) modelTss.get("history");
    AuditedRecord sdAudit = audits.get(0);
    int revision = sdAudit.getRevision().intValue();
    structuredDocumentController.getDocumentRevision(
        documentId, revision, "", model, mockPrincipal, null);

    logoutAndLoginAs(other);
    MockPrincipal otherPrincipal = new MockPrincipal(other.getUsername());

    assertThrows(
        AuthorizationException.class,
        () ->
            structuredDocumentController.getDocumentRevision(
                documentId, revision, "", model, otherPrincipal, null));
  }

  @Test
  public void restoreLinkHonoursFormConstrainedGrantAcrossRename() throws Exception {
    User sharee = createAndSaveUser(getRandomAlphabeticString("sharee"));
    initUsers(piUser, sharee);
    createGroupForUsersWithDefaultPi(piUser, sharee);
    logoutAndLoginAs(piUser);
    String oldName = "oldForm" + getRandomAlphabeticString("");
    String newName = "newForm" + getRandomAlphabeticString("");
    RSForm form = createAnyForm(piUser);
    renameForm(form.getId(), oldName);
    StructuredDocument doc = createDocumentInRootFolder(form, piUser);
    editDocument(doc.getId());
    renameForm(form.getId(), newName);
    editDocument(doc.getId());
    shareRecordWithUser(piUser, doc, sharee);
    doInTransaction(
        () -> {
          User loaded = userMgr.get(sharee.getId());
          loaded.addPermission("RECORD:WRITE:property_form=" + oldName);
          userMgr.save(loaded);
        });
    logoutAndLoginAs(sharee);

    List<AuditedRecord> history = historyAs(sharee, doc.getId());
    assertThat(history).hasSize(3);
    for (AuditedRecord row : history) {
      String formName = row.getRecordAsDocument().getForm().getName();
      assertThat(formName).isIn(oldName, newName);
      assertEquals(
          oldName.equals(formName) ? TagSupport.EVAL_BODY_INCLUDE : TagSupport.SKIP_BODY,
          restoreTagResult(row, sharee),
          "revision " + row.getRevision() + " with form " + formName);
    }
    assertThat(history)
        .extracting(r -> r.getRecordAsDocument().getForm().getName())
        .contains(oldName, newName);

    // a revision whose form has no audit row at or below it resolves as Envers does today
    int firstRevision = history.get(0).getRevision().intValue();
    doInTransaction(
        () -> {
          sessionFactory
              .getCurrentSession()
              .createNativeMutationQuery("delete from RSForm_AUD where id = ?1 and REV <= ?2")
              .setParameter(1, form.getId())
              .setParameter(2, firstRevision)
              .executeUpdate();
        });
    String expected = enversFormNameOutcome(doc.getId(), firstRevision);
    String actual;
    try {
      actual = historyAs(sharee, doc.getId()).get(0).getRecordAsDocument().getForm().getName();
      assertEquals(
          oldName.equals(actual) ? TagSupport.EVAL_BODY_INCLUDE : TagSupport.SKIP_BODY,
          restoreTagResult(historyAs(sharee, doc.getId()).get(0), sharee));
    } catch (RuntimeException e) {
      actual = rootCauseName(e);
    }
    assertEquals(expected, actual);
  }

  private List<AuditedRecord> historyAs(User user, Long docId) {
    ExtendedModelMap rowsModel = new ExtendedModelMap();
    revisionHistoryController.getListOfVersions(
        docId,
        rowsModel,
        "",
        new MockPrincipal(user.getUsername()),
        createDefaultAuditedRecordListPagCrit(),
        createSearchCriteria());
    return (List<AuditedRecord>) rowsModel.get("history");
  }

  private int restoreTagResult(AuditedRecord row, User user) throws Exception {
    RecordPermissionTag tag = new RecordPermissionTag();
    tag.setPageContext(new MockPageContext());
    tag.setRecord(row.getRecord());
    tag.setUser(user);
    tag.setAction("WRITE");
    return tag.doStartTag();
  }

  private void renameForm(Long formId, String name) throws Exception {
    doInTransaction(
        () -> sessionFactory.getCurrentSession().get(RSForm.class, formId).setName(name));
  }

  private void editDocument(Long docId) throws Exception {
    doInTransaction(
        () -> {
          StructuredDocument loaded =
              sessionFactory.getCurrentSession().get(StructuredDocument.class, docId);
          loaded.getFields().get(0).setFieldData(getRandomAlphabeticString("data"));
          loaded.setModificationDate(new Date().getTime());
        });
  }

  private String enversFormNameOutcome(Long docId, int revision) {
    openTransaction();
    try {
      return AuditReaderFactory.get(sessionFactory.getCurrentSession())
          .find(StructuredDocument.class, docId, revision)
          .getForm()
          .getName();
    } catch (RuntimeException e) {
      return rootCauseName(e);
    } finally {
      getTxMger().rollback(status);
    }
  }

  private static String rootCauseName(RuntimeException e) {
    Throwable root = ExceptionUtils.getRootCause(e);
    return "threw " + (root == null ? e : root).getClass().getName();
  }
}
