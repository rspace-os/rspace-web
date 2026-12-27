package com.researchspace.i18n.api.v2;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.api.v2.controller.ApiV2ConditionalRequest;
import com.researchspace.i18n.LanguageSettings;
import com.researchspace.i18n.LanguageSettingsHolder;
import com.researchspace.i18n.LanguageSettingsPatch;
import com.researchspace.i18n.ShippedLanguage;
import com.researchspace.i18n.ShippedLanguages;
import com.researchspace.i18n.StoredLanguageSettings;
import com.researchspace.service.UserManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.ETag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sysadmin REST v2 interface for the UI language settings. Its own class because endpoint access is
 * set per controller class: every handler here requires a sysadmin.
 */
@RestController
@RequestMapping("/api/v2/admin/language-settings")
@Tag(
    name = "admin",
    description = "Settings a system administrator controls for the whole installation.",
    extensions =
        @Extension(properties = @ExtensionProperty(name = "x-tag-group", value = "Platform")))
public final class LanguageSettingsAdminController {

  static final String IF_MATCH_REQUIRED = "errors.languages.ifMatchRequired";

  @Schema(name = "AdminLanguage")
  public record Language(
      @Schema(description = "BCP 47 tag.", example = "en-US") String tag,
      @Schema(description = "The language's name in English.") String englishName,
      @Schema(description = "The language's name in itself.") String nativeName,
      @Schema(description = "Whether people may use the language.") boolean enabled,
      @Schema(description = "Whether the language must stay enabled, as the fallback language.")
          boolean required) {}

  @Schema(name = "AdminLanguageSettings")
  public record Document(
      @Schema(
              description =
                  "Every language whose catalog ships, English (United States) first, then by"
                      + " English name.")
          List<Language> languages,
      @Schema(description = "The institution's default language.") String defaultLanguage,
      @Schema(description = "Whether people may choose their own language.")
          boolean userChoiceEnabled,
      @Schema(
              description =
                  "Whether Automatic follows the browser's language. Always false when people may"
                      + " not choose.")
          boolean browserLanguageDetection) {

    static Document from(LanguageSettings settings, ShippedLanguages shipped) {
      return new Document(
          shipped.all().stream()
              .map(
                  (ShippedLanguage language) ->
                      new Language(
                          language.tag(),
                          language.englishName(),
                          language.nativeName(),
                          settings.isEnabled(language.tag()),
                          ShippedLanguages.FALLBACK_TAG.equals(language.tag())))
              .toList(),
          settings.defaultLanguage(),
          settings.userChoice(),
          settings.browserDetection());
    }
  }

  @Schema(name = "AdminLanguageSettingsPatch")
  public record SettingsPatch(
      @Schema(
              implementation = String[].class,
              types = {"array", "null"},
              nullable = true)
          @ArraySchema(
              arraySchema =
                  @Schema(
                      description =
                          "Every language people may use, as BCP 47 tags; must include en-US and"
                              + " the default language."),
              schema = @Schema(implementation = String.class))
          List<String> enabledLanguages,
      @Schema(
              types = {"string", "null"},
              nullable = true,
              description = "The institution's default language; must be enabled.")
          String defaultLanguage,
      @Schema(
              types = {"boolean", "null"},
              nullable = true)
          Boolean userChoiceEnabled,
      @Schema(
              types = {"boolean", "null"},
              nullable = true,
              description = "Stored as false when people may not choose.")
          Boolean browserLanguageDetection) {

    LanguageSettingsPatch toPatch() {
      return new LanguageSettingsPatch(
          enabledLanguages, defaultLanguage, userChoiceEnabled, browserLanguageDetection);
    }
  }

  private final LanguageSettingsHolder languageSettings;
  private final ShippedLanguages shippedLanguages;
  private final UserManager userManager;

  public LanguageSettingsAdminController(
      LanguageSettingsHolder languageSettings,
      ShippedLanguages shippedLanguages,
      UserManager userManager) {
    this.languageSettings = languageSettings;
    this.shippedLanguages = shippedLanguages;
    this.userManager = userManager;
  }

  @GetMapping
  @Operation(
      operationId = "getAdminLanguageSettings",
      summary = "Get the UI language settings",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "The current UI language settings.",
            headers =
                @Header(
                    name = "ETag",
                    description = "Current settings version.",
                    schema = @Schema(type = "string"))),
        @ApiResponse(responseCode = "401", description = "Authentication is required."),
        @ApiResponse(responseCode = "403", description = "Sysadmin access is required.")
      })
  public ResponseEntity<Document> get() {
    StoredLanguageSettings stored = languageSettings.stored();
    if (stored == null) {
      throw new IllegalStateException("The UI language settings could not be loaded");
    }
    return versioned(stored);
  }

  @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      operationId = "patchAdminLanguageSettings",
      summary = "Patch the UI language settings",
      description =
          "Changes the UI language settings without a restart. Omitted or null members keep their"
              + " values. Pages already open keep their language until they reload.",
      responses = {
        @ApiResponse(
            responseCode = "200",
            description = "The saved UI language settings.",
            headers = @Header(name = "ETag", ref = "#/components/headers/ETag")),
        @ApiResponse(responseCode = "400", description = "The resulting settings are invalid."),
        @ApiResponse(responseCode = "401", description = "Authentication is required."),
        @ApiResponse(responseCode = "403", description = "Sysadmin access is required."),
        @ApiResponse(
            responseCode = "412",
            description = "The settings changed since they were read."),
        @ApiResponse(responseCode = "428", description = "If-Match is required.")
      })
  public ResponseEntity<Document> patch(
      @RequestBody SettingsPatch patch,
      @Parameter(ref = "#/components/parameters/IfMatch")
          @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
          String ifMatch,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    StoredLanguageSettings saved =
        languageSettings.save(expectedEtag(ifMatch), patch.toPatch(), caller.subject());
    return versioned(saved);
  }

  @DeleteMapping("/user-choices")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      operationId = "resetAllLanguagePreferences",
      summary = "Reset everyone's language",
      description =
          "Clears the UI language every person chose, so everyone is back on Automatic. The"
              + " language settings do not change, and people may choose again afterwards. Pages"
              + " already open keep their language until they reload. The settings decide what"
              + " people see afterwards, so the caller sends the version it read.",
      responses = {
        @ApiResponse(responseCode = "204", description = "Everyone's language was reset."),
        @ApiResponse(responseCode = "401", description = "Authentication is required."),
        @ApiResponse(responseCode = "403", description = "Sysadmin access is required."),
        @ApiResponse(
            responseCode = "412",
            description = "The settings changed since they were read."),
        @ApiResponse(responseCode = "428", description = "If-Match is required.")
      })
  public void resetUserChoices(
      @Parameter(ref = "#/components/parameters/IfMatch")
          @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
          String ifMatch,
      @RequestAttribute(name = ApiV2Caller.REQUEST_ATTRIBUTE) ApiV2Caller caller) {
    languageSettings.runIfUnchanged(
        expectedEtag(ifMatch), () -> userManager.resetLanguageChoices(caller.subject()));
  }

  /** The settings version the caller read, without quotes. */
  private static String expectedEtag(String ifMatch) {
    return ETag.create(ApiV2ConditionalRequest.parseStrongEtag(ifMatch, IF_MATCH_REQUIRED)).tag();
  }

  private ResponseEntity<Document> versioned(StoredLanguageSettings stored) {
    return ResponseEntity.ok()
        .eTag(stored.etag())
        .header(HttpHeaders.CACHE_CONTROL, "no-transform")
        .body(Document.from(stored.settings(), shippedLanguages));
  }
}
