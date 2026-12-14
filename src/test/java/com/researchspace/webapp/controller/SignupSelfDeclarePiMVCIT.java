package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.jdbc.JdbcTestUtils.countRowsInTable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.properties.IMutablePropertyHolder;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.webapp.filter.MockRemoteUserPolicy;
import com.researchspace.webapp.filter.RemoteUserRetrievalPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * With SSO self-declared PI enabled, the identity provider decides who may sign up as a PI. The
 * signup form hides the PI checkbox from other users, so the server must ignore it too.
 */
public class SignupSelfDeclarePiMVCIT extends MVCTestBase {

  private @Autowired RemoteUserRetrievalPolicy remoteUserPolicy;
  private @Autowired IMutablePropertyHolder propertyHolder;
  private @Autowired JdbcTemplate jdbcTemplate;

  private MockRemoteUserPolicy mockPolicy;
  private String originalRemoteUser;
  private Object originalIsAllowedPiRole;

  @BeforeEach
  void ssoWithSelfDeclarePi() {
    RSpaceTestUtils.logout();
    mockPolicy = (MockRemoteUserPolicy) remoteUserPolicy;
    originalRemoteUser = mockPolicy.getRemoteUser(null);
    originalIsAllowedPiRole = ReflectionTestUtils.getField(mockPolicy, "isAllowedPiRole");
    propertyHolder.setStandalone("false");
    propertyHolder.setPicreateGroupOnSignupEnabled(true);
    propertyHolder.setSSOSelfDeclarePiEnabled(true);
  }

  @AfterEach
  void restore() throws Exception {
    mockPolicy.setUsername(originalRemoteUser);
    ReflectionTestUtils.setField(mockPolicy, "isAllowedPiRole", originalIsAllowedPiRole);
    propertyHolder.setStandalone("true");
    propertyHolder.setPicreateGroupOnSignupEnabled(false);
    propertyHolder.setSSOSelfDeclarePiEnabled(false);
    tearDown();
  }

  @Test
  void piCheckboxIgnoredWhenIdentityProviderDisallowsPiRole() throws Exception {
    setRemoteIsAllowedPiRole("false");
    long groupCount = countRowsInTable(jdbcTemplate, "rsGroup");

    User created = signUpAsPi();

    assertFalse(created.hasRole(Role.PI_ROLE));
    assertEquals(groupCount, countRowsInTable(jdbcTemplate, "rsGroup"));
  }

  @Test
  void piCheckboxHonouredWhenIdentityProviderAllowsPiRole() throws Exception {
    setRemoteIsAllowedPiRole("true");

    User created = signUpAsPi();

    assertTrue(created.hasRole(Role.PI_ROLE));
  }

  private User signUpAsPi() throws Exception {
    String username = getRandomAlphabeticString("sso");
    mockPolicy.setUsername(username);
    mockMvc
        .perform(
            post(SignupController.SIGNUP_URL)
                .param("username", username)
                .param("email", username + "@somewhere.com")
                .param("firstName", "first")
                .param("lastName", "last")
                .param("picreateGroupOnSignup", "true"))
        .andExpect(status().is3xxRedirection());
    return userMgr.getUserByUsername(username, true);
  }

  private void setRemoteIsAllowedPiRole(String value) {
    ReflectionTestUtils.setField(mockPolicy, "isAllowedPiRole", value);
  }
}
