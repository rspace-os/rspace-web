package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import liquibase.change.core.AddUniqueConstraintChange;
import liquibase.change.core.RawSQLChange;
import liquibase.changelog.ChangeLogParameters;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class UserGroupUniqueIT extends RealTransactionSpringTestBase {
  private final PlatformTransactionManager transactionManager;

  @Autowired
  UserGroupUniqueIT(PlatformTransactionManager transactionManager) {
    this.transactionManager = transactionManager;
  }

  @BeforeEach
  @Override
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  void migrationKeepsLowestIdMembershipAndRemovesIdenticalFolderLinks() throws Exception {
    // Run the production changes against isolated fixture tables in the same throwaway schema.
    try (Connection connection = dataSource.getConnection();
        var resources = new ClassLoaderResourceAccessor()) {
      try {
        try (var statement = connection.createStatement()) {
          statement.execute(
              "CREATE TABLE UserGroupFixture (id BIGINT PRIMARY KEY, user_id BIGINT, group_id"
                  + " BIGINT, roleInGroup INT)");
          statement.execute(
              "INSERT INTO UserGroupFixture VALUES (9, 1, 1, 0), (5, 1, 1, 2), (7, 1, 1, 0),"
                  + " (6, 2, 1, 0), (8, 1, 2, 0)");
          statement.execute("CREATE TABLE FolderFixture (id BIGINT PRIMARY KEY)");
          statement.execute("INSERT INTO FolderFixture VALUES (100), (101)");
          statement.execute(
              "CREATE TABLE FolderLinkFixture (id BIGINT PRIMARY KEY, folder_id BIGINT, record_id"
                  + " BIGINT, userName VARCHAR(255), recordInFolderDeleted BIT(1), deletedDate"
                  + " DATETIME)");
          statement.execute(
              "INSERT INTO FolderLinkFixture VALUES (1, 10, 100, 'u', 0, NULL), (4, 10, 100, 'u',"
                  + " 0, NULL), (2, 10, 200, 'u', 0, NULL), (5, 10, 200, 'u', 0, NULL), (3, 11,"
                  + " 101, 'u', 1, '2026-01-01'), (6, 11, 101, 'u', 0, NULL)");
        }
        String file = "sqlUpdates/changeLog-user-group-unique.xml";
        var changelog =
            ChangeLogParserFactory.getInstance()
                .getParser(file, resources)
                .parse(file, new ChangeLogParameters(), resources);
        var database =
            DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        for (var changeset : changelog.getChangeSets()) {
          for (var change : changeset.getChanges()) {
            if (change instanceof RawSQLChange sql) {
              sql.setSql(
                  sql.getSql()
                      .replace("UserGroup", "UserGroupFixture")
                      .replace("RecordToFolder", "FolderLinkFixture")
                      .replace("JOIN Folder ", "JOIN FolderFixture "));
            } else if (change instanceof AddUniqueConstraintChange unique) {
              unique.setTableName("UserGroupFixture");
            }
          }
          changeset.execute(changelog, database);
        }

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForList("SELECT id FROM UserGroupFixture ORDER BY id", Long.class))
            .containsExactly(5L, 6L, 8L);
        assertEquals(
            2,
            jdbc.queryForObject(
                "SELECT roleInGroup FROM UserGroupFixture WHERE id=5", Integer.class));
        assertThat(jdbc.queryForList("SELECT id FROM FolderLinkFixture ORDER BY id", Long.class))
            .as("only the identical link to a folder is removed")
            .containsExactly(1L, 2L, 3L, 5L, 6L);
        DataIntegrityViolationException duplicate =
            assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO UserGroupFixture VALUES (10, 1, 1, 0)"));
        assertThat(duplicate).hasMessageContaining("Duplicate entry");
      } finally {
        try (var statement = connection.createStatement()) {
          statement.execute("DROP TABLE IF EXISTS UserGroupFixture");
          statement.execute("DROP TABLE IF EXISTS FolderLinkFixture");
          statement.execute("DROP TABLE IF EXISTS FolderFixture");
        }
      }
    }
  }

  @Test
  void concurrentAddsOfSameUserCreateOneMembership() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("concurrentadd"));
    initUsers(user);
    Group group = createGroupForUsersWithDefaultPi();
    CountDownLatch firstAdded = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    try {
      // The first add keeps its membership row uncommitted until the second add is blocked on that
      // row's lock, so the second has passed its membership check and must hit the unique key.
      var first =
          executor.submit(
              () ->
                  new TransactionTemplate(transactionManager)
                      .execute(
                          status -> {
                            boolean added = addUser(user, group);
                            sessionFactory.getCurrentSession().flush();
                            firstAdded.countDown();
                            assertDoesNotThrow(this::awaitMembershipInsertBlocked);
                            return added;
                          }));
      var second =
          executor.submit(
              () -> {
                assertTrue(firstAdded.await(10, TimeUnit.SECONDS));
                return addUser(user, group);
              });

      assertTrue(first.get(30, TimeUnit.SECONDS));
      ExecutionException failure =
          assertThrows(ExecutionException.class, () -> second.get(30, TimeUnit.SECONDS));
      assertInstanceOf(DataIntegrityViolationException.class, failure.getCause());
    } finally {
      executor.shutdownNow();
      assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
    }

    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM UserGroup WHERE user_id=? AND group_id=?",
            Integer.class,
            user.getId(),
            group.getId()));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM GroupMembershipEvent WHERE user_id=? AND group_id=? AND"
                + " groupEventType='JOIN'",
            Integer.class,
            user.getId(),
            group.getId()));
    assertFalse(addUser(user, group));
  }

  @Test
  void findByUserIdLoadsGroupsForUseOutsideTransaction() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("findbyuser"));
    initUsers(user);
    createGroupForUsersWithDefaultPi(user);

    List<UserGroup> memberships = grpMgr.findByUserId(user.getId());

    assertThat(memberships).hasSize(1);
    assertTrue(Hibernate.isInitialized(memberships.get(0).getGroup()));
    assertDoesNotThrow(() -> memberships.get(0).getGroup().getPermissions());
  }

  /**
   * Waits until another connection is inserting a membership. While this transaction holds an
   * uncommitted membership row, that insert can only be waiting on the unique key's lock.
   * PROCESSLIST shows the test user's own connections without the PROCESS privilege.
   */
  private void awaitMembershipInsertBlocked() throws InterruptedException {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.PROCESSLIST"
                + " WHERE INFO LIKE 'insert into UserGroup%'",
            Integer.class)
        == 0) {
      assertTrue(
          System.nanoTime() < deadline, "the second add never blocked inserting its membership");
      Thread.sleep(50);
    }
  }

  private boolean addUser(User user, Group group) {
    return grpMgr.addUserToGroupIfNotMember(user.getUsername(), group.getId(), RoleInGroup.DEFAULT);
  }
}
