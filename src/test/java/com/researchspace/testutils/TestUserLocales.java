package com.researchspace.testutils;

import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.i18n.StoredLanguageSettings;
import com.researchspace.service.UserLocaleService;
import com.researchspace.service.UserManager;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Builds a {@link UserLocaleService} over fixed language settings, without a database. */
public final class TestUserLocales {

  private TestUserLocales() {}

  /** The seed settings: only en-US ships and is enabled. */
  public static UserLocaleService englishOnly() {
    return withDefault("en-US");
  }

  /** en-US and {@code defaultTag} ship and are enabled; {@code defaultTag} is the default. */
  public static UserLocaleService withDefault(String defaultTag) {
    Set<String> tags = new LinkedHashSet<>(List.of("en-US", defaultTag));
    String enabled = String.join("\",\"", tags);
    return with(
        "{\"enabled\":[\""
            + enabled
            + "\"],\"default\":\""
            + defaultTag
            + "\",\"userChoice\":true,\"browserDetection\":false}",
        List.copyOf(tags),
        null);
  }

  /**
   * @param storedJson the {@code ui.languages} value
   * @param shippedTags the catalog folders that ship
   * @param userManager reads preferences; may be null when no resolution reaches a preference
   */
  public static UserLocaleService with(
      String storedJson, List<String> shippedTags, UserManager userManager) {
    return new UserLocaleService(holder(storedJson, shippedTags), userManager);
  }

  public static LanguageSettingsHolder holder(String storedJson, List<String> shippedTags) {
    ShippedLanguages shipped = ShippedLanguages.of(shippedTags);
    return new LanguageSettingsHolder(() -> StoredLanguageSettings.from(storedJson, shipped));
  }
}
