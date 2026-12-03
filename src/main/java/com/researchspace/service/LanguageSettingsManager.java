package com.researchspace.service;

import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.StoredLanguageSettings;

/**
 * Reads the {@code ui.languages} system property. Only {@link LanguageSettingsHolder} calls it;
 * everything else reads the settings from the holder.
 */
public interface LanguageSettingsManager {

  /**
   * Loads the global {@code ui.languages} row in its own new transaction, so a load started inside
   * another transaction still reads the latest committed value.
   *
   * @return the normalised settings and their ETag; the seed settings when the row is missing
   */
  StoredLanguageSettings load();
}
