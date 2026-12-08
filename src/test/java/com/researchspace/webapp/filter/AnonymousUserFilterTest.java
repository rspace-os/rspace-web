package com.researchspace.webapp.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

import com.researchspace.model.RecordGroupSharing;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.subject.support.SubjectThreadState;
import org.apache.shiro.util.ThreadState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

public class AnonymousUserFilterTest {

  private static final Path WEB_XML = Path.of("src", "main", "webapp", "WEB-INF", "web.xml");
  private static ThreadState subjectThreadState;
  private AnonymousUserFilter testee;
  @Mock private HttpServletRequest request;
  @Mock private HttpServletResponse response;
  @Mock private FilterChain chain;
  @Mock private FilterConfig filterConfig;
  @Mock private Subject subject;
  @Captor private ArgumentCaptor<String> redirectUrlCaptor;

  @BeforeEach
  public void setUp() {

    openMocks(this);
    subjectThreadState = new SubjectThreadState(subject);
    subjectThreadState.bind();
    testee = new AnonymousUserFilter();
    ReflectionTestUtils.setField(testee, "filterConfig", filterConfig);
    when(filterConfig.getInitParameter("urlsAllowedForAnonymousAccess")).thenReturn("/public,/api");
    when(request.getRequestURI()).thenReturn("/will_be_filtered");
  }

  @AfterEach
  public void tearDown() {
    subjectThreadState.clear();
  }

  private void setUpAUrlWhichWillNotBeFiltered() {
    when(request.getRequestURI()).thenReturn("/public");
  }

  private void setUpSignedInUser(String userName) {
    if (userName.equals("anon")) {
      when(subject.getPrincipal()).thenReturn(RecordGroupSharing.ANONYMOUS_USER);
    } else if (userName.equals("not anonymous")) {
      when(subject.getPrincipal()).thenReturn("auser");
    }
  }

  // The anonymous user is not allowed to use ANY request url except one on a whitelist (defined in
  // web.xml).
  @Test
  public void testBlocksAnonymousUserWhenRequestUrlNotExcludedFromFiltering()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/userform/ajax/miniprofile/1");
    testee.doFilterInternal(request, response, chain);
    verify(chain, never()).doFilter(eq(request), eq(response));
  }

  @Test
  public void testRedirectsAnonymousUserToLoginWhenRequestHasWorkspace()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/workspace");
    doFilterAndMakeRedirectAssertions();
  }

  @Test
  public void testRedirectsAnonymousUserToLoginWhenRequestHasDasboard()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/dashboard");
    doFilterAndMakeRedirectAssertions();
  }

  @Test
  public void testRedirectsAnonymousUserToLoginWhenRequestHasApps()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/apps");
    doFilterAndMakeRedirectAssertions();
  }

  @Test
  public void testRedirectsAnonymousUserToLoginWhenRequestHasSystem()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/system");
    doFilterAndMakeRedirectAssertions();
  }

  @Test
  public void testRedirectsAnonymousUserToLoginWhenRequestHasGroups()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/groups");
    doFilterAndMakeRedirectAssertions();
  }

  @Test
  public void testRedirectsAnonymousUserToLoginWhenRequestIsToRoot()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/");
    doFilterAndMakeRedirectAssertions();
  }

  @Test
  public void testDoesNotRedirectsAnonymousUserToLoginWhenRequestIsToGallery()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/gallery");
    doFilterAndMakeNoRedirectAssertions();
  }

  @Test
  public void testDoesNotRedirectsAnonymousUserToLoginWhenRequestIsToUserForm()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/userform");
    doFilterAndMakeNoRedirectAssertions();
  }

  @Test
  public void testDoesNotRedirectsAnonymousUserToLoginWhenRequestIsToPoll()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/poll");
    doFilterAndMakeNoRedirectAssertions();
  }

  @Test
  public void testDoesNotRedirectsAnonymousUserToLoginWhenRequestIsToMaintenance()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/ajax/nextMaintenance");
    doFilterAndMakeNoRedirectAssertions();
  }

  private void doFilterAndMakeRedirectAssertions() throws ServletException, IOException {
    testee.doFilterInternal(request, response, chain);
    verify(chain, never()).doFilter(eq(request), eq(response));
    verify(response).encodeRedirectURL(redirectUrlCaptor.capture());
    assertThat(redirectUrlCaptor.getValue()).contains("/login");
  }

  private void doFilterAndMakeNoRedirectAssertions() throws ServletException, IOException {
    testee.doFilterInternal(request, response, chain);
    verify(chain, never()).doFilter(eq(request), eq(response));
    verify(response, never()).encodeRedirectURL(redirectUrlCaptor.capture());
  }

  @Test
  public void testAllowProgressAnonymousUserWhenRequestUrlExcludedFromFiltering()
      throws ServletException, IOException {
    setUpSignedInUser("anon");
    setUpAUrlWhichWillNotBeFiltered();
    testee.doFilterInternal(request, response, chain);
    verify(chain, times(1)).doFilter(eq(request), eq(response));
  }

  @Test
  public void testWebXmlAllowsViteAssetsForAnonymousUser() throws Exception {
    when(filterConfig.getInitParameter("urlsAllowedForAnonymousAccess"))
        .thenReturn(urlsAllowedForAnonymousAccessFromWebXml());
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/ui/dist/tinymceGalleryUtils.js");

    testee.doFilterInternal(request, response, chain);

    verify(chain).doFilter(eq(request), eq(response));
  }

  @Test
  public void testWebXmlBlocksUserProfileForAnonymousUser() throws Exception {
    when(filterConfig.getInitParameter("urlsAllowedForAnonymousAccess"))
        .thenReturn(urlsAllowedForAnonymousAccessFromWebXml());
    setUpSignedInUser("anon");
    when(request.getRequestURI()).thenReturn("/userform/ajax/miniprofile/1");

    testee.doFilterInternal(request, response, chain);

    verify(chain, never()).doFilter(eq(request), eq(response));
  }

  @Test
  public void testAllowProgressNonAnonymousUserAndWhenRequestUrlNotExcludedFromFiltering()
      throws ServletException, IOException {
    setUpSignedInUser("not anonymous");
    testee.doFilterInternal(request, response, chain);
    verify(chain, times(1)).doFilter(eq(request), eq(response));
  }

  @Test
  public void testAllowProgressWhenNoUserAndWhenRequestUrlNotExcludedFromFiltering()
      throws ServletException, IOException {
    setUpSignedInUser("none");
    testee.doFilterInternal(request, response, chain);
    verify(chain, times(1)).doFilter(eq(request), eq(response));
  }

  @Test
  public void testRequestToUrlExcludedFromFilteringDoesNotAttemptToCreateSession()
      throws ServletException, IOException {
    setUpAUrlWhichWillNotBeFiltered();
    testee.doFilterInternal(request, response, chain);
    verify(subject, never()).getSession();
  }

  private static String urlsAllowedForAnonymousAccessFromWebXml() throws Exception {
    var factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    var document = factory.newDocumentBuilder().parse(WEB_XML.toFile());
    var expression =
        "/*[local-name()='web-app']/*[local-name()='filter']"
            + "[*[local-name()='filter-name']='anonymousUserFilter']/*[local-name()='init-param']"
            + "[*[local-name()='param-name']='urlsAllowedForAnonymousAccess']"
            + "/*[local-name()='param-value']/text()";
    return (String)
        XPathFactory.newInstance().newXPath().evaluate(expression, document, XPathConstants.STRING);
  }
}
