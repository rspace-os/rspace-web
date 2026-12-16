package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.apache.shiro.web.filter.authc.FormAuthenticationFilter;
import org.apache.shiro.web.mgt.DefaultWebSecurityManager;
import org.apache.shiro.web.servlet.AbstractShiroFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.support.GenericXmlApplicationContext;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Runs requests through the shiroFilter built from the real WEB-INF/security.xml. A request whose
 * raw URI or decoded path holds an encoded '.' or '/' must be refused: UrlRewriteFilter matches the
 * raw path and the container decodes forward targets, so either can turn it into '../'.
 */
public class ShiroFilterEncodedPathTest {

  private GenericXmlApplicationContext context;
  private AbstractShiroFilter shiroFilter;

  @BeforeEach
  public void setUp() throws Exception {
    context = new GenericXmlApplicationContext();
    context.registerBean(
        "securityManager", DefaultWebSecurityManager.class, () -> new DefaultWebSecurityManager());
    // defined in BaseConfig, outside security.xml
    context.registerBean(
        "persistLoginTimeauthc",
        FormAuthenticationFilter.class,
        () -> new FormAuthenticationFilter());
    context.load(new FileSystemResource("src/main/webapp/WEB-INF/security.xml"));
    context.refresh();
    shiroFilter = context.getBean("shiroFilter", AbstractShiroFilter.class);
    shiroFilter.init(new MockFilterConfig());
  }

  @AfterEach
  public void tearDown() {
    context.close();
  }

  @Test
  public void anonymousStaticFileIsAllowed() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain chain = new MockFilterChain();

    shiroFilter.doFilter(request("/scripts/app.js", "/scripts/app.js"), response, chain);

    assertNotNull(chain.getRequest());
    assertEquals(200, response.getStatus());
  }

  // rawUri, servlet path after Tomcat's decode and normalisation
  @ParameterizedTest
  @CsvSource({
    "/scripts/%252e%252e%252fWEB-INF%252fweb.xml, /scripts/%2e%2e%2fWEB-INF%2fweb.xml",
    // normalises to an anon path, but UrlRewriteFilter matches the raw path and forwards
    // /images/%2e%2e/WEB-INF/web.xml, which the container decodes into ../
    "/public/images/%2e%2e/WEB-INF/web.xml, /public/WEB-INF/web.xml"
  })
  public void encodedDotOrSlashIsRefused(String rawUri, String servletPath) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain chain = new MockFilterChain();

    shiroFilter.doFilter(request(rawUri, servletPath), response, chain);

    assertNull(chain.getRequest());
    assertEquals(400, response.getStatus());
  }

  private static MockHttpServletRequest request(String rawUri, String decodedServletPath) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", rawUri);
    request.setServletPath(decodedServletPath);
    return request;
  }
}
