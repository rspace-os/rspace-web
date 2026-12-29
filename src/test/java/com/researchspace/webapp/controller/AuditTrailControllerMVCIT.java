package com.researchspace.webapp.controller;

import static com.researchspace.webapp.controller.AuditTrailSearchResultCsvGenerator.ATTACHMENT_FILENAME_RSPACE_AUDIT_TRAIL_CSV;
import static java.util.stream.Collectors.joining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.researchspace.Constants;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.dtos.UserSearchCriteria;
import com.researchspace.service.audit.search.IAuditFileSearch;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

public class AuditTrailControllerMVCIT extends MVCTestBase {

  @Autowired IAuditFileSearch srch;

  @BeforeEach
  public void setUp() throws Exception {
    srch.setLogFilePrefix("RSLog");
    srch.setLogFolder(new File("src/test/resources/TestResources"));
    super.setUp();
  }

  @Test
  public void testGetDomains() throws Exception {
    MvcResult result =
        this.mockMvc.perform(get("/audit/domains")).andExpect(status().isOk()).andReturn();
  }

  @Test
  public void testGetActions() throws Exception {
    MvcResult result =
        this.mockMvc.perform(get("/audit/actions")).andExpect(status().isOk()).andReturn();
  }

  @Test
  public void testGetQueryableUsers() throws Exception {
    User newUser = createAndSaveUser(getRandomAlphabeticString("user"));
    Principal subject = newUser::getUsername;
    logoutAndLoginAs(newUser);
    MvcResult result =
        this.mockMvc
            .perform(get("/audit/queryableUsers").principal(subject).param("term", ""))
            .andExpect(status().isOk())
            .andReturn();
    Map data = parseJSONObjectFromResponseStream(result);
    assertThat(data).containsKey("data");
  }

  @Test
  public void queryableUsersWithTermReturnsTheOldAlgorithmsUsers() throws Exception {
    String key = getRandomAlphabeticString("q").toLowerCase();
    for (int i = 0; i < 13; i++) {
      createAndSaveUser(key + i);
    }
    User sysadmin = logoutAndLoginAsSysAdmin();
    MvcResult result =
        this.mockMvc
            .perform(get("/audit/queryableUsers").param("term", key))
            .andExpect(status().isOk())
            .andReturn();
    List<Map<String, Object>> data =
        JsonPath.read(result.getResponse().getContentAsString(), "$.data");

    assertThat(data)
        .hasSize(11)
        .allSatisfy(user -> assertThat((String) user.get("username")).contains(key));
    assertEquals(oldAlgorithmRows(sysadmin, key), data.stream().map(this::row).toList());
  }

  /** The autocomplete algorithm before RSDEV-1989, as the rows the client received. */
  private List<String> oldAlgorithmRows(User subject, String term) {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setGetAllResults();
    UserSearchCriteria searchCriteria = new UserSearchCriteria();
    searchCriteria.setOnlyEnabled(true);
    pgCrit.setSearchCriteria(searchCriteria);
    List<User> users = new ArrayList<>(userMgr.getViewableUsers(subject, pgCrit).getResults());
    users.retainAll(userMgr.searchUsers(term));
    return users.stream()
        .limit(11)
        .map(User::toBasicInfo)
        .map(
            info ->
                row(
                    info.getId(),
                    info.getUsername(),
                    info.getFirstName(),
                    info.getLastName(),
                    info.getEmail(),
                    info.getRole(),
                    info.getAffiliation()))
        .toList();
  }

  private String row(Map<String, Object> user) {
    return row(
        ((Number) user.get("id")).longValue(),
        user.get("username"),
        user.get("firstName"),
        user.get("lastName"),
        user.get("email"),
        user.get("role"),
        user.get("affiliation"));
  }

  private String row(
      Long id,
      Object username,
      Object firstName,
      Object lastName,
      Object email,
      Object role,
      Object affiliation) {
    String sortedRoles =
        role == null
            ? ""
            : Arrays.stream(role.toString().split(",")).sorted().collect(joining(","));
    return Stream.of(id, username, firstName, lastName, email, sortedRoles, affiliation)
        .map(String::valueOf)
        .collect(joining("|"));
  }

  @Test
  public void queryableUsersForCommunityAdminWhoseRoleWasRevokedFailsAsBefore() throws Exception {
    User admin = createAndSaveUser(getRandomAlphabeticString("admin"), Constants.ADMIN_ROLE);
    createAndSaveCommunity(admin, getRandomAlphabeticString("c1"));
    logoutAndLoginAs(admin);
    // the session user keeps the admin role that is removed from the database
    User dbAdmin = userMgr.get(admin.getId());
    dbAdmin.addRole(roleMgr.getRole(Constants.USER_ROLE));
    assertTrue(dbAdmin.removeRole(roleMgr.getRole(Constants.ADMIN_ROLE)));
    userMgr.save(dbAdmin);

    for (String term : List.of("", "abc")) {
      MvcResult result =
          this.mockMvc.perform(get("/audit/queryableUsers").param("term", term)).andReturn();
      IllegalArgumentException resolved =
          assertInstanceOf(IllegalArgumentException.class, result.getResolvedException());
      assertEquals("User must be an admin", resolved.getMessage());
    }
  }

  @Test
  public void piCanSearchTheAuditTrailOfALabMemberAddedAfterLogin(@TempDir Path logDir)
      throws Exception {
    User pi = createAndSaveUser(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User member = createAndSaveUser(getRandomAlphabeticString("member"));
    initUsers(pi, member);
    Group lab = createGroupForUsers(pi, pi.getUsername(), "", pi);
    logoutAndLoginAs(pi);
    // the session user's group graph does not have the new member
    addUserToGroup(member, lab, RoleInGroup.DEFAULT, pi);
    Files.writeString(
        logDir.resolve("RSLogs.txt"),
        "16 May 2014 12:49:53,807 - domain:RECORD action:DUPLICATE"
            + " [{\"data\":{\"to\":{\"data\":{\"id\":6964,\"name\":\"Copy\"}}}}] "
            + member.getUsername()
            + "(Member Name)\n");
    srch.setLogFolder(logDir.toFile());

    MvcResult suggested =
        this.mockMvc
            .perform(get("/audit/queryableUsers").param("term", member.getUsername()))
            .andExpect(status().isOk())
            .andReturn();
    List<String> usernames =
        JsonPath.read(suggested.getResponse().getContentAsString(), "$.data[*].username");
    assertThat(usernames).containsExactly(member.getUsername());

    String users = member.getUsername() + "<Member Name>";
    this.mockMvc
        .perform(
            get("/audit/query")
                .param("users", users)
                .param("dateFrom", "2014-05-16")
                .param("dateTo", "2014-05-19"))
        .andExpect(status().isOk())
        .andExpect(MockMvcResultMatchers.jsonPath("$.data.totalHits").value(1));
    String csv =
        this.mockMvc
            .perform(
                get("/audit/download")
                    .param("users", users)
                    .param("dateFrom", "2014-05-16")
                    .param("dateTo", "2014-05-19"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    // header, comment line and the member's event
    assertThat(csv.split("\\n")).hasSize(3);
  }

  @Test
  public void testDownloadAsCsv() throws Exception {

    logoutAndLoginAsSysAdmin();
    final int TOTAL_HITS = 26;
    MvcResult result =
        this.mockMvc
            .perform(
                get("/audit/download")
                    .param("dateFrom", "2014-05-16")
                    .param("dateTo", "2014-05-19"))
            .andExpect(status().isOk())
            .andExpect(
                header()
                    .stringValues(
                        "Content-Disposition", ATTACHMENT_FILENAME_RSPACE_AUDIT_TRAIL_CSV))
            .andExpect(content().contentType(MediaType.parseMediaType("text/csv")))
            .andReturn();
    String csv = result.getResponse().getContentAsString();
    String[] rows = csv.split("\\n");
    // 1 row per event, plus header plus comment line
    assertThat(rows).hasSize(TOTAL_HITS + 2);
  }

  @Test
  public void testQuery() throws Exception {
    User newUser = createAndSaveUser(getRandomAlphabeticString("user"));
    logoutAndLoginAsSysAdmin();
    final int TOTAL_HITS = 26;
    MvcResult result =
        this.mockMvc
            .perform(
                get("/audit/query").param("dateFrom", "2014-05-16").param("dateTo", "2014-05-19"))
            .andExpect(status().isOk())
            .andExpect(MockMvcResultMatchers.jsonPath("$.data.totalHits").value(TOTAL_HITS))
            .andReturn();
    // check validation of date syntax
    result =
        this.mockMvc
            .perform(
                get("/audit/query").param("dateFrom", "2014/05/16").param("dateTo", "2014-05-19"))
            .andExpect(status().isOk())
            .andExpect(errorMsg())
            .andReturn();

    // check  error handling of invalid oid
    this.mockMvc
        .perform(get("/audit/query").param("oid", "INVALID"))
        .andExpect(status().isOk())
        .andExpect(errorMsg())
        .andReturn();

    // check  error handling of invalid group syntx
    MvcResult result3 =
        this.mockMvc
            .perform(get("/audit/query").param("groups", "INVALID"))
            .andExpect(status().isOk())
            .andExpect(errorMsg())
            .andReturn();

    // an autocomplete list far longer than the form can produce is rejected before parsing
    MvcResult tooLong =
        this.mockMvc
            .perform(get("/audit/query").param("users", "u<Bob>,".repeat(1000)))
            .andExpect(status().isOk())
            .andReturn();
    String message =
        JsonPath.read(tooLong.getResponse().getContentAsString(), "$.errorMsg.errorMessages[0]");
    assertEquals("User, group and community lists must be 4096 characters or fewer.", message);
  }

  private ResultMatcher errorMsg() {
    return MockMvcResultMatchers.jsonPath("$.errorMsg").exists();
  }

  @Test
  public void testQueryByCommunity() throws Exception {
    User admin = createAndSaveUser(getRandomAlphabeticString("admin"), Constants.ADMIN_ROLE);
    // set up a community.
    Community comm = createAndSaveCommunity(admin, getRandomAlphabeticString("c1"));

    User pi1 = createAndSaveUser(getRandomAlphabeticString("pi1"), Constants.PI_ROLE);
    User pi2 = createAndSaveUser(getRandomAlphabeticString("pi2"), Constants.PI_ROLE);
    initUsers(pi1, pi2);
    logoutAndLoginAs(admin);
    // add 2 groups
    Group g1 = createGroupForUsers(admin, pi1.getUsername(), "", pi1);
    Group g2 = createGroupForUsers(admin, pi2.getUsername(), "", pi2);
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), admin);
    communityMgr.addGroupToCommunity(g2.getId(), comm.getId(), admin);
    // check  error handling of invalid group syntx
    MvcResult result3 =
        this.mockMvc
            .perform(
                get("/audit/query")
                    .param("community", comm.getDisplayName() + "<" + comm.getId() + ">"))
            .andExpect(status().isOk())
            .andReturn();
    Map data = parseJSONObjectFromResponseStream(result3);
    assertNotNull(data.get("data"));
  }
}
