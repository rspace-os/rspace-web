package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.i18n.LanguageSettingsException.Reason;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class LanguageSettingsPatchTest {

  private static final ShippedLanguages SHIPPED =
      new ShippedLanguages(List.of("en-US", "fr-FR", "de-DE"));
  private static final LanguageSettings CURRENT =
      new LanguageSettings(List.of("en-US", "fr-FR"), "fr-FR", true, true);

  @Test
  void nullMembersKeepTheCurrentValues() {
    assertEquals(
        CURRENT, new LanguageSettingsPatch(null, null, null, null).applyTo(CURRENT, SHIPPED));
  }

  @Test
  void canonicalisesTagsAndStoresThemInTheShippedOrder() {
    LanguageSettings patched =
        new LanguageSettingsPatch(List.of("de-de", "EN-us", "fr-FR", "de-DE"), "de-de", null, null)
            .applyTo(CURRENT, SHIPPED);

    // shipped order: English (United States), then French and German by English name
    assertEquals(List.of("en-US", "fr-FR", "de-DE"), patched.enabled());
    assertEquals("de-DE", patched.defaultLanguage());
  }

  @Test
  void browserDetectionWithoutUserChoiceIsStoredAsOff() {
    LanguageSettings patched =
        new LanguageSettingsPatch(null, null, false, true).applyTo(CURRENT, SHIPPED);

    assertEquals(new LanguageSettings(List.of("en-US", "fr-FR"), "fr-FR", false, false), patched);
  }

  @Test
  void refusesInvalidSettings() {
    assertRefused(
        Reason.FALLBACK_REQUIRED, new LanguageSettingsPatch(List.of("fr-FR"), null, null, null));
    assertRefused(Reason.DEFAULT_NOT_ENABLED, new LanguageSettingsPatch(null, "de-DE", null, null));
    assertRefused(
        Reason.DEFAULT_NOT_ENABLED, new LanguageSettingsPatch(List.of("en-US"), null, null, null));
    assertRefused(
        Reason.NOT_SHIPPED, new LanguageSettingsPatch(List.of("en-US", "es-ES"), null, null, null));
    assertRefused(
        Reason.NOT_SHIPPED,
        new LanguageSettingsPatch(Arrays.asList("en-US", null), null, null, null));
    assertRefused(Reason.NOT_SHIPPED, new LanguageSettingsPatch(null, "", null, null));
    // Locale.forLanguageTag would truncate these to a shipped tag
    assertRefused(
        Reason.NOT_SHIPPED,
        new LanguageSettingsPatch(List.of("en-US", "fr-FR-@"), null, null, null));
    assertRefused(Reason.NOT_SHIPPED, new LanguageSettingsPatch(null, "en-US-@", null, null));
  }

  @Test
  void theStoredFormReadsBackAsTheSameSettings() {
    LanguageSettings settings =
        new LanguageSettings(List.of("en-US", "de-DE"), "de-DE", true, false);

    assertEquals(settings, LanguageSettings.from(settings.toJson(), SHIPPED));
  }

  private static void assertRefused(Reason reason, LanguageSettingsPatch patch) {
    LanguageSettingsException refused =
        assertThrows(LanguageSettingsException.class, () -> patch.applyTo(CURRENT, SHIPPED));
    assertEquals(reason, refused.reason());
  }
}
