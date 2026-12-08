package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.researchspace.Constants;
import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.permissions.SecurityLogger;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.BindingResult;

/**
 * The create-group form only ever creates a group. A request naming an existing group by id or
 * version is refused and changes nothing; other fields the form does not post are ignored.
 */
public class GroupCreateIdBindingMVCIT extends MVCTestBase {

  @Autowired JdbcTemplate jdbcTemplate;

  User otherAdmin;
  User otherPi;
  User otherMember;
  Group victimGroup;
  Community victimCommunity;
  Community otherCommunity;

  @BeforeEach
  void setUpTwoCommunities() throws Exception {
    User victimPi = createAndSaveUser(getRandomAlphabeticString("vpi"), Constants.PI_ROLE);
    User victimMember = createAndSaveUser(getRandomAlphabeticString("vmember"));
    User victimAdmin =
        createAndSaveUser(getRandomAlphabeticString("vadmin"), Role.ADMIN_ROLE.getName());
    otherAdmin = createAndSaveUser(getRandomAlphabeticString("oadmin"), Role.ADMIN_ROLE.getName());
    otherPi = createAndSaveUser(getRandomAlphabeticString("opi"), Constants.PI_ROLE);
    otherMember = createAndSaveUser(getRandomAlphabeticString("omember"));
    initUsers(victimPi, victimMember, victimAdmin, otherAdmin, otherPi, otherMember);

    logoutAndLoginAs(victimPi);
    victimGroup = createGroupForUsers(victimPi, victimPi.getUsername(), "", victimPi, victimMember);
    victimCommunity = createAndSaveCommunity(victimAdmin, getRandomAlphabeticString("vcomm"));
    logoutAndLoginAs(victimAdmin);
    communityMgr.addGroupToCommunity(victimGroup.getId(), victimCommunity.getId(), victimAdmin);

    otherCommunity = createAndSaveCommunity(otherAdmin, getRandomAlphabeticString("ocomm"));
    logoutAndLoginAs(otherAdmin);
  }

  @Test
  void createGroupNamingAnotherCommunitysGroupLeavesItUnchanged() throws Exception {
    assertVictimUnchangedAfter(createGroupNamingVictim());
  }

  @Test
  void createGroupNamingAnotherCommunitysGroupAndCommunityLeavesItUnchanged() throws Exception {
    assertVictimUnchangedAfter(
        createGroupNamingVictim().param("communityId", victimCommunity.getId().toString()));
  }

  @Test
  void createGroupWithOnlyTheIdIsRefused() throws Exception {
    assertVictimUnchangedAfter(
        createGroupForm(getRandomAlphabeticString("takenover"))
            .param("id", victimGroup.getId().toString()));
  }

  @Test
  void createGroupWithOnlyTheVersionIsRefused() throws Exception {
    assertVictimUnchangedAfter(
        createGroupForm(getRandomAlphabeticString("takenover"))
            .param("version", groupRow(victimGroup.getId()).get("version").toString()));
  }

  @Test
  void aNonFormFieldWithoutIdIsDroppedAndLoggedAndTheGroupIsCreated() throws Exception {
    String name = getRandomAlphabeticString("newgroup");
    Logger securityLog = (Logger) LogManager.getLogger(SecurityLogger.class);
    StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
    capture.start();
    securityLog.addAppender(capture);
    MvcResult result;
    try {
      result =
          mockMvc
              .perform(
                  createGroupForm(name)
                      .param("communityId", victimCommunity.getId().toString())
                      .param("privateProfile", "true"))
              .andExpect(model().hasNoErrors())
              .andExpect(viewNameContains("redirect:/groups/view/"))
              .andReturn();
    } finally {
      securityLog.removeAppender(capture);
      capture.stop();
    }

    assertThat(capture.logContents)
        .contains("not bound: ", "communityId", "privateProfile")
        .doesNotContain("cancel");
    Long newId = Long.valueOf(result.getModelAndView().getViewName().replaceAll("\\D", ""));
    assertEquals(name, groupRow(newId).get("displayName"));
    assertEquals(false, groupRow(newId).get("privateProfile"));
    assertEquals(List.of(otherCommunity.getId()), communityIdsOf(newId));
  }

  /** The parameters NewLabGroup.tsx posts for a lab group. */
  private MockHttpServletRequestBuilder createGroupForm(String displayName) {
    return post("/groups/admin")
        .param("_memberString", "1")
        .param("cancel", "Add group")
        .param("pis", otherPi.getUsername())
        .param("groupType", "LAB_GROUP")
        .param("displayName", displayName)
        .param("memberString", otherMember.getUsername(), otherPi.getUsername())
        .principal(otherAdmin::getUsername);
  }

  private MockHttpServletRequestBuilder createGroupNamingVictim() {
    return createGroupForm(getRandomAlphabeticString("takenover"))
        .param("id", victimGroup.getId().toString())
        .param("version", groupRow(victimGroup.getId()).get("version").toString());
  }

  private void assertVictimUnchangedAfter(MockHttpServletRequestBuilder request) throws Exception {
    Long victimId = victimGroup.getId();
    Map<String, Object> rowBefore = groupRow(victimId);
    Set<String> membersBefore = memberUsernames(victimId);
    int groupCountBefore = groupCount();

    MvcResult result =
        mockMvc
            .perform(request)
            .andExpect(view().name("groups/editGroup"))
            .andExpect(model().hasErrors())
            .andReturn();

    BindingResult errors =
        (BindingResult)
            result.getModelAndView().getModel().get(BindingResult.MODEL_KEY_PREFIX + "newGroup");
    assertEquals("errors.invalidFormFields", errors.getGlobalError().getCode());

    assertEquals(rowBefore, groupRow(victimId));
    assertEquals(membersBefore, memberUsernames(victimId));
    assertEquals(List.of(victimCommunity.getId()), communityIdsOf(victimId));
    assertEquals(groupCountBefore, groupCount());
  }

  private int groupCount() {
    return jdbcTemplate.queryForObject("select count(*) from rsGroup", Integer.class);
  }

  private Map<String, Object> groupRow(Long id) {
    return jdbcTemplate.queryForMap("select * from rsGroup where id = ?", id);
  }

  private Set<String> memberUsernames(Long groupId) throws Exception {
    return doInTransaction(
        () -> {
          Set<String> names = new TreeSet<>();
          for (User member : grpMgr.getGroup(groupId).getMembers()) {
            names.add(member.getUsername());
          }
          return names;
        });
  }

  private List<Long> communityIdsOf(Long groupId) {
    return jdbcTemplate.queryForList(
        "select community_id from community_labGroups where group_id = ? order by community_id",
        Long.class,
        groupId);
  }
}
