package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.Constants;
import com.researchspace.i18n.LanguageSettings;
import com.researchspace.model.UserPreference;
import com.researchspace.model.preference.Preference;
import com.researchspace.service.UserLocaleService;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestUserLocales;
import jakarta.servlet.ServletException;
import jakarta.servlet.jsp.jstl.core.Config;
import java.util.List;
import java.util.Locale;
import java.util.Locale.LanguageRange;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.StaticWebApplicationContext;

@ExtendWith(MockitoExtension.class)
class LocaleFilterTest {
  private static final Locale EN_US = Locale.forLanguageTag("en-US");
  private static final Locale FR_FR = Locale.forLanguageTag("fr-FR");
  private static final Locale DE_DE = Locale.forLanguageTag("de-DE");

  @Mock private UserManager userManager;
  private LocaleFilter filter;

  @BeforeEach
  void setUp() throws Exception {
    LocaleContextHolder.resetLocaleContext();
    // en-US, fr-FR and de-DE enabled; people choose; no browser detection
    UserLocaleService service =
        TestUserLocales.with(
            new LanguageSettings(List.of("en-US", "fr-FR", "de-DE"), "en-US", true, false),
            userManager);

    MockServletContext servletContext = new MockServletContext();
    StaticWebApplicationContext appContext = new StaticWebApplicationContext();
    appContext.setServletContext(servletContext);
    appContext.getBeanFactory().registerSingleton("userLocaleService", service);
    appContext.refresh();
    servletContext.setAttribute(
        WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, appContext);

    filter = new LocaleFilter();
    filter.init(new MockFilterConfig(servletContext));
  }

  @AfterEach
  void tearDown() {
    LocaleContextHolder.resetLocaleContext();
    ThreadContext.unbindSubject();
  }

  private void signedInAs(String username) {
    Subject subject = mock(Subject.class);
    when(subject.getPrincipal()).thenReturn(username);
    ThreadContext.bind(subject);
  }

  private void prefers(String username, String tag) {
    when(userManager.getPreferenceForUsername(username, Preference.UI_LANGUAGE))
        .thenReturn(new UserPreference(Preference.UI_LANGUAGE, null, tag));
  }

  private static MockHttpServletRequest request(String uri, String acceptLanguage) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRequestURI(uri);
    if (acceptLanguage != null) {
      request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage);
    }
    return request;
  }

  /** Runs the filter and returns the locale the rest of the chain saw. */
  private Locale run(MockHttpServletRequest request, MockHttpServletResponse response)
      throws Exception {
    Locale[] seen = new Locale[1];
    filter.doFilter(
        request,
        response,
        (wrappedRequest, wrappedResponse) -> {
          seen[0] = wrappedRequest.getLocale();
          assertEquals(seen[0], LocaleContextHolder.getLocale());
        });
    return seen[0];
  }

  @Test
  void exposesTheResolvedLanguageOnTheUnderlyingRequestAndResponse() throws Exception {
    MockHttpServletRequest request = request("/workspace", "de-DE, fr;q=0.5");
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertEquals(EN_US, run(request, response));

    assertEquals("en-US", request.getAttribute(LocaleFilter.RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE));
    assertEquals(EN_US, Config.get(request, Config.FMT_LOCALE));
    assertEquals(
        LanguageRange.parse("de-DE, fr;q=0.5"),
        request.getAttribute(LocaleFilter.ACCEPT_LANGUAGE_RANGES_REQUEST_ATTRIBUTE));
    assertEquals("en-US", response.getHeader(HttpHeaders.CONTENT_LANGUAGE));
    assertEquals(HttpHeaders.ACCEPT_LANGUAGE, response.getHeader(HttpHeaders.VARY));
    assertNull(LocaleContextHolder.getLocaleContext());
  }

  @Test
  void anErrorDispatchRelabelsTheResponseWithTheResolvedLanguage() {
    MockHttpServletRequest request = request("/404.jsp", null);
    request.setAttribute(LocaleFilter.RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE, "de-DE");
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.addHeader(HttpHeaders.VARY, "Origin, accept-language");

    LocaleFilter.applyContentLanguage(request, response);

    assertEquals("de-DE", response.getHeader(HttpHeaders.CONTENT_LANGUAGE));
    assertEquals(List.of("Origin, accept-language"), response.getHeaders(HttpHeaders.VARY));
  }

  @Test
  void anErrorPageTheFilterNeverSawGetsNoContentLanguage() {
    MockHttpServletResponse response = new MockHttpServletResponse();

    LocaleFilter.applyContentLanguage(request("/403.jsp", null), response);

    assertNull(response.getHeader(HttpHeaders.CONTENT_LANGUAGE));
    assertNull(response.getHeader(HttpHeaders.VARY));
  }

  @Test
  void aFreshLoginPageIgnoresAnEnabledBrowserLanguageWithoutDetection() throws Exception {
    assertEquals(EN_US, run(request("/login", "fr-FR"), new MockHttpServletResponse()));
    verifyNoInteractions(userManager);
  }

  @Test
  void aSignedInPageUsesThePreference() throws Exception {
    signedInAs("alice");
    prefers("alice", "fr-FR");
    MockHttpServletRequest request = request("/workspace", "de-DE");
    request.setSession(new MockHttpSession());

    assertEquals(FR_FR, run(request, new MockHttpServletResponse()));
    assertEquals(FR_FR, request.getSession().getAttribute(Constants.PREFERRED_LOCALE_KEY));
    assertEquals(FR_FR, Config.get(request.getSession(), Config.FMT_LOCALE));
  }

  @Test
  void anApiCallFromRSpacesOwnPagesUsesThePreference() throws Exception {
    signedInAs("alice");
    prefers("alice", "fr-FR");

    assertEquals(FR_FR, run(request("/api/v1/documents", "de-DE"), new MockHttpServletResponse()));
  }

  @Test
  void anApiKeyCallUsesItsHeaderEvenWithABrowserSession() throws Exception {
    signedInAs("alice");
    MockHttpServletRequest request = request("/api/v1/documents", "de-DE");
    request.addHeader("apiKey", "key");

    assertEquals(DE_DE, run(request, new MockHttpServletResponse()));
    verifyNoInteractions(userManager);
  }

  @Test
  void anOAuthCallWithoutAPrincipalUsesItsHeaderOrTheDefault() throws Exception {
    MockHttpServletRequest asked = request("/api/v2/maintenances", "de-DE");
    asked.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token");
    MockHttpServletRequest unavailable = request("/api/v2/maintenances", "ja-JP");
    unavailable.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token");

    assertEquals(DE_DE, run(asked, new MockHttpServletResponse()));
    assertEquals(EN_US, run(unavailable, new MockHttpServletResponse()));
    verifyNoInteractions(userManager);
  }

  @Test
  void repeatedAcceptLanguageLinesAreReadAsOneList() throws Exception {
    MockHttpServletRequest request = request("/api/v2/maintenances", "ja-JP");
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "fr-FR;q=0.8");

    assertEquals(FR_FR, run(request, new MockHttpServletResponse()));
  }

  @Test
  void aMalformedAcceptLanguageIsIgnored() throws Exception {
    MockHttpServletRequest request = request("/api/v2/maintenances", "not;q=a-range");

    assertEquals(EN_US, run(request, new MockHttpServletResponse()));
    assertEquals(
        List.of(), request.getAttribute(LocaleFilter.ACCEPT_LANGUAGE_RANGES_REQUEST_ATTRIBUTE));
  }

  @Test
  void theLocaleParameterIsIgnored() throws Exception {
    MockHttpServletRequest request = request("/workspace", null);
    request.addParameter("locale", "fr-FR");

    assertEquals(EN_US, run(request, new MockHttpServletResponse()));
  }

  @Test
  void theLocaleContextIsRestoredWhenTheChainThrows() throws Exception {
    LocaleContextHolder.setLocale(Locale.GERMAN);
    MockHttpServletRequest request = request("/workspace", null);

    ServletException thrown =
        assertThrows(
            ServletException.class,
            () ->
                filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (servletRequest, servletResponse) -> {
                      throw new ServletException("boom");
                    }));

    assertEquals("boom", thrown.getMessage());
    assertEquals("en-US", request.getAttribute(LocaleFilter.RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE));
    assertEquals(Locale.GERMAN, LocaleContextHolder.getLocale());
  }

  @Test
  void aRequestWithoutASessionDoesNotCreateOne() throws Exception {
    MockHttpServletRequest request = request("/workspace", null);

    filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

    assertNull(request.getSession(false));
  }
}
