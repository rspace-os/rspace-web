package com.researchspace.service;

import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.StoredLanguageSettings;

/**
 * Reads the {@code ui.languages} system property. Only {@link LanguageSettingsHolder} calls it;
 * everything else reads the settings from the holder.
 *
 * <p>Not a {@code *Manager}: the shared {@code *Manager} transaction advice would join the caller's
 * transaction, and a failed read would then mark that transaction rollback-only even though the
 * holder falls back. Each method runs in its own new transaction instead.
 */
public interface LanguageSettingsStore {

  /**
   * Loads the global {@code ui.languages} row in its own new transaction, so a load started inside
   * another transaction still reads the latest committed value.
   *
   * @return the normalised settings and their ETag; the seed settings when the row is missing
   */
  StoredLanguageSettings load();
}
