package com.researchspace.i18n;

import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageCatalogs;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IllformedLocaleException;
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
    languages.sort(
        Comparator.comparing((ShippedLanguage l) -> !FALLBACK_TAG.equals(l.tag()))
            .thenComparing(ShippedLanguage::englishName)
            .thenComparing(ShippedLanguage::tag));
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
   * Like {@link #canonicalTag(String)} for a tag someone submits, but empty unless the whole tag is
   * well-formed: {@link Locale#forLanguageTag(String)} drops a malformed tail, so {@code en-US-@}
   * would otherwise read as {@code en-US}. Parses as {@code LanguageTagPreferenceValidator} does.
   */
  public static Optional<String> wellFormedTag(String tag) {
    if (tag == null || tag.isBlank()) {
      return Optional.empty();
    }
    try {
      new Locale.Builder().setLanguageTag(tag.trim());
    } catch (IllformedLocaleException e) {
      return Optional.empty();
    }
    return canonicalTag(tag);
  }

  private static ShippedLanguage describe(Locale locale) {
    return new ShippedLanguage(
        locale.toLanguageTag(),
        capitalise(locale.getDisplayName(Locale.ENGLISH), Locale.ENGLISH),
        capitalise(locale.getDisplayName(locale), locale));
  }

  private static String capitalise(String name, Locale locale) {
    if (name.isEmpty()) {
      return name;
    }
    int firstLength = Character.charCount(name.codePointAt(0));
    return name.substring(0, firstLength).toUpperCase(locale) + name.substring(firstLength);
  }
}
