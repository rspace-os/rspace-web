package com.researchspace.auth;

import static com.researchspace.session.SessionAttributeUtils.AUTHENTICATED_USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

public class SSORunAsAcquiresAllPermissionsTest extends SpringTransactionalTest {

  private @Autowired IPermissionUtils permissionUtils;
  MockHttpSession session;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    session = new MockHttpSession();
  }

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  public void testRSPAC_1498() {
    //		User admin = createAndSaveUser(getRandomAlphabeticString("admin"));
    //		User target = createAndSaveUser(getRandomAlphabeticString("target"));
    User admin = createAndSaveAdminUser();
    User target = createAndSaveRandomUser();
    RSpaceTestUtils.loginSSO(admin.getUsername());
    String previousContext = BrowserSessionAuthContext.currentOrCreate(session);
    permissionUtils.doRunAs(session, admin, target);
    assertNotEquals(previousContext, BrowserSessionAuthContext.current(session).orElseThrow());
    // assert runAs has worked
    assertEquals(target.getUsername(), getSubject().getPrincipal().toString());
    assertEquals(target.getId(), session.getAttribute(AUTHENTICATED_USER_ID));
    // and is using correct realm
    assertThat(getSubject().getPrincipals().getRealmNames())
        .contains(SSOPassThruRealm.SSO_REALM_NAME);

    // and that run as has picked permissions
    assertTrue(permissionUtils.isPermitted("FORM:CREATE"));
    assertTrue(permissionUtils.isPermitted(target, PermissionType.WRITE, target));
  }

  private Subject getSubject() {
    return SecurityUtils.getSubject();
  }
}
