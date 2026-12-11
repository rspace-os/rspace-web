package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.User;
import com.researchspace.model.dtos.ShareConfigElement;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.DocHtmlPreview;
import com.researchspace.service.DocumentHTMLPreviewHandler;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import com.researchspace.testutils.TestGroup;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class DocumentHTMLPreviewHandlerIT extends RealTransactionSpringTestBase {

  private @Autowired DocumentHTMLPreviewHandler previewer;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  public void previewIsAuthorisedOnEveryRequestWhetherCachedOrNot() {
    TestGroup group = createTestGroup(2);
    User owner = group.u1();
    User other = group.u2();
    logoutAndLoginAs(owner);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(owner, "private text");
    Long docId = doc.getId();

    logoutAndLoginAs(other);
    assertThrows(AuthorizationException.class, () -> previewer.generateHtmlPreview(docId, other));

    logoutAndLoginAs(owner);
    DocHtmlPreview ownerPreview = previewer.generateHtmlPreview(docId, owner);
    assertThat(ownerPreview.getHtmlContent()).contains("private text");
    assertSame(ownerPreview, previewer.generateHtmlPreview(docId, owner));

    logoutAndLoginAs(other);
    assertThrows(AuthorizationException.class, () -> previewer.generateHtmlPreview(docId, other));

    logoutAndLoginAs(owner);
    shareRecordWithUser(owner, doc, other);
    logoutAndLoginAs(other);
    assertSame(ownerPreview, previewer.generateHtmlPreview(docId, other));

    logoutAndLoginAs(owner);
    ShareConfigElement unshare = new ShareConfigElement(other.getId(), "read");
    unshare.setUserId(other.getId());
    sharingMgr.unshareRecord(owner, docId, new ShareConfigElement[] {unshare});
    logoutAndLoginAs(other);
    assertThrows(AuthorizationException.class, () -> previewer.generateHtmlPreview(docId, other));
  }

  @Test
  public void previewIsDeniedAfterUnshareWhileTheShareeStaysLoggedIn() {
    TestGroup group = createTestGroup(2);
    User owner = group.u1();
    User sharee = group.u2();
    logoutAndLoginAs(owner);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(owner, "shared text");
    Long docId = doc.getId();
    shareRecordWithUser(owner, doc, sharee);

    logoutAndLoginAs(sharee);
    assertThat(previewer.generateHtmlPreview(docId, sharee).getHtmlContent())
        .contains("shared text");

    // The owner unshares in their own session; logging the sharee out would clear the sharee's
    // cached Shiro grant and hide a missed refresh.
    Subject ownerSession = new Subject.Builder(SecurityUtils.getSecurityManager()).buildSubject();
    ownerSession.login(new UsernamePasswordToken(owner.getUsername(), TESTPASSWD));
    ShareConfigElement unshare = new ShareConfigElement(sharee.getId(), "read");
    unshare.setUserId(sharee.getId());
    ownerSession.execute(
        () -> sharingMgr.unshareRecord(owner, docId, new ShareConfigElement[] {unshare}));

    assertThrows(
        AuthorizationException.class, () -> previewer.generateHtmlPreview(docId, sharee));
  }
}
