package com.researchspace.i18n;

import com.researchspace.service.LanguageSettingsManager;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Keeps the effective UI language settings in memory, so resolving a request's language costs no
 * query and no cache lookup. It is the only reader of {@code ui.languages}.
 *
 * <p>The first use loads the settings through {@link LanguageSettingsManager#load()}, which runs in
 * its own transaction; this bean never opens one, so it can be called from a servlet filter. A
 * failed load leaves the settings unset: that caller gets {@link LanguageSettings#SEED} (English
 * only) and the next call tries again.
 */
@Slf4j
@Component
public class LanguageSettingsHolder {

  private final LanguageSettingsManager languageSettingsManager;
  private final ReentrantLock lock = new ReentrantLock();
  private volatile StoredLanguageSettings current;

  @Autowired
  public LanguageSettingsHolder(LanguageSettingsManager languageSettingsManager) {
    this.languageSettingsManager = languageSettingsManager;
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
        current = languageSettingsManager.load();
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
   * Replaces the loaded settings; null makes the next call load them again. Production code only
   * loads; tests serve fixed settings through it.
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
