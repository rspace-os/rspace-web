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
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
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
 *       afterCompletion}, after commit and after rollback. Recording a change also evicts any
 *       shared entry this transaction put for that user earlier, which covers a check that ran
 *       between a write and its notification.
 * </ul>
 *
 * <h2>Transaction support</h2>
 *
 * The listener must be registered on the transaction manager ({@code transactionExecutionListeners}
 * in {@code applicationContext-service.xml}). Joined {@code REQUIRED} transactions share the outer
 * state; {@code REQUIRES_NEW} gets its own state and the outer one is restored on resume. A
 * transaction from a manager without the listener gets a state on its first lookup, but only while
 * Spring transaction synchronization is active; its loads stay private. During and after a
 * transaction's completion (for example in {@code @TransactionalEventListener} methods) the state
 * is marked completed until the listener's {@code afterCommit} or {@code afterRollback}: loads are
 * never shared and changes are published at once. A transaction begun from that phase stacks its
 * own state on top. Savepoints ({@code PROPAGATION_NESTED}) share the outer state; a rollback to a
 * savepoint does not discard private entries loaded after the savepoint, so a check later in that
 * transaction can still see a permission the rollback undid. RSpace uses no savepoints.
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
 *   <li>A check that runs between the database commit and the publication in {@code
 *       afterCompletion} can be answered from the old data; that request is in flight.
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
  private final List<Consumer<Set<String>>> publishListeners = new CopyOnWriteArrayList<>();

  /** Authorisation state of one transaction. Only its own thread touches it. */
  static final class TxState {
    final long beginEpoch;
    final boolean beginKnown;
    @Nullable final TransactionExecution execution;

    /** A completed transaction's state that was bound when this transaction began. */
    @Nullable final TxState outer;

    boolean completed;
    @Nullable Set<String> changed;
    @Nullable Map<PrivateKey, VersionedAuthorizationInfo> privateInfos;
    @Nullable Map<String, List<SharedPut>> sharedPuts;

    TxState(
        long beginEpoch,
        boolean beginKnown,
        @Nullable TransactionExecution execution,
        @Nullable TxState outer) {
      this.beginEpoch = beginEpoch;
      this.beginKnown = beginKnown;
      this.execution = execution;
      this.outer = outer;
    }

    boolean hasChanged(String username) {
      return changed != null && changed.contains(username);
    }

    boolean mayShare() {
      return beginKnown && !completed && changed == null;
    }

    void keepPrivate(PrivateKey key, VersionedAuthorizationInfo info) {
      if (privateInfos == null) {
        privateInfos = new HashMap<>();
      }
      privateInfos.put(key, info);
    }

    void rememberSharedPut(String username, Cache<Object, AuthorizationInfo> cache, Object key) {
      if (sharedPuts == null) {
        sharedPuts = new HashMap<>();
      }
      sharedPuts.computeIfAbsent(username, u -> new ArrayList<>()).add(new SharedPut(cache, key));
    }

    /** Drops this transaction's private entries and its own shared puts for these users. */
    void forget(Collection<String> usernames) {
      if (privateInfos != null) {
        privateInfos.values().removeIf(info -> usernames.contains(info.getUsername()));
      }
      if (sharedPuts != null) {
        for (String username : usernames) {
          List<SharedPut> puts = sharedPuts.remove(username);
          if (puts != null) {
            puts.forEach(put -> put.cache().remove(put.key()));
          }
        }
      }
    }
  }

  record PrivateKey(String realmName, Object cacheKey) {}

  record SharedPut(Cache<Object, AuthorizationInfo> cache, Object key) {}

  /** The epoch of the user's last published change, 0 if none. */
  long publishedVersion(String username) {
    return publishedAt.getOrDefault(username, 0L);
  }

  long epoch() {
    return epoch.get();
  }

  private boolean isCurrent(VersionedAuthorizationInfo info) {
    return info.getVersion() >= publishedVersion(info.getUsername());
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
      TxState leftover =
          (TxState) TransactionSynchronizationManager.unbindResourceIfPossible(TX_STATE);
      TxState outer = null;
      if (leftover != null) {
        if (leftover.completed) {
          // begun from another transaction's completion phase: restore that state afterwards
          outer = leftover;
        } else {
          log.warn("Discarding authorisation state left bound by an earlier transaction");
        }
      }
      bind(new TxState(epoch.get(), true, transaction, outer));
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

  /** Unbinds this transaction's completed state, restoring the state it began on top of. */
  private void release(TransactionExecution transaction) {
    if (!transaction.isNewTransaction()) {
      return;
    }
    try {
      TxState state = (TxState) TransactionSynchronizationManager.getResource(TX_STATE);
      if (state != null && state.execution == transaction) {
        TransactionSynchronizationManager.unbindResource(TX_STATE);
        if (state.outer != null) {
          TransactionSynchronizationManager.bindResource(TX_STATE, state.outer);
        }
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

  private final class Lifecycle implements TransactionSynchronization {
    private final TxState state;

    Lifecycle(TxState state) {
      this.state = state;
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
    public void afterCompletion(int status) {
      state.completed = true;
      state.privateInfos = null;
      state.sharedPuts = null;
      if (state.changed != null) {
        Set<String> changed = state.changed;
        state.changed = null;
        publish(changed);
      }
      if (!state.beginKnown) {
        // no execution listener will release a state bound lazily
        TransactionSynchronizationManager.unbindResourceIfPossible(TX_STATE);
      }
    }
  }

  @Nullable
  TxState currentTx() {
    TxState state = (TxState) TransactionSynchronizationManager.getResource(TX_STATE);
    boolean actual = TransactionSynchronizationManager.isActualTransactionActive();
    if (state != null && !state.completed && !actual) {
      log.warn("Discarding authorisation state left bound outside a transaction");
      TransactionSynchronizationManager.unbindResource(TX_STATE);
      state = null;
    }
    if (state == null && actual && TransactionSynchronizationManager.isSynchronizationActive()) {
      // a transaction this listener did not see begin: the age of its snapshot is unknown
      state = bind(new TxState(epoch.get(), false, null, null));
    }
    return state;
  }

  // ---- changes

  /**
   * Records a change to these users' authorisation data. Inside a transaction it is published when
   * the transaction completes (commit or rollback); until then, that transaction's checks for these
   * users load privately. Outside a transaction, or once it has completed, it is published at once.
   */
  public void recordChange(Collection<String> usernames) {
    if (usernames.isEmpty()) {
      return;
    }
    TxState tx = currentTx();
    if (tx != null) {
      tx.forget(usernames);
    }
    if (tx == null || tx.completed) {
      publish(usernames);
      return;
    }
    if (tx.changed == null) {
      tx.changed = new LinkedHashSet<>();
    }
    tx.changed.addAll(usernames);
  }

  private void publish(Collection<String> usernames) {
    Set<String> published = new LinkedHashSet<>(usernames);
    for (String username : published) {
      publishedAt.merge(username, epoch.incrementAndGet(), Math::max);
    }
    publishListeners.forEach(listener -> listener.accept(published));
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
      PrivateKey privateKey = null;
      if (tx != null && tx.privateInfos != null) {
        privateKey = new PrivateKey(realm.getName(), realm.authorizationCacheKey(principals));
        VersionedAuthorizationInfo own = tx.privateInfos.get(privateKey);
        if (own != null) {
          return own;
        }
      }
      if (cache != null && (tx == null || !tx.hasChanged(username))) {
        if (cache.get(key) instanceof VersionedAuthorizationInfo shared
            && username.equals(shared.getUsername())
            && isCurrent(shared)) {
          return shared;
        }
      }
      long stamp = tx != null ? tx.beginEpoch : epoch.get();
      AuthorizationInfo data = realm.loadAuthorizationInfo(principals);
      if (data == null) {
        return null;
      }
      VersionedAuthorizationInfo loaded = new VersionedAuthorizationInfo(username, stamp, data);
      if (tx != null) {
        if (cache != null && tx.mayShare() && isCurrent(loaded)) {
          cache.put(key, loaded);
          tx.rememberSharedPut(username, cache, key);
        } else {
          tx.keepPrivate(
              privateKey != null
                  ? privateKey
                  : new PrivateKey(realm.getName(), realm.authorizationCacheKey(principals)),
              loaded);
        }
        // the transaction's own view: its snapshot is no older than its begin
        return loaded;
      }
      if (TransactionSynchronizationManager.isActualTransactionActive()) {
        // a transaction without synchronization, or in its completion phase: never share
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
}
