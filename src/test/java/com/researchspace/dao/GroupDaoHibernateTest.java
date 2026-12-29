package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.dtos.GroupSearchCriteria;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.views.GroupListResult;
import com.researchspace.model.views.UserView;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class GroupDaoHibernateTest extends SpringTransactionalTest {
  @Autowired GroupDao grpDao;
  @Autowired UserGroupDao ugDao;
  PaginationCriteria<Group> pgCrit;

  @BeforeEach
  public void setUp() throws Exception {
    pgCrit = PaginationCriteria.createDefaultForClass(Group.class);
  }

  @Test
  public void testFindGroupByUname() {
    User u1 = createAndSaveUserIfNotExists("u2", Constants.PI_ROLE);
    String uniqueName = getRandomAlphabeticString("grp");
    assertNull(grpdao.getByUniqueName(uniqueName));
    Group g = new Group(uniqueName, u1);
    g.setGroupType(GroupType.COLLABORATION_GROUP);
    g.addMember(u1, RoleInGroup.PI);
    grpDao.save(g);
    assertNotNull(grpdao.getByUniqueName(uniqueName));
    assertThat(ugDao.findByUserId(u1.getId())).hasSize(1);
  }

  @Test
  public void listIdsAndDisplayNamesFiltersByCommunity() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    Group inCommunity1 = createGroup(getRandomAlphabeticString("in1"), pi);
    Group inCommunity2 = createGroup(getRandomAlphabeticString("in2"), pi);
    Group outside = createGroup(getRandomAlphabeticString("out"), pi);
    User communityAdmin = createAndSaveAdminUser();
    Community comm = new Community();
    comm.setUniqueName(getRandomAlphabeticString("comm"));
    comm.setDisplayName(comm.getUniqueName());
    comm.addAdmin(communityAdmin);
    comm = communityMgr.save(comm);
    User sysadmin = logoutAndLoginAsSysAdmin();
    communityMgr.addGroupToCommunity(inCommunity1.getId(), comm.getId(), sysadmin);
    communityMgr.addGroupToCommunity(inCommunity2.getId(), comm.getId(), sysadmin);
    pgCrit.setGetAllResults();

    List<GroupListResult> filtered = grpDao.listIdsAndDisplayNames(pgCrit, communityAdmin.getId());
    assertThat(filtered)
        .extracting(GroupListResult::getId)
        .containsExactly(inCommunity2.getId(), inCommunity1.getId());
    assertThat(filtered)
        .extracting(GroupListResult::getDisplayName)
        .containsExactly(inCommunity2.getDisplayName(), inCommunity1.getDisplayName());
    assertThat(grpDao.listIdsAndDisplayNames(pgCrit, null))
        .extracting(GroupListResult::getId)
        .contains(inCommunity1.getId(), inCommunity2.getId(), outside.getId());
    assertThat(grpDao.listIdsAndDisplayNames(pgCrit, createAndSaveAdminUser().getId())).isEmpty();
  }

  @Test
  public void listIdsAndDisplayNamesIsEmptyWhenSearchTermsCannotBeParsed() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    createGroup(getRandomAlphabeticString("grp"), pi);
    pgCrit.setGetAllResults();
    pgCrit.setSearchCriteria(
        new GroupSearchCriteria() {
          @Override
          public Map<String, Object> getSearchTermField2Values() throws IllegalAccessException {
            throw new IllegalAccessException("unparseable");
          }
        });

    assertThat(grpDao.list(pgCrit).getResults()).isEmpty();
    assertThat(grpDao.listIdsAndDisplayNames(pgCrit, null)).isEmpty();
  }

  @Test
  public void testGetByCommunitiresAlsoReturnsGroupsWithNoCommunity() {
    User u1 = createAndSaveUserIfNotExists("u2", Constants.PI_ROLE);
    Group g = new Group("uiwfiwf", u1);
    g.setGroupType(GroupType.COLLABORATION_GROUP);

    grpDao.save(g);

    Group g2 = grpdao.getGroupWithCommunities(g.getId());
    assertNotNull(g2);
  }

  @Test
  public void testListByFilter() throws IllegalAddChildOperation, InterruptedException {
    GroupSearchCriteria filter = new GroupSearchCriteria();
    pgCrit.setSearchCriteria(filter);
    // a blank sort key means the display-name default, so pin the direction for the assertions
    pgCrit.setSortOrder(SortOrder.ASC);
    assertEquals(0, grpDao.list(pgCrit).getTotalHits().intValue());
    User u1 = createAndSaveUserIfNotExists("u1", Constants.PI_ROLE);
    User u2 = createAndSaveUserIfNotExists("u2", Constants.PI_ROLE);

    Group grp = createGroup("group", u1);
    Group grp2 = createGroup("group2", u2);
    Group collabGroup = createGroup("collab1", u1);
    collabGroup.setGroupType(GroupType.COLLABORATION_GROUP);
    collabGroup.setDisplayName("collabDisplay");
    grpDao.save(collabGroup);

    filter.setUniqueName("group");
    assertEquals(2, grpDao.list(pgCrit).getTotalHits().intValue());
    assertEquals(grp, grpDao.list(pgCrit).getResults().get(0));

    // reset, should get all groups
    filter.reset();
    assertEquals(3, grpDao.list(pgCrit).getTotalHits().intValue());

    // filter by group type:
    filter.reset();
    filter.setGroupType(GroupType.COLLABORATION_GROUP);
    assertEquals(1, grpDao.list(pgCrit).getTotalHits().intValue());
    assertEquals(collabGroup, grpDao.list(pgCrit).getResults().get(0));

    // filter by display name partial
    filter.reset();
    filter.setDisplayName("labDis");
    pgCrit.setSearchCriteria(filter);
    assertEquals(1, grpDao.list(pgCrit).getTotalHits().intValue());
    assertEquals(collabGroup, grpDao.list(pgCrit).getResults().get(0));

    // reset, check order by owner's last name
    filter.reset();
    u1.setLastName("Adams");
    u2.setLastName("Brown");
    userDao.save(u1);
    userDao.save(u2);
    pgCrit.setOrderBy("owner");
    pgCrit.setSortOrder(SortOrder.DESC);
    assertEquals(u2, grpDao.list(pgCrit).getFirstResult().getOwner());
    pgCrit.setSortOrder(SortOrder.ASC);
    assertEquals(u1, grpDao.list(pgCrit).getFirstResult().getOwner());

    // check pagination
    for (int i = 0; i < 12; i++) {
      createGroup(getRandomAlphabeticString("grp") + i, u1);
      Thread.sleep(1);
    }
    filter.reset();
    filter.setGroupType(GroupType.LAB_GROUP);
    filter.setLoadCommunity(true);
    pgCrit.setResultsPerPage(10);
    ISearchResults<Group> grps = grpDao.list(pgCrit);

    assertThat(grps.getResults()).hasSize(10);

    Group grpX = grpDao.getGroupWithCommunities(grp.getId());
    // tests query syntax; avoidance of lazyloading needs truemulti-transaction test
    assertNotNull(grpX.getCommunity().getDisplayName());
  }

  @Test
  public void testGetByIdList() throws IllegalAddChildOperation {
    User u1 = createAndSaveUserIfNotExists("u1", Constants.PI_ROLE);
    User u2 = createAndSaveUserIfNotExists("u2", Constants.PI_ROLE);

    Group grp = createGroup("group", u1);
    Group grp2 = createGroup("group2", u2);
    List<Group> results = grpDao.getGroups(Arrays.asList(new Long[] {grp2.getId(), grp.getId()}));
    assertThat(results).hasSize(2);
  }

  @Test
  public void testFindGroup() throws IllegalAddChildOperation {
    User u1 = createAndSaveUserIfNotExists("u1", Constants.PI_ROLE);
    User u2 = createAndSaveUserIfNotExists("u2");
    User u3 = createAndSaveUserIfNotExists("u3", Constants.PI_ROLE);
    User u4 = createAndSaveUserIfNotExists("u4");
    User u5 = createAndSaveUserIfNotExists("u5", Constants.PI_ROLE);
    User u6 = createAndSaveUserIfNotExists("u6");

    initialiseContentWithEmptyContent(u1);
    initialiseContentWithEmptyContent(u2);
    initialiseContentWithEmptyContent(u3);
    initialiseContentWithEmptyContent(u4);
    initialiseContentWithEmptyContent(u5);
    initialiseContentWithEmptyContent(u6);

    Group lg1 = createGroup("lg1", u1);
    addUsersToGroup(u1, lg1, u2);
    Group lg2 = createGroup("lg2", u3);
    addUsersToGroup(u3, lg2, u4);
    addUsersToGroup(u3, lg2, u2);
    Group unrelatedLabGroup = createGroup("unrelated", u5);
    addUsersToGroup(u5, unrelatedLabGroup, u6);

    Group cg1 = createGroup("cg1", u1);
    cg1.setGroupType(GroupType.COLLABORATION_GROUP);
    cg1.addMember(u1, RoleInGroup.PI);
    cg1.addMember(u3, RoleInGroup.PI);
    grpDao.save(cg1);

    // flushDatabaseState();
    // so cg has 2 members; u2 and u4 should be available to add
    // but not u5, who does not exist in a group.
    // u2 is in both lab groups but must appear only once.
    List<UserView> users = grpDao.getCandidateMembersOfCollabGroup(cg1.getId());
    assertThat(users).hasSize(2);
    // these are the two lab group members that aren't currently in the CG.
    assertTrue(userViewHasUser(u2, users));
    assertTrue(userViewHasUser(u4, users));
  }

  @Test
  public void testGetByCommunalGroupFolderId() throws IllegalAddChildOperation {
    User u1 = createAndSaveUserIfNotExists("u1", Constants.PI_ROLE);
    User u2 = createAndSaveUserIfNotExists("u2", Constants.USER_ROLE);

    Group grp = createGroup("group", u1);
    grp.setCommunalGroupFolderId(new Random().nextLong());
    grp.addMember(u2, RoleInGroup.DEFAULT);
    grp = grpDao.save(grp);
    Long communalFolderId = grp.getCommunalGroupFolderId();

    Group result = grpDao.getByCommunalGroupFolderId(communalFolderId);
    assertEquals(grp, result);
  }

  @Test
  public void groupMembershipsLoadInFreshSession() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User member = createAndSaveUserIfNotExists(getRandomAlphabeticString("member"));
    Group grp = createGroup(getRandomAlphabeticString("grp"), pi);
    grp.addMember(pi, RoleInGroup.PI);
    grp.addMember(member, RoleInGroup.DEFAULT);
    grpDao.save(grp);
    flushDatabaseState();
    clearSessionAndEvictAll();

    Group reloaded = grpDao.get(grp.getId());

    assertThat(reloaded.getMembers())
        .extracting(User::getUsername)
        .containsExactlyInAnyOrder(pi.getUsername(), member.getUsername());
  }

  @Test
  public void membershipGroupIsLoadedWithTheMembership() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    Group grp = createGroup(getRandomAlphabeticString("grp"), pi);
    grp.addMember(pi, RoleInGroup.PI);
    grpDao.save(grp);
    Long membershipId = grp.getUserGroups().iterator().next().getId();
    flushDatabaseState();
    clearSessionAndEvictAll();

    UserGroup membership = ugDao.get(membershipId);

    assertTrue(Hibernate.isInitialized(membership.getGroup()));
  }

  @Test
  public void membershipsFoundByUserIdInFreshSession() {
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User pi2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User member = createAndSaveUserIfNotExists(getRandomAlphabeticString("member"));
    User g1Only = createAndSaveUserIfNotExists(getRandomAlphabeticString("g1only"));
    Group g1 = createGroup(getRandomAlphabeticString("grp"), pi1);
    g1.addMember(pi1, RoleInGroup.PI);
    g1.addMember(member, RoleInGroup.DEFAULT);
    g1.addMember(g1Only, RoleInGroup.DEFAULT);
    grpDao.save(g1);
    Group g2 = createGroup(getRandomAlphabeticString("grp"), pi2);
    g2.addMember(pi2, RoleInGroup.PI);
    g2.addMember(member, RoleInGroup.DEFAULT);
    grpDao.save(g2);
    flushDatabaseState();
    clearSessionAndEvictAll();

    List<UserGroup> twoGroups = ugDao.findByUserId(member.getId());
    clearSessionAndEvictAll();
    List<UserGroup> oneGroup = ugDao.findByUserId(g1Only.getId());

    assertThat(twoGroups)
        .extracting(ug -> ug.getGroup().getUniqueName())
        .containsExactlyInAnyOrder(g1.getUniqueName(), g2.getUniqueName());
    assertThat(oneGroup)
        .extracting(ug -> ug.getGroup().getUniqueName())
        .containsExactly(g1.getUniqueName());
    assertEquals(2L, ugDao.countByUserId(member.getId()));
    assertEquals(1L, ugDao.countByUserId(g1Only.getId()));
  }

  @Test
  public void storageAlertSentFlagIsSetReadAndCleared() {
    User pi = createAndSaveAPi();
    initialiseContentWithEmptyContent(pi);
    Group flagged = createGroup(getRandomAlphabeticString("flagged"), pi);
    Group untouched = createGroup(getRandomAlphabeticString("untouched"), pi);

    grpDao.setStorageAlertSent(Set.of(flagged.getId()), true);

    assertThat(grpDao.getStorageAlertSentGroupIds())
        .contains(flagged.getId())
        .doesNotContain(untouched.getId());

    grpDao.setStorageAlertSent(Set.of(flagged.getId()), false);

    assertThat(grpDao.getStorageAlertSentGroupIds()).doesNotContain(flagged.getId());
  }

  @Test
  public void savingAStaleGroupKeepsItsStorageAlertFlag() {
    User pi = createAndSaveAPi();
    initialiseContentWithEmptyContent(pi);
    Group loadedBeforeTheAlert = createGroup(getRandomAlphabeticString("stale"), pi);
    flushDatabaseState();

    grpDao.setStorageAlertSent(Set.of(loadedBeforeTheAlert.getId()), true);
    loadedBeforeTheAlert.setDisplayName(getRandomAlphabeticString("renamed"));
    grpDao.save(loadedBeforeTheAlert);
    flushDatabaseState();

    assertThat(grpDao.getStorageAlertSentGroupIds()).contains(loadedBeforeTheAlert.getId());
  }

  private boolean userViewHasUser(User user, List<UserView> users) {
    return users.stream()
        .filter(uv -> uv.getUniqueName().equals(user.getUsername()))
        .findFirst()
        .isPresent();
  }
}
