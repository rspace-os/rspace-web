package com.researchspace.service.chemistry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Records the chemistry image files written to disk during one transaction, and deletes them if the
 * transaction rolls back. The file store writes a PNG before the commit, so without this a
 * rolled-back API field save would leave the file behind.
 *
 * <p>Bound only by {@code RecordManager.saveFieldContentsAndDocument}; other callers bind nothing,
 * so their image writes are not tracked. Files are deleted on a confirmed rollback only: when the
 * outcome is unknown the commit may have succeeded with a {@code FileProperty} pointing at the
 * file, so the file is kept and logged for reconciliation.
 */
@Slf4j
public class NewChemImageTracker implements TransactionSynchronization {

  /** A chemistry image written in this transaction. */
  public record NewImage(Path path, Long chemElementId) {}

  private final List<NewImage> newImages = new ArrayList<>();
  private final Set<Long> persistedChemistryFileIds = new HashSet<>();

  /**
   * Binds a new tracker to the current transaction and registers it for completion callbacks, or
   * returns the one already bound when the save joins an outer transaction. Requires active
   * transaction synchronization.
   */
  public static NewChemImageTracker bindToCurrentTransaction() {
    Optional<NewChemImageTracker> bound = current();
    if (bound.isPresent()) {
      return bound.get();
    }
    NewChemImageTracker tracker = new NewChemImageTracker();
    TransactionSynchronizationManager.registerSynchronization(tracker);
    TransactionSynchronizationManager.bindResource(NewChemImageTracker.class, tracker);
    return tracker;
  }

  /** The tracker bound to the current transaction, if any. */
  public static Optional<NewChemImageTracker> current() {
    return Optional.ofNullable(
        (NewChemImageTracker)
            TransactionSynchronizationManager.getResource(NewChemImageTracker.class));
  }

  public void recordNewImage(Path path, Long chemElementId) {
    newImages.add(new NewImage(path, chemElementId));
  }

  public List<NewImage> getNewImages() {
    return List.copyOf(newImages);
  }

  public void recordPersistedChemistryFile(long chemistryFileId) {
    persistedChemistryFileIds.add(chemistryFileId);
  }

  public boolean hasPersistedChemistryFile(long chemistryFileId) {
    return persistedChemistryFileIds.contains(chemistryFileId);
  }

  /** Unbinds while a nested {@code REQUIRES_NEW} transaction runs, so it binds its own. */
  @Override
  public void suspend() {
    TransactionSynchronizationManager.unbindResourceIfPossible(NewChemImageTracker.class);
  }

  @Override
  public void resume() {
    TransactionSynchronizationManager.bindResource(NewChemImageTracker.class, this);
  }

  @Override
  public void afterCompletion(int status) {
    try {
      if (status == STATUS_ROLLED_BACK) {
        newImages.forEach(NewChemImageTracker::delete);
      } else if (status == STATUS_UNKNOWN) {
        newImages.forEach(
            image ->
                log.warn(
                    "Transaction outcome unknown; keeping chemistry image {} of chem element {}"
                        + " for reconciliation",
                    image.path(),
                    image.chemElementId()));
      }
    } finally {
      TransactionSynchronizationManager.unbindResourceIfPossible(NewChemImageTracker.class);
    }
  }

  private static void delete(NewImage image) {
    try {
      Files.deleteIfExists(image.path());
    } catch (IOException | RuntimeException e) {
      log.warn(
          "Could not delete chemistry image {} of rolled-back chem element {}",
          image.path(),
          image.chemElementId(),
          e);
    }
  }
}
