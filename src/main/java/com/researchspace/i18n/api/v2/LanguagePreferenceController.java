package com.researchspace.i18n.api.v2;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsException;
import com.researchspace.i18n.LanguageSettingsException.Reason;
import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.ShippedLanguage;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.UserLocaleService;
import com.researchspace.service.UserLocaleService.AutomaticLanguage;
import com.researchspace.service.UserManager;
import com.researchspace.webapp.filter.LocaleFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Locale.LanguageRange;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Current-user REST v2 interface for the UI language preference. */
@RestController
@RequestMapping("/api/v2/users/me/language-preference")
@Tag(
    name = "users",
    description = "User accounts, profiles and personal settings.",
    extensions =
        @Extension(properties = @ExtensionProperty(name = "x-tag-group", value = "Platform")))
public final class LanguagePreferenceController {

  static final int MAX_SUGGESTIONS = 4;

  @Schema(name = "LanguagePreferenceReplacement")
  public record Replacement(
      @Schema(
              types = {"string", "null"},
              nullable = true,
              description =
                  "An enabled language as a BCP 47 tag, or null (or omitted) for Automatic.",
              example = "en-US")
          String language) {}

  @Schema(name = "LanguageOption")
  public record Language(
      @Schema(description = "BCP 47 tag.", example = "en-US") String tag,
      @Schema(description = "The language's name in English.") String englishName,
      @Schema(description = "The language's name in itself.") String nativeName) {

    static Language from(ShippedLanguage language) {
      return new Language(language.tag(), language.englishName(), language.nativeName());
    }
  }

  @Schema(name = "LanguagePreference")
  public record Document(
      @Schema(
              types = {"string", "null"},
              nullable = true,
              description =
                  "The chosen language, or null for Automatic. A chosen language that is no longer"
                      + " enabled, or any choice while people cannot choose, reads as null but"
                      + " stays stored.")
          String language,
      @Schema(
              description =
                  "The language the caller's next page load uses, from this request's"
                      + " Accept-Language.")
          String effectiveLanguage,
      @Schema(description = "The language Automatic resolves to for this request.")
          String automaticLanguage,
      @Schema(
              description = "Where Automatic's language comes from.",
              allowableValues = {"browser", "default"})
          String automaticSource,
      @Schema(description = "The institution's default language.") String defaultLanguage,
      @Schema(description = "The enabled languages, English (United States) first.")
          List<Language> available,
      @Schema(
              description =
                  "Up to four enabled languages to offer first: the browser's, then the default.")
          List<String> suggested,
      @Schema(description = "Whether people may choose their own language.")
          boolean userChoiceEnabled) {}

  private final LanguageSettingsHolder languageSettings;
  private final ShippedLanguages shippedLanguages;
  private final UserLocaleService userLocaleService;
  private final UserManager userManager;

  public LanguagePreferenceController(
      LanguageSettingsHolder languageSettings,
      ShippedLanguages shippedLanguages,
      UserLocaleService userLocaleService,
      UserManager userManager) {
    this.languageSettings = languageSettings;
    this.shippedLanguages = shippedLanguages;
    this.userLocaleService = userLocaleService;
    this.userManager = userManager;
  }

  @GetMapping
  @Operation(
      operationId = "getMyLanguagePreference",
      summary = "Get the UI language preference",
      description =
          "Returns the caller's language choice, the language their pages use and the languages"
              + " they may choose from.",
      responses = {
        @ApiResponse(responseCode = "200", description = "The UI language preference."),
        @ApiResponse(responseCode = "401", description = "Authentication is required.")
      })
  public Document get(
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller,
      @RequestAttribute(
              name = LocaleFilter.ACCEPT_LANGUAGE_RANGES_REQUEST_ATTRIBUTE,
              required = false)
          List<LanguageRange> acceptLanguage) {
    return document(caller.subject().getUsername(), ranges(acceptLanguage));
  }

  @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      operationId = "replaceMyLanguagePreference",
      summary = "Replace the UI language preference",
      description =
          "Stores the caller's language choice; null or an omitted language chooses Automatic."
              + " Pages already open keep their language until they reload.",
      responses = {
        @ApiResponse(responseCode = "200", description = "The stored UI language preference."),
        @ApiResponse(responseCode = "400", description = "The language is not enabled."),
        @ApiResponse(responseCode = "401", description = "Authentication is required."),
        @ApiResponse(
            responseCode = "403",
            description = "People may not choose their own language.")
      })
  public Document replace(
      @RequestBody Replacement replacement,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller,
      @RequestAttribute(
              name = LocaleFilter.ACCEPT_LANGUAGE_RANGES_REQUEST_ATTRIBUTE,
              required = false)
          List<LanguageRange> acceptLanguage) {
    LanguageSettings settings = languageSettings.settings();
    if (!settings.userChoice()) {
      throw new LanguageSettingsException(Reason.USER_CHOICE_DISABLED);
    }
    String value = "";
    if (replacement.language() != null) {
      value =
          ShippedLanguages.canonicalTag(replacement.language())
              .filter(settings::isEnabled)
              .orElseThrow(() -> new LanguageSettingsException(Reason.NOT_ENABLED));
    }
    String username = caller.subject().getUsername();
    userManager.setPreference(Preference.UI_LANGUAGE, value, username);
    return document(username, ranges(acceptLanguage));
  }

  private Document document(String username, List<LanguageRange> acceptLanguage) {
    LanguageSettings settings = languageSettings.settings();
    AutomaticLanguage automatic = userLocaleService.automatic(acceptLanguage);
    return new Document(
        chosenLanguage(username, settings).orElse(null),
        userLocaleService.resolve(username, acceptLanguage).toLanguageTag(),
        automatic.tag(),
        automatic.fromBrowser() ? "browser" : "default",
        settings.defaultLanguage(),
        shippedLanguages.all().stream()
            .filter(language -> settings.isEnabled(language.tag()))
            .map(Language::from)
            .toList(),
        userLocaleService.suggestions(acceptLanguage, MAX_SUGGESTIONS),
        settings.userChoice());
  }

  private Optional<String> chosenLanguage(String username, LanguageSettings settings) {
    String stored =
        userManager.getPreferenceForUsername(username, Preference.UI_LANGUAGE).getValue();
    if (!settings.userChoice()) {
      return Optional.empty();
    }
    return ShippedLanguages.canonicalTag(stored).filter(settings::isEnabled);
  }

  /** The ranges {@link LocaleFilter} parsed; none when the filter did not run. */
  private static List<LanguageRange> ranges(List<LanguageRange> acceptLanguage) {
    return acceptLanguage == null ? List.of() : acceptLanguage;
  }
}
