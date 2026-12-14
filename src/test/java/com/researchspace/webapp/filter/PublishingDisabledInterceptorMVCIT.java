package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.Constants;
import com.researchspace.model.Community;
import com.researchspace.model.User;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.webapp.controller.MVCTestBase;
import java.util.Map;
import org.apache.shiro.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class PublishingDisabledInterceptorMVCIT extends MVCTestBase {

  private User sysadmin;
  private Community community;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    sysadmin = logoutAndLoginAsSysAdmin();
  }

  @AfterEach
  public void tearDown() throws Exception {
    if (community != null) {
      logoutAndLoginAsSysAdmin();
      saveCommunitySetting(
          SystemPropertyName.PUBLIC_SHARING, HierarchicalPermission.DENIED, community, sysadmin);
    }
    super.tearDown();
  }

  @Test
  public void publishingRequestsAreAnsweredWithoutOpeningAnythingWhenPublishingIsDenied()
      throws Exception {
    setPublishing(HierarchicalPermission.DENIED);
    logoutCurrentUser();

    for (String page :
        new String[] {
          "/public/publishedView/publishedDocuments",
          "/public/publishedView/publishedDocuments/sort",
          "/public/publishedView/document/anyLink",
          "/public/publishedView/notebook/anyLink"
        }) {
      mockMvc
          .perform(get(page))
          .andExpect(status().is3xxRedirection())
          .andExpect(redirectedUrl("/public/publishIsDisabled"));
    }
    mockMvc
        .perform(get("/public/publishedView/publiclink").param("globalId", "SD1"))
        .andExpect(status().isOk())
        .andExpect(content().string(""));
    for (String content :
        new String[] {
          "/public/publicView/Streamfile/1",
          "/public/publicView/image/getImage/1-1/1",
          "/public/publicView/journal/ajax/retrieveEntryById/1/2"
        }) {
      mockMvc.perform(get(content)).andExpect(status().isNotFound());
    }
    assertNull(SecurityUtils.getSubject().getPrincipal());
    assertFalse(isPublishAllowed());
  }

  @Test
  public void publishingRequestsReachControllersWhenACommunityAllowsPublishing() throws Exception {
    setPublishing(HierarchicalPermission.DENIED_BY_DEFAULT);
    User admin = createAndSaveUser(getRandomAlphabeticString("admin"), Constants.ADMIN_ROLE);
    initUsers(admin);
    community = createAndSaveCommunity(admin, getRandomAlphabeticString("community"));
    assertFalse(isPublishAllowed());

    saveCommunitySetting(
        SystemPropertyName.PUBLIC_SHARING, HierarchicalPermission.ALLOWED, community, sysadmin);
    logoutCurrentUser();

    assertTrue(isPublishAllowed());
    assertEquals(
        "groups/sharing/public_published_records_list",
        mockMvc
            .perform(get("/public/publishedView/publishedDocuments"))
            .andExpect(status().isOk())
            .andReturn()
            .getModelAndView()
            .getViewName());
  }

  private boolean isPublishAllowed() throws Exception {
    Map json =
        parseJSONObjectFromResponseStream(
            mockMvc
                .perform(get("/public/publishedView/ajax/publishedDocuments/allowed"))
                .andExpect(status().isOk())
                .andReturn());
    return (Boolean) json.get("data");
  }
}
