package com.researchspace.webapp.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import net.bull.javamelody.MonitoringFilter;
import net.bull.javamelody.Parameter;

/**
 * JavaMelody filter that keeps the monitoring page closed until an admin sets a login.
 *
 * <p>RSpace ships JavaMelody turned off ({@code disabled=true} in web.xml). When an admin turns it
 * on, plain JavaMelody would serve the page to anyone if {@code authorized-users} is blank, so this
 * filter hides the page until {@code javamelody.authorized-users} is set. It passes the monitoring
 * request on to the rest of the app, as JavaMelody does when it is off, so the app's own 404 is the
 * same, headers included, and does not show that monitoring is on. Metrics are collected whenever
 * JavaMelody is on.
 */
@Slf4j
public class RSpaceMonitoringFilter extends MonitoringFilter {

  /** Servlet context attribute, {@code true} when the monitoring page is on and has a login. */
  public static final String PAGE_AVAILABLE_ATTRIBUTE = "monitoringPageAvailable";

  private boolean authorizedUsersSet;

  @Override
  public void init(FilterConfig config) throws ServletException {
    super.init(config);
    if (Parameter.DISABLED.getValueAsBoolean()) {
      log.info(
          "JavaMelody monitoring is off. To turn it on, set javamelody.disabled=false and"
              + " javamelody.authorized-users=user:password, as Tomcat context parameters or JVM"
              + " system properties.");
      config.getServletContext().setAttribute(PAGE_AVAILABLE_ATTRIBUTE, false);
      return;
    }
    // Same test as JavaMelody's HttpAuth, which treats a value that trims to empty as no login.
    String authorizedUsers = Parameter.AUTHORIZED_USERS.getValue();
    authorizedUsersSet = authorizedUsers != null && !authorizedUsers.trim().isEmpty();
    if (!authorizedUsersSet) {
      log.warn(
          "The JavaMelody monitoring page is off because no login is set. To turn it on, set"
              + " javamelody.authorized-users to user:password, as a Tomcat context parameter or a"
              + " JVM system property.");
    }
    config.getServletContext().setAttribute(PAGE_AVAILABLE_ATTRIBUTE, authorizedUsersSet);
  }

  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    // Same test JavaMelody uses to decide to serve the monitoring page.
    if (!authorizedUsersSet
        && request instanceof HttpServletRequest httpRequest
        && httpRequest.getRequestURI().equals(getMonitoringUrl(httpRequest))) {
      chain.doFilter(request, response);
      return;
    }
    super.doFilter(request, response, chain);
  }

  /** Backup for {@link #doFilter}: never serve the page without a login. */
  @Override
  protected boolean isAllowed(HttpServletRequest httpRequest, HttpServletResponse httpResponse)
      throws IOException {
    if (!authorizedUsersSet) {
      httpResponse.sendError(HttpServletResponse.SC_NOT_FOUND);
      return false;
    }
    return super.isAllowed(httpRequest, httpResponse);
  }
}
