package com.researchspace.i18n;

import com.researchspace.model.preference.LanguageTagPreferenceValidator;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageCatalogs;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * The UI languages whose message catalogs ship with this build: the locale folders {@link
 * JsonMessageSource} loaded, named from the JDK's CLDR data. English (United States) always ships
 * and comes first; the rest are ordered by English name.
 */
@Slf4j
@Component
public class ShippedLanguages {

  public static final String FALLBACK_TAG = "en-US";

  /**
   * The order languages are listed and stored in, for canonical tags: English (United States)
   * first, then by English name, then by tag.
   */
  public static final Comparator<String> LIST_ORDER =
      Comparator.comparing((String tag) -> !FALLBACK_TAG.equals(tag))
          .thenComparing(tag -> englishName(Locale.forLanguageTag(tag)))
          .thenComparing(Comparator.naturalOrder());

  private final Map<String, ShippedLanguage> byTag;

  @Autowired
  public ShippedLanguages(@Qualifier("messageSource") MessageCatalogs messageSource) {
    this(messageSource.getLocaleTags());
  }

  /** The shipped languages for the given catalog folder tags. */
  public ShippedLanguages(Collection<String> catalogTags) {
    List<ShippedLanguage> languages = new ArrayList<>();
    for (String folder : catalogTags) {
      Locale locale = Locale.forLanguageTag(folder);
      if (locale.getLanguage().isEmpty()) {
        log.warn("Ignoring message catalog folder [{}]: not a BCP 47 language tag", folder);
        continue;
      }
      languages.add(describe(locale));
    }
    if (languages.stream().noneMatch(l -> FALLBACK_TAG.equals(l.tag()))) {
      languages.add(describe(Locale.forLanguageTag(FALLBACK_TAG)));
    }
    languages.sort(Comparator.comparing(ShippedLanguage::tag, LIST_ORDER));
    this.byTag =
        languages.stream()
            .collect(
                Collectors.toMap(
                    ShippedLanguage::tag, l -> l, (first, second) -> first, LinkedHashMap::new));
  }

  /** Every shipped language, English (United States) first, then by English name. */
  public List<ShippedLanguage> all() {
    return List.copyOf(byTag.values());
  }

  /** The shipped language whose tag is {@code tag} once canonicalised, if any. */
  public Optional<ShippedLanguage> find(String tag) {
    return canonicalTag(tag).map(byTag::get);
  }

  /**
   * Identifies the shipped catalogs and their display names, which change with a deployment or a
   * JDK upgrade without the stored settings changing.
   */
  public String fingerprint() {
    return byTag.values().stream()
        .map(l -> l.tag() + "|" + l.englishName() + "|" + l.nativeName())
        .collect(Collectors.joining("\n"));
  }

  /**
   * Canonicalises a BCP 47 tag (case and form, as {@link Locale#toLanguageTag()} writes it), or
   * returns empty when {@code tag} is blank or has no language subtag.
   */
  public static Optional<String> canonicalTag(String tag) {
    if (tag == null || tag.isBlank()) {
      return Optional.empty();
    }
    Locale locale = Locale.forLanguageTag(tag.trim());
    return locale.getLanguage().isEmpty() ? Optional.empty() : Optional.of(locale.toLanguageTag());
  }

  /**
   * Like {@link #canonicalTag(String)} for a tag someone submits, but empty unless {@link
   * LanguageTagPreferenceValidator#isWellFormed(String)} accepts the whole tag.
   */
  public static Optional<String> wellFormedTag(String tag) {
    return LanguageTagPreferenceValidator.isWellFormed(tag) ? canonicalTag(tag) : Optional.empty();
  }

  private static ShippedLanguage describe(Locale locale) {
    return new ShippedLanguage(
        locale.toLanguageTag(),
        englishName(locale),
        capitalise(locale.getDisplayName(locale), locale));
  }

  private static String englishName(Locale locale) {
    return capitalise(locale.getDisplayName(Locale.ENGLISH), Locale.ENGLISH);
  }

  private static String capitalise(String name, Locale locale) {
    if (name.isEmpty()) {
      return name;
    }
    int firstLength = Character.charCount(name.codePointAt(0));
    return name.substring(0, firstLength).toUpperCase(locale) + name.substring(firstLength);
  }
}
