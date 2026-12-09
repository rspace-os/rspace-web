package com.researchspace.api.v1.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.Constants;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.testutils.RSpaceTestUtils;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.ResultActions;

/**
 * RSDEV-2023 guard: an API-key read right after a revoke must not use the reader's cached grant.
 * The owner revokes in their own Shiro subject on another thread, so nothing on the reader's side
 * logs out or refreshes the cache between the priming read and the read under test.
 */
public class RevokedShareApiGuardMVCIT extends API_MVC_TestBase {

  private static final String REVOKED_TEXT = "RevokedApiGuardText";
  private static final String KEPT_TEXT = "KeptApiGuardText";

  @Autowired private DocumentsApiController docApiCtrller;

  private final ExecutorService ownerThread = Executors.newSingleThreadExecutor();

  private User owner;
  private User reader;
  private String apiKey;
  private StructuredDocument kept;
  private StructuredDocument revoked;
  private RecordGroupSharing revokedShare;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    MockServletContext servletContext = new MockServletContext();
    servletContext.setAttribute(UserSessionTracker.USERS_KEY, anySessionTracker());
    docApiCtrller.setServletContext(servletContext);

    owner = createAndSaveUser(getRandomAlphabeticString("own"), Constants.PI_ROLE);
    reader = createAndSaveUser(getRandomAlphabeticString("rdr"));
    initUsers(owner, reader);
    createGroupForPiAndUsers(owner, new User[] {owner, reader});
    logoutAndLoginAs(owner);
    kept = createBasicDocumentInRootFolderWithText(owner, KEPT_TEXT);
    revoked = createBasicDocumentInRootFolderWithText(owner, REVOKED_TEXT);
    shareRecordWithUser(owner, kept, reader);
    revokedShare = shareRecordWithUser(owner, revoked, reader);
    apiKey = createNewApiKeyForUser(reader);
    logoutAndLoginAs(reader);
  }

  @AfterEach
  public void tearDown() throws Exception {
    ownerThread.shutdownNow();
    RSpaceTestUtils.logout();
  }

  private void revokeAsOwner(RecordGroupSharing share) throws Exception {
    ownerThread
        .submit(
            () -> {
              Subject subject =
                  new Subject.Builder(SecurityUtils.getSecurityManager()).buildSubject();
              subject.login(new UsernamePasswordToken(owner.getUsername(), TESTPASSWD));
              return subject.execute(() -> sharingHandler.unshare(share.getId(), owner));
            })
        .get(60, SECONDS);
  }

  private ResultActions getDocument(StructuredDocument doc) throws Exception {
    return mockMvc.perform(
        createBuilderForGet(API_VERSION.ONE, apiKey, "/documents/{id}", reader, doc.getId()));
  }

  /** Pins GET /api/v1/documents/{id} answering 404 for a document revoked after a read. */
  @Test
  public void apiGetOfRevokedDocumentIsNotFound() throws Exception {
    String primed =
        getDocument(revoked)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(primed).contains(REVOKED_TEXT);

    revokeAsOwner(revokedShare);

    getDocument(revoked).andExpect(status().isNotFound());
    String stillShared =
        getDocument(kept).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(stillShared).contains(KEPT_TEXT);
  }
}
