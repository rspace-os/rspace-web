package com.researchspace.testutils;

import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.LanguageSettingsPatch;
import com.researchspace.i18n.StoredLanguageSettings;
import com.researchspace.model.User;
import com.researchspace.service.LanguageSettingsStore;
import com.researchspace.service.UserLocaleService;
import com.researchspace.service.UserManager;
import java.util.LinkedHashSet;
import java.util.List;

/** Builds a {@link UserLocaleService} over fixed language settings, without a database. */
public final class TestUserLocales {

  private TestUserLocales() {}

  /** The seed settings: only en-US is enabled. */
  public static UserLocaleService englishOnly() {
    return withDefault("en-US");
  }

  /** en-US and {@code defaultTag} are enabled; {@code defaultTag} is the default. */
  public static UserLocaleService withDefault(String defaultTag) {
    List<String> enabled = List.copyOf(new LinkedHashSet<>(List.of("en-US", defaultTag)));
    return with(new LanguageSettings(enabled, defaultTag, true, false), null);
  }

  /**
   * @param settings the effective language settings
   * @param userManager reads preferences; may be null when no resolution reaches a preference
   */
  public static UserLocaleService with(LanguageSettings settings, UserManager userManager) {
    return new UserLocaleService(holder(settings), userManager);
  }

  /** A holder that always serves {@code settings}. */
  public static LanguageSettingsHolder holder(LanguageSettings settings) {
    return new LanguageSettingsHolder(
        new LanguageSettingsStore() {
          @Override
          public StoredLanguageSettings load() {
            return new StoredLanguageSettings(settings, "test");
          }

          @Override
          public StoredLanguageSettings saveIfUnchanged(
              String expectedEtag, LanguageSettingsPatch patch, User subject) {
            throw new UnsupportedOperationException("Fixed test language settings");
          }
        });
  }
}
