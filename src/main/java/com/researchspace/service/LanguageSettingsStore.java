package com.researchspace.service;

import com.researchspace.i18n.LanguageSettingsException;
import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.LanguageSettingsPatch;
import com.researchspace.i18n.StoredLanguageSettings;
import com.researchspace.model.User;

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

  /**
   * Applies {@code patch} to the global {@code ui.languages} row if it is still the version the
   * caller read, in its own new transaction, which has committed when this returns. Only {@link
   * LanguageSettingsHolder#save} calls it, under the holder's lock.
   *
   * @param expectedEtag the ETag the caller read, without quotes
   * @param patch the change; null members keep the current values
   * @param subject the sysadmin making the change
   * @return the saved settings and their new ETag
   * @throws LanguageSettingsException {@code STALE} when the row's current ETag differs from {@code
   *     expectedEtag}, or another reason when the patched settings are invalid; nothing is written
   * @throws org.apache.shiro.authz.AuthorizationException when {@code subject} is not a sysadmin
   */
  StoredLanguageSettings saveIfUnchanged(
      String expectedEtag, LanguageSettingsPatch patch, User subject);
}
