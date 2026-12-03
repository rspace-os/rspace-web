package com.researchspace.model.preference;

import com.researchspace.model.field.LocalizedIllegalArgumentException;
import java.util.IllformedLocaleException;
import java.util.Locale;

/** Accepts an empty value (Automatic) or a well-formed BCP 47 language tag. */
public class LanguageTagPreferenceValidator implements PreferenceValidator {

  @Override
  public LocalizedIllegalArgumentException getExceptionIfInvalid(String value) {
    if (value == null || value.isEmpty()) {
      return null;
    }
    try {
      Locale locale = new Locale.Builder().setLanguageTag(value).build();
      if (!locale.getLanguage().isEmpty()) {
        return null;
      }
    } catch (IllformedLocaleException e) {
      // reported below
    }
    return new LocalizedIllegalArgumentException("validation.preference.invalidLanguageTag", value);
  }
}
