package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LanguageSettingsTest {

  private final ShippedLanguages shipped = ShippedLanguages.of(List.of("en-US", "fr-FR", "de-DE"));

  @Test
  void seedReadsAsTheSeedSettings() {
    assertEquals(LanguageSettings.SEED, LanguageSettings.from(LanguageSettings.SEED_JSON, shipped));
  }

  @Test
  void validSettingsAreKeptAndTagsCanonicalised() {
    LanguageSettings settings =
        LanguageSettings.from(
            "{\"enabled\":[\"en-US\",\" fr-fr \",\"de-DE\"],\"default\":\"FR-FR\","
                + "\"userChoice\":true,\"browserDetection\":true}",
            shipped);

    assertEquals(List.of("en-US", "fr-FR", "de-DE"), settings.enabled());
    assertEquals("fr-FR", settings.defaultLanguage());
    assertTrue(settings.userChoice());
    assertTrue(settings.browserDetection());
  }

  @Test
  void unshippedAndInvalidTagsAreDroppedAndEnglishIsAlwaysEnabled() {
    LanguageSettings settings =
        LanguageSettings.from(
            "{\"enabled\":[\"fr-FR\",\"xx-YY\",\"\",42,\"fr-FR\"],\"default\":\"fr-FR\","
                + "\"userChoice\":true,\"browserDetection\":false}",
            shipped);

    assertEquals(List.of("en-US", "fr-FR"), settings.enabled());
    assertEquals("fr-FR", settings.defaultLanguage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"de-DE", "xx-YY", "", "!!"})
  void aDefaultThatIsNotEnabledFallsBackToEnglish(String defaultTag) {
    LanguageSettings settings =
        LanguageSettings.from(
            "{\"enabled\":[\"en-US\",\"fr-FR\"],\"default\":\""
                + defaultTag
                + "\",\"userChoice\":true,\"browserDetection\":false}",
            shipped);

    assertEquals("en-US", settings.defaultLanguage());
  }

  @Test
  void browserDetectionWithoutUserChoiceReadsAsOff() {
    LanguageSettings settings =
        LanguageSettings.from(
            "{\"enabled\":[\"en-US\"],\"default\":\"en-US\",\"userChoice\":false,"
                + "\"browserDetection\":true}",
            shipped);

    assertFalse(settings.userChoice());
    assertFalse(settings.browserDetection());
  }

  @Test
  void missingOrMistypedSwitchesUseTheSeedValues() {
    LanguageSettings settings =
        LanguageSettings.from("{\"enabled\":[\"en-US\"],\"userChoice\":\"yes\"}", shipped);

    assertEquals("en-US", settings.defaultLanguage());
    assertTrue(settings.userChoice());
    assertFalse(settings.browserDetection());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"  ", "{not json", "[\"en-US\"]", "\"en-US\"", "null"})
  void malformedValuesFallBackToTheSeed(String stored) {
    assertEquals(LanguageSettings.SEED, LanguageSettings.from(stored, shipped));
  }

  @Test
  void etagChangesWithTheExactStoredStringAndTheShippedCatalogs() {
    String stored = LanguageSettings.SEED_JSON;
    String spaced = stored.replace(",", ", ");
    ShippedLanguages englishOnly = ShippedLanguages.of(List.of("en-US"));

    StoredLanguageSettings original = StoredLanguageSettings.from(stored, shipped);

    assertEquals(original, StoredLanguageSettings.from(stored, shipped));
    assertEquals(original.settings(), StoredLanguageSettings.from(spaced, shipped).settings());
    assertNotEquals(original.etag(), StoredLanguageSettings.from(spaced, shipped).etag());
    assertNotEquals(original.etag(), StoredLanguageSettings.from(stored, englishOnly).etag());
  }

  @Test
  void shippedLanguagesPutEnglishFirstAndNameLanguagesInThemselves() {
    List<ShippedLanguage> all = ShippedLanguages.of(List.of("fr-FR", "de-DE", "en-US")).all();

    assertEquals(
        List.of("en-US", "fr-FR", "de-DE"), all.stream().map(ShippedLanguage::tag).toList());
    assertEquals(new ShippedLanguage("fr-FR", "French (France)", "Français (France)"), all.get(1));
  }
}
