package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.transaction.support.TransactionTemplate;

/** RSDEV-1400: one membership, and one set of group folder links, per group and user. */
class GroupMembershipIT extends RealTransactionSpringTestBase {

  private static final int THREADS = 4;

  private @Autowired IGroupCreationStrategy groupCreationStrategy;

  private JdbcTemplate jdbc;
  private User pi;
  private User user;
  private Group group;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    jdbc = new JdbcTemplate(dataSource);
    pi = createAndSaveUser(getRandomAlphabeticString("gmPi"), Constants.PI_ROLE);
    user = createAndSaveUser(getRandomAlphabeticString("gmUser"));
    initUsers(pi, user);
    group = createGroupForPiAndUsers(pi, new User[] {pi});
    assertNotNull(group.getCommunalGroupFolderId());
    assertNotNull(group.getSharedSnippetGroupFolderId());
  }

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  void concurrentAddsCreateOneMembership() throws Exception {
    // with snapshot isolation the waiting adds fail (error 1020) instead of seeing the first one
    List<String> snapshotIsolation =
        jdbc.query(
            "SHOW VARIABLES LIKE 'innodb_snapshot_isolation'", (rs, i) -> rs.getString("Value"));
    assertTrue(
        snapshotIsolation.isEmpty() || "OFF".equalsIgnoreCase(snapshotIsolation.get(0)),
        "this test needs innodb_snapshot_isolation=0, as CI and the dev stack configure");

    Long groupId = group.getId();
    CyclicBarrier allHaveReadTheGroup = new CyclicBarrier(THREADS);
    ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    List<Future<?>> adds = new ArrayList<>();
    try {
      for (int i = 0; i < THREADS; i++) {
        adds.add(
            pool.submit(
                () ->
                    new TransactionTemplate(getTxMger())
                        .executeWithoutResult(
                            tx -> {
                              // each add has seen "not a member" before any of them adds
                              assertFalse(grpMgr.getGroup(groupId).hasMember(user));
                              awaitBarrier(allHaveReadTheGroup);
                              Group added =
                                  grpMgr.addUserToGroup(
                                      user.getUsername(), groupId, RoleInGroup.DEFAULT);
                              // later steps in the same transaction see the membership
                              assertTrue(added.hasMember(user), "returned group has the user");
                              assertTrue(
                                  userMgr.getUserByUsername(user.getUsername()).hasGroup(added),
                                  "user has the group");
                            })));
      }
      List<Throwable> failures = new ArrayList<>();
      for (Future<?> add : adds) {
        try {
          add.get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
          failures.add(e);
        }
      }

      assertEquals(1, membershipRows(), "membership rows");
      assertEquals(
          1, liveLinks(group.getCommunalGroupFolderId()), "links to the group shared folder");
      assertEquals(
          1, liveLinks(group.getSharedSnippetGroupFolderId()), "links to the shared snippets");
      assertEquals(
          1,
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM GroupMembershipEvent"
                  + " WHERE group_id = ? AND user_id = ? AND groupEventType = 'JOIN'",
              Integer.class,
              groupId,
              user.getId()),
          "join events");
      assertTrue(failures.isEmpty(), () -> "adds failed: " + failures);
    } finally {
      pool.shutdownNow();
    }

    User sysadmin = logoutAndLoginAsSysAdmin();
    doInTransaction(() -> grpMgr.removeUserFromGroup(user.getUsername(), groupId, sysadmin));
    assertEquals(0, membershipRows(), "a single removal removes the membership");
    assertEquals(0, liveLinks(group.getCommunalGroupFolderId()));
  }

  @Test
  void concurrentAddsToDifferentGroupsInOneIndexGapBothCommit() throws Exception {
    // keys (groupA, newUser) and (groupB, oldUser) fall in one gap of uk_UserGroup_group_user:
    // between (groupA, piA) and (groupB, piB)
    User oldUser = createAndSaveUser(getRandomAlphabeticString("gmOld"));
    User piA = createAndSaveUser(getRandomAlphabeticString("gmPiA"), Constants.PI_ROLE);
    initUsers(oldUser, piA);
    Group groupA = createGroupForPiAndUsers(piA, new User[] {piA});
    User piB = createAndSaveUser(getRandomAlphabeticString("gmPiB"), Constants.PI_ROLE);
    initUsers(piB);
    Group groupB = createGroupForPiAndUsers(piB, new User[] {piB});
    User newUser = createAndSaveUser(getRandomAlphabeticString("gmNew"));
    initUsers(newUser);

    ExecutorService pool = Executors.newFixedThreadPool(2);
    List<Future<?>> adds = new ArrayList<>();
    try {
      // the latch: a gap lock that holds both inserts back until both adds have read the gap
      try (Connection gate = dataSource.getConnection()) {
        gate.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        gate.setAutoCommit(false);
        try (PreparedStatement lockGap =
            gate.prepareStatement(
                "SELECT id FROM UserGroup WHERE group_id = ? AND user_id = ? FOR UPDATE")) {
          lockGap.setLong(1, groupA.getId());
          lockGap.setLong(2, newUser.getId());
          lockGap.executeQuery().close();
        }
        for (Object[] job : new Object[][] {{groupA, newUser}, {groupB, oldUser}}) {
          Long groupId = ((Group) job[0]).getId();
          String username = ((User) job[1]).getUsername();
          adds.add(
              pool.submit(
                  () ->
                      new TransactionTemplate(getTxMger())
                          .executeWithoutResult(
                              tx ->
                                  grpMgr.addUserToGroup(username, groupId, RoleInGroup.DEFAULT))));
        }
        awaitBlockedMembershipInserts(2, adds);
        gate.rollback();
      }
      List<Throwable> failures = new ArrayList<>();
      for (Future<?> add : adds) {
        try {
          add.get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
          failures.add(e);
        }
      }
      assertTrue(failures.isEmpty(), () -> "adds failed: " + failures);
    } finally {
      pool.shutdownNow();
    }
    assertEquals(1, membershipRows(groupA, newUser));
    assertEquals(1, membershipRows(groupB, oldUser));
  }

  /** Waits until the given number of membership inserts wait on a lock, or an add has finished. */
  private void awaitBlockedMembershipInserts(int expected, List<Future<?>> adds)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline && adds.stream().noneMatch(Future::isDone)) {
      // all test connections share one database user, so its own threads are visible
      Integer blocked =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM information_schema.PROCESSLIST"
                  + " WHERE LOWER(INFO) LIKE 'insert into usergroup%'",
              Integer.class);
      if (blocked >= expected) {
        return;
      }
      Thread.sleep(50);
    }
    assertTrue(
        adds.stream().anyMatch(Future::isDone), "the adds never reached the membership insert");
  }

  @Test
  void removeThenReAddInOneTransactionKeepsOneRow() throws Exception {
    doInTransaction(
        () -> grpMgr.addUserToGroup(user.getUsername(), group.getId(), RoleInGroup.DEFAULT));
    assertEquals(1, membershipRows());
    User sysadmin = logoutAndLoginAsSysAdmin();

    doInTransaction(
        () -> {
          grpMgr.removeUserFromGroup(user.getUsername(), group.getId(), sysadmin);
          grpMgr.addUserToGroup(user.getUsername(), group.getId(), RoleInGroup.DEFAULT);
        });

    assertEquals(1, membershipRows());
    assertEquals(1, liveLinks(group.getCommunalGroupFolderId()));
  }

  @Test
  void addingToAMissingGroupThrowsNotFound() {
    String username = user.getUsername();
    assertThrows(
        ObjectRetrievalFailureException.class,
        () -> grpMgr.addUserToGroup(username, Long.MAX_VALUE, RoleInGroup.DEFAULT));
  }

  @Test
  void groupCreationWithRepeatedMembersCreatesOneRowEach() throws Exception {
    User member = createAndSaveUser(getRandomAlphabeticString("gmMember"));
    initUsers(member);

    // the PI is in the members map and is also added as PI
    Group fromMap =
        doInTransaction(
            () ->
                groupCreationStrategy.createAndSaveGroup(
                    "rsdev1400",
                    pi,
                    pi,
                    GroupType.LAB_GROUP,
                    Map.of(pi, RoleInGroup.DEFAULT, member, RoleInGroup.DEFAULT)));
    assertMembers(fromMap, 2);

    // a member listed twice
    Group newGroup = new Group("rsdev1400b", pi);
    newGroup.setDisplayName("rsdev1400b");
    newGroup.setGroupType(GroupType.LAB_GROUP);
    newGroup.setPis(pi.getUsername());
    Group fromList =
        doInTransaction(
            () -> groupCreationStrategy.saveNewGroup(newGroup, pi, List.of(pi, member, member)));
    assertMembers(fromList, 2);
  }

  private void assertMembers(Group grp, int expected) {
    assertEquals(
        expected,
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM UserGroup WHERE group_id = ?", Integer.class, grp.getId()));
    assertEquals(
        expected,
        jdbc.queryForObject(
            "SELECT COUNT(DISTINCT user_id) FROM UserGroup WHERE group_id = ?",
            Integer.class,
            grp.getId()));
  }

  private int membershipRows() {
    return membershipRows(group, user);
  }

  private int membershipRows(Group grp, User member) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM UserGroup WHERE group_id = ? AND user_id = ?",
        Integer.class,
        grp.getId(),
        member.getId());
  }

  private int liveLinks(Long childFolderId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM RecordToFolder WHERE record_id = ? AND userName = ?"
            + " AND COALESCE(recordInFolderDeleted, 0) = 0",
        Integer.class,
        childFolderId,
        user.getUsername());
  }

  private static void awaitBarrier(CyclicBarrier barrier) {
    try {
      barrier.await(30, TimeUnit.SECONDS);
    } catch (Exception e) {
      throw new IllegalStateException("not all adds reached the barrier", e);
    }
  }
}
