package com.researchspace.service.inventory;

import com.researchspace.dao.ContainerDao;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import java.util.Optional;
import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.EntityKey;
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
 *   <li>the transaction holds the workbench's {@code FOR UPDATE} lock, which every workbench writer
 *       takes first;
 *   <li>the transaction was begun by the transaction advice around the calling method itself, and
 *       the lock is the first statement of that method: InnoDB creates the REPEATABLE READ read
 *       view at the first plain read, so only then do our later reads see every earlier lock
 *       holder's commit. The deployed application wraps each manager in two transaction proxies
 *       (the {@code aop:config} advisors are applied again by the {@code
 *       DefaultAdvisorAutoProxyCreator} in security.xml): the outer one begins the transaction and
 *       the inner one joins it, with nothing run in between. So "begun around this method" means
 *       the transaction's name, which Spring sets to the method that began it, equals the method of
 *       the innermost advice around the caller. The first-statement rule is a code rule at the two
 *       callers, {@code SampleApiManager.createNewApiSample} and {@code
 *       InventoryBulkOperationApiManager.runBulkOperation}, pinned by {@code WorkbenchAppendIT};
 *   <li>the workbench entity is not already in the session, so no stale state from an earlier
 *       transaction on the same session is used.
 * </ul>
 *
 * <p>When all hold, {@link #lockWorkbench(User)} binds a {@link Holder} to the transaction. A
 * nested call to {@link #lockWorkbench(User)} in the same transaction (an atomic bulk create calls
 * {@code createNewApiSample} once per item) locks again and reuses the bound holder. Any other call
 * still takes the lock and binds nothing, so its caller uses the loading path. The holder is
 * unbound when the transaction is suspended and rebound on resume, and unbound on commit and
 * rollback, as in {@code TransactionScopedVersionBumpGuard}.
 */
@Component
public class WorkbenchAppendContext {

  private static final String HOLDER_KEY = WorkbenchAppendContext.class.getName() + ".holder";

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
    if (!transactionBegunAroundCaller() || workbenchInSession(workbenchId)) {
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

  /**
   * True if the advice around the calling method began this transaction: its joinpoint is the
   * transaction's name. False for a transaction driven without the advice (e.g. a {@code
   * TransactionTemplate}) or begun around another method that the caller joined.
   */
  private static boolean transactionBegunAroundCaller() {
    String joinpoint = InnermostAdvice.joinpoint();
    return joinpoint != null
        && joinpoint.equals(TransactionSynchronizationManager.getCurrentTransactionName());
  }

  /** Reaches the protected {@code currentTransactionInfo()}; never instantiated. */
  private abstract static class InnermostAdvice extends TransactionAspectSupport {
    /** The method of the innermost transaction advice on this thread, or null if there is none. */
    static String joinpoint() {
      TransactionInfo info = currentTransactionInfo();
      return info == null ? null : info.getJoinpointIdentification();
    }
  }

  private boolean workbenchInSession(Long workbenchId) {
    return sessionFactory.getCurrentSession().getStatistics().getEntityKeys().stream()
        .map(EntityKey.class::cast)
        .anyMatch(
            key ->
                Container.class.getName().equals(key.getEntityName())
                    && workbenchId.equals(key.getIdentifier()));
  }
}
