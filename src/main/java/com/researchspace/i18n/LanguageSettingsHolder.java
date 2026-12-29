package com.researchspace.i18n;

import com.researchspace.model.User;
import com.researchspace.service.LanguageSettingsStore;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Keeps the effective UI language settings in memory, so resolving a request's language costs no
 * query and no cache lookup. It is the only reader of {@code ui.languages}.
 *
 * <p>The first use loads the settings through {@link LanguageSettingsStore#load()}, which runs in
 * its own transaction; this bean never opens one, so it can be called from a servlet filter. A
 * failed load leaves the settings unset: that caller gets {@link LanguageSettings#SEED} (English
 * only) and the next call tries again.
 *
 * <p>Loading, saving and publishing take one lock, and a save publishes its settings only after its
 * transaction has committed, so readers only see committed settings and a slow load can never
 * replace newer settings with older ones.
 */
@Slf4j
@Component
public class LanguageSettingsHolder {

  private final LanguageSettingsStore languageSettingsStore;
  private final ReentrantLock lock = new ReentrantLock();
  private volatile StoredLanguageSettings current;

  @Autowired
  public LanguageSettingsHolder(LanguageSettingsStore languageSettingsStore) {
    this.languageSettingsStore = languageSettingsStore;
  }

  /** The effective settings, or the seed settings while they cannot be loaded. */
  public LanguageSettings settings() {
    StoredLanguageSettings stored = stored();
    return stored == null ? LanguageSettings.SEED : stored.settings();
  }

  /** The loaded settings and their ETag, loading them first if needed; null if loading failed. */
  public StoredLanguageSettings stored() {
    StoredLanguageSettings snapshot = current;
    if (snapshot != null) {
      return snapshot;
    }
    lock.lock();
    try {
      if (current == null) {
        current = languageSettingsStore.load();
      }
      return current;
    } catch (RuntimeException e) {
      log.warn("Could not load the UI language settings; using English until they load", e);
      return null;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Saves a sysadmin's change if the settings are still the version {@code expectedEtag} names, and
   * publishes the saved settings once their transaction has committed. Call it outside any
   * transaction. A failed save leaves the published settings as they were.
   *
   * @param expectedEtag the ETag the caller read, without quotes
   * @return the saved settings and their new ETag
   * @throws LanguageSettingsException when the settings changed since they were read, or the change
   *     is invalid
   */
  public StoredLanguageSettings save(
      String expectedEtag, LanguageSettingsPatch patch, User subject) {
    lock.lock();
    try {
      StoredLanguageSettings saved =
          languageSettingsStore.saveIfUnchanged(expectedEtag, patch, subject);
      current = saved;
      return saved;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Runs {@code action} if the settings are still the version {@code expectedEtag} names, and lets
   * no save start until it returns. Call it outside any transaction.
   *
   * @param expectedEtag the ETag the caller read, without quotes
   * @throws LanguageSettingsException when the settings changed since they were read
   */
  public void runIfUnchanged(String expectedEtag, Runnable action) {
    lock.lock();
    try {
      StoredLanguageSettings stored = stored();
      if (stored == null) {
        throw new IllegalStateException("The UI language settings could not be loaded");
      }
      if (!stored.etag().equals(expectedEtag)) {
        throw new LanguageSettingsException(LanguageSettingsException.Reason.STALE);
      }
      action.run();
    } finally {
      lock.unlock();
    }
  }

  /**
   * Replaces the loaded settings; null makes the next call load them again. Production code loads
   * and saves instead; tests serve fixed settings through it.
   */
  void replaceLoaded(StoredLanguageSettings stored) {
    lock.lock();
    try {
      current = stored;
    } finally {
      lock.unlock();
    }
  }
}
