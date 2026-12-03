package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.testutils.TestUserLocales;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestAttributeLocaleResolverTest {

  private final RequestAttributeLocaleResolver resolver =
      new RequestAttributeLocaleResolver(TestUserLocales.withDefault("fr-FR"));

  @Test
  void usesTheLanguageTheFilterResolvedNotTheBrowsers() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "de-DE");
    request.setAttribute(LocaleFilter.RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE, "en-US");

    assertEquals(Locale.forLanguageTag("en-US"), resolver.resolveLocale(request));
  }

  @Test
  void fallsBackToTheDefaultLanguageWhenTheFilterDidNotRun() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "de-DE");

    assertEquals(Locale.forLanguageTag("fr-FR"), resolver.resolveLocale(request));
  }

  @Test
  void theLanguageCannotBeChangedPerRequest() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertThrows(
        UnsupportedOperationException.class,
        () -> resolver.setLocale(request, response, Locale.GERMAN));
  }
}
