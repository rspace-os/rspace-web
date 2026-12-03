package com.researchspace.i18n;

import static com.researchspace.i18n.ShippedLanguages.FALLBACK_TAG;

import com.researchspace.i18n.LanguageSettingsException.Reason;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A sysadmin's change to the UI language settings. A null member keeps the current value.
 *
 * @param enabled the languages people may use, as BCP 47 tags
 * @param defaultLanguage the institution's default language
 * @param userChoice whether people may choose their own language
 * @param browserDetection whether Automatic follows the browser's language
 */
public record LanguageSettingsPatch(
    List<String> enabled, String defaultLanguage, Boolean userChoice, Boolean browserDetection) {

  /**
   * The settings this patch produces from {@code current}. Browser detection without user choice is
   * stored as off.
   *
   * @throws LanguageSettingsException when a language is not shipped, en-US would not be enabled,
   *     or the default would not be enabled
   */
  public LanguageSettings applyTo(LanguageSettings current, ShippedLanguages shipped) {
    Set<String> requested = new LinkedHashSet<>();
    for (String tag : enabled == null ? current.enabled() : enabled) {
      requested.add(shippedTag(tag, shipped));
    }
    String newDefault =
        defaultLanguage == null ? current.defaultLanguage() : shippedTag(defaultLanguage, shipped);
    if (!requested.contains(FALLBACK_TAG)) {
      throw new LanguageSettingsException(Reason.FALLBACK_REQUIRED);
    }
    if (!requested.contains(newDefault)) {
      throw new LanguageSettingsException(Reason.DEFAULT_NOT_ENABLED);
    }
    boolean newUserChoice = userChoice == null ? current.userChoice() : userChoice;
    boolean newDetection = browserDetection == null ? current.browserDetection() : browserDetection;
    // stored in the shipped order, so the same choice always stores the same value
    List<String> orderedEnabled =
        shipped.all().stream().map(ShippedLanguage::tag).filter(requested::contains).toList();
    return new LanguageSettings(
        orderedEnabled, newDefault, newUserChoice, newUserChoice && newDetection);
  }

  private static String shippedTag(String tag, ShippedLanguages shipped) {
    Optional<ShippedLanguage> language = ShippedLanguages.wellFormedTag(tag).flatMap(shipped::find);
    return language
        .map(ShippedLanguage::tag)
        .orElseThrow(() -> new LanguageSettingsException(Reason.NOT_SHIPPED));
  }
}
