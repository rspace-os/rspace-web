package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.stat.EntityStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The navigation-bar permission checks for a member of a large lab group. */
class SystemPropertyPermissionManagerQueriesTest extends SpringTransactionalTest {

  private static final int GROUP_SIZE = 50;

  /**
   * Two checks of four statements each: the system-wide value, its property, the user's community
   * ids and their values. Reading each of the two communities' values separately would need 10.
   */
  private static final long MAX_STATEMENTS = 8;

  @Autowired SystemPropertyPermissionManager permissionManager;
  @Autowired SystemPropertyDao systemPropertyDao;

  @BeforeEach
  @Override
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  void navigationChecksUseBoundedStatementsAndLoadNoUsersCommunitiesOrGroups() throws Exception {
    User admin = createAndSaveAdminUser();
    logoutAndLoginAs(admin);
    Community denying = createAndSaveCommunity(admin, getRandomAlphabeticString("d"));
    Community allowing = createAndSaveCommunity(admin, getRandomAlphabeticString("a"));
    User pi = createAndSaveAPi();
    List<User> members = new ArrayList<>(List.of(pi));
    for (int i = 1; i < GROUP_SIZE; i++) {
      members.add(createAndSaveRandomUser());
    }
    User[] users = members.toArray(new User[0]);
    initialiseContentWithEmptyContent(users);
    User member = members.get(GROUP_SIZE - 1);
    Group largeGroup = createGroupForUsers(pi, pi.getUsername(), "", users);
    Group smallGroup = createGroupForUsers(pi, pi.getUsername(), "", pi, member);
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(largeGroup.getId(), denying.getId(), admin);
    communityMgr.addGroupToCommunity(smallGroup.getId(), allowing.getId(), admin);

    String publicSharingName = SystemPropertyName.PUBLIC_SHARING.getPropertyName();
    SystemPropertyValue systemWide =
        systemPropertyDao.findByPropertyNameAndCommunity(publicSharingName, null);
    systemWide.setValue(HierarchicalPermission.ALLOWED.name());
    systemPropertyDao.save(systemWide);
    SystemProperty publicSharing = systemPropertyDao.findPropertyByPropertyName(publicSharingName);
    systemPropertyDao.save(
        new SystemPropertyValue(
            publicSharing, HierarchicalPermission.DENIED_BY_DEFAULT.name(), denying));
    systemPropertyDao.save(
        new SystemPropertyValue(publicSharing, HierarchicalPermission.ALLOWED.name(), allowing));

    AtomicBoolean publishingAllowed = new AtomicBoolean(true);
    AtomicLong statements = new AtomicLong();
    AtomicLong communityLoads = new AtomicLong();
    AtomicLong groupLoads = new AtomicLong();
    EntityStatistics userStats =
        entityStatisticsFor(
            User.class,
            () -> {
              permissionManager.isPropertyAllowed(member, SystemPropertyName.INVENTORY_AVAILABLE);
              publishingAllowed.set(
                  permissionManager.isPropertyAllowed(member, SystemPropertyName.PUBLIC_SHARING));
              Statistics stats = sessionFactory.getStatistics();
              statements.set(stats.getPrepareStatementCount());
              communityLoads.set(
                  stats.getEntityStatistics(Community.class.getName()).getLoadCount());
              groupLoads.set(stats.getEntityStatistics(Group.class.getName()).getLoadCount());
            });

    assertFalse(publishingAllowed.get());
    assertThat(statements.get()).isLessThanOrEqualTo(MAX_STATEMENTS);
    assertEquals(0, userStats.getLoadCount());
    assertEquals(0, communityLoads.get());
    assertEquals(0, groupLoads.get());
  }
}
