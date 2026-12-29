package com.researchspace.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

/** How {@link PermissionUtils} records and publishes authorisation changes (RSDEV-2023). */
class PermissionUtilsNotifyTest {

  /** Current subject and cache clearing without Shiro. */
  static class SubjectStub extends PermissionUtils {
    String subject = "reader";
    int clears;
    Runnable onClear = () -> {};

    @Override
    protected String getSubjectUserName() {
      return subject;
    }

    @Override
    protected void clearSubjectCache() {
      clears++;
      onClear.run();
    }
  }

  private final SubjectStub permissionUtils = new SubjectStub();
  private final AuthorizationCacheVersions versions = new AuthorizationCacheVersions();
  private final User reader = new User("reader");
  private final List<Set<String>> publications = new ArrayList<>();
  private TransactionTemplate tx;

  @BeforeEach
  void setUp() {
    permissionUtils.setCacheVersions(versions);
    versions.addPublishListener(publications::add);
    RSpaceRealmVersionTest.FakeTxManager txManager =
        new RSpaceRealmVersionTest.FakeTxManager(new RSpaceRealmVersionTest.Db());
    txManager.addListener(versions);
    tx = new TransactionTemplate(txManager);
  }

  @Test
  void withoutTransactionPublishesAtOnce() {
    permissionUtils.notifyUserOrGroupToRefreshCache(reader);
    assertEquals(List.of(Set.of("reader")), publications);
  }

  @Test
  void insideTransactionPublishesOnceAfterCommitCoalesced() {
    tx.executeWithoutResult(
        s -> {
          permissionUtils.notifyUserOrGroupToRefreshCache(reader);
          permissionUtils.notifyUserOrGroupToRefreshCache(reader);
          assertTrue(publications.isEmpty());
        });
    assertEquals(List.of(Set.of("reader")), publications);
  }

  @Test
  void rollbackPublishesToo() {
    tx.executeWithoutResult(
        s -> {
          permissionUtils.notifyUserOrGroupToRefreshCache(reader);
          s.setRollbackOnly();
        });
    assertEquals(List.of(Set.of("reader")), publications);
  }

  @Test
  void groupMembersAreCapturedWhenNotified() {
    Group group = new Group();
    group.setUniqueName("g");
    User other = new User("other");
    group.addMember(reader, RoleInGroup.DEFAULT);
    group.addMember(other, RoleInGroup.DEFAULT);
    tx.executeWithoutResult(
        s -> {
          permissionUtils.notifyUserOrGroupToRefreshCache(group);
          group.removeMember(other);
        });
    assertEquals(List.of(Set.of("reader", "other")), publications);
  }

  @Test
  void groupNotificationIsRecordedForTheGroupToo() {
    Group group = new Group();
    group.setId(42L);
    group.addMember(reader, RoleInGroup.DEFAULT);
    tx.executeWithoutResult(
        s -> {
          permissionUtils.notifyUserOrGroupToRefreshCache(group);
          assertTrue(versions.currentTx().changedGroups.contains(42L));
        });
    assertTrue(versions.publishedGroupVersion(42L) > 0);
  }

  @Test
  void flagConsumedBeforeCommitIsRaisedAgainOnPublication() {
    tx.executeWithoutResult(
        s -> {
          permissionUtils.notifyUserOrGroupToRefreshCache(reader);
          assertTrue(permissionUtils.refreshCacheIfNotified());
          assertFalse(permissionUtils.refreshCacheIfNotified());
        });
    assertTrue(permissionUtils.refreshCacheIfNotified());
  }

  /** A notification that lands while the flag is being consumed is kept. */
  @Test
  void notificationDuringRefreshIsNotLost() {
    permissionUtils.onClear =
        () -> {
          permissionUtils.onClear = () -> {};
          permissionUtils.notifyUserOrGroupToRefreshCache(reader);
        };
    permissionUtils.notifyUserOrGroupToRefreshCache(reader);
    assertTrue(permissionUtils.refreshCacheIfNotified());
    assertTrue(permissionUtils.refreshCacheIfNotified());
    assertFalse(permissionUtils.refreshCacheIfNotified());
  }

  @Test
  void refreshCacheRecordsAChangeForTheSubject() {
    tx.executeWithoutResult(
        s -> {
          permissionUtils.refreshCache();
          assertTrue(versions.currentTx().changedUsers.contains("reader"));
        });
    assertEquals(1, permissionUtils.clears);
    assertEquals(List.of(Set.of("reader")), publications);
  }

  @Test
  void consumingAFlagRecordsNoChange() {
    permissionUtils.notifyUserOrGroupToRefreshCache(reader);
    publications.clear();
    tx.executeWithoutResult(
        s -> {
          assertTrue(permissionUtils.refreshCacheIfNotified());
          assertNull(versions.currentTx().changedUsers);
        });
    assertEquals(1, permissionUtils.clears);
    assertTrue(publications.isEmpty());
  }
}
