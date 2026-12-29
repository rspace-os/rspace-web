package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.CacheNames;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.preference.Preference;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import liquibase.change.core.AddUniqueConstraintChange;
import liquibase.change.core.RawSQLChange;
import liquibase.changelog.ChangeLogParameters;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.apache.shiro.authz.AuthorizationException;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class UserPreferenceUniqueIT extends RealTransactionSpringTestBase {
  private final PlatformTransactionManager transactionManager;
  private final IntegrationsHandler integrationsHandler;
  private final CacheManager cacheManager;

  @Autowired
  UserPreferenceUniqueIT(
      PlatformTransactionManager transactionManager,
      IntegrationsHandler integrationsHandler,
      CacheManager cacheManager) {
    this.transactionManager = transactionManager;
    this.integrationsHandler = integrationsHandler;
    this.cacheManager = cacheManager;
  }

  @Test
  void migrationKeepsLowestIdAndCreatesUniqueKey() throws Exception {
    // Run the production changes against an isolated fixture table in the same throwaway schema.
    try (Connection connection = dataSource.getConnection();
        var resources = new ClassLoaderResourceAccessor()) {
      try {
        try (var statement = connection.createStatement()) {
          statement.execute(
              "CREATE TABLE UserPreferenceMigrationFixture (id BIGINT PRIMARY KEY, user_id BIGINT,"
                  + " preference INT, value VARCHAR(255))");
          statement.execute(
              "INSERT INTO UserPreferenceMigrationFixture VALUES (9, 1, 1, 'stale duplicate'), (2,"
                  + " 1, 1, 'current setting'), (6, 1, 1, 'another stale duplicate'), (5, 2, 1,"
                  + " 'other user'), (3, 1, 2, 'other preference')");
        }
        String file = "sqlUpdates/changeLog-user-preference-unique.xml";
        var changelog =
            ChangeLogParserFactory.getInstance()
                .getParser(file, resources)
                .parse(file, new ChangeLogParameters(), resources);
        var database =
            DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
        var changeset = changelog.getChangeSets().get(0);
        for (var change : changeset.getChanges()) {
          if (change instanceof RawSQLChange sql) {
            sql.setSql(sql.getSql().replace("UserPreference", "UserPreferenceMigrationFixture"));
          } else if (change instanceof AddUniqueConstraintChange unique) {
            unique.setTableName("UserPreferenceMigrationFixture");
          }
        }
        changeset.execute(changelog, database);
        try (var statement = connection.createStatement()) {
          try (var rows =
              statement.executeQuery(
                  "SELECT id, value FROM UserPreferenceMigrationFixture WHERE user_id=1 AND"
                      + " preference=1")) {
            assertTrue(rows.next());
            assertEquals(2L, rows.getLong(1));
            assertEquals("current setting", rows.getString(2));
            assertFalse(rows.next());
          }
          try (var rows =
              statement.executeQuery("SELECT COUNT(*) FROM UserPreferenceMigrationFixture")) {
            assertTrue(rows.next());
            assertEquals(3L, rows.getLong(1));
          }
          SQLException duplicate =
              assertThrows(
                  SQLException.class,
                  () ->
                      statement.executeUpdate(
                          "INSERT INTO UserPreferenceMigrationFixture VALUES (10, 1, 1,"
                              + " 'duplicate')"));
          assertEquals(1062, duplicate.getErrorCode());
        }
      } finally {
        try (var statement = connection.createStatement()) {
          statement.execute("DROP TABLE IF EXISTS UserPreferenceMigrationFixture");
        }
      }
    }
  }

  @Test
  void committedPreferenceUpdateEvictsOnlyMatchingUserAndIntegration() {
    User user = createAndSaveUser(getRandomAlphabeticString("prefcache"));
    User otherUser = createAndSaveUser(getRandomAlphabeticString("otherprefcache"));
    UserPreference originalPreference =
        userMgr.setPreference(Preference.DROPBOX, "true", user.getUsername());
    IntegrationInfo original = integrationsHandler.getIntegration(user, Preference.DROPBOX.name());
    IntegrationInfo otherPreference =
        integrationsHandler.getIntegration(user, Preference.GOOGLEDRIVE.name());
    IntegrationInfo otherUserInfo =
        integrationsHandler.getIntegration(otherUser, Preference.DROPBOX.name());
    UserPreference cachedPreference = userMgr.getPreferenceForUser(user, Preference.DROPBOX);
    assertTrue(original.isEnabled());
    assertTrue(cachedPreference.getValueAsBoolean());

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              userMgr.setPreference(Preference.DROPBOX, "false", user.getUsername());
              assertSame(
                  original, integrationsHandler.getIntegration(user, Preference.DROPBOX.name()));
              assertSame(cachedPreference, userMgr.getPreferenceForUser(user, Preference.DROPBOX));
              assertTrue(cachedPreference.getValueAsBoolean());
            });

    IntegrationInfo updated = integrationsHandler.getIntegration(user, Preference.DROPBOX.name());
    assertNotSame(original, updated);
    assertFalse(updated.isEnabled());
    UserPreference updatedPreference = userMgr.getPreferenceForUser(user, Preference.DROPBOX);
    assertEquals(originalPreference.getId(), updatedPreference.getId());
    assertFalse(updatedPreference.getValueAsBoolean());
    assertSame(updated, integrationsHandler.getIntegration(user, Preference.DROPBOX.name()));
    assertSame(
        otherPreference, integrationsHandler.getIntegration(user, Preference.GOOGLEDRIVE.name()));
    assertSame(
        otherUserInfo, integrationsHandler.getIntegration(otherUser, Preference.DROPBOX.name()));
  }

  @Test
  void preferenceByUsernameReadsColdThenFollowsACommittedChange() {
    User user = createAndSaveUser(getRandomAlphabeticString("langpref"));
    Preference preference = Preference.UI_LANGUAGE;

    UserPreference cold = userMgr.getPreferenceForUsername(user.getUsername(), preference);
    assertNull(cold.getUser());
    assertEquals("", cold.getValue());
    assertSame(cold, userMgr.getPreferenceForUsername(user.getUsername(), preference));
    // a principal can differ in case from the stored username (SSO header, API realm)
    String otherCase = user.getUsername().toUpperCase(Locale.ROOT);
    assertSame(cold, userMgr.getPreferenceForUsername(otherCase, preference));

    userMgr.setPreference(preference, "fr-FR", user.getUsername());

    UserPreference reread = userMgr.getPreferenceForUsername(user.getUsername(), preference);
    assertEquals("fr-FR", reread.getValue());
    assertEquals("fr-FR", userMgr.getPreferenceForUsername(otherCase, preference).getValue());
    assertEquals("fr-FR", userMgr.getPreferenceForUser(user, preference).getValue());
    assertThrows(
        IllegalArgumentException.class,
        () -> userMgr.setPreference(preference, "not a tag", user.getUsername()));
  }

  @Test
  void aReadThatOverlapsASaveDoesNotRestoreTheOldValue() {
    User user = createAndSaveUser(getRandomAlphabeticString("overlap"));
    Preference preference = Preference.UI_LANGUAGE;
    TransactionTemplate save = new TransactionTemplate(transactionManager);
    save.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              // read before the save commits; the cache fills when this transaction commits
              assertEquals("", userMgr.getPreferenceForUser(user, preference).getValue());
              save.executeWithoutResult(
                  saving -> userMgr.setPreference(preference, "fr-FR", user.getUsername()));
            });

    assertEquals("fr-FR", userMgr.getPreferenceForUser(user, preference).getValue());
    assertEquals(
        "fr-FR", userMgr.getPreferenceForUsername(user.getUsername(), preference).getValue());
  }

  @Test
  void resettingLanguageChoicesClearsStoredAndCachedChoicesOnly() {
    Preference language = Preference.UI_LANGUAGE;
    User french = createAndSaveUser(getRandomAlphabeticString("french"));
    User german = createAndSaveUser(getRandomAlphabeticString("german"));
    User automatic = createAndSaveUser(getRandomAlphabeticString("automatic"));
    userMgr.setPreference(language, "fr-FR", french.getUsername());
    userMgr.setPreference(language, "de-DE", german.getUsername());
    userMgr.setPreference(Preference.DROPBOX, "true", french.getUsername());
    // the cache is cold for German and warm for the others
    cacheManager.getCache(CacheNames.USER_PREFERENCE).clear();
    assertEquals(
        "fr-FR", userMgr.getPreferenceForUsername(french.getUsername(), language).getValue());
    assertEquals("fr-FR", userMgr.getPreferenceForUser(french, language).getValue());

    assertThrows(AuthorizationException.class, () -> userMgr.resetLanguageChoices(french));
    assertThrows(AuthorizationException.class, () -> userMgr.resetLanguageChoices(null));
    assertEquals("fr-FR", storedValue(french, language));

    User sysadmin = logoutAndLoginAsSysAdmin();
    assertThat(userMgr.resetLanguageChoices(sysadmin)).isGreaterThanOrEqualTo(2);
    assertEquals(0, userMgr.resetLanguageChoices(sysadmin));

    for (User user : List.of(french, german, automatic)) {
      assertEquals("", userMgr.getPreferenceForUsername(user.getUsername(), language).getValue());
      assertEquals("", userMgr.getPreferenceForUser(user, language).getValue());
    }
    assertEquals("", storedValue(french, language));
    assertEquals("true", storedValue(french, Preference.DROPBOX));

    userMgr.setPreference(language, "de-DE", french.getUsername());
    assertEquals(
        "de-DE", userMgr.getPreferenceForUsername(french.getUsername(), language).getValue());
  }

  @Test
  void aReadThatOverlapsAResetDoesNotRestoreTheOldLanguage() {
    User user = createAndSaveUser(getRandomAlphabeticString("resetoverlap"));
    Preference preference = Preference.UI_LANGUAGE;
    userMgr.setPreference(preference, "fr-FR", user.getUsername());
    cacheManager.getCache(CacheNames.USER_PREFERENCE).clear();
    User sysadmin = logoutAndLoginAsSysAdmin();
    TransactionTemplate reset = new TransactionTemplate(transactionManager);
    reset.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              assertEquals("fr-FR", userMgr.getPreferenceForUser(user, preference).getValue());
              reset.executeWithoutResult(resetting -> userMgr.resetLanguageChoices(sysadmin));
            });

    assertEquals("", userMgr.getPreferenceForUser(user, preference).getValue());
    assertEquals("", userMgr.getPreferenceForUsername(user.getUsername(), preference).getValue());
  }

  @Test
  void savingAUserLoadedBeforeAPreferenceChangeKeepsTheChange() {
    Preference language = Preference.UI_LANGUAGE;
    User changed = createAndSaveUser(getRandomAlphabeticString("stalechange"));
    User reset = createAndSaveUser(getRandomAlphabeticString("stalereset"));
    User firstChoice = createAndSaveUser(getRandomAlphabeticString("stalefirst"));
    for (User user : List.of(changed, reset)) {
      userMgr.setPreference(language, "fr-FR", user.getUsername());
    }
    userMgr.setPreference(Preference.DROPBOX, "true", changed.getUsername());
    List<User> stale =
        Stream.of(changed, reset, firstChoice).map(this::loadWithPreferences).toList();

    userMgr.resetLanguageChoices(logoutAndLoginAsSysAdmin());
    userMgr.setPreference(language, "de-DE", changed.getUsername());
    userMgr.setPreference(Preference.DROPBOX, "false", changed.getUsername());
    userMgr.setPreference(language, "de-DE", firstChoice.getUsername());
    for (User user : stale) {
      user.setFirstName("Renamed");
      userMgr.saveUser(user);
      assertEquals("Renamed", userMgr.get(user.getId()).getFirstName());
    }

    cacheManager.getCache(CacheNames.USER_PREFERENCE).clear();
    assertEquals("de-DE", userMgr.getPreferenceForUser(changed, language).getValue());
    assertEquals("false", userMgr.getPreferenceForUser(changed, Preference.DROPBOX).getValue());
    assertEquals("", userMgr.getPreferenceForUser(reset, language).getValue());
    assertEquals("de-DE", userMgr.getPreferenceForUser(firstChoice, language).getValue());
  }

  /** Detached with its preferences loaded, like the user kept in a login session. */
  private User loadWithPreferences(User user) {
    return new TransactionTemplate(transactionManager)
        .execute(
            status -> {
              User loaded = userMgr.get(user.getId());
              Hibernate.initialize(loaded.getUserPreferences());
              Hibernate.initialize(loaded.getRoles());
              return loaded;
            });
  }

  private String storedValue(User user, Preference preference) {
    return new JdbcTemplate(dataSource)
        .queryForObject(
            "SELECT value FROM UserPreference WHERE user_id=? AND preference=?",
            String.class,
            user.getId(),
            preference.ordinal());
  }

  @Test
  void rollbackDoesNotCachePreferenceOrIntegrationReadInsideTransaction() {
    User user = createAndSaveUser(getRandomAlphabeticString("rollbackprefcache"));
    Preference preference = Preference.DROPBOX;
    userMgr.setPreference(preference, "false", user.getUsername());

    String key = user.getUsername() + preference.name();
    Cache preferenceCache = cacheManager.getCache(CacheNames.USER_PREFERENCE);
    Cache integrationCache = cacheManager.getCache(CacheNames.INTEGRATION_INFO);
    assertNotNull(preferenceCache);
    assertNotNull(integrationCache);
    preferenceCache.evict(key);
    integrationCache.evict(key);
    assertNull(preferenceCache.get(key));
    assertNull(integrationCache.get(key));

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              userMgr.setPreference(preference, "true", user.getUsername());
              assertTrue(userMgr.getPreferenceForUser(user, preference).getValueAsBoolean());
              assertTrue(integrationsHandler.getIntegration(user, preference.name()).isEnabled());
              assertNull(preferenceCache.get(key));
              assertNull(integrationCache.get(key));
              status.setRollbackOnly();
            });

    assertNull(preferenceCache.get(key));
    assertNull(integrationCache.get(key));
    assertFalse(userMgr.getPreferenceForUser(user, preference).getValueAsBoolean());
    assertFalse(integrationsHandler.getIntegration(user, preference.name()).isEnabled());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void concurrentSameValueWritesReturnCommittedValue(boolean existingRow) throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("samepref"));
    Preference preference = Preference.NOTIFICATION_DOCUMENT_SHARED_PREF;
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    if (existingRow) {
      userMgr.setPreference(preference, "true", user.getUsername());
    }
    int writers = 8;
    CountDownLatch ready = new CountDownLatch(writers);
    CountDownLatch write = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(writers);
    try {
      var results = new ArrayList<Future<UserPreference>>();
      for (int i = 0; i < writers; i++) {
        results.add(
            executor.submit(
                () -> {
                  ready.countDown();
                  assertTrue(write.await(10, TimeUnit.SECONDS));
                  // No enclosing transaction, so the proxy applies READ_COMMITTED.
                  return userMgr.setPreference(preference, "false", user.getUsername());
                }));
      }
      assertTrue(ready.await(10, TimeUnit.SECONDS));
      write.countDown();
      Long storedId = null;
      for (var result : results) {
        UserPreference saved = result.get(20, TimeUnit.SECONDS);
        assertNotNull(saved.getId());
        assertEquals("false", saved.getValue());
        if (storedId == null) {
          storedId = saved.getId();
        }
        assertEquals(storedId, saved.getId());
      }
      assertEquals(
          1,
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM UserPreference WHERE user_id=? AND preference=?",
              Integer.class,
              user.getId(),
              preference.ordinal()));
      assertEquals(
          "false",
          jdbc.queryForObject(
              "SELECT value FROM UserPreference WHERE user_id=? AND preference=?",
              String.class,
              user.getId(),
              preference.ordinal()));
    } finally {
      write.countDown();
      executor.shutdownNow();
      assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
    }
  }

  @Test
  void concurrentFirstWritesLeaveOneRowAndCacheMatchesDatabase() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("pref"));
    Preference preference = Preference.NOTIFICATION_DOCUMENT_SHARED_PREF;
    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch write = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    try {
      var first =
          executor.submit(
              () ->
                  new TransactionTemplate(transactionManager)
                      .execute(
                          status -> {
                            assertNull(
                                userMgr
                                    .get(user.getId())
                                    .getValueForPreference(preference)
                                    .getId());
                            ready.countDown();
                            assertDoesNotThrow(() -> assertTrue(write.await(10, TimeUnit.SECONDS)));
                            return userMgr.setPreference(preference, "true", user.getUsername());
                          }));
      var second =
          executor.submit(
              () ->
                  new TransactionTemplate(transactionManager)
                      .execute(
                          status -> {
                            assertNull(
                                userMgr
                                    .get(user.getId())
                                    .getValueForPreference(preference)
                                    .getId());
                            ready.countDown();
                            assertDoesNotThrow(() -> assertTrue(write.await(10, TimeUnit.SECONDS)));
                            return userMgr.setPreference(preference, "false", user.getUsername());
                          }));
      assertTrue(ready.await(10, TimeUnit.SECONDS));
      write.countDown();
      assertNotNull(first.get(20, TimeUnit.SECONDS).getId());
      assertNotNull(second.get(20, TimeUnit.SECONDS).getId());
      JdbcTemplate jdbc = new JdbcTemplate(dataSource);
      assertEquals(
          1,
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM UserPreference WHERE user_id=? AND preference=?",
              Integer.class,
              user.getId(),
              preference.ordinal()));
      String value =
          jdbc.queryForObject(
              "SELECT value FROM UserPreference WHERE user_id=? AND preference=?",
              String.class,
              user.getId(),
              preference.ordinal());
      UserPreference cached = userMgr.getPreferenceForUser(user, preference);
      assertEquals(value, cached.getValue());
      assertEquals(value, userMgr.getPreferenceForUser(user, preference).getValue());
    } finally {
      write.countDown();
      executor.shutdownNow();
    }
  }
}
