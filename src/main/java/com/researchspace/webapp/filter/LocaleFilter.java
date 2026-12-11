package com.researchspace.webapp.filter;

import com.researchspace.Constants;
import com.researchspace.service.UserLocaleService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.jsp.jstl.core.Config;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Locale.LanguageRange;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.support.WebApplicationContextUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resolves each request's UI language with {@link UserLocaleService} and applies it throughout the
 * request: {@link LocaleContextHolder}, {@code request.getLocale()}, JSTL's {@code fmt} locale and
 * the {@code Content-Language} response header.
 *
 * <ul>
 *   <li>Pages (every path outside {@code /api/}), signed in or anonymous, and API calls from
 *       RSpace's own pages (a signed-in Shiro subject and no {@code apiKey} header) use the full
 *       resolution order, preference included.
 *   <li>Other API calls (an {@code apiKey} header, OAuth, no subject) get an enabled language they
 *       ask for in Accept-Language, otherwise the default.
 * </ul>
 *
 * <p>Decorators and error pages render outside this filter, so the resolved tag and the JSTL locale
 * are also set as attributes on the underlying request, where {@code
 * RequestAttributeLocaleResolver} and {@code fmt} tags find them.
 */
public class LocaleFilter extends OncePerRequestFilter {

  public static final String RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE = "rsResolvedLocaleTag";

  /** The request's original Accept-Language ranges, highest priority first. */
  public static final String ACCEPT_LANGUAGE_RANGES_REQUEST_ATTRIBUTE = "rsAcceptLanguageRanges";

  static final String API_KEY_HEADER = "apiKey";

  private UserLocaleService userLocaleService;

  @Override
  protected void initFilterBean() throws ServletException {
    // This filter is created by the servlet container, not Spring.
    userLocaleService =
        WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext())
            .getBean(UserLocaleService.class);
  }

  /**
   * @param request the current request
   * @param response the current response
   * @param chain the chain
   * @throws IOException when something goes wrong
   * @throws ServletException when a communication failure happens
   */
  public void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {

    List<LanguageRange> acceptLanguage = parseAcceptLanguage(request);
    request.setAttribute(ACCEPT_LANGUAGE_RANGES_REQUEST_ATTRIBUTE, acceptLanguage);
    Locale locale = resolveLocale(request, contextRelativePath(request), acceptLanguage);

    LocaleContext previousLocaleContext = LocaleContextHolder.getLocaleContext();
    LocaleContextHolder.setLocale(locale);
    request.setAttribute(RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE, locale.toLanguageTag());
    Config.set(request, Config.FMT_LOCALE, locale);
    applyContentLanguage(request, response);

    HttpSession session = request.getSession(false);
    if (session != null) {
      session.setAttribute(Constants.PREFERRED_LOCALE_KEY, locale);
      Config.set(session, Config.FMT_LOCALE, locale);
    }
    if (!(request instanceof LocaleRequestWrapper)) {
      request = new LocaleRequestWrapper(request, locale);
    }

    String theme = request.getParameter("theme");
    if (theme != null && request.isUserInRole(Constants.ADMIN_ROLE)) {
      Object configAttribute = getServletContext().getAttribute(Constants.CONFIG);
      if (!(configAttribute instanceof Map<?, ?> existing)) {
        throw new IllegalStateException("Application config attribute must be a map");
      }
      Map<String, Object> config = new LinkedHashMap<>();
      existing.forEach((key, value) -> config.put(String.class.cast(key), value));
      config.put(Constants.CSS_THEME, theme);
      getServletContext().setAttribute(Constants.CONFIG, config);
    }

    try {
      chain.doFilter(request, response);
    } finally {
      LocaleContextHolder.setLocaleContext(previousLocaleContext);
    }
  }

  /**
   * Sets {@code Content-Language} to the language this filter resolved for the request, and adds
   * {@code Vary: Accept-Language}. Container error dispatches call it again because {@code
   * sendError} clears the headers this filter set. Does nothing when the filter never ran for the
   * request, rather than guess a language.
   *
   * @param request the request, carrying {@link #RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE}
   * @param response the response to label
   */
  public static void applyContentLanguage(
      HttpServletRequest request, HttpServletResponse response) {
    if (!(request.getAttribute(RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE) instanceof String tag)
        || tag.isBlank()) {
      return;
    }
    response.setHeader(HttpHeaders.CONTENT_LANGUAGE, tag);
    boolean variesByAcceptLanguage =
        response.getHeaders(HttpHeaders.VARY).stream()
            .flatMap(value -> Arrays.stream(value.split(",")))
            .anyMatch(value -> value.trim().equalsIgnoreCase(HttpHeaders.ACCEPT_LANGUAGE));
    if (!variesByAcceptLanguage) {
      response.addHeader(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE);
    }
  }

  private Locale resolveLocale(
      HttpServletRequest request, String requestPath, List<LanguageRange> acceptLanguage) {
    String username = signedInUsername();
    boolean apiRequest = requestPath.equals("/api") || requestPath.startsWith("/api/");
    if (apiRequest && (request.getHeader(API_KEY_HEADER) != null || username == null)) {
      return userLocaleService.resolveForApiClient(acceptLanguage);
    }
    return userLocaleService.resolve(username, acceptLanguage);
  }

  /** The Shiro principal bound to this request when the filter runs, if any. */
  private static String signedInUsername() {
    Subject subject = ThreadContext.getSubject();
    if (subject == null) {
      return null;
    }
    Object principal = subject.getPrincipal();
    return principal instanceof String username ? username : null;
  }

  /**
   * The Accept-Language ranges from every field line, joined in order as one comma-separated list
   * (RFC 9110 section 5.3).
   */
  private List<LanguageRange> parseAcceptLanguage(HttpServletRequest request) {
    Enumeration<String> lines = request.getHeaders(HttpHeaders.ACCEPT_LANGUAGE);
    if (lines == null) {
      return List.of();
    }
    String header =
        Collections.list(lines).stream()
            .filter(line -> !line.isBlank())
            .collect(Collectors.joining(","));
    if (header.isEmpty()) {
      return List.of();
    }
    try {
      return List.copyOf(LanguageRange.parse(header));
    } catch (IllegalArgumentException e) {
      logger.warn("Ignoring a malformed Accept-Language header: " + e.getMessage());
      return List.of();
    }
  }

  private static String contextRelativePath(HttpServletRequest request) {
    return request.getRequestURI().substring(request.getContextPath().length());
  }
}
