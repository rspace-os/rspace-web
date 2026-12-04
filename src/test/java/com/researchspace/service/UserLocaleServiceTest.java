package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.i18n.LanguageSettings;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.preference.Preference;
import com.researchspace.testutils.TestUserLocales;
import java.util.List;
import java.util.Locale;
import java.util.Locale.LanguageRange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserLocaleServiceTest {

  private static final Locale EN_US = Locale.forLanguageTag("en-US");
  private static final Locale FR_FR = Locale.forLanguageTag("fr-FR");
  private static final Locale DE_DE = Locale.forLanguageTag("de-DE");

  @Mock private UserManager userManager;

  private UserLocaleService service(boolean userChoice, boolean browserDetection) {
    return TestUserLocales.with(
        new LanguageSettings(
            List.of("en-US", "fr-FR", "de-DE"), "en-US", userChoice, browserDetection),
        userManager);
  }

  private static LanguageSettings settings(boolean userChoice, boolean browserDetection) {
    return new LanguageSettings(
        List.of("en-US", "fr-FR", "de-DE"), "en-US", userChoice, browserDetection);
  }

  private void storePreference(String username, String tag) {
    when(userManager.getPreferenceForUsername(username, Preference.UI_LANGUAGE))
        .thenReturn(new UserPreference(Preference.UI_LANGUAGE, null, tag));
  }

  private static List<LanguageRange> browser(String acceptLanguage) {
    return LanguageRange.parse(acceptLanguage);
  }

  @Test
  void choiceOffGivesTheDefaultWhateverThePreferenceAndBrowserSay() {
    UserLocaleService service = service(false, true);

    assertEquals(EN_US, service.resolve("alice", browser("de-DE")));
    assertEquals(EN_US, service.resolve(null, browser("de-DE")));
    assertEquals(EN_US, service.getLocaleFor(new User("alice")));
    assertEquals(EN_US, service.resolveForApiClient(browser("de-DE")));
    verifyNoInteractions(userManager);
  }

  @Test
  void anEnabledPreferenceWinsOverTheBrowser() {
    storePreference("alice", "fr-FR");

    assertEquals(FR_FR, service(true, true).resolve("alice", browser("de-DE")));
  }

  @Test
  void aDisabledPreferenceIsIgnored() {
    storePreference("alice", "it-IT");

    assertEquals(DE_DE, service(true, true).resolve("alice", browser("de-DE")));
    assertEquals(EN_US, service(true, false).resolve("alice", browser("de-DE")));
  }

  @Test
  void automaticFollowsTheBrowserOnlyWithDetectionOn() {
    storePreference("alice", "");

    assertEquals(DE_DE, service(true, true).resolve("alice", browser("de-DE,fr-FR;q=0.5")));
    assertEquals(EN_US, service(true, false).resolve("alice", browser("de-DE,fr-FR;q=0.5")));
  }

  @Test
  void theBrowserMatchesTheExactTagThenTheSameBaseLanguage() {
    UserLocaleService service = service(true, true);

    assertEquals(FR_FR, service.resolve(null, browser("it-CH,fr;q=0.8,de-DE;q=0.5")));
    assertEquals(DE_DE, service.resolve(null, browser("de-CH")));
    assertEquals(EN_US, service.resolve(null, browser("en-GB")));
    assertEquals(EN_US, service.resolve(null, browser("ja-JP")));
    assertEquals(EN_US, service.resolve(null, List.of()));
  }

  @Test
  void aLanguageTheBrowserRejectsIsNotARegionalFallback() {
    UserLocaleService service = service(true, true);

    assertEquals(DE_DE, service.resolve(null, browser("fr-CA, de-DE;q=0.8, fr-FR;q=0")));
    assertEquals(DE_DE, service.resolve(null, browser("fr-CA, de-DE;q=0.8, fr;q=0")));
    assertEquals(FR_FR, service.resolve(null, browser("fr-CA, de-DE;q=0.8")));
  }

  @Test
  void anExtendedRangeDoesNotOverrideAnExactRejection() {
    UserLocaleService service = service(true, true);

    assertEquals(
        DE_DE, service.resolve(null, browser("fr-CA, de-DE;q=0.8, fr-*-FR;q=0.7, fr-FR;q=0")));
  }

  @Test
  void aRejectingWildcardExcludesALanguageOnlyItCovers() {
    UserLocaleService service =
        TestUserLocales.with(
            new LanguageSettings(List.of("en-US", "fr-FR"), "en-US", true, true), userManager);

    assertEquals(EN_US, service.resolve(null, browser("fr-CA, en-US;q=0.5, *;q=0")));
    assertEquals(FR_FR, service.resolve(null, browser("fr-CA, fr;q=0.5, *;q=0")));
  }

  @Test
  void aRegionalFallbackDoesNotDependOnTheOrderTheLanguagesWereStoredIn() {
    for (List<String> enabled :
        List.of(List.of("en-GB", "en-US", "fr-FR"), List.of("fr-FR", "en-US", "en-GB"))) {
      UserLocaleService service =
          TestUserLocales.with(new LanguageSettings(enabled, "fr-FR", true, true), userManager);

      assertEquals(EN_US, service.resolve(null, browser("en-AU")), enabled.toString());
    }
  }

  @Test
  void aMoreSpecificAcceptedRangeOverridesABroaderRejection() {
    UserLocaleService service =
        TestUserLocales.with(
            new LanguageSettings(List.of("en-US", "zh-Hant-TW"), "en-US", true, true), userManager);

    assertEquals(
        Locale.forLanguageTag("zh-Hant-TW"),
        service.resolve(null, browser("zh-Hant, en-US;q=0.8, zh;q=0")));
  }

  @Test
  void anonymousRequestsHaveNoPreference() {
    assertEquals(EN_US, service(true, false).resolve(null, browser("de-DE")));
    assertEquals(DE_DE, service(true, true).resolve(null, browser("de-DE")));
    verifyNoInteractions(userManager);
  }

  @Test
  void outsideARequestThePreferenceOrTheDefaultApplies() {
    storePreference("alice", "fr-FR");
    UserLocaleService service = service(true, true);

    assertEquals(FR_FR, service.getLocaleFor(new User("alice")));
    assertEquals(EN_US, service.getLocaleFor(null));
  }

  @Test
  void apiClientsGetAnEnabledLanguageTheyAskForOtherwiseTheDefault() {
    UserLocaleService service = service(true, false);

    assertEquals(DE_DE, service.resolveForApiClient(browser("de-DE")));
    assertEquals(EN_US, service.resolveForApiClient(browser("ja-JP")));
    assertEquals(EN_US, service.resolveForApiClient(List.of()));
    verifyNoInteractions(userManager);
  }

  @Test
  void aPreferenceThatCannotBeReadIsSkipped() {
    when(userManager.getPreferenceForUsername("alice", Preference.UI_LANGUAGE))
        .thenThrow(new IllegalStateException("database down"));

    assertEquals(DE_DE, service(true, true).resolve("alice", browser("de-DE")));
  }

  @Test
  void theDefaultLocaleComesFromTheSettings() {
    UserLocaleService service =
        TestUserLocales.with(
            new LanguageSettings(List.of("en-US", "fr-FR"), "fr-FR", true, false), userManager);

    assertEquals(FR_FR, service.getDefaultLocale());
    assertEquals(EN_US, TestUserLocales.englishOnly().getDefaultLocale());
  }

  @Test
  void automaticReportsWhetherItsLanguageComesFromTheBrowser() {
    assertEquals(
        new UserLocaleService.AutomaticLanguage("fr-FR", true),
        UserLocaleService.automatic(settings(true, true), browser("fr-CA,de;q=0.5")));
    assertEquals(
        new UserLocaleService.AutomaticLanguage("en-US", false),
        UserLocaleService.automatic(settings(true, true), browser("it-IT")));
    assertEquals(
        new UserLocaleService.AutomaticLanguage("en-US", false),
        UserLocaleService.automatic(settings(true, false), browser("fr-FR")));
  }

  @Test
  void suggestionsListTheBrowsersEnabledLanguagesThenTheDefaultWhateverTheDetection() {
    LanguageSettings settings = settings(true, false);

    assertEquals(
        List.of("de-DE", "fr-FR", "en-US"),
        UserLocaleService.suggestions(
            settings, browser("de-AT,it;q=0.9,fr;q=0.8,de;q=0.7,en;q=0.6"), 4));
    assertEquals(List.of("de-DE"), UserLocaleService.suggestions(settings, browser("de-AT,fr"), 1));
    assertEquals(List.of("en-US"), UserLocaleService.suggestions(settings, List.of(), 4));
  }

  @Test
  void aLanguageTheBrowserRejectsIsNotSuggestedAsARegionalFallback() {
    LanguageSettings settings = settings(true, false);

    assertEquals(
        List.of("de-DE", "en-US"),
        UserLocaleService.suggestions(settings, browser("fr-CA, de-DE;q=0.8, fr-FR;q=0"), 4));
    assertEquals(
        List.of("de-DE", "en-US"),
        UserLocaleService.suggestions(settings, browser("fr-CA, de-DE;q=0.8, fr;q=0"), 4));
  }

  @Test
  void resolvingFromReadSettingsFollowsTheSameSteps() {
    assertEquals(FR_FR, UserLocaleService.resolve(settings(true, true), "fr-FR", browser("de-DE")));
    assertEquals(DE_DE, UserLocaleService.resolve(settings(true, true), "", browser("de-DE")));
    assertEquals(
        EN_US, UserLocaleService.resolve(settings(true, false), "it-IT", browser("de-DE")));
    assertEquals(
        EN_US, UserLocaleService.resolve(settings(false, true), "fr-FR", browser("de-DE")));
  }
}
