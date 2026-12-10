package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.researchspace.dao.CommunityDao;
import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.system.SystemProperty;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hibernate.stat.EntityStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/** The navigation-bar permission checks for a member of a large lab group. */
class SystemPropertyPermissionManagerQueriesTest extends SpringTransactionalTest {

  private static final Logger log =
      LoggerFactory.getLogger(SystemPropertyPermissionManagerQueriesTest.class);
  private static final int GROUP_SIZE = 50;

  @Autowired SystemPropertyPermissionManager permissionManager;
  @Autowired CommunityDao communityDao;
  @Autowired SystemPropertyDao systemPropertyDao;

  @BeforeEach
  @Override
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  void navigationChecksLoadNoUsersForAMemberOfALargeGroup() throws Exception {
    User admin = createAndSaveAdminUser();
    logoutAndLoginAs(admin);
    Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("c"));
    User pi = createAndSaveAPi();
    List<User> members = new ArrayList<>(List.of(pi));
    for (int i = 1; i < GROUP_SIZE; i++) {
      members.add(createAndSaveRandomUser());
    }
    User[] users = members.toArray(new User[0]);
    initialiseContentWithEmptyContent(users);
    Group group = createGroupForUsers(pi, pi.getUsername(), "", users);
    moveToCommunity(group, community);
    SystemProperty publicSharing =
        systemPropertyDao.findPropertyByPropertyName(
            SystemPropertyName.PUBLIC_SHARING.getPropertyName());
    systemPropertyDao.save(
        new SystemPropertyValue(
            publicSharing, HierarchicalPermission.DENIED_BY_DEFAULT.name(), community));
    User member = members.get(GROUP_SIZE - 1);

    AtomicBoolean publishingAllowed = new AtomicBoolean(true);
    EntityStatistics userStats =
        entityStatisticsFor(
            User.class,
            () -> {
              permissionManager.isPropertyAllowed(member, SystemPropertyName.INVENTORY_AVAILABLE);
              publishingAllowed.set(
                  permissionManager.isPropertyAllowed(member, SystemPropertyName.PUBLIC_SHARING));
            });
    Statistics stats = sessionFactory.getStatistics();
    log.info(
        "Navigation checks for a member of a {}-member group: {} statements, {} entities loaded,"
            + " {} users loaded",
        GROUP_SIZE,
        stats.getPrepareStatementCount(),
        stats.getEntityLoadCount(),
        userStats.getLoadCount());

    assertFalse(publishingAllowed.get());
    assertEquals(0, userStats.getLoadCount());
  }

  private void moveToCommunity(Group group, Community community) {
    Community defaultCommunity = communityDao.get(Community.DEFAULT_COMMUNITY_ID);
    defaultCommunity.removeLabGroup(group);
    communityDao.save(defaultCommunity);
    Community target = communityDao.get(community.getId());
    target.addLabGroup(group);
    communityDao.save(target);
  }
}
