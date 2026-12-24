package com.researchspace.api.v1.controller;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.researchspace.Constants;
import com.researchspace.api.v1.model.ApiUiNavigationData;
import com.researchspace.api.v1.model.ApiUiNavigationData.ApiUiNavigationExtraHelpLink;
import com.researchspace.api.v1.model.ApiUiNavigationData.ApiUiNavigationUserDetails;
import com.researchspace.api.v1.model.ApiUiNavigationData.ApiUiNavigationVisibleTabs;
import com.researchspace.api.v1.model.ApiUser;
import com.researchspace.model.User;
import com.researchspace.properties.IPropertyHolder;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@WebAppConfiguration
@TestPropertySource(
    properties = {
      "ui.footer.urls={'linkName1':'http://www.url.com/example1','linkName2':'http://www.url.com/example2'}",
      "ui.updateBanner.enabled=true"
    })
public class UserDetailsApiControllerMVCIT extends API_MVC_TestBase {

  @Autowired private IPropertyHolder properties;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
  }

  @Test
  public void getCurrentUserDetails() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/whoami"))
                    .header("apiKey", apiKey))
            .andReturn();

    ApiUser retrievedUser = getFromJsonResponseBody(result, ApiUser.class);
    assertEquals(anyUser.getUsername(), retrievedUser.getUsername());
    assertEquals(anyUser.getFirstName(), retrievedUser.getFirstName());
    assertEquals(anyUser.getEmail(), retrievedUser.getEmail());
    assertNotNull(retrievedUser.getHomeFolderId());
    assertNotNull(retrievedUser.getWorkbenchId());
    assertFalse(retrievedUser.getHasPiRole());
    assertFalse(retrievedUser.getHasSysAdminRole());
    assertTrue(retrievedUser.getLicenseActive());
  }

  /**
   * When calling the endpoint with apiKey in MVCIT test the response is always 'false', as api
   * session doesn't seem to know about web session subject begin "operated as".
   *
   * <p>Therefore, the only test that I can get working is one asserting the endpoint returns
   * 'false'. That's better than nothing - at least we confirm that endpoint doesn't error.
   */
  @Test
  public void getIsOperatedAs() throws Exception {
    User regularUser = createInitAndLoginAnyUser();
    String regularUserApiKey = createNewApiKeyForUser(regularUser);

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/isOperatedAs"))
                    .header("apiKey", regularUserApiKey))
            .andReturn();
    assertEquals("false", result.getResponse().getContentAsString());
  }

  @Test
  public void getGroupMembersForCurrentUser() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    User pi = createAndSaveUser(getRandomName(10), Constants.PI_ROLE);
    User secondUser = createAndSaveUser(getRandomName(10));
    initUsers(pi, secondUser);
    createGroupForUsersWithDefaultPi(pi, anyUser, secondUser);

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/groupMembers"))
                    .header("apiKey", apiKey))
            .andReturn();

    List<ApiUser> foundUsers =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<List<ApiUser>>() {});
    assertThat(foundUsers).hasSize(3);
    ApiUser foundPiUser =
        foundUsers.stream().filter(u -> u.getUsername().equals(pi.getUsername())).findFirst().get();
    assertEquals(pi.getUsername(), foundPiUser.getUsername());
    assertNotNull(foundPiUser.getHomeFolderId());
    assertNotNull(foundPiUser.getWorkbenchId());
    assertTrue(foundPiUser.getHasPiRole());
    assertFalse(foundPiUser.getHasSysAdminRole());
    ApiUser foundSecondUser =
        foundUsers.stream()
            .filter(u -> u.getUsername().equals(secondUser.getUsername()))
            .findFirst()
            .get();
    assertEquals(secondUser.getUsername(), foundSecondUser.getUsername());
    assertFalse(foundSecondUser.getHasPiRole());
    assertFalse(foundSecondUser.getHasSysAdminRole());
  }

  @Test
  public void findUserDetails() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String userApiKey = createNewApiKeyForUser(anyUser);
    User sysAdminUser = getSysAdminUser();
    String sysAdminApiKey = createNewApiKeyForUser(sysAdminUser);

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/search"))
                    .param("query", "asdf")
                    .header("apiKey", userApiKey))
            .andReturn();

    List<ApiUser> foundUsers =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<List<ApiUser>>() {});
    assertThat(foundUsers).isEmpty();

    result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/search"))
                    .param("query", sysAdminUser.getUsername().substring(0, 4))
                    .header("apiKey", userApiKey))
            .andReturn();
    foundUsers =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<List<ApiUser>>() {});
    assertThat(foundUsers).hasSize(1);
    ApiUser foundUser = foundUsers.get(0);
    assertEquals(sysAdminUser.getUsername(), foundUser.getUsername());
    assertEquals(sysAdminUser.getFirstName(), foundUser.getFirstName());
    assertEquals(sysAdminUser.getLastName(), foundUser.getLastName());
    // only public data (i.e. username + name) for unreleated user
    assertNull(foundUser.getEmail());
    assertNull(foundUser.getHomeFolderId());
    assertNull(foundUser.getWorkbenchId());
    assertNull(foundUser.getHasPiRole());
    assertNull(foundUser.getHasSysAdminRole());

    // for current user return full data
    result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/search"))
                    .param("query", anyUser.getUsername().substring(0, 4))
                    .header("apiKey", userApiKey))
            .andReturn();
    foundUsers =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<List<ApiUser>>() {});
    assertThat(foundUsers).hasSize(1);
    foundUser = foundUsers.get(0);
    assertEquals(anyUser.getUsername(), foundUser.getUsername());
    assertEquals(anyUser.getEmail(), foundUser.getEmail());
    assertNotNull(foundUser.getHomeFolderId());
    assertNotNull(foundUser.getWorkbenchId());
    assertFalse(foundUser.getHasPiRole());
    assertFalse(foundUser.getHasSysAdminRole());

    // sysadmin can query any user's details
    result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(createUrl(API_VERSION.ONE, "/userDetails/search"))
                    .param("query", anyUser.getUsername().substring(0, 4))
                    .header("apiKey", sysAdminApiKey))
            .andReturn();
    foundUsers =
        mvcUtils.getFromJsonResponseBodyByTypeRef(result, new TypeReference<List<ApiUser>>() {});
    assertThat(foundUsers).hasSize(1);
    foundUser = foundUsers.get(0);
    assertEquals(anyUser.getUsername(), foundUser.getUsername());
    assertEquals(anyUser.getEmail(), foundUser.getEmail());
    assertNotNull(foundUser.getHomeFolderId());
    assertNotNull(foundUser.getWorkbenchId());
    assertFalse(foundUser.getHasPiRole());
    assertFalse(foundUser.getHasSysAdminRole());
  }

  @Test
  public void getCurrentUserUiNavigationData() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    String apiKey = createNewApiKeyForUser(anyUser);

    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(
                        createUrl(API_VERSION.ONE, "/userDetails/uiNavigationData"))
                    .header("apiKey", apiKey))
            .andReturn();

    ApiUiNavigationData retrievedData = getFromJsonResponseBody(result, ApiUiNavigationData.class);

    assertEquals("/public/banner", retrievedData.getBannerImgSrc());
    assertNull(retrievedData.getNextMaintenance());
    assertFalse(retrievedData.isOperatedAs());
    assertEquals(properties.getWebappVersion(), retrievedData.getUpdateBannerVersion());

    ApiUiNavigationVisibleTabs visibleTabs = retrievedData.getVisibleTabs();
    assertTrue(visibleTabs.isInventory());
    assertFalse(visibleTabs.isMyLabGroups());
    assertFalse(visibleTabs.isPublished());
    assertFalse(visibleTabs.isSystem());

    List<ApiUiNavigationExtraHelpLink> extraHelpLinks = retrievedData.getExtraHelpLinks();
    assertThat(extraHelpLinks).hasSize(2);
    assertEquals("linkName1", extraHelpLinks.get(0).getLabel());
    assertEquals("http://www.url.com/example1", extraHelpLinks.get(0).getUrl());

    ApiUiNavigationUserDetails retrievedUser = retrievedData.getUserDetails();
    assertEquals(anyUser.getUsername(), retrievedUser.getUsername());
    assertEquals(anyUser.getFullName(), retrievedUser.getFullName());
    assertEquals(anyUser.getEmail(), retrievedUser.getEmail());
    assertNull(retrievedUser.getOrcidId());
    assertFalse(retrievedUser.isOrcidAvailable());
    assertNull(retrievedUser.getProfileImgSrc());
    assertNull(retrievedUser.getLastSession());
  }
}
