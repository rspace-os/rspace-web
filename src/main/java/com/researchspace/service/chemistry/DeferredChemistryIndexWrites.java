package com.researchspace.service.chemistry;

import com.researchspace.model.RSChemElement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Holds the chemical search index writes ({@link ChemistryProvider#save}) of one transaction and
 * sends them only after it commits, so a rolled-back API field save leaves no index entry for a
 * chem element that was never stored.
 *
 * <p>Bound only by {@code RecordManager.saveFieldContentsAndDocument}; other callers bind nothing
 * and index inside their transaction, as before. Each element is indexed once, in its state at
 * commit. An index write that fails after the commit is logged at WARN with the element and
 * chemistry file ids and skipped: the element, field and document stay committed, the API call
 * succeeds, and the element is missing from chemical search until its structure is saved again.
 * There is no automatic retry. On rollback nothing is sent.
 */
@Slf4j
public class DeferredChemistryIndexWrites implements TransactionSynchronization {

  private record Pending(RSChemElement element, ChemistryProvider provider) {}

  private final Map<Long, Pending> pending = new LinkedHashMap<>();

  /**
   * Binds a new instance to the current transaction and registers it for completion callbacks, or
   * returns the one already bound when the save joins an outer transaction. Requires active
   * transaction synchronization.
   */
  public static DeferredChemistryIndexWrites bindToCurrentTransaction() {
    Optional<DeferredChemistryIndexWrites> bound = current();
    if (bound.isPresent()) {
      return bound.get();
    }
    DeferredChemistryIndexWrites writes = new DeferredChemistryIndexWrites();
    TransactionSynchronizationManager.registerSynchronization(writes);
    TransactionSynchronizationManager.bindResource(DeferredChemistryIndexWrites.class, writes);
    return writes;
  }

  /** The instance bound to the current transaction, if any. */
  public static Optional<DeferredChemistryIndexWrites> current() {
    return Optional.ofNullable(
        (DeferredChemistryIndexWrites)
            TransactionSynchronizationManager.getResource(DeferredChemistryIndexWrites.class));
  }

  /** Indexes {@code element}, which must already have an id, with {@code provider} after commit. */
  public void add(RSChemElement element, ChemistryProvider provider) {
    pending.put(element.getId(), new Pending(element, provider));
  }

  /** Unbinds while a nested {@code REQUIRES_NEW} transaction runs, so it binds its own. */
  @Override
  public void suspend() {
    TransactionSynchronizationManager.unbindResourceIfPossible(DeferredChemistryIndexWrites.class);
  }

  @Override
  public void resume() {
    TransactionSynchronizationManager.bindResource(DeferredChemistryIndexWrites.class, this);
  }

  @Override
  public void afterCommit() {
    for (Pending write : pending.values()) {
      try {
        write.provider().save(write.element());
      } catch (RuntimeException e) {
        log.warn(
            "Chem element {} of chemistry file {} is saved but could not be added to the chemical"
                + " search index; it is missing from chemical search until saved again",
            write.element().getId(),
            write.element().getEcatChemFileId(),
            e);
      }
    }
  }

  @Override
  public void afterCompletion(int status) {
    pending.clear();
    TransactionSynchronizationManager.unbindResourceIfPossible(DeferredChemistryIndexWrites.class);
  }
}
