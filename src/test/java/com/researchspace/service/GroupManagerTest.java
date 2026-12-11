package com.researchspace.service;

import static com.researchspace.Constants.PI_ROLE;
import static com.researchspace.Constants.SYSADMIN_ROLE;
import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.service.UserFolderCreator.SHARED_SNIPPETS_FOLDER_PREFIX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.MockitoAnnotations.openMocks;

import com.researchspace.Constants;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.Community;
import com.researchspace.model.DefaultGroupNamingStrategy;
import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.dtos.GroupSearchCriteria;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.ConstraintPermissionResolver;
import com.researchspace.model.permissions.FormPermissionAdapter;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.permissions.RecordPermissionAdapter;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.system.SystemProperty;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.model.views.GroupListResult;
import com.researchspace.service.impl.UserContentUpdater;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import com.researchspace.testutils.TestGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationException;
import org.hibernate.stat.EntityStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

public class GroupManagerTest extends SpringTransactionalTest {

  @Autowired SystemPropertyManager systemPropertyManager;
  @Autowired SharingHandler sharingHandler;
  @Autowired IPermissionUtils permissionUtils;
  @Mock private UserContentUpdater userContentUpdaterMock;
  @Autowired private UserContentUpdater userContentUpdaterBean;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    openMocks(this);
    ReflectionTestUtils.setField(grpMgr, "userContentUpdater", userContentUpdaterMock);
  }

  @AfterEach
  public void tearDown() throws Exception {
    ReflectionTestUtils.setField(grpMgr, "userContentUpdater", userContentUpdaterBean);
  }

  @Test
  public void testSaveGroup() {
    User u1 = createAndSaveUserIfNotExists("any");
    Group g1 = new Group("unique", u1);
    grpMgr.saveGroup(g1, u1);

    assertNotNull(g1.getId());

    Group g1reloaded = grpMgr.getGroup(g1.getId());
    assertEquals(g1, g1reloaded);
    // should be associated with default comunity
    assertThat(communityMgr.get(Community.DEFAULT_COMMUNITY_ID).getLabGroups())
        .contains(g1reloaded);
    assertEquals(Community.DEFAULT_COMMUNITY_ID, g1reloaded.getCommunity().getId());
  }

  @Test
  public void testAlterRole() throws Exception {

    TestGroup testgroup = createTestGroup(0);
    Group group = testgroup.getGroup();

    User sysadmin = logoutAndLoginAsSysAdmin();
    // can't remove only sysadmin
    Long groupId = group.getId();
    Long piId = testgroup.getPi().getId();
    String labAdminRole = RoleInGroup.RS_LAB_ADMIN.name();
    assertThrows(
        IllegalStateException.class,
        () -> grpMgr.setRoleForUser(groupId, piId, labAdminRole, sysadmin));

    User pi2 = createAndSaveUserIfNotExists("pi2", Constants.PI_ROLE);
    User member = createAndSaveUserIfNotExists("member");
    initialiseContentWithEmptyContent(pi2, member);

    User pi = testgroup.getPi();
    // add second pi and a regular member
    addUsersToGroup(testgroup.getPi(), group, pi2, member);
    logoutAndLoginAsSysAdmin();
    grpMgr.setRoleForUser(group.getId(), pi2.getId(), RoleInGroup.PI.name(), sysadmin);

    /* pis can see group and member's folder, but not other pi's */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(2);

    // demote pi to normal user - can only see group's folder
    grpMgr.setRoleForUser(group.getId(), pi.getId(), RoleInGroup.DEFAULT.name(), sysadmin);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(1);

    // promote to Lab Admin - still only see group's folder
    grpMgr.setRoleForUser(group.getId(), pi.getId(), RoleInGroup.RS_LAB_ADMIN.name(), sysadmin);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(1);

    logoutAndLoginAs(pi2);
    // add 'view all' lab admin permission - can see group's and member's folder
    grpMgr.authorizeLabAdminToViewAll(pi.getId(), pi2, group.getId(), true);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(2);

    // remove 'view all' lab admin permission - can only see group's folder
    grpMgr.authorizeLabAdminToViewAll(pi.getId(), pi2, group.getId(), false);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(1);

    // add 'view all' lab admin permission again, then remove from the group (RSPAC-1116)
    grpMgr.authorizeLabAdminToViewAll(pi.getId(), pi2, group.getId(), true);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(2);
    grpMgr.removeUserFromGroup(pi.getUsername(), group.getId(), pi2);
    // no user nor group folder
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).isEmpty();
  }

  @Test
  public void testAddRemoveUser() {

    // create and save a user
    User u1 = TestFactory.createAnyUser("u1");

    userDao.save(u1);
    Group g1 = new Group("unique", u1);

    g1.addMember(u1, RoleInGroup.DEFAULT);
    assertTrue(u1.hasGroup(g1));
    assertTrue(g1.hasMember(u1));
    grpMgr.saveGroup(g1, u1);

    Group g1reloaded = grpMgr.getGroup(g1.getId());

    assertEquals(u1, g1reloaded.getMembers().iterator().next());
    assertTrue(g1reloaded.hasMember(u1));
    User loaded = g1reloaded.getMembers().iterator().next();
    assertTrue(loaded.hasGroup(g1reloaded));

    g1reloaded.removeMember(u1);
    grpMgr.saveGroup(g1reloaded, u1);

    Group g1reloaded2 = grpMgr.getGroup(g1.getId());
    assertFalse(g1reloaded2.hasMember(u1));
  }

  public void evictCurrentObjects(Group g1, Group g2, User u1) {
    sessionFactory.getCurrentSession().evict(u1);
    for (UserGroup ug : g1.getUserGroups()) {
      sessionFactory.getCurrentSession().evict(ug);
    }
    for (UserGroup ug : g2.getUserGroups()) {
      sessionFactory.getCurrentSession().evict(ug);
    }
  }

  @Test
  public void testAddRemovePermissions() {
    User user = createAndSaveUserIfNotExists("u1");
    // set up a group with a permission
    Group g1 = new Group("unique", user);
    ConstraintPermissionResolver cpr = new ConstraintPermissionResolver();
    String permssionStr = PermissionDomain.RECORD + ":" + PermissionType.READ + ":id=1,2,3";
    ConstraintBasedPermission permOb = cpr.resolvePermission(permssionStr);
    g1.addPermission(permOb);
    grpMgr.saveGroup(g1, user);

    // now test reloaded
    Group g2 = grpMgr.getGroup(g1.getId());
    assertThat(g2.getPermissions()).hasSize(1);
    ConstraintBasedPermission reloaded =
        (ConstraintBasedPermission) g2.getPermissions().iterator().next();
    assertEquals(reloaded.toString(), permOb.toString());

    // now remove and test
    g2.removePermission(reloaded);
    grpMgr.saveGroup(g2, user);
    Group g3 = grpMgr.getGroup(g1.getId());
    assertThat(g3.getPermissions()).isEmpty();
  }

  @Test
  public void testMemberAcquiresPermissionsForRole() throws Exception {
    User pi = createAndSaveUserIfNotExists("pi", Constants.PI_ROLE);
    Group grp1 = new Group("g1", pi);
    grp1.setPis("pi"); // simulate from ui
    grpMgr.saveGroup(grp1, pi);
    User user = createAndSaveUserIfNotExists("groupmember");
    initialiseContentWithEmptyContent(user);
    initialiseContentWithEmptyContent(pi);
    grpMgr.addMembersToGroup(grp1.getId(), Arrays.asList(new User[] {user, pi}), "pi", "", user);

    pi = userDao.get(pi.getId());

    Record toTest = TestFactory.createAnySD();
    toTest.setOwner(user);
    // check can read/export all records
    RecordPermissionAdapter rpa = new RecordPermissionAdapter(toTest);
    rpa.setAction(PermissionType.READ);
    grp1 = grpMgr.getGroup(grp1.getId());
    for (User u : grp1.getMembers()) {
      if (u.equals(pi)) {
        assertTrue(pi.isPermitted(rpa, true));
      }
    }

    rpa.setAction(PermissionType.EXPORT);
    assertTrue(pi.isPermitted(rpa, true));

    RSForm form = TestFactory.createAnyForm("temp1");
    form.setOwner(user);
    // check can read/export all tempaltes
    FormPermissionAdapter tpa = new FormPermissionAdapter(form);
    tpa.setAction(PermissionType.WRITE);
    assertTrue(pi.isPermitted(tpa, true));
    tpa.setAction(PermissionType.READ);
    assertTrue(pi.isPermitted(tpa, true));
  }

  @Test
  public void testAddMembersToGroupOwner_AssignsGroupOwnerRoleToCreator() {
    User groupOwner = createAndSaveUserIfNotExists("owner", Constants.USER_ROLE);
    Group grp1 = new Group("g1", groupOwner);
    grp1.setGroupType(GroupType.PROJECT_GROUP);
    User user = createAndSaveUserIfNotExists("groupmember");

    grp1.setOwner(groupOwner);
    grpMgr.saveGroup(grp1, groupOwner);
    Group savedGroup =
        grpMgr.addMembersToProjectGroup(
            grp1.getId(), Arrays.asList(user, groupOwner), "owner", groupOwner);
    assertEquals("owner", savedGroup.getGroupOwners());
  }

  @Test
  public void testAddMembersToGroupOwner_AllowsMultipleGroupOwners() {
    User groupOwner = createAndSaveUserIfNotExists("owner", Constants.USER_ROLE);
    Group grp1 = new Group("g1", groupOwner);
    grp1.setGroupType(GroupType.PROJECT_GROUP);
    User user = createAndSaveUserIfNotExists("groupmember", Constants.ADMIN_ROLE);

    grp1.setOwner(groupOwner);
    grpMgr.saveGroup(grp1, groupOwner);
    Group savedGroup =
        grpMgr.addMembersToProjectGroup(
            grp1.getId(), Arrays.asList(user, groupOwner), "owner,groupmember", groupOwner);
    assertEquals("owner,groupmember", savedGroup.getGroupOwners());
  }

  @Test
  public void testAddMembersToGroupOwner_AssignsUserRoleToAllOtherUsers() {
    User groupOwner = createAndSaveUserIfNotExists("owner", Constants.PI_ROLE);
    Group grp1 = new Group("g1", groupOwner);
    grp1.setGroupType(GroupType.PROJECT_GROUP);
    User admin = createAndSaveUserIfNotExists("groupmember", Constants.ADMIN_ROLE);
    User regularUser = createAndSaveUserIfNotExists("normalUser");

    grp1.setOwner(groupOwner);
    grpMgr.saveGroup(grp1, groupOwner);
    Group savedGroup =
        grpMgr.addMembersToProjectGroup(
            grp1.getId(), Arrays.asList(admin, groupOwner, regularUser), "owner", groupOwner);
    assertEquals(RoleInGroup.DEFAULT, savedGroup.getRoleForUser(admin));
    assertEquals(RoleInGroup.DEFAULT, savedGroup.getRoleForUser(regularUser));
  }

  @Test
  public void testListGroupsForVariousRoles() throws IllegalAddChildOperation {
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi1"), Constants.PI_ROLE);
    User pi2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi2"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi1);
    initialiseContentWithEmptyContent(pi2);
    logoutAndLoginAsSysAdmin();

    PaginationCriteria<Group> pgCrit = PaginationCriteria.createDefaultForClass(Group.class);
    final int INITIAL_GRP_COUNT = getGroupCount(pgCrit);
    Group g1 = createGroup("pi1Group", pi1);
    Group g2 = createGroup("pi2Group", pi2);

    GroupSearchCriteria srchCrit = new GroupSearchCriteria();
    srchCrit.setFilterByCommunity(true);
    pgCrit.setSearchCriteria(srchCrit);
    // sysadmin gets all groups
    assertEquals(INITIAL_GRP_COUNT + 2, getGroupCount(pgCrit));
    // create a community with an admin
    User communityAdmin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(communityAdmin, "any.id");
    // now log on as community admin, can see no groups
    logoutAndLoginAs(communityAdmin);
    assertThat(grpMgr.list(communityAdmin, pgCrit).getResults()).isEmpty();
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), communityAdmin);
    // now can see the added group
    assertThat(grpMgr.list(communityAdmin, pgCrit).getResults()).hasSize(1);
  }

  @Test
  public void listGroupIdsAndNamesMatchesGroupListing() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    Group g1 = createGroup(getRandomAlphabeticString("pickerA"), pi);
    Group g2 = createGroup(getRandomAlphabeticString("pickerB"), pi);
    createGroup(getRandomAlphabeticString("pickerC"), pi);
    User communityAdmin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(communityAdmin, getRandomAlphabeticString("comm"));
    logoutAndLoginAs(communityAdmin);
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), communityAdmin);
    communityMgr.addGroupToCommunity(g2.getId(), comm.getId(), communityAdmin);
    User adminWithoutCommunity = createAndSaveAdminUser();

    for (SortOrder order : SortOrder.values()) {
      for (User subject : List.of(getSysAdminUser(), communityAdmin, adminWithoutCommunity, pi)) {
        assertEquals(
            listedByGroupListing(subject, null, order),
            grpMgr.listGroupIdsAndNames(subject, groupPickerCriteria(null, order)));
      }
    }
    assertThat(
            grpMgr.listGroupIdsAndNames(communityAdmin, groupPickerCriteria(null, SortOrder.ASC)))
        .extracting(GroupListResult::getId)
        .containsExactly(g1.getId(), g2.getId());
    assertThat(
            grpMgr.listGroupIdsAndNames(
                adminWithoutCommunity, groupPickerCriteria(null, SortOrder.DESC)))
        .isEmpty();
  }

  @Test
  public void listGroupIdsAndNamesBreaksDisplayNameTiesById() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    String sameName = getRandomAlphabeticString("same");
    Long first = createGroupNamed(sameName, pi).getId();
    Long second = createGroupNamed(sameName, pi).getId();

    for (SortOrder order : SortOrder.values()) {
      List<Long> sameNameIds =
          grpMgr.listGroupIdsAndNames(getSysAdminUser(), groupPickerCriteria(null, order)).stream()
              .filter(group -> sameName.equals(group.getDisplayName()))
              .map(GroupListResult::getId)
              .toList();
      assertEquals(
          order == SortOrder.ASC ? List.of(first, second) : List.of(second, first), sameNameIds);
    }
  }

  @Test
  public void listGroupIdsAndNamesFallsBackForOtherSorts() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    createGroup(getRandomAlphabeticString("pickerA"), pi);
    createGroup(getRandomAlphabeticString("pickerB"), pi);
    User sysadmin = getSysAdminUser();

    for (String orderBy : List.of("memberCount", "owner")) {
      assertEquals(
          listedByGroupListing(sysadmin, orderBy, SortOrder.ASC),
          grpMgr.listGroupIdsAndNames(sysadmin, groupPickerCriteria(orderBy, SortOrder.ASC)));
    }
  }

  @Test
  public void listGroupIdsAndNamesUsesLowestIdCommunityOnEverySortPath() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    Group inFirst1 = createGroup(getRandomAlphabeticString("pickerA"), pi);
    Group inFirst2 = createGroup(getRandomAlphabeticString("pickerB"), pi);
    Group inSecond = createGroup(getRandomAlphabeticString("pickerC"), pi);
    User communityAdmin = createAndSaveAdminUser();
    Community first = createAndSaveCommunity(communityAdmin, getRandomAlphabeticString("comm1"));
    Community second = createAndSaveCommunity(communityAdmin, getRandomAlphabeticString("comm2"));
    assertThat(first.getId()).isLessThan(second.getId());
    logoutAndLoginAs(communityAdmin);
    communityMgr.addGroupToCommunity(inFirst1.getId(), first.getId(), communityAdmin);
    communityMgr.addGroupToCommunity(inFirst2.getId(), first.getId(), communityAdmin);
    communityMgr.addGroupToCommunity(inSecond.getId(), second.getId(), communityAdmin);

    for (String orderBy : Arrays.asList(null, "memberCount", "owner")) {
      for (Long presetCommunityId : Arrays.asList(null, second.getId())) {
        PaginationCriteria<Group> pgCrit = groupPickerCriteria(orderBy, SortOrder.DESC);
        GroupSearchCriteria filter = new GroupSearchCriteria();
        filter.setCommunityId(presetCommunityId);
        pgCrit.setSearchCriteria(filter);
        assertThat(grpMgr.listGroupIdsAndNames(communityAdmin, pgCrit))
            .extracting(GroupListResult::getId)
            .containsExactlyInAnyOrder(inFirst1.getId(), inFirst2.getId());
      }
    }
  }

  @Test
  public void listGroupIdsAndNamesRunsOneQueryAndLoadsNoEntities() throws Exception {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    Group g1 = createGroup(getRandomAlphabeticString("pickerA"), pi);
    addUsersToGroup(pi, g1);
    User communityAdmin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(communityAdmin, getRandomAlphabeticString("comm"));
    logoutAndLoginAs(communityAdmin);
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), communityAdmin);

    for (User subject : List.of(getSysAdminUser(), communityAdmin)) {
      List<List<GroupListResult>> listed = new ArrayList<>();
      EntityStatistics groupStats =
          entityStatisticsFor(
              Group.class,
              () ->
                  listed.add(
                      grpMgr.listGroupIdsAndNames(
                          subject, groupPickerCriteria(null, SortOrder.DESC))));
      Statistics stats = sessionFactory.getStatistics();
      assertThat(listed.get(0)).extracting(GroupListResult::getId).contains(g1.getId());
      assertEquals(1, stats.getPrepareStatementCount());
      assertEquals(0, groupStats.getLoadCount());
      assertEquals(0, stats.getEntityStatistics(UserGroup.class.getName()).getLoadCount());
    }
  }

  private Group createGroupNamed(String displayName, User pi) {
    Group group = createGroup(getRandomAlphabeticString("grp"), pi);
    group.setDisplayName(displayName);
    return grpdao.save(group);
  }

  private PaginationCriteria<Group> groupPickerCriteria(String orderBy, SortOrder order) {
    PaginationCriteria<Group> pgCrit = new PaginationCriteria<>(Group.class);
    pgCrit.setOrderBy(orderBy);
    pgCrit.setSortOrder(order);
    pgCrit.setGetAllResults();
    return pgCrit;
  }

  private List<GroupListResult> listedByGroupListing(
      User subject, String orderBy, SortOrder order) {
    PaginationCriteria<Group> pgCrit = groupPickerCriteria(orderBy, order);
    GroupSearchCriteria filter = new GroupSearchCriteria();
    filter.setFilterByCommunity(true);
    filter.setLoadCommunity(true);
    pgCrit.setSearchCriteria(filter);
    return grpMgr.list(subject, pgCrit).getResults().stream()
        .map(group -> new GroupListResult(group.getId(), group.getDisplayName()))
        .toList();
  }

  @Test
  public void testGroupListingForPrivateProfileGroups() {
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi1"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi1);
    logoutAndLoginAs(pi1);

    // get initial group number
    PaginationCriteria<Group> pgCrit = PaginationCriteria.createDefaultForClass(Group.class);
    final int INITIAL_GRP_COUNT = getGroupCount(pgCrit);

    // create new group and hide it from public listings
    Group newGroup = createGroup("pi1Group", pi1);
    newGroup = addUsersToGroup(pi1, newGroup);
    grpMgr.hideGroupProfile(true, newGroup, pi1);

    // should be listed with default search criteria
    GroupSearchCriteria srchCrit = new GroupSearchCriteria();
    pgCrit.setSearchCriteria(srchCrit);
    pgCrit.setOrderBy("id");
    assertEquals(INITIAL_GRP_COUNT + 1, getGroupCount(pgCrit));

    // should be hidden if search criteria ask for public profiles only
    srchCrit.setOnlyPublicProfiles(true);
    assertEquals(INITIAL_GRP_COUNT, getGroupCount(pgCrit));
  }

  @Test
  public void ensurePiAndLabAdminCanModifyGroupPrivateProfileSetting() {

    final User labGroupPI = createAndSaveAPi();
    final User labAdmin = createAndSaveRandomUser();
    final User user = createAndSaveRandomUser();

    initialiseContentWithEmptyContent(labGroupPI, labAdmin, user);

    // create new group with private profile
    Group group = createGroup("pi1Group", labGroupPI);
    addUsersToGroup(labGroupPI, group, labAdmin, user);
    logoutAndLoginAs(labGroupPI);
    grpMgr.setRoleForUser(
        group.getId(), labAdmin.getId(), RoleInGroup.RS_LAB_ADMIN.name(), labGroupPI);

    // initially group is public
    assertFalse(group.isPrivateProfile());

    // pi can hide the group
    group = grpMgr.hideGroupProfile(true, group, labGroupPI);
    assertTrue(group.isPrivateProfile());

    // lab admin can change the setting
    group = grpMgr.hideGroupProfile(false, group, labAdmin);
    assertFalse(group.isPrivateProfile());

    // member not allowed to change group status
    try {
      group = grpMgr.hideGroupProfile(false, group, user);
      fail("should throw authorization exception");
    } catch (AuthorizationException ae) {
      // expected
    }
  }

  int getGroupCount(PaginationCriteria<Group> pgCrit) {
    return grpMgr.list(getSysAdminUser(), pgCrit).getResults().size();
  }

  @Test
  public void testSetUpGroupFolder() throws IllegalAddChildOperation {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group g1 = new Group(CoreTestUtils.getRandomName(10), admin);
    g1 = grpMgr.saveGroup(g1, admin);
    initialiseContentWithEmptyContent(user, admin);

    g1 =
        grpMgr.addMembersToGroup(
            g1.getId(), Arrays.asList(new User[] {user, admin}), "", "admin2", admin);
    Folder grpFolder = grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());
    String expectedName = new DefaultGroupNamingStrategy().getSharedGroupName(g1);
    assertEquals(expectedName, grpFolder.getName());

    // now let's change the group name, check folder name is updated (RSPAC-316)
    g1.setDisplayName("newdisplay");
    g1 = grpMgr.saveGroup(g1, admin);
    Folder labFolder = folderDao.getSharedFolderForGroup(g1);
    assertThat(labFolder.getName()).contains("newdisplay");
    String updatedName = new DefaultGroupNamingStrategy().getSharedGroupName(g1);
    assertEquals(updatedName, labFolder.getName());
    assertFalse(updatedName.equals(expectedName));
  }

  @Test
  public void testGetGroupByCommunalGroupFolderId() throws IllegalAddChildOperation {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group g1 = new Group(CoreTestUtils.getRandomName(10), admin);
    g1 = grpMgr.saveGroup(g1, admin);
    initialiseContentWithEmptyContent(user, admin);

    g1 = grpMgr.addMembersToGroup(g1.getId(), Arrays.asList(user, admin), "", "admin2", admin);
    Folder grpSharedFolder =
        grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());
    Group actualGroup = grpMgr.getGroupByCommunalGroupFolderId(grpSharedFolder.getId());
    assertEquals(g1, actualGroup);
  }

  @Test
  public void testSetUpSharedSnippetGroupFolderForGroupWithMembers()
      throws IllegalAddChildOperation {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group g1 = new Group(CoreTestUtils.getRandomName(10), admin);
    g1 = grpMgr.saveGroup(g1, admin);
    initialiseContentWithEmptyContent(user, admin);

    g1 =
        grpMgr.addMembersToGroup(
            g1.getId(), Arrays.asList(new User[] {user, admin}), "", "admin2", admin);
    grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());
    String expectedName = new DefaultGroupNamingStrategy().getSharedGroupSnippetName(g1);
    assertAllGroupMembersHaveSharedSnippetFolder(g1, expectedName);
  }

  @Test
  public void testExistingGroupWithoutSharedSnippetFolderGetsOneWithACL()
      throws IllegalAddChildOperation {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group g1 = new Group(CoreTestUtils.getRandomName(10), admin);
    g1 = grpMgr.saveGroup(g1, admin);
    initialiseContentWithEmptyContent(user, admin);
    g1 = grpMgr.addMembersToGroup(g1.getId(), Arrays.asList(user, admin), "", "admin2", admin);
    grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());
    // simulate a group created before shared snippet folders existed
    g1 = grpMgr.getGroup(g1.getId());
    Long oldFolderId = g1.getSharedSnippetGroupFolderId();
    g1.setSharedSnippetGroupFolderId(null);
    grpMgr.saveGroup(g1, admin);

    grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());

    g1 = grpMgr.getGroup(g1.getId());
    Long newFolderId = g1.getSharedSnippetGroupFolderId();
    assertNotNull(newFolderId);
    assertNotEquals(oldFolderId, newFolderId);
    Folder newFolder = folderDao.get(newFolderId);
    assertThat(newFolder.getSharingACL().getAclElements()).isNotEmpty();
    for (User member : g1.getMembers()) {
      assertThat(folderDao.getChildren(getSharedLabGroupSnippetsFolder(member)))
          .extracting(BaseRecord::getId)
          .contains(newFolderId);
    }
  }

  @Test
  public void testAMemberAddedToGroupHasSharedSnippetFolderAdded() throws IllegalAddChildOperation {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group g1 = new Group(CoreTestUtils.getRandomName(10), admin);
    g1 = grpMgr.saveGroup(g1, admin);
    initialiseContentWithEmptyContent(user, admin);

    g1 =
        grpMgr.addMembersToGroup(
            g1.getId(), Arrays.asList(new User[] {admin}), "", "admin2", admin);
    grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());
    grpMgr.addUserToGroup(user.getUsername(), g1.getId(), RoleInGroup.DEFAULT);
    String expectedName = new DefaultGroupNamingStrategy().getSharedGroupSnippetName(g1);
    assertAllGroupMembersHaveSharedSnippetFolder(g1, expectedName);
    verify(userContentUpdaterMock).doUserContentUpdates(eq(user));
  }

  @Test
  public void testAMemberRemoveFromGroupHasSharedSnippetFolderRemoved()
      throws IllegalAddChildOperation {
    User admin = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User user = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group g1 = new Group(CoreTestUtils.getRandomName(10), admin);
    g1 = grpMgr.saveGroup(g1, admin);
    initialiseContentWithEmptyContent(user, admin);

    g1 =
        grpMgr.addMembersToGroup(
            g1.getId(), Arrays.asList(new User[] {admin}), "", "admin2", admin);
    grpMgr.createSharedCommunalGroupFolders(g1.getId(), admin.getUsername());
    grpMgr.addUserToGroup(user.getUsername(), g1.getId(), RoleInGroup.DEFAULT);
    String expectedName = new DefaultGroupNamingStrategy().getSharedGroupSnippetName(g1);
    assertAllGroupMembersHaveSharedSnippetFolder(g1, expectedName);
    logoutAndLoginAsSysAdmin();
    User sysadmin = userMgr.getUserByUsername(SYS_ADMIN_UNAME);
    grpMgr.removeUserFromGroup(user.getUsername(), g1.getId(), sysadmin);
    makeSharedSnippetFolderAssertionsForUser(user, expectedName, false);
  }

  private void assertAllGroupMembersHaveSharedSnippetFolder(Group g1, String expectedName) {
    for (User aUser : g1.getMembers()) {
      makeSharedSnippetFolderAssertionsForUser(aUser, expectedName, true);
    }
  }

  private void makeSharedSnippetFolderAssertionsForUser(
      User aUser, String expectedName, boolean shouldFolderExist) {
    Folder sharedSnippetsForGroup =
        folderDao.getSystemSubFolderByName(getSharedLabGroupSnippetsFolder(aUser), expectedName);
    if (shouldFolderExist) {
      assertNotNull(sharedSnippetsForGroup);
    } else {
      assertNull(sharedSnippetsForGroup);
    }
  }

  private Folder getSharedLabGroupSnippetsFolder(User aUser) {
    Folder snippetFolder = recordMgr.getGalleryMediaFolderForUser(Folder.SNIPPETS_FOLDER, aUser);
    Folder snippetSharedFolder =
        folderDao.getSystemSubFolderByName(
            snippetFolder, SHARED_SNIPPETS_FOLDER_PREFIX + Folder.SHARED_FOLDER_NAME);
    return folderDao.getSystemSubFolderByName(
        snippetSharedFolder, SHARED_SNIPPETS_FOLDER_PREFIX + Folder.LAB_GROUPS_FOLDER_NAME);
  }

  @Test
  public void testMemberAcquiresPermissionsForRoleAdmin() throws IllegalAddChildOperation {

    User admin = createAndSaveRandomUser();
    User user = createAndSaveRandomUser();
    Group grp1 = new Group("g1", admin);
    grpMgr.saveGroup(grp1, admin);
    grp1.setAdmins("admin2"); // simulate from ui
    initialiseContentWithEmptyContent(admin, user);
    ;
    grpMgr.addMembersToGroup(
        grp1.getId(), Arrays.asList(new User[] {user, admin}), "", "admin2", admin);

    admin = userDao.get(admin.getId());

    Record toTest = TestFactory.createAnySD();
    toTest.setOwner(user);
    // check cant read/export all records
    RecordPermissionAdapter rpa = new RecordPermissionAdapter(toTest);
    rpa.setAction(PermissionType.READ);
    assertFalse(admin.isPermitted(rpa, true));
    rpa.setAction(PermissionType.EXPORT);
    assertFalse(admin.isPermitted(rpa, true));

    RSForm form = TestFactory.createAnyForm("temp1");
    form.setOwner(user);
    // check can read/export all tempaltes

    assertTrue(permissionUtils.isPermitted(form, PermissionType.READ, admin));
    assertTrue(permissionUtils.isPermitted(form, PermissionType.WRITE, admin));
    // assertTrue(admin.isPermitted(tpa, true));
    // tpa.setActions(PermissionType.READ);
    // assertTrue(admin.isPermitted(tpa, true));
  }

  // RSPAC-625
  @Test
  public void labGroupPICannotViewOtherPisHomeFolderInGroup() {
    User labGroupPI = createAndSaveAPi();
    User otherPI = createAndSaveAPi();
    initialiseContentWithEmptyContent(labGroupPI, otherPI);
    logoutAndLoginAs(labGroupPI);
    Group grp = createGroup(getRandomAlphabeticString("grp"), labGroupPI);
    grpMgr.addMembersToGroup(
        grp.getId(),
        Arrays.asList(new User[] {labGroupPI, otherPI}),
        labGroupPI.getUsername(),
        "",
        labGroupPI);

    // reload users to get permiss
    assertFalse(
        permissionUtils.isPermitted(otherPI.getRootFolder(), PermissionType.READ, labGroupPI));
  }

  // RSPAC-333 & RSPAC-1088
  @Test
  public void testLabAdminViewAll() throws Exception {

    // setup group with 4 members and some docs
    final User labGroupPI = createAndSaveAPi();
    final User labAdmin = createAndSaveRandomUser();
    final User user = createAndSaveRandomUser();
    final User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(labGroupPI, labAdmin, user, other);
    final Group grp = createGroup(getRandomAlphabeticString("grp"), labGroupPI);
    grpMgr.addMembersToGroup(
        grp.getId(),
        Arrays.asList(new User[] {labGroupPI, labAdmin, user, other}),
        labGroupPI.getUsername(),
        labAdmin.getUsername(),
        labGroupPI);
    grpMgr.createSharedCommunalGroupFolders(grp.getId(), labGroupPI.getUsername());

    logoutAndLoginAs(user);
    StructuredDocument userSdoc = createBasicDocumentInRootFolderWithText(user, "any");

    logoutAndLoginAs(other);
    StructuredDocument otherSdoc = createBasicDocumentInRootFolderWithText(other, "any");

    // non-PIs can't authorise lab admin to view all
    assertUserCantAuthoriseLabAdmin(labAdmin, user, grp);
    logoutAndLoginAs(labAdmin);
    assertLabAdminCantAuthoriseLabAdmin(labAdmin, grp);
    // labadmin can't view other users unshared docs
    assertAdminRead(labAdmin, false, userSdoc);
    // getViewableUsers include only themselve
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(1);
    // there is only a group folder in their Shared -> Lab Groups
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(1);

    // pi should be able to authorize lab admin to view all
    logoutAndLoginAs(labGroupPI);
    StructuredDocument piSdoc = createBasicDocumentInRootFolderWithText(labGroupPI, "any");
    User authorisedAdmin =
        grpMgr.authorizeLabAdminToViewAll(labAdmin.getId(), labGroupPI, grp.getId(), true);
    // now log back in as admin, can now see userdoc but not pi doc
    assertAdminRead(authorisedAdmin, true, userSdoc, otherSdoc);
    assertAdminRead(authorisedAdmin, false, piSdoc);
    // also getViewableUsers includes these 2 users + himself
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(3);
    // and they can see both user folders in their Shared -> Lab Groups
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(3);

    // now a new user will be added to group
    final User newuser = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(newuser);
    Folder newuserRootFolder = folderDao.getRootRecordForUser(newuser);
    logoutAndLoginAs(newuser);
    StructuredDocument newuserdoc = createBasicDocumentInRootFolderWithText(newuser, "any");
    grpMgr.addUserToGroup(newuser.getUsername(), grp.getId(), RoleInGroup.DEFAULT);

    // check that admin can see newuser's docs
    logoutAndLoginAs(authorisedAdmin);
    assertAdminRead(authorisedAdmin, true, userSdoc, otherSdoc);
    assertAdminRead(authorisedAdmin, true, newuserdoc);
    assertAdminRead(authorisedAdmin, true, newuserRootFolder);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(4);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(4);

    // now remove newuser from group, permission will be revoked
    logoutAndLoginAs(labGroupPI);
    grpMgr.removeUserFromGroup(newuser.getUsername(), grp.getId(), labGroupPI);
    assertAdminRead(authorisedAdmin, false, newuserdoc);
    assertAdminRead(authorisedAdmin, false, newuserRootFolder);
    assertAdminRead(authorisedAdmin, true, userSdoc, otherSdoc);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(3);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(3);

    // remove one of the original users 'other'
    logoutAndLoginAs(labGroupPI);
    grpMgr.removeUserFromGroup(other.getUsername(), grp.getId(), labGroupPI);
    // 'user' should still be visible
    assertAdminRead(authorisedAdmin, false, otherSdoc);
    assertAdminRead(authorisedAdmin, true, userSdoc);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(2);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(2);

    // add 'other' back so there are 2 users + admin + Pi again
    logoutAndLoginAs(labGroupPI);
    grpMgr.addUserToGroup(other.getUsername(), grp.getId(), RoleInGroup.DEFAULT);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(3);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(3);

    // now demote lab admin back to member role
    grpMgr.setRoleForUser(grp.getId(), labAdmin.getId(), RoleInGroup.DEFAULT.name(), labGroupPI);
    assertAdminRead(authorisedAdmin, false, userSdoc, otherSdoc);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(1);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(1);

    // and promote back to lab admin...
    logoutAndLoginAs(labGroupPI);
    grpMgr.setRoleForUser(
        grp.getId(), labAdmin.getId(), RoleInGroup.RS_LAB_ADMIN.name(), labGroupPI);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(1);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(1);

    // and promote back to lab admin with 'view all'
    authorisedAdmin =
        grpMgr.authorizeLabAdminToViewAll(labAdmin.getId(), labGroupPI, grp.getId(), true);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(3);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(3);

    // now add 'newuser' user to the group againusers again...
    grpMgr.addUserToGroup(newuser.getUsername(), grp.getId(), RoleInGroup.DEFAULT);
    assertAdminRead(authorisedAdmin, true, newuserdoc, otherSdoc);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(4);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(4);

    // now revoke read all permission:
    logoutAndLoginAs(labGroupPI);
    authorisedAdmin =
        grpMgr.authorizeLabAdminToViewAll(labAdmin.getId(), labGroupPI, grp.getId(), false);
    assertAdminRead(authorisedAdmin, false, newuserdoc, otherSdoc);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(1);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(1);
    // and restore again
    logoutAndLoginAs(labGroupPI);
    authorisedAdmin =
        grpMgr.authorizeLabAdminToViewAll(labAdmin.getId(), labGroupPI, grp.getId(), true);
    assertAdminRead(authorisedAdmin, true, newuserdoc, otherSdoc);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(4);

    // lad admin can't view all in a collaboration group.
    final User otherGrpPi = createAndSaveAPi();
    initialiseContentWithEmptyContent(otherGrpPi);
    Group otherGroup = createGroup(getRandomAlphabeticString("other"), otherGrpPi);
    addUsersToGroup(otherGrpPi, otherGroup);
    logoutAndLoginAs(otherGrpPi);
    final Group collabGrp = createCollabGroupBetweenGroups(otherGroup, grp);
    grpMgr.addUserToGroup(labAdmin.getUsername(), grp.getId(), RoleInGroup.RS_LAB_ADMIN);
    Long labAdminId = labAdmin.getId();
    Long collabGroupId = collabGrp.getId();
    assertThrows(
        UnsupportedOperationException.class,
        () -> grpMgr.authorizeLabAdminToViewAll(labAdminId, otherGrpPi, collabGroupId, true));

    // and delete the labgroup - perms should be removed
    User sysadmin = logoutAndLoginAsSysAdmin();
    grpMgr.removeGroup(grp.getId(), sysadmin);

    assertAdminRead(authorisedAdmin, false, newuserdoc, otherSdoc);
    assertThat(userDao.getViewableUsersByRole(labAdmin)).hasSize(1);
  }

  // RSPAC-1113
  @Test
  public void groupAdminCanSeeUserFolderAfterRemovingUserFromOneOfTwoGroups() {

    /* set up pi, lab admin and member */
    User pi = createAndSaveUserIfNotExists("pi", Constants.PI_ROLE);
    User labAdmin = createAndSaveUserIfNotExists("labAdmin");
    User member = createAndSaveUserIfNotExists("member");
    initialiseContentWithEmptyContent(pi, labAdmin, member);

    /* set up two groups */
    Group group = new Group("unique1", pi);
    group = grpMgr.saveGroup(group, pi);
    addUsersToGroup(pi, group, labAdmin, member);
    logoutAndLoginAs(pi);
    grpMgr.setRoleForUser(group.getId(), labAdmin.getId(), RoleInGroup.RS_LAB_ADMIN.name(), pi);
    logoutAndLoginAs(pi);
    grpMgr.authorizeLabAdminToViewAll(labAdmin.getId(), pi, group.getId(), true);

    Group group2 = new Group("unique2", pi);
    group2 = grpMgr.saveGroup(group2, pi);
    addUsersToGroup(pi, group2, labAdmin, member);
    logoutAndLoginAs(pi);
    grpMgr.setRoleForUser(group2.getId(), labAdmin.getId(), RoleInGroup.RS_LAB_ADMIN.name(), pi);

    grpMgr.authorizeLabAdminToViewAll(labAdmin.getId(), pi, group2.getId(), true);

    /* pi and lab admin can see both groups and member's folder */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(4);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(3);
    /* member can see both groups */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(member))).hasSize(2);

    /* remove user from one of the groups */
    grpMgr.removeUserFromGroup(member.getUsername(), group.getId(), pi);
    /* pi and lab admin can still see member's folder */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(4);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(3);
    /* member can see only one group */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(member))).hasSize(1);

    /* remove user from second group */
    grpMgr.removeUserFromGroup(member.getUsername(), group2.getId(), pi);
    /* pi and lab admin can no longer see member's folder */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(pi))).hasSize(3);
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(labAdmin))).hasSize(2);
    /* member can't see any group folder */
    assertThat(folderDao.getChildren(folderDao.getLabGroupFolderForUser(member))).isEmpty();
  }

  @Test
  public void testPiCanEditAll() {
    // Let's enable this functionality
    User sysadmin = logoutAndLoginAsSysAdmin();
    systemPropertyManager.save(
        Preference.PI_CAN_EDIT_ALL_WORK_IN_LABGROUP,
        HierarchicalPermission.ALLOWED.name(),
        sysadmin);

    // Setup group with 4 members and some docs
    User labGroupPI = createAndSaveAPi();
    final User labAdmin = createAndSaveRandomUser();
    final User user = createAndSaveRandomUser();
    final User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(labGroupPI, labAdmin, user, other);
    Group grp = createGroup(getRandomAlphabeticString("grp"), labGroupPI);
    grpMgr.addMembersToGroup(
        grp.getId(),
        Arrays.asList(new User[] {labGroupPI, labAdmin, user, other}),
        labGroupPI.getUsername(),
        labAdmin.getUsername(),
        labGroupPI);
    grpMgr.createSharedCommunalGroupFolders(grp.getId(), labGroupPI.getUsername());

    logoutAndLoginAs(user);
    StructuredDocument userSdoc = createBasicDocumentInRootFolderWithText(user, "any");

    logoutAndLoginAs(other);
    StructuredDocument otherSdoc = createBasicDocumentInRootFolderWithText(other, "any");

    // Verify that PI cannot edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, false, userSdoc, otherSdoc);

    // Enable PI can edit all for this PI
    grpMgr.authorizePIToEditAll(grp.getId(), labGroupPI, true);

    // Verify that PI can edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, true, userSdoc, otherSdoc);

    // Disable PI can edit all for this PI
    grpMgr.authorizePIToEditAll(grp.getId(), labGroupPI, false);

    // Verify that PI cannot edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, false, userSdoc, otherSdoc);
  }

  @Test
  public void testPiCanEditAllRevokeBySysadmin() {
    // Let's enable this functionality
    User sysadmin = logoutAndLoginAsSysAdmin();
    systemPropertyManager.save(
        Preference.PI_CAN_EDIT_ALL_WORK_IN_LABGROUP,
        HierarchicalPermission.ALLOWED.name(),
        sysadmin);

    // Setup group with 4 members and some docs
    final User labGroupPI = createAndSaveAPi();
    final User labAdmin = createAndSaveRandomUser();
    final User user = createAndSaveRandomUser();
    final User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(labGroupPI, labAdmin, user, other);
    final Group grp = createGroup(getRandomAlphabeticString("grp"), labGroupPI);
    grpMgr.addMembersToGroup(
        grp.getId(),
        toList(labGroupPI, labAdmin, user, other),
        labGroupPI.getUsername(),
        labAdmin.getUsername(),
        labGroupPI);
    grpMgr.createSharedCommunalGroupFolders(grp.getId(), labGroupPI.getUsername());

    logoutAndLoginAs(user);
    StructuredDocument userSdoc = createBasicDocumentInRootFolderWithText(user, "any");

    logoutAndLoginAs(other);
    StructuredDocument otherSdoc = createBasicDocumentInRootFolderWithText(other, "any");

    // Enable PI can edit all for this PI
    grpMgr.authorizePIToEditAll(grp.getId(), labGroupPI, true);

    // Verify that PI can edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, true, userSdoc, otherSdoc);

    // Let's disable this functionality
    logoutAndLoginAsSysAdmin();
    systemPropertyManager.save(
        Preference.PI_CAN_EDIT_ALL_WORK_IN_LABGROUP,
        HierarchicalPermission.DENIED.name(),
        sysadmin);

    // Verify that PI cannot edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, false, userSdoc, otherSdoc);
  }

  @Test
  public void testPiCanEditAllRevokeByCommunityAdmin() {
    // Let's enable this functionality
    User sysadmin = logoutAndLoginAsSysAdmin();
    systemPropertyManager.save(
        Preference.PI_CAN_EDIT_ALL_WORK_IN_LABGROUP,
        HierarchicalPermission.ALLOWED.name(),
        sysadmin);

    // Setup group with 4 members and some docs
    final User labGroupPI = createAndSaveAPi();
    final User labAdmin = createAndSaveRandomUser();
    final User user = createAndSaveRandomUser();
    final User other = createAndSaveRandomUser();
    final User admin = createAndSaveAdminUser();
    initialiseContentWithEmptyContent(labGroupPI, labAdmin, user, other);
    final Group grp = createGroup(getRandomAlphabeticString("grp"), labGroupPI);
    grpMgr.addMembersToGroup(
        grp.getId(),
        Arrays.asList(new User[] {labGroupPI, labAdmin, user, other}),
        labGroupPI.getUsername(),
        labAdmin.getUsername(),
        labGroupPI);
    grpMgr.createSharedCommunalGroupFolders(grp.getId(), labGroupPI.getUsername());

    logoutAndLoginAs(admin);
    Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("community"));
    community = communityMgr.addGroupToCommunity(grp.getId(), community.getId(), admin);
    saveSystemPropertyValue(
        Preference.PI_CAN_EDIT_ALL_WORK_IN_LABGROUP,
        HierarchicalPermission.ALLOWED,
        community,
        admin);

    logoutAndLoginAs(user);
    StructuredDocument userSdoc = createBasicDocumentInRootFolderWithText(user, "any");

    logoutAndLoginAs(other);
    StructuredDocument otherSdoc = createBasicDocumentInRootFolderWithText(other, "any");

    // Enable PI can edit all for this PI
    grpMgr.authorizePIToEditAll(grp.getId(), labGroupPI, true);

    // Verify that PI can edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, true, userSdoc, otherSdoc);

    // Let's disable this functionality on community level
    logoutAndLoginAs(admin);
    saveSystemPropertyValue(
        Preference.PI_CAN_EDIT_ALL_WORK_IN_LABGROUP,
        HierarchicalPermission.DENIED,
        community,
        admin);

    // Verify that PI cannot edit the documents
    assertAdminRead(labGroupPI, true, userSdoc, otherSdoc);
    assertUserCanEdit(labGroupPI, false, userSdoc, otherSdoc);
  }

  private void assertAdminRead(User authorisedAdmin, boolean canRead, BaseRecord... docs) {
    authorisedAdmin = userDao.get(authorisedAdmin.getId()); // refresh perms
    logoutAndLoginAs(authorisedAdmin);
    permissionUtils.refreshCache();

    // no docs should be visible
    for (BaseRecord doc : docs) {
      assertEquals(canRead, permissionUtils.isPermitted(doc, PermissionType.READ, authorisedAdmin));
    }
  }

  private void assertUserCanEdit(User user, boolean canWrite, BaseRecord... docs) {
    permissionUtils.refreshCache();
    user = userDao.get(user.getId()); // refresh perms
    logoutAndLoginAs(user);
    permissionUtils.refreshCache();

    for (BaseRecord doc : docs) {
      assertEquals(canWrite, permissionUtils.isPermitted(doc, PermissionType.WRITE, user));
    }
  }

  private void assertLabAdminCantAuthoriseLabAdmin(final User labadmin, final Group grp)
      throws Exception {
    Long labAdminId = labadmin.getId();
    Long groupId = grp.getId();
    assertThrows(
        AuthorizationException.class,
        () -> grpMgr.authorizeLabAdminToViewAll(labAdminId, labadmin, groupId, true));
  }

  private void assertUserCantAuthoriseLabAdmin(
      final User labadmin, final User user, final Group grp) throws Exception {
    Long labAdminId = labadmin.getId();
    Long groupId = grp.getId();
    assertThrows(
        AuthorizationException.class,
        () -> grpMgr.authorizeLabAdminToViewAll(labAdminId, user, groupId, true));
  }

  private void saveSystemPropertyValue(
      Preference preference, HierarchicalPermission permission, Community community, User admin) {
    SystemPropertyValue systemPropertyValue =
        systemPropertyManager.findByNameAndCommunity(preference.name(), community.getId());

    if (systemPropertyValue == null) {
      SystemProperty systemProperty = systemPropertyManager.findByName(preference).getProperty();
      systemPropertyValue =
          new SystemPropertyValue(systemProperty, permission.toString(), community);
    } else {
      systemPropertyValue.setValue(permission.toString());
    }
    systemPropertyManager.save(systemPropertyValue, admin);
  }

  @Test
  public void testSetNewPiValidation() throws Exception {
    TestGroup testgroup = createTestGroup(2);
    Group grp = testgroup.getGroup();
    User toMakePi = testgroup.getUserByPrefix("u1");
    User sysadmin = logoutAndLoginAsSysAdmin();

    Long groupId = grp.getId();
    Long newPiId = toMakePi.getId();
    assertThrows(IllegalArgumentException.class, () -> grpMgr.setNewPi(groupId, newPiId, sysadmin));

    // must be in group
    User piOutWithGroup = createAndSaveAPi();
    Long outsidePiId = piOutWithGroup.getId();
    assertThrows(
        IllegalArgumentException.class, () -> grpMgr.setNewPi(groupId, outsidePiId, sysadmin));

    // new PI can't be the current PI user
    assertThrows(IllegalArgumentException.class, () -> grpMgr.setNewPi(groupId, newPiId, sysadmin));
    // collab group rejected. this use case is only for LabGroups
    TestGroup tg2 = createTestGroup(1);
    logoutAndLoginAs(tg2.getPi());
    Group collabGroup = createCollabGroupBetweenGroups(tg2.getGroup(), grp);
    logoutAndLoginAsSysAdmin();
    Long collabGroupId = collabGroup.getId();
    Long collabMemberId = tg2.getUserByPrefix("u1").getId();
    assertThrows(
        IllegalArgumentException.class,
        () -> grpMgr.setNewPi(collabGroupId, collabMemberId, sysadmin));
    // TODO new pi has group permissions; old pi has lost them
    // should oonly be able to set RIG pi if user has global PI role
  }

  @Test
  public void sysadminPromotionToPiSetsPiRoleInCollabGroup() {
    TestGroup tg1 = createTestGroup(1);
    TestGroup tg2 = createTestGroup(0);
    logoutAndLoginAs(tg1.getPi());
    Group collab = createCollabGroupBetweenGroups(tg1.getGroup(), tg2.getGroup());
    User toPromote = tg1.u1();
    grpMgr.addUserToGroup(toPromote.getUsername(), collab.getId(), RoleInGroup.DEFAULT);

    User sysadmin = logoutAndLoginAsSysAdmin();
    grpMgr.promoteUserToPi(userMgr.get(toPromote.getId()), sysadmin);

    assertEquals(
        RoleInGroup.PI,
        grpMgr.getGroup(collab.getId()).getUserGroupForUser(toPromote).getRoleInGroup());
  }

  @Test
  public void testIsRecordPartOfGroup() throws Exception {
    User pi1 = createAndSaveAPi();
    initialiseContentWithEmptyContent(pi1);
    Group projectGroup = createGroupForUsers(pi1, pi1.getUsername(), "", pi1);

    Folder rootSharedFolder = folderMgr.getFolder(projectGroup.getCommunalGroupFolderId(), pi1);
    StructuredDocument docPartOfProject =
        createBasicDocumentInRootFolderWithText(pi1, "any text in project");
    sharingHandler.shareIntoSharedFolderOrNotebook(
        pi1, rootSharedFolder, docPartOfProject.getId(), null);
    StructuredDocument docNotPartOfProject =
        createBasicDocumentInRootFolderWithText(pi1, "any text in root");

    Assertions.assertTrue(
        grpMgr.isRecordPartOfGroup(pi1, docPartOfProject.getId(), projectGroup.getId()));
    Assertions.assertFalse(
        grpMgr.isRecordPartOfGroup(pi1, docNotPartOfProject.getId(), projectGroup.getId()));
  }

  @Test
  public void testGetGroupInfoById() {
    // create and save a group created by piUser
    // and set user1 as member of a group
    User userMember = TestFactory.createAnyUser(getRandomAlphabeticString("u1"));
    userMgr.save(userMember);
    User userPi = TestFactory.createAnyUserWithRole(getRandomAlphabeticString("pi"), PI_ROLE);
    userPi.setRole(SYSADMIN_ROLE);
    userPi.setRoles(Set.of(roleManager.getRole(SYSADMIN_ROLE)));
    userMgr.save(userPi);

    Group group = new Group(getRandomAlphabeticString("unique"), userPi);

    group.addMember(userMember, RoleInGroup.DEFAULT);
    assertTrue(userMember.hasGroup(group));
    assertTrue(group.hasMember(userMember));
    grpMgr.saveGroup(group, userMember);

    group = grpMgr.getGroup(group.getId());
    assertNotNull(group.getId());
    // verify that the group is returned for user 1 being a member of the group
    logoutAndLoginAs(userMember);
    assertThat(grpMgr.getGroupInfoById(group.getId())).isPresent();

    // verify that the group is returned for piUser as if he is not member of the group
    logoutAndLoginAs(userPi);
    assertThat(grpMgr.getGroupInfoById(group.getId())).isPresent();

    /// create and save another user (not being member of the group)
    // then verify user2 has no groups
    User userNotMember = TestFactory.createAnyUser(getRandomAlphabeticString("u2"));
    userMgr.save(userNotMember);
    logoutAndLoginAs(userNotMember);
    assertThat(grpMgr.getGroupInfoById(group.getId())).isNotPresent();

    // create and save a sysadmin user (not being part of the group)
    // then verify the group is returned
    User userSysadmin =
        TestFactory.createAnyUserWithRole(getRandomAlphabeticString("sysadmin"), SYSADMIN_ROLE);
    userSysadmin.setRole(SYSADMIN_ROLE);
    userSysadmin.setRoles(Set.of(roleManager.getRole(SYSADMIN_ROLE)));
    userMgr.save(userSysadmin);
    logoutAndLoginAs(userSysadmin);
    assertThat(grpMgr.getGroupInfoById(group.getId())).isPresent();
  }
}
