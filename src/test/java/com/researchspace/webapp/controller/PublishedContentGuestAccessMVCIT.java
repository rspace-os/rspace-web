package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.Constants;
import com.researchspace.core.util.MediaUtils;
import com.researchspace.model.Community;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.record.Notebook;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.testutils.RSpaceTestUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * A visitor's browser keeps the anonymous guest login from any publication it opened, so the guest
 * must lose access to a publication as soon as its publisher may no longer publish.
 */
public class PublishedContentGuestAccessMVCIT extends MVCTestBase {

  private User sysadmin;
  private Community community;
  private final List<Long> publishedIds = new ArrayList<>();
  private User publisher;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    sysadmin = logoutAndLoginAsSysAdmin();
    setPublishing(HierarchicalPermission.ALLOWED);
  }

  @AfterEach
  public void tearDown() throws Exception {
    for (Long id : publishedIds) {
      for (RecordGroupSharing share : sharingMgr.getRecordSharingInfo(id)) {
        unPublishDocumentForUser(publisher, share.getId());
      }
    }
    if (community != null) {
      logoutAndLoginAsSysAdmin();
      saveCommunitySetting(
          SystemPropertyName.PUBLIC_SHARING, HierarchicalPermission.DENIED, community, sysadmin);
    }
    super.tearDown();
    RSpaceTestUtils.logout();
  }

  @Test
  public void guestLosesPublishedContentWhenPublisherMayNoLongerPublish() throws Exception {
    GroupSetUp setup =
        setUpGroupCreateDocumentAndUserWithUserHavingRole(
            "publisher", Constants.USER_ROLE, false, 1);
    publisher = setup.user;
    Field field = setup.structuredDocument.getFields().get(0);
    EcatImage image = addImageToField(field, publisher);
    EcatDocumentFile attachment =
        addAttachmentDocumentToField(RSpaceTestUtils.getAnyAttachment(), field, publisher);
    String mathUrl = "/public/publicView/svg/" + addMathToField(field, publisher).getId();
    publish(setup.structuredDocument.getId());
    Notebook notebook =
        createNotebookWithNEntries(getRootFolderForUser(publisher).getId(), "nb", 1, publisher);
    Long entryId = folderMgr.getFolderChildrenIds(notebook).iterator().next();
    publish(notebook.getId());

    String[] contentUrls = {
      "/public/publicView/Streamfile/" + attachment.getId(),
      "/public/publicView/image/getImage/" + field.getId() + "-" + image.getId() + "/1",
      "/public/publicView/thumbnail/data?sourceType=IMAGE&sourceId="
          + image.getId()
          + "&sourceParentId="
          + field.getId()
          + "&width=50&height=50&time=1"
    };
    String entryUrl =
        "/public/publicView/journal/ajax/retrieveEntryById/" + notebook.getId() + "/" + entryId;
    String searchUrl = "/public/publicView/journal/ajax/quicksearch/" + notebook.getId() + "/0/any";

    logoutCurrentUser();
    PublicDocumentsUtilities.loginAnonymousUser();
    for (String url : contentUrls) {
      mockMvc.perform(get(url)).andExpect(status().is2xxSuccessful());
    }
    assertEquals(entryId.intValue(), getJournalEntry(entryUrl).get("id"));
    mockMvc.perform(get(searchUrl).principal(guest())).andExpect(status().isOk());
    logoutCurrentUser();
    mockMvc.perform(get(mathUrl)).andExpect(status().isOk());

    putPublisherInCommunityThatDeniesPublishing(setup);
    logoutCurrentUser();
    MvcResult withoutLogin = mockMvc.perform(get(mathUrl)).andReturn();
    assertNotNull(withoutLogin.getResolvedException());
    assertNotEquals(MediaUtils.SVG_XML, withoutLogin.getResponse().getContentType());
    logoutCurrentUser();
    PublicDocumentsUtilities.loginAnonymousUser();
    for (String url : contentUrls) {
      assertAuthorizationException(mockMvc.perform(get(url)).andReturn());
    }
    assertEquals("EMPTY", getJournalEntry(entryUrl).get("name"));
    assertAuthorizationException(mockMvc.perform(get(searchUrl).principal(guest())).andReturn());
  }

  private MockPrincipal guest() {
    return new MockPrincipal(RecordGroupSharing.ANONYMOUS_USER);
  }

  private Map getJournalEntry(String url) throws Exception {
    MvcResult result =
        mockMvc.perform(get(url).principal(guest())).andExpect(status().isOk()).andReturn();
    return parseJSONObjectFromResponseStream(result);
  }

  private void publish(Long recordId) {
    publishDocumentForUser(publisher, recordId, true, false, "");
    publishedIds.add(recordId);
  }

  private void putPublisherInCommunityThatDeniesPublishing(GroupSetUp setup) {
    logoutAndLoginAsSysAdmin();
    User admin = createAndSaveUser(getRandomAlphabeticString("admin"), Constants.ADMIN_ROLE);
    initUsers(admin);
    community = createAndSaveCommunity(admin, getRandomAlphabeticString("community"));
    communityMgr.addGroupToCommunity(setup.group.getId(), community.getId(), sysadmin);
    saveCommunitySetting(
        SystemPropertyName.PUBLIC_SHARING, HierarchicalPermission.DENIED, community, sysadmin);
  }
}
