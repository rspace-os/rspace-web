package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.auth.BrowserSessionAuthContext;
import com.researchspace.auth.ShiroRealm;
import com.researchspace.model.User;
import com.researchspace.model.dto.UserPublicInfo;
import com.researchspace.session.SessionAttributeUtils;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.webapp.filter.SSOShiroFormAuthFilterExt;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.servlet.ModelAndView;

public class LogoutControllerTest extends SpringTransactionalTest {

  @Autowired private LogoutController logoutController;

  private HttpServletRequest request;

  @BeforeEach
  public void setUp() {
    request = new MockHttpServletRequest();
    MockServletContext mockServletCtxt = new MockServletContext();
    mockServletCtxt.setAttribute(UserSessionTracker.USERS_KEY, anySessionTracker());
    logoutController.setServletContext(mockServletCtxt);
  }

  @Test
  public void testStandaloneLogout() throws IOException {
    User user = createAndSaveUserIfNotExists("newuser23");
    // do regular login
    logoutAndLoginAs(user);
    assertTrue(SecurityUtils.getSubject().isAuthenticated());

    ModelAndView mav = logoutController.logout(new MockPrincipal(user.getUsername()), request);
    assertThat(mav.getModel()).containsEntry("redirectLocation", "/workspace");

    // user is logged out
    assertFalse(SecurityUtils.getSubject().isAuthenticated());
  }

  @Test
  public void testSSOLogout() throws IOException {
    User user = createAndSaveUserIfNotExists("newuser23");

    // now lets simulate SSO login
    logoutAndLoginAs(user);
    request
        .getSession()
        .setAttribute(SSOShiroFormAuthFilterExt.REMOTE_USER_USERNAME_ATTR, user.getUsername());

    ModelAndView mav = logoutController.logout(new MockPrincipal(user.getUsername()), request);
    assertThat(mav.getModel()).containsEntry("redirectLocation", "/public/ssologout");

    // user still logged in
    assertTrue(!SecurityUtils.getSubject().isAuthenticated());
  }

  @Test
  public void testRunAsRelease() {
    User otherUser = createAndSaveUserIfNotExists("newUser");
    logoutAndLoginAsSysAdmin();

    assertTrue(SecurityUtils.getSubject().hasRole(Constants.SYSADMIN_ROLE));
    runAsUser(otherUser);
    Subject subj = SecurityUtils.getSubject();
    assertFalse(subj.hasRole(Constants.SYSADMIN_ROLE));
    assertTrue(subj.hasRole(Constants.USER_ROLE));
    assertTrue(subj.isRunAs());

    // now release
    MockHttpSession mockHttpSession = new MockHttpSession();
    mockHttpSession.setAttribute(SessionAttributeUtils.IS_RUN_AS, Boolean.TRUE);
    String previousContext = BrowserSessionAuthContext.currentOrCreate(mockHttpSession);
    logoutController.runAsRelease(new MockPrincipal(otherUser.getUsername()), mockHttpSession);
    assertNotEquals(
        previousContext, BrowserSessionAuthContext.current(mockHttpSession).orElseThrow());
    Subject original = SecurityUtils.getSubject();
    assertTrue(original.hasRole(Constants.SYSADMIN_ROLE));
    // RSPAC-1018
    UserPublicInfo info =
        (UserPublicInfo) mockHttpSession.getAttribute(SessionAttributeUtils.USER_INFO);
    assertEquals(SYS_ADMIN_UNAME, info.getUsername());
    assertEquals(
        getSysAdminUser().getId(),
        mockHttpSession.getAttribute(SessionAttributeUtils.AUTHENTICATED_USER_ID));
  }

  private void runAsUser(User otherUser) {
    SimplePrincipalCollection pc = new SimplePrincipalCollection();
    pc.add(otherUser.getUsername(), ShiroRealm.DEFAULT_USER_PASSWD_REALM);
    SecurityUtils.getSubject().runAs(pc);
  }
}
