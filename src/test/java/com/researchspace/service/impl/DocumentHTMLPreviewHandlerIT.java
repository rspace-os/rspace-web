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
import org.apache.shiro.authz.AuthorizationException;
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
}
