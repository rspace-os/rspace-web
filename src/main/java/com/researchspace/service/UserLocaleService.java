package com.researchspace.service;

import static java.util.Locale.FilteringMode.EXTENDED_FILTERING;

import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.model.User;
import com.researchspace.model.preference.Preference;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Locale.LanguageRange;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Resolves the UI language for a person or a request from the sysadmin's language settings, the
 * person's {@link Preference#UI_LANGUAGE} and the browser's Accept-Language, in this order:
 *
 * <ol>
 *   <li>when people cannot choose, the default language, always;
 *   <li>a stored preference that is enabled;
 *   <li>when browser detection is on, the first Accept-Language range matching an enabled language
 *       (the exact tag, then the same base language);
 *   <li>the default language.
 * </ol>
 */
@Slf4j
@Service
public class UserLocaleService {

  private final LanguageSettingsHolder languageSettings;
  private final UserManager userManager;

  @Autowired
  public UserLocaleService(LanguageSettingsHolder languageSettings, @Lazy UserManager userManager) {
    this.languageSettings = languageSettings;
    this.userManager = userManager;
  }

  /** The institution's default language. */
  public Locale getDefaultLocale() {
    return Locale.forLanguageTag(languageSettings.settings().defaultLanguage());
  }

  /**
   * The language for {@code user} outside a request (exports, emails): steps 1, 2 and 4.
   *
   * @param user the person, or null for the default language
   */
  public Locale getLocaleFor(User user) {
    return resolve(user == null ? null : user.getUsername(), List.of(), false);
  }

  /**
   * The language for a page request, or an API call from RSpace's own pages: all four steps.
   *
   * @param username the signed-in person, or null when anonymous
   * @param acceptLanguage the request's Accept-Language ranges, highest priority first
   */
  public Locale resolve(String username, List<LanguageRange> acceptLanguage) {
    return resolve(username, acceptLanguage, true);
  }

  /**
   * The language for an API client (API key, OAuth): the default when people cannot choose,
   * otherwise the first Accept-Language range matching an enabled language, otherwise the default.
   * Preferences and browser detection do not apply.
   */
  public Locale resolveForApiClient(List<LanguageRange> acceptLanguage) {
    LanguageSettings settings = languageSettings.settings();
    if (!settings.userChoice()) {
      return Locale.forLanguageTag(settings.defaultLanguage());
    }
    return Locale.forLanguageTag(
        matchEnabled(settings, acceptLanguage).orElse(settings.defaultLanguage()));
  }

  private Locale resolve(
      String username, List<LanguageRange> acceptLanguage, boolean browserAvailable) {
    LanguageSettings settings = languageSettings.settings();
    // with one language enabled, it is the default; nothing else can change the answer
    if (!settings.userChoice() || settings.enabled().size() == 1) {
      return Locale.forLanguageTag(settings.defaultLanguage());
    }
    Optional<String> preferred = storedPreference(username).filter(settings::isEnabled);
    if (preferred.isPresent()) {
      return Locale.forLanguageTag(preferred.get());
    }
    if (browserAvailable && settings.browserDetection()) {
      Optional<String> browser = matchEnabled(settings, acceptLanguage);
      if (browser.isPresent()) {
        return Locale.forLanguageTag(browser.get());
      }
    }
    return Locale.forLanguageTag(settings.defaultLanguage());
  }

  private Optional<String> storedPreference(String username) {
    if (username == null) {
      return Optional.empty();
    }
    try {
      String stored =
          userManager.getPreferenceForUsername(username, Preference.UI_LANGUAGE).getValue();
      return ShippedLanguages.canonicalTag(stored);
    } catch (RuntimeException e) {
      log.warn("Could not read the language preference of [{}]; resolving without it", username, e);
      return Optional.empty();
    }
  }

  /**
   * The enabled language matching the first range that matches any: exact, then base language. A
   * language the request rejects is never a base-language fallback.
   */
  static Optional<String> matchEnabled(
      LanguageSettings settings, List<LanguageRange> acceptLanguage) {
    for (LanguageRange range : acceptLanguage) {
      Optional<String> match = matchRange(settings, range, acceptLanguage);
      if (match.isPresent()) {
        return match;
      }
    }
    return Optional.empty();
  }

  /**
   * The enabled language one accepted range matches: the exact tag, then the same base language
   * (the default first) unless the request rejects it.
   */
  private static Optional<String> matchRange(
      LanguageSettings settings, LanguageRange range, List<LanguageRange> acceptLanguage) {
    if (range.getWeight() <= 0 || range.getRange().equals("*")) {
      return Optional.empty();
    }
    Optional<String> requested = ShippedLanguages.canonicalTag(range.getRange());
    if (requested.isEmpty() || settings.isEnabled(requested.get())) {
      return requested;
    }
    String language = Locale.forLanguageTag(requested.get()).getLanguage();
    List<String> sameLanguage =
        settings.enabled().stream()
            .filter(tag -> Locale.forLanguageTag(tag).getLanguage().equals(language))
            .filter(tag -> !isRejected(tag, acceptLanguage))
            .toList();
    if (sameLanguage.contains(settings.defaultLanguage())) {
      return Optional.of(settings.defaultLanguage());
    }
    return sameLanguage.stream().findFirst();
  }

  /**
   * Whether the request rejects {@code tag}: the most specific range covering it, by RFC 4647
   * extended filtering, has {@code q=0} (RFC 9110 section 12.5.4). The wildcard rejects nothing.
   */
  private static boolean isRejected(String tag, List<LanguageRange> acceptLanguage) {
    return acceptLanguage.stream()
        .filter(range -> !range.getRange().equals("*"))
        .filter(range -> covers(range, tag))
        .max(Comparator.comparingInt(range -> range.getRange().split("-").length))
        .map(range -> range.getWeight() <= 0)
        .orElse(false);
  }

  /** Whether {@code range}, whatever its weight, matches {@code tag}. */
  private static boolean covers(LanguageRange range, String tag) {
    return !Locale.filterTags(
            List.of(new LanguageRange(range.getRange())), List.of(tag), EXTENDED_FILTERING)
        .isEmpty();
  }
}
