package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.researchspace.Constants;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.service.RecordSharingManager;
import com.researchspace.service.SystemPropertyName;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;

@WebAppConfiguration
public class PublicRecordsControllerMVCIT extends MVCTestBase {
  private @Autowired RecordSharingManager recShareMgr;
  private User sysadmin;
  private final List<Community> communities = new ArrayList<>();

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    sysadmin = logoutAndLoginAsSysAdmin();
    setPublishing(HierarchicalPermission.ALLOWED);
  }

  @AfterEach
  public void tearDown() throws Exception {
    logoutAndLoginAsSysAdmin();
    for (Community community : communities) {
      saveCommunitySetting(
          SystemPropertyName.PUBLIC_SHARING, HierarchicalPermission.DENIED, community, sysadmin);
    }
    super.tearDown();
  }

  @Test
  public void
      shouldListAllPublicDocumentsHavingPublishOnInternetTrueAndExcludeThosePublishedAsLinks()
          throws Exception {
    RecordGroupSharing publishOnInternetRgs =
        getPublication(setUpGroupAndPublishRecordOnInternet());
    RecordGroupSharing publishAsLinkRgs = setUpGroupAndPublishRecordAsLink();
    List<RecordGroupSharing> sharedRecs = listPublishedDocuments();
    assertTrue(isRecordFound(publishOnInternetRgs, sharedRecs));
    assertFalse(isRecordFound(publishAsLinkRgs, sharedRecs));
  }

  @Test
  public void publicationsByPublishersInADenyingCommunityAreNotListed() throws Exception {
    GroupSetUp denied = setUpGroupAndPublishRecordOnInternet();
    GroupSetUp notInCommunity = setUpGroupAndPublishRecordOnInternet();
    putInCommunityThatSetsPublishing(denied.group, HierarchicalPermission.DENIED);

    List<RecordGroupSharing> sharedRecs = listPublishedDocuments();
    assertFalse(isRecordFound(getPublication(denied), sharedRecs));
    assertTrue(isRecordFound(getPublication(notInCommunity), sharedRecs));
  }

  @Test
  public void onlyPublicationsByPublishersInAnAllowingCommunityAreListedWhenDeniedByDefault()
      throws Exception {
    GroupSetUp allowed = setUpGroupAndPublishRecordOnInternet();
    GroupSetUp notInCommunity = setUpGroupAndPublishRecordOnInternet();
    putInCommunityThatSetsPublishing(allowed.group, HierarchicalPermission.ALLOWED);
    setPublishing(HierarchicalPermission.DENIED_BY_DEFAULT);

    List<RecordGroupSharing> sharedRecs = listPublishedDocuments();
    assertTrue(isRecordFound(getPublication(allowed), sharedRecs));
    assertFalse(isRecordFound(getPublication(notInCommunity), sharedRecs));
  }

  @Test
  public void aDenyingCommunityWinsOverAnAllowingOne() throws Exception {
    GroupSetUp inBoth = setUpGroupAndPublishRecordOnInternet();
    putInCommunityThatSetsPublishing(inBoth.group, HierarchicalPermission.ALLOWED);
    putInCommunityThatSetsPublishing(
        createGroupForUsersWithDefaultPi(inBoth.user), HierarchicalPermission.DENIED);
    setPublishing(HierarchicalPermission.DENIED_BY_DEFAULT);

    assertFalse(isRecordFound(getPublication(inBoth), listPublishedDocuments()));
  }

  @Test
  public void publicationsByAnAdminOfADenyingCommunityAreNotListed() throws Exception {
    GroupSetUp communityAdmin = setUpGroupAndPublishRecordOnInternet();
    logoutAndLoginAsSysAdmin();
    User admin = userMgr.get(communityAdmin.user.getId());
    admin.addRole(roleMgr.getRole(Constants.ADMIN_ROLE));
    userMgr.save(admin);
    Community denying = createAndSaveCommunity(admin, getRandomAlphabeticString("community"));
    communities.add(denying);
    saveCommunitySetting(
        SystemPropertyName.PUBLIC_SHARING, HierarchicalPermission.DENIED, denying, sysadmin);

    assertFalse(isRecordFound(getPublication(communityAdmin), listPublishedDocuments()));
  }

  @Test
  public void totalCountsOnlyPublicationsThatAreStillAllowed() throws Exception {
    GroupSetUp allowed = setUpGroupAndPublishRecordOnInternet();
    setUpGroupAndPublishRecordOnInternet();
    putInCommunityThatSetsPublishing(allowed.group, HierarchicalPermission.ALLOWED);
    setPublishing(HierarchicalPermission.DENIED_BY_DEFAULT);

    PaginationCriteria<RecordGroupSharing> onePerPage =
        PaginationCriteria.createDefaultForClass(RecordGroupSharing.class);
    onePerPage.setResultsPerPage(1);
    onePerPage.setOrderBy("creationDate");
    ISearchResults<RecordGroupSharing> page =
        recShareMgr.listAllPublishedRecordsForInternet(onePerPage);
    assertEquals(1L, page.getTotalHits());
    assertEquals(1, page.getTotalPages());
  }

  /**
   * The rejected key is echoed in the error message. MockMvc does not render JSPs, so this pins the
   * anonymous route to the error view and the presence of the raw key in the model; the escaping
   * itself is done by EscapeXmlELResolver when error.jsp resolves the message.
   */
  @Test
  public void anonymousUnknownSortKeyIsRejected() throws Exception {
    logoutCurrentUser();
    String payload = "<script>alert(1)</script>";
    MvcResult result =
        mockMvc
            .perform(get("/public/publishedView/publishedDocuments").param("orderBy", payload))
            .andReturn();
    assertEquals(
        ControllerExceptionHandler.NON_AJAX_ERROR_VIEW_NAME,
        result.getModelAndView().getViewName());
    String message =
        (String)
            result
                .getModelAndView()
                .getModel()
                .get(ControllerExceptionHandler.EXCEPTION_MESSAGE_ATTR_NAME);
    assertTrue(message.contains(payload));
  }

  @SuppressWarnings("unchecked")
  private List<RecordGroupSharing> listPublishedDocuments() throws Exception {
    logoutCurrentUser();
    MvcResult result = mockMvc.perform(get("/public/publishedView/publishedDocuments")).andReturn();
    assertEquals(
        "groups/sharing/public_published_records_list", result.getModelAndView().getViewName());
    return (List<RecordGroupSharing>) result.getModelAndView().getModel().get("sharedRecords");
  }

  private boolean isRecordFound(RecordGroupSharing target, List<RecordGroupSharing> sharedRecs) {
    return sharedRecs.stream().anyMatch(published -> target.getId().equals(published.getId()));
  }

  private void putInCommunityThatSetsPublishing(Group group, HierarchicalPermission value) {
    logoutAndLoginAsSysAdmin();
    User admin = createAndSaveUser(getRandomAlphabeticString("admin"), Constants.ADMIN_ROLE);
    initUsers(admin);
    Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("community"));
    communities.add(community);
    communityMgr.addGroupToCommunity(group.getId(), community.getId(), sysadmin);
    saveCommunitySetting(SystemPropertyName.PUBLIC_SHARING, value, community, sysadmin);
  }

  private RecordGroupSharing getPublication(GroupSetUp setup) {
    return recShareMgr.getSharedRecordsForUser(setup.user).get(0);
  }

  private RecordGroupSharing setUpGroupAndPublishRecordAsLink() throws Exception {
    GroupSetUp setupLinkOnly =
        setUpGroupCreateDocumentAndUserWithUserHavingRole(
            "standardUser2", Constants.USER_ROLE, false, 1);
    publishDocumentForUser(setupLinkOnly.user, setupLinkOnly.structuredDocument.getId());
    return getPublication(setupLinkOnly);
  }

  private GroupSetUp setUpGroupAndPublishRecordOnInternet() throws Exception {
    GroupSetUp setupOnInternet =
        setUpGroupCreateDocumentAndUserWithUserHavingRole(
            "standardUser1", Constants.USER_ROLE, false, 1);
    publishDocumentForUser(
        setupOnInternet.user,
        setupOnInternet.structuredDocument.getId(),
        true,
        true,
        "publication_summary_text");
    return setupOnInternet;
  }
}
