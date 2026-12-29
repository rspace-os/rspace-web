package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class StoredLanguageSettingsTest {

  @Test
  void etagChangesWithTheExactStoredStringAndTheShippedCatalogs() {
    String stored = "{\"enabled\":[\"en-US\",\"fr-FR\"],\"default\":\"en-US\"}";
    String spaced = stored.replace(",", ", ");
    ShippedLanguages shipped = new ShippedLanguages(List.of("en-US", "fr-FR"));
    ShippedLanguages englishOnly = new ShippedLanguages(List.of("en-US"));

    StoredLanguageSettings original = StoredLanguageSettings.from(stored, shipped);

    assertEquals(original, StoredLanguageSettings.from(stored, shipped));
    assertEquals(original.settings(), StoredLanguageSettings.from(spaced, shipped).settings());
    assertNotEquals(original.etag(), StoredLanguageSettings.from(spaced, shipped).etag());
    assertNotEquals(original.etag(), StoredLanguageSettings.from(stored, englishOnly).etag());
  }
}
