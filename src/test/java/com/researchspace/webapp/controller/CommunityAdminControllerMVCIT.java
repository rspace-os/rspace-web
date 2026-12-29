package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.researchspace.Constants;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.dao.GroupDao;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.service.SystemPropertyName;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MvcResult;

public class CommunityAdminControllerMVCIT extends MVCTestBase {

  @Autowired MockServletContext servletContext;

  @Autowired GroupDao grpdao;

  private Principal sysAdminPrincipal;
  private User syasadmin;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    Role role = roleMgr.getRole("ROLE_SYSADMIN");
    syasadmin = createAndSaveUser(CoreTestUtils.getRandomName(10), Constants.SYSADMIN_ROLE);
    initUser(syasadmin);
    logoutAndLoginAs(syasadmin);
    sysAdminPrincipal = syasadmin::getUsername;
  }

  @Test
  public void testRemoveGroupFromCommunity() throws Exception {
    User admin = logoutAndLoginAsSysAdmin();
    User pi = createAndSaveUser(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initUsers(pi);
    // added to default community
    Group grp = createGroupForUsers(pi, pi.getUsername(), "", pi);
    // try to remove from default community; this is not allowed
    MvcResult result =
        mockMvc
            .perform(
                post("/community/admin/ajax/remove")
                    .principal(sysAdminPrincipal)
                    .param("ids[]", grp.getId() + "")
                    .param("communityId", Community.DEFAULT_COMMUNITY_ID + ""))
            .andReturn();
    Map json = parseJSONObjectFromResponseStream(result);
    assertNull(json.get("data"));
    assertNotNull(json.get("errorMsg"));
    // now we create a new community and move group to it:
    Community comm = createAndSaveCommunity(syasadmin, getRandomAlphabeticString("comm"));
    communityMgr.addGroupToCommunity(grp.getId(), comm.getId(), admin);

    // now we remove group from new comunity; it will be added back to the
    // default community
    MvcResult result2 =
        mockMvc
            .perform(
                post("/community/admin/ajax/remove")
                    .principal(sysAdminPrincipal)
                    .param("ids[]", grp.getId() + "")
                    .param("communityId", comm.getId() + ""))
            .andReturn();
    Map json2 = parseJSONObjectFromResponseStream(result2);
    assertNotNull(json2.get("data"));
    assertNull(json2.get("errorMsg"));
    assertEquals(comm.getId().longValue(), Long.parseLong(json2.get("data").toString()));
    // assert group has moved
    assertThat(
            communityMgr
                .getCommunityWithAdminsAndGroups(Community.DEFAULT_COMMUNITY_ID)
                .getLabGroups())
        .contains(grp);
  }

  @Test
  public void editablePropertiesOmitCredentials() throws Exception {
    MvcResult res =
        mockMvc
            .perform(
                get("/community/admin/ajax/editableProperties")
                    .principal(sysAdminPrincipal)
                    .param("communityId", Community.DEFAULT_COMMUNITY_ID + ""))
            .andReturn();
    Map<String, Object> data = parseJSONObjectFromResponseStream(res);
    assertThat(data.keySet())
        .contains(SystemPropertyName.CHEMISTRY_AVAILABLE.getPropertyName())
        .doesNotContainAnyElementsOf(SystemAndDeploymentPropsControllerMVCIT.FREE_TEXT_SETTINGS);
  }

  @Test
  public void updatePropertyRejectsValuesThatAreNotPermissions() throws Exception {
    SystemPropertyName name = SystemPropertyName.CHEMISTRY_AVAILABLE;
    String systemValue = sysPropMgr.findByName(name).getValue();
    Community comm = createAndSaveCommunity(syasadmin, getRandomAlphabeticString("comm"));
    try {
      // a system value other than DENIED lets the community override it
      sysPropMgr.save(name, HierarchicalPermission.ALLOWED.name(), syasadmin);
      for (String invalid : new String[] {"", "NOT_A_PERMISSION", "ALLOWED,ALLOWED"}) {
        Map json = parseJSONObjectFromResponseStream(updateProperty(name, invalid, comm));
        assertNull(json.get("data"));
        assertNotNull(json.get("errorMsg"));
      }
      assertNull(sysPropMgr.findByNameAndCommunity(name.getPropertyName(), comm.getId()));

      Map json = parseJSONObjectFromResponseStream(updateProperty(name, "DENIED", comm));
      assertEquals("DENIED", json.get("data"));
    } finally {
      sysPropMgr.save(name, systemValue, syasadmin);
    }
  }

  private MvcResult updateProperty(SystemPropertyName name, String newValue, Community comm)
      throws Exception {
    return mockMvc
        .perform(
            post("/community/admin/ajax/updateProperty")
                .principal(sysAdminPrincipal)
                .param("propertyName", name.getPropertyName())
                .param("newValue", newValue)
                .param("communityId", comm.getId() + ""))
        .andReturn();
  }
}
