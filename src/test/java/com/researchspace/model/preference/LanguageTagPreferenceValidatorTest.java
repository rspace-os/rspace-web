package com.researchspace.model.preference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LanguageTagPreferenceValidatorTest {

  @ParameterizedTest
  @ValueSource(strings = {"", "en-US", "fr", "zh-Hant-TW", "de-DE"})
  void acceptsAutomaticAndWellFormedTags(String value) {
    assertTrue(Preference.UI_LANGUAGE.isValid(value));
  }

  @ParameterizedTest
  @ValueSource(strings = {"not a tag", "en_US", "-", "x-private", "toolonglanguage"})
  void rejectsAnythingElse(String value) {
    assertFalse(Preference.UI_LANGUAGE.isValid(value));
  }
}
