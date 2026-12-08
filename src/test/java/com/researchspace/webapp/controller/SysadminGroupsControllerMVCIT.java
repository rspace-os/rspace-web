package com.researchspace.webapp.controller;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static com.researchspace.testutils.RSpaceTestUtils.logout;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;

import com.researchspace.Constants;
import com.researchspace.admin.service.GroupUsageInfo;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.ui.ModelMap;

@TestMethodOrder(MethodName.class)
public class SysadminGroupsControllerMVCIT extends MVCTestBase {

  private static final String SYSTEM_GROUPS_AJAX_LIST = "/system/groups/ajax/list";
  private static final String SYSTEM_GROUPS_LIST = "/system/groups/list";

  @AfterEach
  public void teardown() throws Exception {
    super.tearDown();
  }

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
  }

  @Test
  public void groupListByUserDenied() throws Exception {
    logoutAndLoginAs(piUser);
    MvcResult result = basicGroupList();
    assertAuthorizationException(result);
  }

  @Test
  public void groupAjaxListByUserDenied() throws Exception {
    logoutAndLoginAs(piUser);
    MvcResult result = basicAjaxGroupList();
    assertAuthorizationException(result);
  }

  @Test
  public void groupListByCommunityAdminPermitted() throws Exception {
    logoutAndLoginAsCommunityAdmin();
    MvcResult result = basicGroupList();
    assertNull(result.getResolvedException());
  }

  @Test
  public void listGroupsByCommunityAdmin() throws Exception {
    Group largest = setUp12groupsandReturnLargest();
    // now test listing by community admin, who is admin of 1 group.
    User newadmin = createAndSaveUser(getRandomAlphabeticString("admin"), Constants.ADMIN_ROLE);
    // new admin has no community and should see no groups
    logoutAndLoginAs(newadmin);
    MvcResult result = basicGroupList();
    List<GroupUsageInfo> grps = getListOfGroupInfo(result);
    assertThat(grps).isEmpty();
    User sysadmin = logoutAndLoginAsSysAdmin();
    Community comm = createAndSaveCommunity(newadmin, getRandomName(10));
    addGroupToCommunity(largest, comm, sysadmin);
    logoutAndLoginAs(newadmin);
    result = basicGroupList();
    grps = getListOfGroupInfo(result);
    assertThat(grps).hasSize(1);
    assertEquals(largest, grps.get(0).getGroup());
    grps = getListOfGroupInfo(basicAjaxGroupList());
    assertThat(grps).hasSize(1);
    assertEquals(largest, grps.get(0).getGroup());
    result = orderByGroupSize(SortOrder.ASC);
    grps = getListOfGroupInfo(result);
    assertThat(grps).hasSize(1);
    assertEquals(largest, grps.get(0).getGroup());

    result = orderByUsage(SortOrder.ASC, 0);
    grps = getListOfGroupInfo(result);
    assertThat(grps).hasSize(1);
  }

  @Test
  public void listGroupsBySysadmin() throws Exception {
    Group largest = setUp12groupsandReturnLargest();
    logoutAndLoginAsSysAdmin();
    MvcResult result = basicGroupList();

    List<GroupUsageInfo> grps = getListOfGroupInfo(result);
    assertThat(grps).hasSize(10);
    // check all data fields are returned
    assertResultFieldsArePopulated(grps);
    // now add search parameter
    result =
        mockMvc
            .perform(
                get(SYSTEM_GROUPS_AJAX_LIST)
                    .param(Group.DEFAULT_ORDERBY_FIELD, largest.getDisplayName()))
            .andReturn();
    grps = getListOfGroupInfo(result);
    assertThat(grps).hasSize(1);
    // file usage should not be 0
    assertTrue(grps.get(0).getFileUsage() > 0, "fileusage is 0");
    assertTrue(grps.get(0).getPercent() > 0, "usage percent is 0");

    MvcResult result2 =
        mockMvc
            .perform(get(SYSTEM_GROUPS_AJAX_LIST).param("resultsPerPage", "2"))
            .andExpect(model().attributeHasNoErrors())
            .andReturn();
    assertThat(getListOfGroupInfo(result2)).hasSize(2);

    // now sort by group size, this needs to be in  transactional test as executes some SQL that
    // requires DB commits to test
    result2 = orderByGroupSize(SortOrder.DESC);
    grps = getListOfGroupInfo(result2);
    assertIsOrderedByGroupSizeDesc(grps);
    assertResultFieldsArePopulated(grps);
    result2 = orderByGroupSize(SortOrder.ASC);
    grps = getListOfGroupInfo(result2);
    assertIsOrderedByGroupSizeAsc(grps);
    assertResultFieldsArePopulated(grps);
    // check pagination working
    result2 = orderByUsage(SortOrder.DESC, 2);
    grps = getListOfGroupInfo(result2);
    assertThat(grps).hasSize(4); // 12 grps in total.

    // now order by usage
    result2 = orderByUsage(SortOrder.DESC, 0);
    grps = getListOfGroupInfo(result2);
    assertIsOrderedByUsageDesc(grps);
    assertResultFieldsArePopulated(grps);
    result2 = orderByUsage(SortOrder.ASC, 0);
    grps = getListOfGroupInfo(result2);
    assertIsOrderedByUsageAsc(grps);
    result2 = orderByUsage(SortOrder.DESC, 2);
    grps = getListOfGroupInfo(result2);
    assertThat(grps).hasSize(4); // 24 grps in total.

    // now order by piname
    result2 = orderByPiLastName(SortOrder.DESC, 0);
    grps = getListOfGroupInfo(result2);
    assertIsOrderedByPIDesc(grps);
    assertResultFieldsArePopulated(grps);
    result2 = orderByPiLastName(SortOrder.ASC, 0);
    grps = getListOfGroupInfo(result2);
    assertIsOrderedByPIAsc(grps);

    // now login as sysadmin and test the JSON list all methof
    logoutAndLoginAsSysAdmin();
    MvcResult result3 =
        mockMvc
            .perform(
                get("/groups/ajax/admin/listAll").principal(new MockPrincipal(SYS_ADMIN_UNAME)))
            .andReturn();
    Map data = parseJSONObjectFromResponseStream(result3);
    List results = (List) data.get("data");
    // i.e., all groups are listed
    assertThat(results.size()).isGreaterThan(10);

    MvcResult ascending =
        mockMvc
            .perform(
                get("/groups/ajax/admin/listAll")
                    .param("sortOrder", "ASC")
                    .principal(new MockPrincipal(SYS_ADMIN_UNAME)))
            .andReturn();
    // (display name, id) order is total, so ascending is exactly the default order reversed
    List ascendingResults = (List) parseJSONObjectFromResponseStream(ascending).get("data");
    Collections.reverse(ascendingResults);
    assertEquals(results, ascendingResults);

    // every group fits on page 0, so page 1 is empty, as before the projection
    MvcResult secondPage =
        mockMvc
            .perform(
                get("/groups/ajax/admin/listAll")
                    .param("pageNumber", "1")
                    .principal(new MockPrincipal(SYS_ADMIN_UNAME)))
            .andReturn();
    assertThat((List) parseJSONObjectFromResponseStream(secondPage).get("data")).isEmpty();
  }

  private Group setUp12groupsandReturnLargest() throws IOException {
    setUpLoginAsPIUserAndCreateADocument();
    User other = createAndSaveUser(getRandomName(10));
    initUser(other);
    User extra = createInitAndLoginAnyUser();
    // create some file content so extra's group fileusage > 0
    addImageToGallery(extra);
    logout();

    // create 11 groups
    for (int i = 0; i < 11; i++) {
      createGroupForUsersWithDefaultPi(piUser, other);
    }
    // and one larger group to check sort order by group size.
    Group largest = createGroupForUsersWithDefaultPi(piUser, other, extra);
    return largest;
  }

  private MvcResult basicGroupList() throws Exception {
    return _basicList(SYSTEM_GROUPS_LIST);
  }

  private MvcResult basicAjaxGroupList() throws Exception {
    return _basicList(SYSTEM_GROUPS_AJAX_LIST);
  }

  private MvcResult _basicList(String url) throws Exception {
    MvcResult result =
        mockMvc.perform(get(url)).andExpect(model().attributeHasNoErrors()).andReturn();
    return result;
  }

  private void assertResultFieldsArePopulated(List<GroupUsageInfo> grps) {
    for (GroupUsageInfo info : grps) {
      assertNotNull(info.getGroup());
      assertNotNull(info.getGroup().getCommunity());
      assertNotNull(info.getFileUsage());
    }
  }

  private MvcResult orderByUsage(SortOrder order, int pageNum) throws Exception {
    return list(order, "usage", pageNum);
  }

  private MvcResult orderByPiLastName(SortOrder order, int i) throws Exception {
    return list(order, "owner", i);
  }

  List<GroupUsageInfo> getListOfGroupInfo(MvcResult result) {
    ModelMap modelMap = result.getModelAndView().getModelMap();
    List<GroupUsageInfo> rgs = (List) modelMap.get("groupInfo");
    return rgs;
  }

  private void assertIsOrderedByGroupSizeDesc(List<GroupUsageInfo> grps) {
    for (int i = 0, j = 1; j < grps.size(); i++, j++) {
      assertThat(grps.get(i).getGroup().getMemberCount())
          .isGreaterThanOrEqualTo(grps.get(j).getGroup().getMemberCount());
    }
  }

  private void assertIsOrderedByPIDesc(List<GroupUsageInfo> grps) {
    for (int i = 0, j = 1; j < grps.size(); i++, j++) {
      assertThat(
              grps.get(i)
                  .getGroup()
                  .getOwner()
                  .getFullName()
                  .toUpperCase()
                  .compareTo(grps.get(i).getGroup().getOwner().getFullName().toUpperCase()))
          .isGreaterThanOrEqualTo(0);
    }
  }

  private void assertIsOrderedByPIAsc(List<GroupUsageInfo> grps) {
    for (int i = 0, j = 1; j < grps.size(); i++, j++) {
      assertThat(
              grps.get(i)
                  .getGroup()
                  .getOwner()
                  .getFullName()
                  .toUpperCase()
                  .compareTo(grps.get(i).getGroup().getOwner().getFullName().toUpperCase()))
          .isLessThanOrEqualTo(0);
    }
  }

  private void assertIsOrderedByUsageDesc(List<GroupUsageInfo> grps) {
    for (int i = 0, j = 1; j < grps.size(); i++, j++) {
      assertThat(grps.get(i).getFileUsage()).isGreaterThanOrEqualTo(grps.get(j).getFileUsage());
    }
  }

  private void assertIsOrderedByUsageAsc(List<GroupUsageInfo> grps) {
    for (int i = 0, j = 1; j < grps.size(); i++, j++) {
      assertThat(grps.get(i).getFileUsage()).isLessThanOrEqualTo(grps.get(j).getFileUsage());
    }
  }

  private void assertIsOrderedByGroupSizeAsc(List<GroupUsageInfo> grps) {
    for (int i = 0, j = 1; j < grps.size(); i++, j++) {
      assertThat(grps.get(i).getGroup().getMemberCount())
          .isLessThanOrEqualTo(grps.get(j).getGroup().getMemberCount());
    }
  }

  private MvcResult orderByGroupSize(SortOrder order) throws Exception {
    return list(order, "memberCount", 0);
  }

  private MvcResult list(SortOrder order, String orderBy, int pageNumber) throws Exception {
    return mockMvc
        .perform(
            get(SYSTEM_GROUPS_LIST)
                .param("orderBy", orderBy)
                .param("sortOrder", order.name())
                .param("pageNumber", pageNumber + "")
                .param("resultsPerPage", "10"))
        .andExpect(model().attributeHasNoErrors())
        .andReturn();
  }
}
