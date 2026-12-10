package com.researchspace.auth;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.cache.Cache;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.core.Ordered;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.ResourceHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Decides which Shiro authorisation data a realm may serve and share, so that a change to a user's
 * roles, permissions or groups is seen by that user's next permission check (RSDEV-2023).
 *
 * <h2>Rules</h2>
 *
 * One JVM-wide epoch counter orders three events: a transaction's begin, a load of a user's
 * authorisation data (its stamp), and the publication of a finished change to that user's data.
 *
 * <ul>
 *   <li>A shared cache entry is served only if its stamp is at least the user's last publication.
 *   <li>A load outside a transaction is stamped with the epoch read just before it. If a change for
 *       the user is published while it loads, it loads again. After {@link #MAX_LOADS} raced loads
 *       it serves the last one once, uncached, with a WARN: that load began after every publication
 *       that finished before the check started, which is the same guarantee an in-flight request
 *       gets.
 *   <li>A load inside a transaction is stamped with the epoch at transaction begin. The epoch is
 *       read in {@link #afterBegin}, which Spring calls after {@code doBegin} and before any
 *       statement runs, so before the transaction's database snapshot. A load is put in the shared
 *       cache only when its stamp is still current, the transaction's begin was seen, and the
 *       transaction has recorded no change. Otherwise it serves only that transaction.
 *   <li>{@link #recordChange} inside a transaction keeps the change private until the transaction
 *       completes: the transaction's checks for a changed user skip the shared cache and load
 *       through the transaction (read your own writes), and the change is published in {@code
 *       afterCommit} or, for every other outcome, in {@code afterCompletion}. Recording a change
 *       also evicts any shared entry this transaction put for that user earlier, which covers a
 *       check that ran between a write and its notification.
 *   <li>A change can also name groups. Each load records the groups it read, and an entry is
 *       current only if its stamp is also at least the last publication for each of those groups. A
 *       group change therefore reaches a member who joined after the writer resolved the group's
 *       members, without the two writes having to serialise.
 * </ul>
 *
 * <h2>Transaction support</h2>
 *
 * The listener must be registered on the transaction manager ({@code transactionExecutionListeners}
 * in {@code applicationContext-service.xml}). Joined {@code REQUIRED} transactions share the outer
 * state; {@code REQUIRES_NEW} gets its own state and the outer one is restored on resume. A
 * transaction from a manager without the listener gets a state on its first lookup, but only while
 * Spring transaction synchronization is active; its loads stay private.
 *
 * <p>Completion follows Spring's callback order: synchronization {@code afterCommit} (commit only),
 * then synchronization {@code afterCompletion} (every outcome, including a commit that fails before
 * {@code doCommit}), then the execution listeners. The state's synchronization has the highest
 * precedence, so in both phases it runs before any other callback. In {@code afterCommit} it
 * publishes the transaction's changes and marks the state completed: from then on, checks in that
 * transaction are neither shared nor kept, and changes publish at once. In {@code afterCompletion}
 * it publishes anything still pending and unbinds the state, so nothing outlives the transaction on
 * a pooled thread; later {@code afterCompletion} callbacks (for example
 * {@code @TransactionalEventListener} methods) run with no state and an active transaction, so
 * their loads are not shared and their changes publish at once. A {@code REQUIRES_NEW} run from
 * that phase leaves the completed transaction's session bound without its transaction flags, so a
 * load with any resource holder bound is not shared either. A state found bound with no active
 * transaction is discarded. Savepoints ({@code PROPAGATION_NESTED}) share the outer state; a
 * rollback to a savepoint does not discard private entries loaded after the savepoint, so a check
 * later in that transaction can still see a permission the rollback undid. RSpace uses no
 * savepoints.
 *
 * <h2>Database and Hibernate caches</h2>
 *
 * The loader reads through the transaction's Hibernate session. There is no open-session-in-view,
 * so the session opens at transaction begin and holds no entity older than the begin epoch; adding
 * OSIV would break this. {@code User}, {@code Group}, {@code UserGroup}, {@code Role} and the
 * {@code User.roles} and {@code Role.permissions} collections use {@code READ_WRITE} second-level
 * caching, which locks items on flush and replaces them inside Hibernate's commit, before {@code
 * afterCompletion} publishes, and never lets an older session overwrite a newer item. The query
 * cache rejects results older than the last update of their tables. {@code NONSTRICT_READ_WRITE}
 * would not give this (an old session can put a stale item back after the eviction), so {@code
 * AuthorizationCacheEntityStrategyTest} keeps it out of the loader's entities.
 *
 * <h2>Limits</h2>
 *
 * <ul>
 *   <li>Code that changes a user's roles, permissions or group membership must call {@link
 *       PermissionUtils#notifyUserOrGroupToRefreshCache} (or {@link PermissionUtils#refreshCache}
 *       for the current subject) in the same transaction, preferably before the change. A check for
 *       that user between the change and the notification can share uncommitted data until the
 *       notification evicts it.
 *   <li>A check in another request between the database commit and the publication in {@code
 *       afterCommit} can be answered from the old data; that request is in flight.
 *   <li>A transaction that began before a change was published keeps answering from its own
 *       snapshot, privately, until it ends.
 *   <li>Publications live in this JVM only. Multi-node deployments are not supported. Entries are
 *       never removed: removing one would make old stamps look current.
 * </ul>
 */
@Slf4j
@Component
public class AuthorizationCacheVersions implements TransactionExecutionListener {

  /** Loads per lookup outside a transaction; only publications for the same user cause a retry. */
  static final int MAX_LOADS = 3;

  private static final String TX_STATE = AuthorizationCacheVersions.class.getName() + ".txState";

  private final AtomicLong epoch = new AtomicLong();
  private final ConcurrentHashMap<String, Long> publishedAt = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<Long, Long> groupPublishedAt = new ConcurrentHashMap<>();
  private final List<Consumer<Set<String>>> publishListeners = new CopyOnWriteArrayList<>();

  /** Authorisation state of one transaction. Only its own thread touches it. */
  static final class TxState {
    final long beginEpoch;
    final boolean beginKnown;
    @Nullable final TransactionExecution execution;

    boolean completed;
    @Nullable Set<String> changedUsers;
    @Nullable Set<Long> changedGroups;
    @Nullable Map<PrivateKey, VersionedAuthorizationInfo> privateInfos;
    @Nullable List<SharedPut> sharedPuts;

    TxState(long beginEpoch, boolean beginKnown, @Nullable TransactionExecution execution) {
      this.beginEpoch = beginEpoch;
      this.beginKnown = beginKnown;
      this.execution = execution;
    }

    boolean hasChanges() {
      return changedUsers != null || changedGroups != null;
    }

    /** Whether a change recorded in this transaction may affect this data. */
    boolean affects(VersionedAuthorizationInfo info) {
      return affects(info, changedUsers, changedGroups);
    }

    static boolean affects(
        VersionedAuthorizationInfo info,
        @Nullable Collection<String> usernames,
        @Nullable Collection<Long> groupIds) {
      if (usernames != null && usernames.contains(info.getUsername())) {
        return true;
      }
      return groupIds != null && info.getGroupIds().stream().anyMatch(groupIds::contains);
    }

    boolean mayShare() {
      return beginKnown && !completed && !hasChanges();
    }

    void keepPrivate(PrivateKey key, VersionedAuthorizationInfo info) {
      if (privateInfos == null) {
        privateInfos = new HashMap<>();
      }
      privateInfos.put(key, info);
    }

    void rememberSharedPut(
        Cache<Object, AuthorizationInfo> cache, Object key, VersionedAuthorizationInfo info) {
      if (sharedPuts == null) {
        sharedPuts = new ArrayList<>();
      }
      sharedPuts.add(new SharedPut(cache, key, info));
    }

    /** Drops this transaction's private entries and its own shared puts that a change affects. */
    void forget(Collection<String> usernames, Collection<Long> groupIds) {
      if (privateInfos != null) {
        privateInfos.values().removeIf(info -> affects(info, usernames, groupIds));
      }
      if (sharedPuts != null) {
        sharedPuts.removeIf(
            put -> {
              if (!affects(put.info(), usernames, groupIds)) {
                return false;
              }
              put.cache().remove(put.key());
              return true;
            });
      }
    }

    /** From the first completion callback on: nothing private is kept, and nothing is pending. */
    @Nullable
    Changes complete() {
      completed = true;
      privateInfos = null;
      sharedPuts = null;
      if (!hasChanges()) {
        return null;
      }
      Changes pending = new Changes(changedUsers, changedGroups);
      changedUsers = null;
      changedGroups = null;
      return pending;
    }
  }

  record PrivateKey(String realmName, Object cacheKey) {}

  record SharedPut(
      Cache<Object, AuthorizationInfo> cache, Object key, VersionedAuthorizationInfo info) {}

  record Changes(@Nullable Collection<String> usernames, @Nullable Collection<Long> groupIds) {}

  /** The epoch of the user's last published change, 0 if none. */
  long publishedVersion(String username) {
    return publishedAt.getOrDefault(username, 0L);
  }

  /** The epoch of the group's last published change, 0 if none. */
  long publishedGroupVersion(Long groupId) {
    return groupPublishedAt.getOrDefault(groupId, 0L);
  }

  long epoch() {
    return epoch.get();
  }

  private boolean isCurrent(VersionedAuthorizationInfo info) {
    long version = info.getVersion();
    if (version < publishedVersion(info.getUsername())) {
      return false;
    }
    for (Long groupId : info.getGroupIds()) {
      if (version < publishedGroupVersion(groupId)) {
        return false;
      }
    }
    return true;
  }

  /** Called with the usernames of each publication, after commit or rollback. */
  void addPublishListener(Consumer<Set<String>> listener) {
    publishListeners.add(listener);
  }

  // ---- transaction lifecycle

  @Override
  public void afterBegin(TransactionExecution transaction, @Nullable Throwable beginFailure) {
    if (beginFailure != null
        || !transaction.isNewTransaction()
        || !TransactionSynchronizationManager.isSynchronizationActive()) {
      return;
    }
    try {
      if (TransactionSynchronizationManager.unbindResourceIfPossible(TX_STATE) != null) {
        log.warn("Discarding authorisation state left bound by an earlier transaction");
      }
      bind(new TxState(epoch.get(), true, transaction));
    } catch (RuntimeException e) {
      log.warn("Could not track authorisation state for a new transaction", e);
    }
  }

  @Override
  public void afterCommit(TransactionExecution transaction, @Nullable Throwable commitFailure) {
    release(transaction);
  }

  @Override
  public void afterRollback(TransactionExecution transaction, @Nullable Throwable rollbackFailure) {
    release(transaction);
  }

  /**
   * Fallback only: {@link Lifecycle#afterCompletion} normally unbinds the state before Spring calls
   * the execution listeners.
   */
  private void release(TransactionExecution transaction) {
    if (!transaction.isNewTransaction()) {
      return;
    }
    try {
      TxState state = (TxState) TransactionSynchronizationManager.getResource(TX_STATE);
      if (state != null && state.execution == transaction) {
        TransactionSynchronizationManager.unbindResource(TX_STATE);
      }
    } catch (RuntimeException e) {
      log.warn("Could not release authorisation state after completion", e);
    }
  }

  private TxState bind(TxState state) {
    // register before binding: if registration fails, nothing is left bound
    TransactionSynchronizationManager.registerSynchronization(new Lifecycle(state));
    TransactionSynchronizationManager.bindResource(TX_STATE, state);
    return state;
  }

  /**
   * Runs before every other synchronization (highest precedence), so no other completion callback
   * sees an uncompleted state. Spring calls {@code afterCommit} (commit only) and then {@code
   * afterCompletion} (every outcome, including a commit that failed before {@code doCommit}).
   */
  private final class Lifecycle implements TransactionSynchronization {
    private final TxState state;

    Lifecycle(TxState state) {
      this.state = state;
    }

    @Override
    public int getOrder() {
      return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void suspend() {
      TransactionSynchronizationManager.unbindResourceIfPossible(TX_STATE);
    }

    @Override
    public void resume() {
      TransactionSynchronizationManager.unbindResourceIfPossible(TX_STATE);
      TransactionSynchronizationManager.bindResource(TX_STATE, state);
    }

    @Override
    public void afterCommit() {
      publishPending();
    }

    @Override
    public void afterCompletion(int status) {
      publishPending();
      // Spring has cleared synchronization by now, so later callbacks find no state and behave as
      // outside a transaction, without sharing (see getOrLoad)
      if (TransactionSynchronizationManager.getResource(TX_STATE) == state) {
        TransactionSynchronizationManager.unbindResource(TX_STATE);
      }
    }

    private void publishPending() {
      Changes pending = state.complete();
      if (pending != null) {
        publish(pending.usernames(), pending.groupIds());
      }
    }
  }

  /**
   * The state of the current transaction, or null outside one. A state still bound when no actual
   * transaction is active is left over (for example after a failed completion) and is discarded.
   */
  @Nullable
  TxState currentTx() {
    TxState state = (TxState) TransactionSynchronizationManager.getResource(TX_STATE);
    boolean actual = TransactionSynchronizationManager.isActualTransactionActive();
    if (state != null && !actual) {
      log.warn("Discarding authorisation state left bound outside a transaction");
      TransactionSynchronizationManager.unbindResource(TX_STATE);
      state = null;
    }
    if (state == null && actual && TransactionSynchronizationManager.isSynchronizationActive()) {
      // a transaction this listener did not see begin: the age of its snapshot is unknown
      state = bind(new TxState(epoch.get(), false, null));
    }
    return state;
  }

  // ---- changes

  /**
   * Records a change to these users' authorisation data, as {@link #recordChange(Collection,
   * Collection)} with no groups.
   */
  public void recordChange(Collection<String> usernames) {
    recordChange(usernames, List.of());
  }

  /**
   * Records a change to these users' authorisation data and to these groups' permissions or
   * membership. A group change reaches every user whose data was loaded with that group, including
   * a member who joined after the caller resolved the group's members.
   *
   * <p>Inside a transaction it is published when the transaction completes (commit or rollback);
   * until then, that transaction's checks for the affected users load privately. Outside a
   * transaction, or once it has completed, it is published at once.
   */
  public void recordChange(Collection<String> usernames, Collection<Long> groupIds) {
    if (usernames.isEmpty() && groupIds.isEmpty()) {
      return;
    }
    TxState tx = currentTx();
    if (tx != null) {
      tx.forget(usernames, groupIds);
    }
    if (tx == null || tx.completed) {
      publish(usernames, groupIds);
      return;
    }
    if (!usernames.isEmpty()) {
      if (tx.changedUsers == null) {
        tx.changedUsers = new LinkedHashSet<>();
      }
      tx.changedUsers.addAll(usernames);
    }
    if (!groupIds.isEmpty()) {
      if (tx.changedGroups == null) {
        tx.changedGroups = new LinkedHashSet<>();
      }
      tx.changedGroups.addAll(groupIds);
    }
  }

  private void publish(
      @Nullable Collection<String> usernames, @Nullable Collection<Long> groupIds) {
    if (groupIds != null) {
      for (Long groupId : groupIds) {
        groupPublishedAt.merge(groupId, epoch.incrementAndGet(), Math::max);
      }
    }
    Set<String> published = usernames == null ? Set.of() : new LinkedHashSet<>(usernames);
    for (String username : published) {
      publishedAt.merge(username, epoch.incrementAndGet(), Math::max);
    }
    if (!published.isEmpty()) {
      publishListeners.forEach(listener -> listener.accept(published));
    }
  }

  // ---- lookups

  /**
   * Shiro's cache-or-load with the rules in the class Javadoc. Every value returned is validated: a
   * shared entry must be current, and a fresh load is the caller's own view.
   *
   * @return the user's authorisation info, or null if the realm has none for these principals
   */
  @Nullable
  AuthorizationInfo getOrLoad(RSpaceRealm realm, String username, PrincipalCollection principals) {
    Cache<Object, AuthorizationInfo> cache = realm.sharedAuthorizationCache();
    Object key = cache == null ? null : realm.authorizationCacheKey(principals);
    VersionedAuthorizationInfo last = null;
    for (int load = 1; load <= MAX_LOADS; load++) {
      TxState tx = currentTx();
      if (tx != null && tx.privateInfos != null) {
        VersionedAuthorizationInfo own = tx.privateInfos.get(privateKey(realm, principals));
        if (own != null) {
          return own;
        }
      }
      if (cache != null
          && cache.get(key) instanceof VersionedAuthorizationInfo shared
          && username.equals(shared.getUsername())
          && isCurrent(shared)
          && (tx == null || !tx.affects(shared))) {
        return shared;
      }
      long stamp = tx != null ? tx.beginEpoch : epoch.get();
      AuthorizationInfo data = realm.loadAuthorizationInfo(principals);
      if (data == null) {
        return null;
      }
      VersionedAuthorizationInfo loaded = new VersionedAuthorizationInfo(username, stamp, data);
      if (tx != null) {
        if (tx.completed) {
          // completion phase: the change is published, so keep nothing; serve this load once
        } else if (cache != null && tx.mayShare() && isCurrent(loaded)) {
          cache.put(key, loaded);
          tx.rememberSharedPut(cache, key, loaded);
        } else {
          tx.keepPrivate(privateKey(realm, principals), loaded);
        }
        // the transaction's own view: its snapshot is no older than its begin
        return loaded;
      }
      if (TransactionSynchronizationManager.isActualTransactionActive()
          || transactionalResourceBound()) {
        // a transaction without synchronization or in its completion phase, or a completed
        // transaction's session still bound (after a REQUIRES_NEW run from its afterCompletion,
        // Spring resumes the session without the transaction flags): never share
        return loaded;
      }
      if (isCurrent(loaded)) {
        if (cache != null) {
          cache.put(key, loaded);
        }
        return loaded;
      }
      last = loaded; // a change for this user was published during the load
    }
    log.warn(
        "Authorisation data for {} changed during each of {} loads; serving the last load once,"
            + " uncached",
        username,
        MAX_LOADS);
    return last;
  }

  /** Outside a transaction no resource holder (Hibernate session, JDBC connection) is bound. */
  private static boolean transactionalResourceBound() {
    return TransactionSynchronizationManager.getResourceMap().values().stream()
        .anyMatch(ResourceHolder.class::isInstance);
  }

  private static PrivateKey privateKey(RSpaceRealm realm, PrincipalCollection principals) {
    return new PrivateKey(realm.getName(), realm.authorizationCacheKey(principals));
  }
}
