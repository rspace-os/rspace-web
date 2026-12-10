package com.researchspace.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.model.permissions.DefaultPermissionFactory;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.RSForm;
import com.researchspace.testutils.TestFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.Permission;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.cache.MemoryConstrainedCacheManager;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link AuthorizationCacheVersions} rules through a real {@link RSpaceRealm} lookup, against a
 * fake transaction manager whose transactions take a snapshot at their first read, like InnoDB
 * REPEATABLE READ. This is also the contract test for Shiro upgrades: it fails if Shiro stops
 * routing checks through {@code getAuthorizationInfo}.
 */
class RSpaceRealmVersionTest {

  private static final String PERM = "doc:read:1";
  private static final long GRANTED_RECORD = 1L;
  private static final Permission RECORD_READ =
      new DefaultPermissionFactory()
          .createIdPermission(PermissionDomain.RECORD, PermissionType.READ, GRANTED_RECORD);

  /** Committed grants plus per-transaction snapshots and uncommitted writes. */
  static final class Db {
    final Map<String, Boolean> committed = new ConcurrentHashMap<>();
    final ThreadLocal<TxData> current = new ThreadLocal<>();

    static final class TxData {
      Map<String, Boolean> snapshot;
      final Map<String, Boolean> writes = new HashMap<>();
    }

    synchronized boolean read(String username) {
      TxData tx = current.get();
      if (tx == null) {
        return committed.getOrDefault(username, false);
      }
      if (tx.writes.containsKey(username)) {
        return tx.writes.get(username);
      }
      if (tx.snapshot == null) {
        tx.snapshot = new HashMap<>(committed);
      }
      return tx.snapshot.getOrDefault(username, false);
    }

    /** Any consistent read: takes the snapshot if this is the transaction's first. */
    void touch() {
      read("-");
    }

    synchronized void write(String username, boolean granted) {
      TxData tx = current.get();
      if (tx == null) {
        committed.put(username, granted);
      } else {
        tx.writes.put(username, granted);
      }
    }

    synchronized void commit(TxData tx) {
      committed.putAll(tx.writes);
    }
  }

  static final class FakeTxManager extends AbstractPlatformTransactionManager {
    private final Db db;

    FakeTxManager(Db db) {
      this.db = db;
    }

    static final class Tx {
      Db.TxData data;
    }

    @Override
    protected Object doGetTransaction() {
      Tx tx = new Tx();
      tx.data = db.current.get();
      return tx;
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
      return ((Tx) transaction).data != null;
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
      Tx tx = (Tx) transaction;
      tx.data = new Db.TxData();
      db.current.set(tx.data);
    }

    @Override
    protected Object doSuspend(Object transaction) {
      Db.TxData suspended = db.current.get();
      db.current.remove();
      ((Tx) transaction).data = null;
      return suspended;
    }

    @Override
    protected void doResume(Object transaction, Object suspendedResources) {
      db.current.set((Db.TxData) suspendedResources);
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
      db.commit(((Tx) status.getTransaction()).data);
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {}

    @Override
    protected void doSetRollbackOnly(DefaultTransactionStatus status) {}

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
      db.current.remove();
    }
  }

  /** Realm reading the fake database, with an optional pause after reading. */
  static class TestRealm extends RSpaceRealm {
    final Db db;
    final AtomicInteger loads = new AtomicInteger();
    volatile CountDownLatch readDone;
    volatile CountDownLatch resume;
    volatile Runnable afterEachRead;

    TestRealm(Db db) {
      this.db = db;
    }

    @Override
    protected AuthorizationInfo loadUserAuthorizationInfo(String username) {
      loads.incrementAndGet();
      boolean has = db.read(username);
      CountDownLatch done = readDone;
      CountDownLatch go = resume;
      if (done != null && go != null) {
        readDone = null;
        resume = null;
        done.countDown();
        await(go);
      }
      Runnable hook = afterEachRead;
      if (hook != null) {
        hook.run();
      }
      SimpleAuthorizationInfo info = new SimpleAuthorizationInfo();
      if (has) {
        info.addStringPermission(PERM);
        info.addObjectPermission(RECORD_READ);
      }
      return info;
    }
  }

  private Db db;
  private TestRealm realm;
  private AuthorizationCacheVersions versions;
  private FakeTxManager txManager;
  private final AtomicInteger begins = new AtomicInteger();
  private ExecutorService pool;

  @BeforeEach
  void setUp() {
    db = new Db();
    versions = new AuthorizationCacheVersions();
    realm = newRealm("test");
    txManager = new FakeTxManager(db);
    txManager.addListener(versions);
    txManager.addListener(
        new TransactionExecutionListener() {
          @Override
          public void afterBegin(TransactionExecution tx, Throwable failure) {
            begins.incrementAndGet();
          }
        });
    pool = Executors.newFixedThreadPool(4);
  }

  private TestRealm newRealm(String name) {
    TestRealm r = new TestRealm(db);
    r.setName(name);
    r.setCacheManager(new MemoryConstrainedCacheManager());
    r.setCacheVersions(versions);
    return r;
  }

  @AfterEach
  void tearDown() {
    pool.shutdownNow();
  }

  private static PrincipalCollection principals(String username, String realmName) {
    return new SimplePrincipalCollection(username, realmName);
  }

  private boolean check(String username) {
    return realm.isPermitted(principals(username, "test"), PERM);
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(10, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  private TransactionTemplate tx() {
    return new TransactionTemplate(txManager);
  }

  private TransactionTemplate requiresNew() {
    TransactionTemplate t = new TransactionTemplate(txManager);
    t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return t;
  }

  /** What notifyUserOrGroupToRefreshCache does for the data: write, then record the change. */
  private void changeCommitted(String username, boolean granted) throws Exception {
    pool.submit(
            () ->
                tx().executeWithoutResult(
                        s -> {
                          db.write(username, granted);
                          versions.recordChange(List.of(username));
                        }))
        .get(10, TimeUnit.SECONDS);
  }

  @Test
  void cachedUntilAChangeIsPublished() throws Exception {
    db.write("alice", true);
    assertTrue(check("alice"));
    assertTrue(check("alice"));
    assertEquals(1, realm.loads.get());
    changeCommitted("alice", false);
    assertFalse(check("alice"));
    assertFalse(check("alice"));
    assertEquals(2, realm.loads.get());
  }

  @Test
  void otherUsersKeepTheirEntry() throws Exception {
    db.write("alice", true);
    db.write("bob", true);
    check("alice");
    check("bob");
    changeCommitted("alice", false);
    assertTrue(check("bob"));
    assertEquals(2, realm.loads.get());
  }

  @Test
  void concurrentReadersAfterPublishAllSeeNewData() throws Exception {
    db.write("alice", true);
    assertTrue(check("alice"));
    changeCommitted("alice", false);
    CountDownLatch start = new CountDownLatch(1);
    Future<?>[] readers = new Future<?>[4];
    for (int i = 0; i < readers.length; i++) {
      readers[i] =
          pool.submit(
              () -> {
                await(start);
                return check("alice");
              });
    }
    start.countDown();
    for (Future<?> f : readers) {
      assertEquals(false, f.get(10, TimeUnit.SECONDS));
    }
  }

  @Test
  void loadThatReadOldDataBeforePublishIsNotServedOrShared() throws Exception {
    db.write("alice", true);
    CountDownLatch readDone = new CountDownLatch(1);
    CountDownLatch resume = new CountDownLatch(1);
    realm.readDone = readDone;
    realm.resume = resume;
    Future<Boolean> inFlight = pool.submit(() -> check("alice"));
    await(readDone);
    db.write("alice", false);
    versions.recordChange(List.of("alice")); // no transaction: published at once
    assertFalse(check("alice"));
    resume.countDown();
    // its stamp predates the publication, so it retries and returns the current entry
    assertFalse(inFlight.get(10, TimeUnit.SECONDS));
    assertFalse(check("alice"));
  }

  /** Fable r2 finding 1 ordering: read, revoke commits, first check, next transaction. */
  @Test
  void snapshotTakenBeforeRevokeIsNeverSharedAsFresh() throws Exception {
    db.write("alice", true);
    tx().executeWithoutResult(
            s -> {
              db.touch(); // the snapshot predates the revoke
              try {
                changeCommitted("alice", false);
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
              // first check in this transaction: a cache miss, loaded from the old snapshot
              assertTrue(check("alice"));
              assertTrue(check("alice"));
            });
    assertEquals(1, realm.loads.get());
    assertFalse(check("alice"));
    assertFalse(Boolean.TRUE.equals(tx().execute(s -> check("alice"))));
  }

  @Test
  void snapshotTakenBeforeRevokeDoesNotReplaceStaleWarmEntry() throws Exception {
    db.write("alice", true);
    assertTrue(check("alice")); // warm entry
    tx().executeWithoutResult(
            s -> {
              db.touch();
              try {
                changeCommitted("alice", false);
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
              assertTrue(check("alice"));
            });
    assertFalse(check("alice"));
  }

  @Test
  void writerChangesStayPrivateUntilCommit() throws Exception {
    db.write("alice", false);
    CountDownLatch written = new CountDownLatch(1);
    CountDownLatch othersChecked = new CountDownLatch(1);
    Future<Boolean> writer =
        pool.submit(
            () ->
                tx().execute(
                        s -> {
                          db.write("alice", true);
                          versions.recordChange(List.of("alice"));
                          boolean own = check("alice"); // read-your-own-writes
                          written.countDown();
                          await(othersChecked);
                          return own;
                        }));
    await(written);
    assertFalse(check("alice"));
    assertFalse(Boolean.TRUE.equals(tx().execute(s -> check("alice"))));
    othersChecked.countDown();
    assertTrue(writer.get(10, TimeUnit.SECONDS));
    assertTrue(check("alice"));
  }

  @Test
  void writerChangesAreDroppedOnRollback() throws Exception {
    db.write("alice", false);
    assertFalse(check("alice"));
    long before = versions.publishedVersion("alice");
    pool.submit(
            () ->
                tx().executeWithoutResult(
                        s -> {
                          db.write("alice", true);
                          versions.recordChange(List.of("alice"));
                          assertTrue(check("alice"));
                          s.setRollbackOnly();
                        }))
        .get(10, TimeUnit.SECONDS);
    assertTrue(versions.publishedVersion("alice") > before);
    assertFalse(check("alice"));
  }

  @Test
  void ownChangeMidTransactionIsSeenAndLaterChecksStayPrivate() {
    db.write("alice", false);
    tx().executeWithoutResult(
            s -> {
              assertFalse(check("alice"));
              db.write("alice", true);
              versions.recordChange(List.of("alice"));
              assertTrue(check("alice"));
              assertTrue(check("alice"));
            });
    assertTrue(check("alice"));
  }

  @Test
  void nestedRequiresNewGetsItsOwnBeginAndOuterStateIsRestored() {
    db.write("alice", true);
    tx().executeWithoutResult(
            outer -> {
              Object outerState = versions.currentTx();
              versions.recordChange(List.of("bob")); // outer's private change
              requiresNew()
                  .executeWithoutResult(
                      inner -> {
                        assertNotSame(outerState, versions.currentTx());
                        assertFalse(versions.currentTx().hasChanged("bob"));
                        db.write("carol", true);
                        versions.recordChange(List.of("carol"));
                      });
              // inner published on its own completion, outer's change still pending
              assertTrue(versions.publishedVersion("carol") > 0);
              assertEquals(0, versions.publishedVersion("bob"));
              assertEquals(outerState, versions.currentTx());
            });
    assertEquals(2, begins.get());
    assertTrue(versions.publishedVersion("bob") > versions.publishedVersion("carol"));
  }

  @Test
  void nothingStaysBoundOnAPooledThread() throws Exception {
    tx().executeWithoutResult(s -> versions.recordChange(List.of("alice")));
    assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
    long published = versions.publishedVersion("alice");
    tx().executeWithoutResult(s -> assertTrue(versions.currentTx().beginEpoch >= published));
  }

  @Test
  void transactionNotSeenBeginningLoadsPrivately() {
    FakeTxManager foreign = new FakeTxManager(db); // no listener
    db.write("alice", true);
    new TransactionTemplate(foreign)
        .executeWithoutResult(
            s -> {
              assertFalse(versions.currentTx().beginKnown);
              assertTrue(check("alice"));
            });
    assertTrue(check("alice"));
    assertEquals(2, realm.loads.get());
  }

  @Test
  void staleEntryPutByARacingLoaderIsRejected() {
    db.write("alice", false);
    assertFalse(check("alice"));
    // simulate a loader that validated, then lost a race with a publication before its put
    SimpleAuthorizationInfo granted = new SimpleAuthorizationInfo();
    granted.addStringPermission(PERM);
    long stale = versions.epoch();
    versions.recordChange(List.of("alice"));
    realm
        .getAuthorizationCache()
        .put(principals("alice", "test"), new VersionedAuthorizationInfo("alice", stale, granted));
    assertFalse(check("alice"));
  }

  @Test
  void afterTheRetryLimitTheLastLoadIsServedOnceUncached() {
    db.write("alice", true);
    // every load races a publication for the same user
    realm.afterEachRead = () -> versions.recordChange(List.of("alice"));
    assertTrue(check("alice"));
    assertEquals(AuthorizationCacheVersions.MAX_LOADS, realm.loads.get());
    realm.afterEachRead = null;
    assertTrue(check("alice"));
    assertEquals(AuthorizationCacheVersions.MAX_LOADS + 1, realm.loads.get());
  }

  /** Fable r3 finding 2: a reader keeps working while changes for it are published in a loop. */
  @Test
  void burstOfPublicationsNeverFailsAChangeAndEndsCurrent() throws Exception {
    db.write("alice", true);
    CountDownLatch done = new CountDownLatch(1);
    Future<?> publisher =
        pool.submit(
            () -> {
              while (done.getCount() > 0) {
                versions.recordChange(List.of("alice"));
              }
            });
    for (int i = 0; i < 2_000; i++) {
      assertTrue(check("alice"));
    }
    db.write("alice", false);
    versions.recordChange(List.of("alice"));
    done.countDown();
    publisher.get(10, TimeUnit.SECONDS);
    assertFalse(check("alice"));
  }

  @Test
  void everyRealmEntryForTheUserIsInvalidated() throws Exception {
    TestRealm other = newRealm("other");
    db.write("alice", true);
    assertTrue(check("alice"));
    assertTrue(other.isPermitted(principals("alice", "other"), PERM));
    changeCommitted("alice", false);
    assertFalse(check("alice"));
    assertFalse(other.isPermitted(principals("alice", "other"), PERM));
  }

  /** Fable r3 finding 3: a check between a write and its notification is evicted on notify. */
  @Test
  void checkBetweenWriteAndNotifyIsEvictedWhenTheChangeIsRecorded() throws Exception {
    db.write("alice", false);
    assertFalse(check("alice"));
    realm.getAuthorizationCache().clear();
    CountDownLatch notified = new CountDownLatch(1);
    CountDownLatch othersChecked = new CountDownLatch(1);
    Future<?> writer =
        pool.submit(
            () ->
                tx().executeWithoutResult(
                        s -> {
                          db.write("alice", true);
                          assertTrue(check("alice")); // shared: no change recorded yet
                          versions.recordChange(List.of("alice"));
                          notified.countDown();
                          await(othersChecked);
                        }));
    try {
      await(notified);
      assertFalse(check("alice"));
    } finally {
      othersChecked.countDown();
    }
    writer.get(10, TimeUnit.SECONDS);
    assertTrue(check("alice"));
  }

  /**
   * Fable r3 finding 1: a synchronization that runs after ours in {@code afterCompletion} (as
   * {@code @TransactionalEventListener} does) can look up and record changes. The change is
   * published at once, what it loads is not shared, nothing stays bound, and the next transaction
   * on the thread begins normally.
   */
  @Test
  void lookupsAndChangesInTheCompletionPhase() {
    db.write("alice", true);
    List<Boolean> seen = new ArrayList<>();
    tx().executeWithoutResult(
            s -> {
              versions.recordChange(List.of("carol"));
              TransactionSynchronizationManager.registerSynchronization(
                  new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                      assertTrue(versions.currentTx().completed);
                      assertTrue(versions.publishedVersion("carol") > 0);
                      seen.add(check("alice"));
                      versions.recordChange(List.of("bob"));
                    }
                  });
            });
    assertEquals(List.of(true), seen);
    assertTrue(versions.publishedVersion("bob") > versions.publishedVersion("carol"));
    assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
    assertTrue(check("alice"));
    assertEquals(2, realm.loads.get(), "the completion-phase load was shared");
    long published = versions.publishedVersion("bob");
    tx().executeWithoutResult(
            s -> {
              assertFalse(versions.currentTx().completed);
              assertTrue(versions.currentTx().beginEpoch >= published);
            });
  }

  /** A REQUIRES_NEW begun in the completion phase gets its own state; the completed one returns. */
  @Test
  void transactionBegunInTheCompletionPhaseRestoresTheCompletedState() {
    tx().executeWithoutResult(
            s ->
                TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                      @Override
                      public void afterCompletion(int status) {
                        AuthorizationCacheVersions.TxState completed = versions.currentTx();
                        requiresNew()
                            .executeWithoutResult(
                                inner -> {
                                  assertNotSame(completed, versions.currentTx());
                                  assertFalse(versions.currentTx().completed);
                                  versions.recordChange(List.of("dave"));
                                });
                        assertTrue(versions.publishedVersion("dave") > 0);
                        assertSame(completed, versions.currentTx());
                      }
                    }));
    assertEquals(2, begins.get());
    assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
  }

  @Test
  void beginNeverThrowsOnALeftoverState() {
    TransactionSynchronizationManager.bindResource(
        AuthorizationCacheVersions.class.getName() + ".txState",
        new AuthorizationCacheVersions.TxState(0, true, null, null));
    try {
      assertDoesNotThrow(
          () -> tx().executeWithoutResult(s -> assertTrue(versions.currentTx().beginEpoch >= 0)));
      assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
    } finally {
      TransactionSynchronizationManager.unbindResourceIfPossible(
          AuthorizationCacheVersions.class.getName() + ".txState");
    }
  }

  @Test
  void stateLeftBoundOutsideATransactionIsDiscarded() {
    TransactionSynchronizationManager.bindResource(
        AuthorizationCacheVersions.class.getName() + ".txState",
        new AuthorizationCacheVersions.TxState(0, true, null, null));
    assertNull(versions.currentTx());
    assertTrue(TransactionSynchronizationManager.getResourceMap().isEmpty());
  }

  /**
   * Fable r1 finding 1 and Astra r3 finding 4: {@code PermissionUtils.filter} drops an item whose
   * grant was revoked once the change is published. The other item has no grant and no ACL entry
   * for the reader, so the realm's answer is the final decision.
   */
  @Test
  void filterDropsAnItemWhoseGrantWasRevoked() throws Exception {
    DefaultSecurityManager securityManager = new DefaultSecurityManager(realm);
    Subject alice =
        new Subject.Builder(securityManager)
            .principals(principals("alice", "test"))
            .authenticated(true)
            .buildSubject();
    User aliceUser = TestFactory.createAnyUser("alice");
    RSForm form = TestFactory.createAnyForm();
    User owner = TestFactory.createAnyUser("owner");
    db.write("alice", true);
    assertEquals(List.of(GRANTED_RECORD), alice.execute(() -> readable(form, owner, aliceUser)));
    changeCommitted("alice", false);
    assertEquals(List.of(), alice.execute(() -> readable(form, owner, aliceUser)));
  }

  private static List<Long> readable(RSForm form, User owner, User reader) {
    List<BaseRecord> records = new ArrayList<>();
    for (long id : new long[] {GRANTED_RECORD, 2L}) {
      BaseRecord record = TestFactory.createAnySDForUser(form, owner);
      record.setId(id);
      records.add(record);
    }
    new PermissionUtils().filter(records, PermissionType.READ, reader);
    return records.stream().map(BaseRecord::getId).toList();
  }
}
