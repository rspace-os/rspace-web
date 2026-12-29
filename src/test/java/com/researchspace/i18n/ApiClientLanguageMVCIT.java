package com.researchspace.i18n;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

/** The response language an API key client gets, through the full filter chain. */
@ApiV2WebIntegrationTest
class ApiClientLanguageMVCIT {

  private static final String MAINTENANCES = "/api/v2/maintenances";

  private final WebApplicationContext context;
  private ApiV2Fixture fixture;
  private LanguageSettingsFixture languages;
  private MockMvc mockMvc;
  private String sysadminKey;

  @Autowired
  ApiClientLanguageMVCIT(WebApplicationContext context) {
    this.context = context;
  }

  @BeforeEach
  void setUp() {
    fixture = ApiV2Fixture.in(context);
    mockMvc = fixture.mockMvc();
    sysadminKey = fixture.sysadminKey();
    languages = LanguageSettingsFixture.in(context);
  }

  @AfterEach
  void tearDown() {
    languages.restore();
    fixture.cleanUp();
  }

  @Test
  void anApiKeyClientGetsAnEnabledLanguageItAsksForOtherwiseTheDefault() throws Exception {
    languages.serve(new LanguageSettings(List.of("en-US", "de-DE"), "en-US", true, false));

    expectLanguage("de-CH, en;q=0.5", "de-DE");
    expectLanguage(null, "en-US");

    languages.serve(new LanguageSettings(List.of("en-US", "de-DE"), "en-US", false, false));

    expectLanguage("de-DE", "en-US");
  }

  private void expectLanguage(String acceptLanguage, String expected) throws Exception {
    MockHttpServletRequestBuilder request =
        get(MAINTENANCES).param("totals", "true").header("apiKey", sysadminKey);
    if (acceptLanguage != null) {
      request.header(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage);
    }
    mockMvc
        .perform(request)
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_LANGUAGE, expected));
  }
}
