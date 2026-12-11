package com.researchspace.service.inventory;

import com.researchspace.dao.ContainerDao;
import com.researchspace.model.User;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Takes the workbench lock for a create, and decides whether the create may place new items on the
 * workbench without loading its locations (RSDEV-1974).
 *
 * <p>Loading {@code Container.locations} hydrates every stored item, because each {@code
 * ContainerLocation} has eager inverse one-to-one associations, so a create for a user with a large
 * workbench used to cost one hydration of the whole workbench. Appending at {@code max(coordX) + 1}
 * and changing the content counts by one is exact only if no other transaction can add to or remove
 * from the workbench before ours commits, and our reads see every commit made before we took the
 * lock. Neither the database (no unique key on location coordinates) nor Hibernate (no version on
 * {@code Container}) would catch a mistake, so the fast path is allowed only when:
 *
 * <ul>
 *   <li>the transaction holds the workbench's {@code FOR UPDATE} lock. The two creates below take
 *       it first; every other workbench writer will take it first once the workbench-lock ticket
 *       (to be filed) lands;
 *   <li>the transaction was begun for the calling entry point, and the lock is its first statement:
 *       InnoDB creates the REPEATABLE READ read view at the first plain read, so only then do our
 *       later reads see every earlier lock holder's commit. The entry points are {@code
 *       SampleApiManager.createNewApiSample} and {@code
 *       InventoryBulkOperationApiManager.runBulkOperation}. {@link EntryInterceptor}, ordered
 *       before their transaction advice, records whether a transaction was already active when the
 *       call arrived; if none was, the advice that runs next begins it. The deployed application
 *       wraps each manager in two proxies (the {@code aop:config} advisors are applied again by the
 *       {@code DefaultAdvisorAutoProxyCreator} in security.xml), so the inner layer inherits the
 *       outer layer's record for the same method. As a second guard, the transaction's name (the
 *       method whose advice began it) must equal the method of the innermost transaction advice,
 *       which rejects a lock taken from another manager joined into the entry point's transaction.
 *       The first-statement rule is a code rule at the two entry points, pinned by {@code
 *       WorkbenchAppendIT};
 *   <li>the session holds no entities yet, so nothing was read before the lock and no stale state
 *       from an earlier transaction on the same session is used.
 * </ul>
 *
 * <p>When all hold, {@link #lockWorkbench(User)} binds a {@link Holder} to the transaction. A
 * nested call to {@link #lockWorkbench(User)} in the same transaction (an atomic bulk create calls
 * {@code createNewApiSample} once per item) locks again and reuses the bound holder. Any other call
 * still takes the lock and binds nothing, so its caller uses the loading path. The holder is
 * unbound when the transaction is suspended and rebound on resume, and unbound on commit and
 * rollback, as in {@code TransactionScopedVersionBumpGuard}.
 */
@Slf4j
@Component
public class WorkbenchAppendContext {

  private static final String HOLDER_KEY = WorkbenchAppendContext.class.getName() + ".holder";

  /** The entry-point calls on this thread, innermost first; see {@link EntryInterceptor}. */
  private static final ThreadLocal<Deque<Entry>> ENTRIES = ThreadLocal.withInitial(ArrayDeque::new);

  private record Entry(String method, boolean noIncomingTransaction) {}

  /**
   * Records, before the transaction advice of an entry point runs, whether the call arrived without
   * a transaction. Applied to the two entry points by the {@code workbenchAppendEntry} advisor in
   * applicationContext-service.xml, ordered before the transaction advisors. In the deployed double
   * proxy the inner layer sees the transaction the outer advice began, and inherits the outer
   * record for the same method; the entry points never call themselves.
   */
  @Component("workbenchAppendEntryInterceptor")
  public static final class EntryInterceptor implements MethodInterceptor {
    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
      String method = invocation.getMethod().getName();
      Deque<Entry> entries = ENTRIES.get();
      Entry enclosing = entries.peek();
      boolean noIncomingTransaction =
          !TransactionSynchronizationManager.isActualTransactionActive()
              || (enclosing != null
                  && enclosing.noIncomingTransaction()
                  && enclosing.method().equals(method));
      entries.push(new Entry(method, noIncomingTransaction));
      try {
        return invocation.proceed();
      } finally {
        entries.pop();
        if (entries.isEmpty()) {
          ENTRIES.remove();
        }
      }
    }
  }

  private @Autowired ContainerDao containerDao;
  private @Autowired SessionFactory sessionFactory;

  /** The per-transaction state of a workbench that may be appended to without loading it. */
  public static final class Holder {
    private final Long workbenchId;
    private Integer nextCoordX;

    Holder(Long workbenchId) {
      this.workbenchId = workbenchId;
    }

    /** The id of the locked workbench. */
    public Long getWorkbenchId() {
      return workbenchId;
    }

    /** The next free coordX, or null if it has to be read from the database. */
    public Integer getNextCoordX() {
      return nextCoordX;
    }

    /** Sets the next free coordX; null makes the next append read it from the database. */
    public void setNextCoordX(Integer nextCoordX) {
      this.nextCoordX = nextCoordX;
    }
  }

  /**
   * Locks the user's workbench row, always, and returns the holder that allows appending to it
   * without loading its locations, if this transaction may do so (see the class comment).
   *
   * @return the holder bound to this transaction for the user's workbench, or empty if the caller
   *     must use the loading path
   */
  public Optional<Holder> lockWorkbench(User user) {
    Long workbenchId = containerDao.lockWorkbenchForUser(user);
    if (workbenchId == null
        || !TransactionSynchronizationManager.isActualTransactionActive()
        || !TransactionSynchronizationManager.isSynchronizationActive()) {
      return Optional.empty();
    }
    Holder bound = (Holder) TransactionSynchronizationManager.getResource(HOLDER_KEY);
    if (bound != null) {
      return workbenchId.equals(bound.workbenchId) ? Optional.of(bound) : Optional.empty();
    }
    Entry entry = ENTRIES.get().peek();
    if (entry == null) {
      return Optional.empty();
    }
    String refusal = refusal(entry);
    if (refusal != null) {
      log.debug("No workbench append holder for {}: {}", entry.method(), refusal);
      return Optional.empty();
    }
    Holder holder = new Holder(workbenchId);
    // register before binding: if registration fails nothing is left bound
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void suspend() {
            TransactionSynchronizationManager.unbindResourceIfPossible(HOLDER_KEY);
          }

          @Override
          public void resume() {
            TransactionSynchronizationManager.bindResource(HOLDER_KEY, holder);
          }

          @Override
          public void afterCompletion(int status) {
            TransactionSynchronizationManager.unbindResourceIfPossible(HOLDER_KEY);
          }
        });
    TransactionSynchronizationManager.bindResource(HOLDER_KEY, holder);
    return Optional.of(holder);
  }

  /**
   * @return the holder bound to the current transaction, if it is for this workbench
   */
  public Optional<Holder> current(Long workbenchId) {
    Holder bound = (Holder) TransactionSynchronizationManager.getResource(HOLDER_KEY);
    if (bound != null && bound.workbenchId.equals(workbenchId)) {
      return Optional.of(bound);
    }
    return Optional.empty();
  }

  /** Why the entry point's transaction may not use the fast path, or null if it may. */
  private String refusal(Entry entry) {
    if (!entry.noIncomingTransaction()) {
      return "the call joined an existing transaction";
    }
    String joinpoint = InnermostAdvice.joinpoint();
    if (joinpoint == null
        || !joinpoint.equals(TransactionSynchronizationManager.getCurrentTransactionName())) {
      return "the lock was not taken by the method whose advice began the transaction";
    }
    long entities = sessionFactory.getCurrentSession().getStatistics().getEntityCount();
    if (entities != 0) {
      return entities + " entities were loaded before the lock";
    }
    return null;
  }

  /** Reaches the protected {@code currentTransactionInfo()}; never instantiated. */
  private abstract static class InnermostAdvice extends TransactionAspectSupport {
    /** The method of the innermost transaction advice on this thread, or null if there is none. */
    static String joinpoint() {
      TransactionInfo info = currentTransactionInfo();
      return info == null ? null : info.getJoinpointIdentification();
    }
  }
}
