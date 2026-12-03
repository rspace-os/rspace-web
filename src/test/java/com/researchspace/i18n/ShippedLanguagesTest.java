package com.researchspace.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ShippedLanguagesTest {

  @Test
  void englishComesFirstAndEachLanguageIsNamedInItself() {
    List<ShippedLanguage> all = new ShippedLanguages(List.of("fr-FR", "de-DE", "en-US")).all();

    assertEquals(
        List.of("en-US", "fr-FR", "de-DE"), all.stream().map(ShippedLanguage::tag).toList());
    assertEquals(new ShippedLanguage("fr-FR", "French (France)", "Français (France)"), all.get(1));
  }
}
