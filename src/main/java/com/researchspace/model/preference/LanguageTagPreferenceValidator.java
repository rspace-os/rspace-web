package com.researchspace.model.preference;

import com.researchspace.model.field.LocalizedIllegalArgumentException;
import java.util.IllformedLocaleException;
import java.util.Locale;

/** Accepts an empty value (Automatic) or a well-formed BCP 47 language tag. */
public class LanguageTagPreferenceValidator implements PreferenceValidator {

  @Override
  public LocalizedIllegalArgumentException getExceptionIfInvalid(String value) {
    if (value == null || value.isEmpty() || isWellFormed(value)) {
      return null;
    }
    return new LocalizedIllegalArgumentException("validation.preference.invalidLanguageTag", value);
  }

  /**
   * Whether {@code tag} is, as a whole, a well-formed BCP 47 tag with a language subtag. Unlike
   * {@link Locale#forLanguageTag(String)}, which drops a malformed tail (so {@code en-US-@} would
   * read as {@code en-US}), it refuses the tag, and surrounding whitespace with it.
   */
  public static boolean isWellFormed(String tag) {
    if (tag == null) {
      return false;
    }
    try {
      return !new Locale.Builder().setLanguageTag(tag).build().getLanguage().isEmpty();
    } catch (IllformedLocaleException e) {
      return false;
    }
  }
}
