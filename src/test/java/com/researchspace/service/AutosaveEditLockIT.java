package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.EditStatus;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

/** Autosave (temporary document save) by a group member while another user holds the lock. */
public class AutosaveEditLockIT extends RealTransactionSpringTestBase {

  private User pi;
  private User member;
  private StructuredDocument doc;
  private Field field;

  @BeforeEach
  @Override
  public void setUp() throws Exception {
    super.setUp();
    pi = createAndSaveUser(getRandomAlphabeticString("pi"), "ROLE_PI");
    member = createAndSaveUser(getRandomAlphabeticString("member"));
    initUsers(true, pi, member);
    User sysadmin = logoutAndLoginAsSysAdmin();
    if (!sysadmin.isContentInitialized()) {
      initUser(sysadmin);
    }
    createGroupForUsers(sysadmin, pi.getUsername(), "", pi, member);

    logoutAndLoginAs(pi);
    doc = createBasicDocumentInRootFolderWithText(pi, "ORIGINAL");
    shareRecordWithUserForEdit(pi, doc, member);
    field = doc.getFields().get(0);
  }

  @Test
  public void autosaveByNonLockHolderIsRefusedAndKeepsTheHoldersDraft() throws Exception {
    assertEquals(
        EditStatus.EDIT_MODE, recordMgr.requestRecordEdit(doc.getId(), pi, anySessionTracker()));
    recordMgr.saveTemporaryDocument(field.getId(), pi, "OWNER-DRAFT");

    logoutAndLoginAs(member);
    UserSessionTracker piIsActive = anySessionTracker();
    piIsActive.addUser(pi.getUsername(), new MockHttpSession());
    assertEquals(
        EditStatus.CANNOT_EDIT_OTHER_EDITING,
        recordMgr.requestRecordEdit(doc.getId(), member, piIsActive));
    assertThrows(
        DocumentAlreadyEditedException.class,
        () -> recordMgr.saveTemporaryDocument(field.getId(), member, "MEMBER-OVERWRITE"));

    logoutAndLoginAs(pi);
    recordMgr.saveStructuredDocument(doc.getId(), pi.getUsername(), true, null);

    StructuredDocument saved = recordMgr.getRecordWithFields(doc.getId(), pi).asStrucDoc();
    assertEquals("OWNER-DRAFT", saved.getFields().get(0).getFieldData());
    assertEquals(pi.getUsername(), saved.getModifiedBy());
  }

  @Test
  public void autosaveIsAllowedWhenNobodyHoldsTheLock() throws Exception {
    logoutAndLoginAs(member);
    recordMgr.saveTemporaryDocument(field.getId(), member, "MEMBER-DRAFT");
    recordMgr.saveStructuredDocument(doc.getId(), member.getUsername(), true, null);

    StructuredDocument saved = recordMgr.getRecordWithFields(doc.getId(), member).asStrucDoc();
    assertEquals("MEMBER-DRAFT", saved.getFields().get(0).getFieldData());
    assertEquals(member.getUsername(), saved.getModifiedBy());
  }
}
