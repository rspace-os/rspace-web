package com.researchspace.webapp.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.researchspace.Constants;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.dtos.ShareConfigElement;
import com.researchspace.model.permissions.DefaultPermissionFactory;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.JournalEntry;
import com.researchspace.testutils.RSpaceTestUtils;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.cache.Cache;
import org.apache.shiro.mgt.RealmSecurityManager;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.realm.Realm;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * RSDEV-2023: the first read after a share is revoked must not use the reader's cached grant.
 *
 * <p>The reader stays logged in on the test thread. Every change runs as another user in its own
 * Shiro subject on another thread, because a logout or {@code refreshCache()} on the reader would
 * clear the cache and hide the bug. Each change is awaited through a {@link Future}, so a failure
 * on that thread fails the test and no assertion runs before the change has finished.
 */
public class RevokedShareFirstReadMVCIT extends MVCTestBase {

  private static final String BY_POSITION = "/journal/ajax/retrieveEntry/{nb}/1/0";
  private static final String E1_TEXT = "RevokedEntryFieldText";

  @Autowired private PlatformTransactionManager txManager;

  private final ExecutorService otherThread = Executors.newSingleThreadExecutor();

  private User owner;
  private User reader;
  private Notebook notebook;
  private StructuredDocument e0;
  private StructuredDocument e1;
  private StructuredDocument e2;
  private StructuredDocument unshared;
  private RecordGroupSharing e1Share;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    owner = createAndSaveUser(getRandomAlphabeticString("own"), Constants.PI_ROLE);
    reader = createAndSaveUser(getRandomAlphabeticString("rdr"));
    initUsers(owner, reader);
    createGroupForPiAndUsers(owner, new User[] {owner, reader});
    logoutAndLoginAs(owner);
    notebook =
        createNotebookWithNEntries(
            folderMgr.getRootRecordForUser(owner, owner).getId(), "nb", 3, owner);
    List<Long> ids = folderMgr.getFolderChildrenIds(notebook);
    e0 = recordMgr.get(ids.get(0)).asStrucDoc();
    e1 = recordMgr.get(ids.get(1)).asStrucDoc();
    e2 = recordMgr.get(ids.get(2)).asStrucDoc();
    unshared = createBasicDocumentInRootFolderWithText(owner, "not shared");
    shareRecordWithUser(owner, e0, reader);
    e1Share = shareRecordWithUser(owner, e1, reader);
    shareRecordWithUser(owner, e2, reader);
    logoutAndLoginAs(reader);
  }

  @AfterEach
  public void tearDown() throws Exception {
    otherThread.shutdownNow();
    RSpaceTestUtils.logout();
  }

  /** Runs work on the other thread as a freshly logged-in subject for user; waits for it. */
  private <T> T asUserOnOtherThread(User user, Callable<T> work) throws Exception {
    return otherThread.submit(() -> asUser(user, work)).get(60, SECONDS);
  }

  private static <T> T asUser(User user, Callable<T> work) {
    Subject subject = new Subject.Builder(SecurityUtils.getSecurityManager()).buildSubject();
    subject.login(new UsernamePasswordToken(user.getUsername(), TESTPASSWD));
    return subject.execute(work);
  }

  private void revokeAsOwner(RecordGroupSharing share) throws Exception {
    asUserOnOtherThread(
        owner,
        () -> {
          sharingHandler.unshare(share.getId(), owner);
          return null;
        });
  }

  /**
   * Evicts the reader's cached authorisation info without recording a change. Realm beans are JDK
   * proxies, so each is unwrapped to its target. The entry must exist before and be gone after.
   */
  private static void evictReaderAuthorisation() {
    PrincipalCollection principals = SecurityUtils.getSubject().getPrincipals();
    int evicted = 0;
    for (Realm realm : ((RealmSecurityManager) SecurityUtils.getSecurityManager()).getRealms()) {
      AuthorizingRealm target = AopTestUtils.getUltimateTargetObject(realm);
      Cache<Object, AuthorizationInfo> cache = target.getAuthorizationCache();
      if (cache != null) {
        if (cache.remove(principals) != null) {
          evicted++;
        }
        assertNull(cache.get(principals), target.getName());
      }
    }
    assertTrue(evicted > 0, "the reader had no cached authorisation info to evict");
  }

  private Long journalEntryId(String url) throws Exception {
    return getFromJsonResponseBody(journalRequest(url), JournalEntry.class).getId();
  }

  private MvcResult journalRequest(String url) throws Exception {
    return mockMvc
        .perform(get(url, notebook.getId()).principal(new MockPrincipal(reader.getUsername())))
        .andReturn();
  }

  private List<Long> historyIds(MockHttpSession session) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get("/journal/ajax/retrieveHistory/{nb}/1/true", notebook.getId())
                    .session(session)
                    .principal(new MockPrincipal(reader.getUsername())))
            .andReturn();
    return Arrays.stream(getFromJsonResponseBody(result, JournalEntry[].class))
        .map(JournalEntry::getId)
        .toList();
  }

  private boolean readerCanRead(StructuredDocument doc) {
    return permissionUtils.isPermitted(recordMgr.get(doc.getId()), PermissionType.READ, reader);
  }

  @Test
  public void journalByPositionFirstReadAfterRevoke() throws Exception {
    assertEquals(e1.getId(), journalEntryId(BY_POSITION));
    revokeAsOwner(e1Share);
    assertEquals(e2.getId(), journalEntryId(BY_POSITION));
  }

  /**
   * On this base a by-ID request for an entry the reader cannot read reaches the not-found branch,
   * which unboxes a null position modifier. That NPE is the only accepted failure; a successful
   * fallback must return the first readable entry, e0. Either way e1's content is not served.
   */
  @Test
  public void journalByIdFirstReadAfterRevoke() throws Exception {
    logoutAndLoginAs(owner);
    StructuredDocument withFields = recordMgr.getRecordWithFields(e1.getId(), owner).asStrucDoc();
    mvcUtils.doAutosaveAndSaveMVC(withFields.getFields().get(0), E1_TEXT, owner, mockMvc);
    logoutAndLoginAs(reader);
    String byId = "/journal/ajax/retrieveEntryById/{nb}/" + e1.getId();
    MvcResult primed = journalRequest(byId);
    assertEquals(e1.getId(), getFromJsonResponseBody(primed, JournalEntry.class).getId());
    assertThat(primed.getResponse().getContentAsString()).contains(E1_TEXT);

    revokeAsOwner(e1Share);

    MvcResult first = journalRequest(byId);
    assertThat(first.getResponse().getContentAsString()).doesNotContain(E1_TEXT);
    if (first.getResolvedException() != null) {
      NullPointerException notFound =
          assertInstanceOf(NullPointerException.class, first.getResolvedException());
      StackTraceElement thrownAt = notFound.getStackTrace()[0];
      assertEquals(JournalController.class.getName(), thrownAt.getClassName());
      assertEquals("retrieveEntryByRecordIdOrPosition", thrownAt.getMethodName());
    } else {
      assertEquals(e0.getId(), getFromJsonResponseBody(first, JournalEntry.class).getId());
    }
  }

  @Test
  public void firstRoleCheckAfterPiRevokeSeesTheDemotion() throws Exception {
    assertFirstRoleCheckAfterPiRevoke(true);
  }

  @Test
  public void firstRoleCheckAfterPiRevokeAddsTheMissingUserRole() throws Exception {
    assertFirstRoleCheckAfterPiRevoke(false);
  }

  /**
   * A PI's subject caches its roles, then another user's {@code UserManager.revokeGlobalPiRole}
   * commits. The subject's first role check afterwards must see the demotion and the user role.
   */
  private void assertFirstRoleCheckAfterPiRevoke(boolean hadUserRole) throws Exception {
    User pi = createAndSaveUser(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    if (!hadUserRole) {
      User withoutUserRole = userMgr.getUserByUsername(pi.getUsername(), true);
      assertTrue(withoutUserRole.removeRole(roleMgr.getRole(Constants.USER_ROLE)));
      userMgr.save(withoutUserRole);
    }
    logoutAndLoginAs(pi);
    Subject piSubject = SecurityUtils.getSubject();
    assertTrue(piSubject.hasRole(Constants.PI_ROLE));
    assertEquals(hadUserRole, piSubject.hasRole(Constants.USER_ROLE));

    asUserOnOtherThread(
        owner, () -> userMgr.revokeGlobalPiRole(userMgr.getUserByUsername(pi.getUsername(), true)));

    assertFalse(piSubject.hasRole(Constants.PI_ROLE), "the first check kept the PI role");
    assertTrue(piSubject.hasRole(Constants.USER_ROLE), "the first check lacks the user role");
  }

  @Test
  public void journalHistoryFirstReadAfterRevoke() throws Exception {
    MockHttpSession session = new MockHttpSession();
    assertTrue(historyIds(session).contains(e1.getId()));
    revokeAsOwner(e1Share);
    assertEquals(List.of(e0.getId(), e2.getId()), historyIds(session));
  }

  @Test
  public void documentViewFirstReadAfterRevoke() throws Exception {
    String url = "/workspace/editor/structuredDocument/{id}";
    MvcResult before =
        mockMvc
            .perform(get(url, e1.getId()).principal(new MockPrincipal(reader.getUsername())))
            .andReturn();
    assertNull(before.getResolvedException());
    revokeAsOwner(e1Share);
    MvcResult first =
        mockMvc
            .perform(get(url, e1.getId()).principal(new MockPrincipal(reader.getUsername())))
            .andReturn();
    assertInstanceOf(RecordAccessDeniedException.class, first.getResolvedException());
  }

  /**
   * The revoke commits while the reader's transaction is open on an older snapshot. A reload in
   * that transaction must not leave the old grant cached for the reader's next request.
   */
  @Test
  public void reloadInsideOpenTransactionDoesNotKeepRevokedGrant() throws Exception {
    assertEquals(e1.getId(), journalEntryId(BY_POSITION));
    new TransactionTemplate(txManager)
        .executeWithoutResult(
            status -> {
              readSomething();
              assertTrue(readerCanRead(e1));
              revokeAsOwnerUnchecked(e1Share);
              readerCanRead(e1);
            });
    assertEquals(e2.getId(), journalEntryId(BY_POSITION));
  }

  /**
   * The reader's transaction reads first (its snapshot predates the revoke), the revoke commits,
   * and only then does the transaction run its first permission check. Whatever that check loads
   * from the old snapshot must not reach the next request.
   */
  private void snapshotBeforeRevokeThenFirstCheck(boolean coldCache) throws Exception {
    assertEquals(e1.getId(), journalEntryId(BY_POSITION));
    if (coldCache) {
      evictReaderAuthorisation();
    }
    new TransactionTemplate(txManager)
        .executeWithoutResult(
            status -> {
              readSomething();
              revokeAsOwnerUnchecked(e1Share);
              readerCanRead(e1);
            });
    assertEquals(e2.getId(), journalEntryId(BY_POSITION));
  }

  @Test
  public void snapshotBeforeRevokeFirstCheckColdCache() throws Exception {
    snapshotBeforeRevokeThenFirstCheck(true);
  }

  @Test
  public void snapshotBeforeRevokeFirstCheckWarmCache() throws Exception {
    snapshotBeforeRevokeThenFirstCheck(false);
  }

  /** A consistent read, which fixes the transaction's InnoDB snapshot. */
  private void readSomething() {
    sessionFactory
        .getCurrentSession()
        .createNativeQuery("select count(*) from RecordGroupSharing")
        .getSingleResult();
  }

  private void revokeAsOwnerUnchecked(RecordGroupSharing share) {
    try {
      revokeAsOwner(share);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  public void uncommittedGrantNeverReachesOtherRequestsAndIsDroppedOnRollback() throws Exception {
    grantInOpenTransaction(true);
    assertFalse(readerCanRead(unshared), "a rolled-back grant was served");
  }

  @Test
  public void uncommittedGrantNeverReachesOtherRequestsAndIsServedAfterCommit() throws Exception {
    grantInOpenTransaction(false);
    assertTrue(readerCanRead(unshared), "a committed grant was not served");
  }

  /**
   * The owner grants the reader a permission in an open transaction (through {@code
   * UserManager.addPermission}, so the acting and the affected user differ), and the reader's
   * subject checks it in that same transaction. The reader's own request on the test thread must
   * not see the grant while the transaction is open.
   */
  private void grantInOpenTransaction(boolean rollback) throws Exception {
    assertFalse(readerCanRead(unshared));
    CountDownLatch granted = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Future<Boolean> writer =
        otherThread.submit(
            () ->
                asUser(
                    owner,
                    () ->
                        new TransactionTemplate(txManager)
                            .execute(
                                status -> {
                                  userMgr.addPermission(
                                      new DefaultPermissionFactory()
                                          .createIdPermission(
                                              PermissionDomain.RECORD,
                                              PermissionType.READ,
                                              unshared.getId()),
                                      reader.getUsername());
                                  boolean seenInWriterTransaction =
                                      asUser(reader, () -> readerCanRead(unshared));
                                  granted.countDown();
                                  awaitOrFail(release);
                                  if (rollback) {
                                    status.setRollbackOnly();
                                  }
                                  return seenInWriterTransaction;
                                })));
    boolean seenWhileOpen;
    try {
      assertTrue(granted.await(60, SECONDS), "the writer did not reach its check");
      seenWhileOpen = readerCanRead(unshared);
    } finally {
      release.countDown();
    }
    assertTrue(writer.get(60, SECONDS), "the writer's transaction did not see its own grant");
    assertFalse(seenWhileOpen, "another request saw an uncommitted grant");
  }

  private static void awaitOrFail(CountDownLatch latch) {
    try {
      if (!latch.await(60, SECONDS)) {
        throw new IllegalStateException("timed out waiting for the test thread");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /**
   * Guard. The notebook is shared, not its entries: individually shared entries have two parents
   * and the notebook quick-search filter drops them even for the owner (a separate bug). So the
   * reader's stale grant names the notebook, while the search filter checks each entry, whose ACL
   * the revoke has already updated. This pins the search result, not the cache.
   */
  @Test
  public void quicksearchFirstReadAfterRevoke() throws Exception {
    logoutAndLoginAs(owner);
    Notebook searched =
        createNotebookWithNEntries(
            folderMgr.getRootRecordForUser(owner, owner).getId(), "nb2", 2, owner);
    List<Long> ids = folderMgr.getFolderChildrenIds(searched).stream().sorted().toList();
    for (Long id : ids) {
      StructuredDocument withFields = recordMgr.getRecordWithFields(id, owner).asStrucDoc();
      mvcUtils.doAutosaveAndSaveMVC(
          withFields.getFields().get(0), "rna protein entry", owner, mockMvc);
    }
    ShareConfigElement config = new ShareConfigElement(reader.getId(), "read");
    config.setUserId(reader.getId());
    RecordGroupSharing notebookShare =
        sharingMgr
            .shareRecord(owner, searched.getId(), new ShareConfigElement[] {config})
            .getEntity()
            .get(0);
    assertEquals(ids, searchIds(searched, owner), "owner search");
    logoutAndLoginAs(reader);
    assertEquals(ids, searchIds(searched, reader), "reader search before the revoke");
    revokeAsOwner(notebookShare);
    assertEquals(List.of(), searchIds(searched, reader), "reader search after the revoke");
    logoutAndLoginAs(owner);
    assertEquals(ids, searchIds(searched, owner), "owner search after the revoke");
  }

  private List<Long> searchIds(Notebook searched, User as) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get("/journal/ajax/quicksearch/{nb}/0/protein", searched.getId())
                    .principal(new MockPrincipal(as.getUsername())))
            .andReturn();
    assertEquals(200, result.getResponse().getStatus());
    if (result.getResponse().getContentAsString().isEmpty()) {
      return List.of();
    }
    return Arrays.stream(getFromJsonResponseBody(result, JournalEntry[].class))
        .map(JournalEntry::getId)
        .sorted()
        .toList();
  }
}
