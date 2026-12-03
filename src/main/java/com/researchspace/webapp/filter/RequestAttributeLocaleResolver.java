package com.researchspace.webapp.filter;

import com.researchspace.service.UserLocaleService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.function.Supplier;
import org.springframework.web.servlet.LocaleResolver;

/**
 * Gives Spring MVC (and so {@code spring:message} in pages and their SiteMesh decorators) the
 * language {@link LocaleFilter} resolved, instead of the raw Accept-Language. Decorators render
 * after the filter has reset {@code LocaleContextHolder}, but the request attribute remains.
 */
public class RequestAttributeLocaleResolver implements LocaleResolver {

  private final UserLocaleService userLocaleService;

  public RequestAttributeLocaleResolver(UserLocaleService userLocaleService) {
    this.userLocaleService = userLocaleService;
  }

  @Override
  public Locale resolveLocale(HttpServletRequest request) {
    return resolvedLocale(request, userLocaleService::getDefaultLocale);
  }

  /**
   * The language {@link LocaleFilter} resolved for {@code request}, or {@code defaultLocale} when
   * the filter did not run for it.
   */
  public static Locale resolvedLocale(HttpServletRequest request, Supplier<Locale> defaultLocale) {
    return request.getAttribute(LocaleFilter.RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE)
            instanceof String tag
        ? Locale.forLanguageTag(tag)
        : defaultLocale.get();
  }

  @Override
  public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
    throw new UnsupportedOperationException(
        "The UI language is a user preference; it cannot be changed per request");
  }
}
