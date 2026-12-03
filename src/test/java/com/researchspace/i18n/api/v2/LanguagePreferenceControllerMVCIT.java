package com.researchspace.i18n.api.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.researchspace.i18n.LanguageSettingsFixture;
import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

@ApiV2WebIntegrationTest
class LanguagePreferenceControllerMVCIT {

  private static final String PATH = "/api/v2/users/me/language-preference";
  private static final String FRENCH_BROWSER = "fr-CA,de;q=0.8";

  private final WebApplicationContext context;
  private ApiV2Fixture fixture;
  private LanguageSettingsFixture languages;
  private MockMvc mockMvc;

  @Autowired
  LanguagePreferenceControllerMVCIT(WebApplicationContext context) {
    this.context = context;
  }

  @BeforeEach
  void setUp() {
    fixture = ApiV2Fixture.in(context);
    mockMvc = fixture.mockMvc();
    languages =
        LanguageSettingsFixture.in(context)
            .ship("en-US", "de-DE", "fr-FR", "es-ES")
            .store(settings("en-US", true, false));
  }

  @AfterEach
  void tearDown() {
    languages.restore();
    fixture.cleanUp();
  }

  @Test
  void requiresAuthentication() throws Exception {
    mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
  }

  @Test
  void aNewUserIsOnAutomaticAndGetsTheDefaultWithoutBrowserDetection() throws Exception {
    String body =
        getPreference()
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.language").isEmpty())
            .andExpect(jsonPath("$.effectiveLanguage").value("en-US"))
            .andExpect(jsonPath("$.automaticLanguage").value("en-US"))
            .andExpect(jsonPath("$.automaticSource").value("default"))
            .andExpect(jsonPath("$.defaultLanguage").value("en-US"))
            .andExpect(jsonPath("$.available[1].englishName").value("French (France)"))
            .andExpect(jsonPath("$.available[1].nativeName").value("Français (France)"))
            .andExpect(jsonPath("$.userChoiceEnabled").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertEquals(List.of("en-US", "fr-FR", "de-DE"), JsonPath.read(body, "$.available[*].tag"));
    assertEquals(List.of("fr-FR", "de-DE", "en-US"), JsonPath.read(body, "$.suggested"));
  }

  @Test
  void automaticFollowsTheBrowserWhenDetectionIsOn() throws Exception {
    languages.store(settings("en-US", true, true));

    getPreference()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.effectiveLanguage").value("fr-FR"))
        .andExpect(jsonPath("$.automaticLanguage").value("fr-FR"))
        .andExpect(jsonPath("$.automaticSource").value("browser"));
  }

  @Test
  void aSavedChoiceWinsOverAConflictingBrowserLanguage() throws Exception {
    languages.store(settings("en-US", true, true));

    putPreference("{\"language\":\"de-de\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.language").value("de-DE"))
        .andExpect(jsonPath("$.effectiveLanguage").value("de-DE"))
        .andExpect(jsonPath("$.automaticLanguage").value("fr-FR"));
    getPreference()
        .andExpect(jsonPath("$.language").value("de-DE"))
        .andExpect(jsonPath("$.effectiveLanguage").value("de-DE"));
  }

  @Test
  void nullOrAnOmittedLanguageChoosesAutomatic() throws Exception {
    languages.store(settings("en-US", true, true));
    putPreference("{\"language\":\"de-DE\"}").andExpect(status().isOk());

    putPreference("{\"language\":null}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.language").isEmpty())
        .andExpect(jsonPath("$.effectiveLanguage").value("fr-FR"));
    putPreference("{\"language\":\"de-DE\"}").andExpect(status().isOk());
    putPreference("{}").andExpect(status().isOk()).andExpect(jsonPath("$.language").isEmpty());
  }

  @Test
  void aChoiceThatIsNoLongerEnabledReadsAsAutomaticAndReturnsWhenReEnabled() throws Exception {
    putPreference("{\"language\":\"de-DE\"}").andExpect(status().isOk());
    languages.store(
        "{\"enabled\":[\"en-US\",\"fr-FR\"],\"default\":\"en-US\",\"userChoice\":true,"
            + "\"browserDetection\":false}");

    getPreference()
        .andExpect(jsonPath("$.language").isEmpty())
        .andExpect(jsonPath("$.effectiveLanguage").value("en-US"));
    languages.store(settings("en-US", true, false));
    getPreference().andExpect(jsonPath("$.language").value("de-DE"));
  }

  @Test
  void rejectsALanguageThatIsNotEnabled() throws Exception {
    for (String language : new String[] {"es-ES", "xx-XX", "", "1", "de-DE-@", " de-DE"}) {
      putPreference("{\"language\":\"" + language + "\"}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("errors.languages.notEnabled"));
    }
  }

  @Test
  void rejectsUnknownFieldsAndWrongTypes() throws Exception {
    // invalidParams shows the strict v2 binding answered, not Spring's default 400
    putPreference("{\"language\":\"de-DE\",\"theme\":\"dark\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.invalidParams").isNotEmpty());
    putPreference("{\"language\":5}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.invalidParams").isNotEmpty());
    getPreference().andExpect(jsonPath("$.language").isEmpty());
  }

  @Test
  void whenPeopleCannotChooseEveryoneGetsTheDefaultAndSavingIsForbidden() throws Exception {
    putPreference("{\"language\":\"fr-FR\"}").andExpect(status().isOk());
    languages.store(settings("de-DE", false, false));

    getPreference()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userChoiceEnabled").value(false))
        .andExpect(jsonPath("$.language").isEmpty())
        .andExpect(jsonPath("$.effectiveLanguage").value("de-DE"))
        .andExpect(jsonPath("$.automaticLanguage").value("de-DE"))
        .andExpect(jsonPath("$.automaticSource").value("default"));
    putPreference("{\"language\":\"en-US\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("errors.languages.userChoiceDisabled"));
  }

  private ResultActions getPreference() throws Exception {
    return mockMvc.perform(
        get(PATH)
            .header("apiKey", fixture.userKey())
            .header(HttpHeaders.ACCEPT_LANGUAGE, FRENCH_BROWSER));
  }

  private ResultActions putPreference(String body) throws Exception {
    return mockMvc.perform(
        put(PATH)
            .header("apiKey", fixture.userKey())
            .header(HttpHeaders.ACCEPT_LANGUAGE, FRENCH_BROWSER)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  /** en-US, de-DE and fr-FR enabled; es-ES ships but is off. */
  static String settings(String defaultLanguage, boolean userChoice, boolean browserDetection) {
    return "{\"enabled\":[\"en-US\",\"de-DE\",\"fr-FR\"],\"default\":\""
        + defaultLanguage
        + "\",\"userChoice\":"
        + userChoice
        + ",\"browserDetection\":"
        + browserDetection
        + "}";
  }
}
