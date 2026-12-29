package com.researchspace.i18n.api.v2;

import static com.researchspace.i18n.api.v2.LanguagePreferenceControllerMVCIT.settings;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

@ApiV2WebIntegrationTest
class LanguageSettingsAdminControllerMVCIT {

  private static final String PATH = "/api/v2/admin/language-settings";
  private static final String USER_CHOICES = PATH + "/user-choices";
  private static final String PREFERENCE = "/api/v2/users/me/language-preference";

  private final WebApplicationContext context;
  private ApiV2Fixture fixture;
  private LanguageSettingsFixture languages;
  private MockMvc mockMvc;

  @Autowired
  LanguageSettingsAdminControllerMVCIT(WebApplicationContext context) {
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
  void refusesAUserWithoutTheSysadminRoleAndLeavesTheSettingsUnchanged() throws Exception {
    String before = languages.storedRow();
    String etag = etag();

    mockMvc
        .perform(get(PATH).header("apiKey", fixture.userKey()))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            patch(PATH)
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.IF_MATCH, etag)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userChoiceEnabled\":false}"))
        .andExpect(status().isForbidden());

    assertEquals(before, languages.storedRow());
    assertEquals(etag, etag());
  }

  @Test
  void listsEveryShippedLanguageWithTheSettings() throws Exception {
    String body =
        getSettings()
            .andExpect(status().isOk())
            .andExpect(header().exists(HttpHeaders.ETAG))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertEquals(
        List.of("en-US", "fr-FR", "de-DE", "es-ES"), JsonPath.read(body, "$.languages[*].tag"));
    assertEquals(List.of(true, true, true, false), JsonPath.read(body, "$.languages[*].enabled"));
    assertEquals(
        List.of(true, false, false, false), JsonPath.read(body, "$.languages[*].required"));

    getSettings()
        .andExpect(jsonPath("$.languages[3].englishName").value("Spanish (Spain)"))
        .andExpect(jsonPath("$.languages[3].nativeName").value("Español (España)"))
        .andExpect(jsonPath("$.defaultLanguage").value("en-US"))
        .andExpect(jsonPath("$.userChoiceEnabled").value(true))
        .andExpect(jsonPath("$.browserLanguageDetection").value(false));
  }

  @Test
  void requiresIfMatch() throws Exception {
    mockMvc
        .perform(
            patch(PATH)
                .header("apiKey", fixture.sysadminKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userChoiceEnabled\":false}"))
        .andExpect(status().isPreconditionRequired())
        .andExpect(jsonPath("$.code").value("errors.languages.ifMatchRequired"));
  }

  @Test
  void refusesAStaleEtag() throws Exception {
    String etag = etag();
    patchSettings(etag, "{\"defaultLanguage\":\"de-DE\"}").andExpect(status().isOk());

    patchSettings(etag, "{\"defaultLanguage\":\"fr-FR\"}")
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("errors.languages.stale"));
    getSettings().andExpect(jsonPath("$.defaultLanguage").value("de-DE"));
  }

  @Test
  void refusesInvalidSettings() throws Exception {
    String etag = etag();
    patchSettings(etag, "{\"enabledLanguages\":[\"de-DE\"],\"defaultLanguage\":\"de-DE\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("errors.languages.fallbackRequired"));
    patchSettings(etag, "{\"defaultLanguage\":\"es-ES\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("errors.languages.defaultNotEnabled"));
    patchSettings(etag, "{\"enabledLanguages\":[\"en-US\",\"it-IT\"]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("errors.languages.notShipped"));
    patchSettings(etag, "{\"defaultLanguage\":\"not a tag\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("errors.languages.notShipped"));
    patchSettings(etag, "{\"enabledLanguages\":[\"en-US\",\"de-DE-@\"]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("errors.languages.notShipped"));
    patchSettings(etag, "{\"userChoiceEnabled\":false,\"theme\":\"dark\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.invalidParams").isNotEmpty());
    patchSettings(etag, "{\"userChoiceEnabled\":\"false\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.invalidParams").isNotEmpty());

    assertEquals(etag, etag());
  }

  @Test
  void acceptsAWeakenedEtagAndRefusesAnUnquotedOne() throws Exception {
    String etag = etag();
    String unquoted = etag.substring(1, etag.length() - 1);

    patchSettings(unquoted, "{\"userChoiceEnabled\":false}").andExpect(status().isBadRequest());
    patchSettings("W/" + etag, "{\"userChoiceEnabled\":false}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userChoiceEnabled").value(false));
  }

  @Test
  void aSecondPatchUsesTheEtagTheFirstReturned() throws Exception {
    MockHttpServletResponse first =
        patchSettings(etag(), "{\"enabledLanguages\":[\"en-US\",\"es-ES\"]}")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    assertEquals(
        List.of(true, false, false, true),
        JsonPath.read(first.getContentAsString(), "$.languages[*].enabled"));
    String next = first.getHeader(HttpHeaders.ETAG);

    patchSettings(next, "{\"defaultLanguage\":\"es-ES\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.defaultLanguage").value("es-ES"));
  }

  @Test
  void browserDetectionWithoutUserChoiceIsStoredAsOff() throws Exception {
    patchSettings(etag(), "{\"userChoiceEnabled\":false,\"browserLanguageDetection\":true}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userChoiceEnabled").value(false))
        .andExpect(jsonPath("$.browserLanguageDetection").value(false));
  }

  @Test
  void aSavedChangeAppliesToTheNextRequestWithoutARestart() throws Exception {
    patchSettings(etag(), "{\"defaultLanguage\":\"de-DE\",\"userChoiceEnabled\":false}")
        .andExpect(status().isOk());

    getSettings()
        .andExpect(jsonPath("$.defaultLanguage").value("de-DE"))
        .andExpect(jsonPath("$.userChoiceEnabled").value(false))
        .andExpect(header().string(HttpHeaders.CONTENT_LANGUAGE, "de-DE"));
    mockMvc
        .perform(
            get("/api/v2/users/me/language-preference")
                .header("apiKey", fixture.userKey())
                .header(HttpHeaders.ACCEPT_LANGUAGE, "fr-FR"))
        .andExpect(jsonPath("$.effectiveLanguage").value("de-DE"));
  }

  @Test
  void aCorrectivePatchSucceedsOnAStoredValueThatNormalisationChanged() throws Exception {
    String untidy =
        "{ \"enabled\" : [ \"en-US\", \"xx-XX\", \"de-DE\" ] , \"default\" : \"de-DE\" ,"
            + " \"userChoice\" : true , \"browserDetection\" : false }";
    languages.store(untidy);

    patchSettings(etag(), "{\"userChoiceEnabled\":false}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.defaultLanguage").value("de-DE"))
        .andExpect(jsonPath("$.userChoiceEnabled").value(false));
    assertEquals(
        "{\"enabled\":[\"en-US\",\"de-DE\"],\"default\":\"de-DE\",\"userChoice\":false,"
            + "\"browserDetection\":false}",
        languages.storedRow());
  }

  @Test
  void theSameStoredValueUnderOtherShippedCatalogsHasAnotherEtag() throws Exception {
    String earlier = etag();
    languages.ship("en-US", "de-DE", "fr-FR", "es-ES", "it-IT");

    String later = etag();
    assertNotEquals(earlier, later);
    patchSettings(earlier, "{\"userChoiceEnabled\":false}")
        .andExpect(status().isPreconditionFailed());
    patchSettings(later, "{\"userChoiceEnabled\":false}").andExpect(status().isOk());
  }

  @Test
  void resettingEveryonesLanguagePutsThemOnTheDefaultAndLetsThemChooseAgain() throws Exception {
    chooseLanguage(fixture.userKey(), "de-DE");
    chooseLanguage(fixture.otherUserKey(), "fr-FR");
    String etag = etag();

    mockMvc
        .perform(delete(USER_CHOICES).header(HttpHeaders.IF_MATCH, etag))
        .andExpect(status().isUnauthorized());
    resetChoices(fixture.userKey(), etag).andExpect(status().isForbidden());
    getPreference(fixture.otherUserKey()).andExpect(jsonPath("$.language").value("fr-FR"));

    resetChoices(fixture.sysadminKey(), etag).andExpect(status().isNoContent());

    for (String key : List.of(fixture.userKey(), fixture.otherUserKey())) {
      getPreference(key)
          .andExpect(jsonPath("$.language").isEmpty())
          .andExpect(jsonPath("$.effectiveLanguage").value("en-US"));
    }
    assertEquals(etag, etag());
    chooseLanguage(fixture.userKey(), "fr-FR");
    getPreference(fixture.userKey()).andExpect(jsonPath("$.language").value("fr-FR"));
  }

  @Test
  void aResetNeedsTheCurrentSettingsVersion() throws Exception {
    chooseLanguage(fixture.userKey(), "de-DE");
    String etag = etag();
    patchSettings(etag, "{\"defaultLanguage\":\"fr-FR\"}").andExpect(status().isOk());

    resetChoices(fixture.sysadminKey(), etag)
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("errors.languages.stale"));
    mockMvc
        .perform(delete(USER_CHOICES).header("apiKey", fixture.sysadminKey()))
        .andExpect(status().isPreconditionRequired());
    getPreference(fixture.userKey()).andExpect(jsonPath("$.language").value("de-DE"));
  }

  private ResultActions resetChoices(String apiKey, String etag) throws Exception {
    return mockMvc.perform(
        delete(USER_CHOICES).header("apiKey", apiKey).header(HttpHeaders.IF_MATCH, etag));
  }

  private void chooseLanguage(String apiKey, String tag) throws Exception {
    mockMvc
        .perform(
            put(PREFERENCE)
                .header("apiKey", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"language\":\"" + tag + "\"}"))
        .andExpect(status().isOk());
  }

  private ResultActions getPreference(String apiKey) throws Exception {
    return mockMvc.perform(get(PREFERENCE).header("apiKey", apiKey));
  }

  private ResultActions getSettings() throws Exception {
    return mockMvc.perform(get(PATH).header("apiKey", fixture.sysadminKey()));
  }

  private String etag() throws Exception {
    return getSettings().andReturn().getResponse().getHeader(HttpHeaders.ETAG);
  }

  private ResultActions patchSettings(String etag, String body) throws Exception {
    return mockMvc.perform(
        patch(PATH)
            .header("apiKey", fixture.sysadminKey())
            .header(HttpHeaders.IF_MATCH, etag)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }
}
