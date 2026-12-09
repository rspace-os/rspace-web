package com.researchspace.webapp.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;

public class RSpaceMonitoringFilterTest {

  @TempDir Path storageDir;

  private RSpaceMonitoringFilter filter;
  private MockServletContext servletContext;

  @AfterEach
  void tearDown() {
    // JavaMelody tracks initialised context paths in a static list; destroy() clears it so the
    // next test's filter instance is enabled again.
    if (filter != null) {
      filter.destroy();
    }
  }

  // JavaMelody trims the value, so anything that trims to empty, control characters included,
  // means no login at all.
  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"  ", "\u0001"})
  void monitoringRequestPassesThroughWhenNoUsersAreSet(String authorizedUsers) throws Exception {
    initFilter(authorizedUsers);
    MockFilterChain chain = new MockFilterChain();

    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(monitoringRequest(), response, chain);

    assertNotNull(chain.getRequest());
    assertEquals(200, response.getStatus());
    assertSame(Boolean.FALSE, monitoringPageAvailable());
  }

  @Test
  void isAllowedRefusesWhenNoUsersAreSet() throws Exception {
    initFilter(null);
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertFalse(filter.isAllowed(monitoringRequest(), response));
    assertEquals(404, response.getStatus());
  }

  @Test
  void monitoringPageAsksForLoginWhenUsersAreSet() throws Exception {
    initFilter("admin:secret");

    MockHttpServletResponse response = doFilter(monitoringRequest());

    assertEquals(401, response.getStatus());
    assertSame(Boolean.TRUE, monitoringPageAvailable());
  }

  @Test
  void monitoringPageIsShownWithValidLogin() throws Exception {
    initFilter("admin:secret");
    MockHttpServletRequest request = monitoringRequest();
    request.addHeader(
        "Authorization",
        "Basic "
            + Base64.getEncoder().encodeToString("admin:secret".getBytes(StandardCharsets.UTF_8)));

    MockHttpServletResponse response = doFilter(request);

    assertEquals(200, response.getStatus());
    assertThat(response.getContentAsString()).contains("JavaMelody");
  }

  @Test
  void monitoringPagePassesThroughWhenMonitoringIsDisabled() throws Exception {
    // A disabled JavaMelody filter never removes its context path from a static list, so this test
    // uses its own path to keep it from switching off the filters in later tests.
    servletContext.setContextPath("/disabled");
    MockFilterConfig config = filterConfig("admin:secret");
    config.addInitParameter("disabled", "true");
    filter = new RSpaceMonitoringFilter();
    filter.init(config);
    MockFilterChain chain = new MockFilterChain();

    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(monitoringRequest(), response, chain);

    assertNotNull(chain.getRequest());
    assertEquals(200, response.getStatus());
    assertSame(Boolean.FALSE, monitoringPageAvailable());
  }

  @Test
  void otherPathsPassThroughWhenNoUsersAreSet() throws Exception {
    initFilter(null);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workspace");
    MockFilterChain chain = new MockFilterChain();

    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, chain);

    assertNotNull(chain.getRequest());
    assertEquals(200, response.getStatus());
  }

  @BeforeEach
  void setUp() {
    servletContext = new MockServletContext();
  }

  private void initFilter(String authorizedUsers) throws Exception {
    filter = new RSpaceMonitoringFilter();
    filter.init(filterConfig(authorizedUsers));
  }

  private MockFilterConfig filterConfig(String authorizedUsers) {
    MockFilterConfig config = new MockFilterConfig(servletContext, "javamelody");
    config.addInitParameter("storage-directory", storageDir.toString());
    if (authorizedUsers != null) {
      config.addInitParameter("authorized-users", authorizedUsers);
    }
    return config;
  }

  private Object monitoringPageAvailable() {
    return servletContext.getAttribute(RSpaceMonitoringFilter.PAGE_AVAILABLE_ATTRIBUTE);
  }

  private MockHttpServletRequest monitoringRequest() {
    return new MockHttpServletRequest("GET", "/monitoring");
  }

  private MockHttpServletResponse doFilter(MockHttpServletRequest request) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response;
  }
}
