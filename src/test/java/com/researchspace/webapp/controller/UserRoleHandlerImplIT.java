package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.service.UserRoleHandler;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Content initialisation commits its own change to the user before the role change is saved. */
public class UserRoleHandlerImplIT extends RealTransactionSpringTestBase {

  @Autowired private UserRoleHandler userRoleHandler;

  @Test
  public void grantPiRoleToUserWhoNeverLoggedIn() {
    User sysadmin = logoutAndLoginAsSysAdmin();
    User neverLoggedIn = createAndSaveUser(getRandomAlphabeticString("newpi"));
    User loaded = userMgr.get(neverLoggedIn.getId());
    assertFalse(loaded.isContentInitialized());

    userRoleHandler.grantGlobalPiRoleToUser(sysadmin, loaded);

    User saved = userMgr.get(neverLoggedIn.getId());
    assertTrue(saved.hasRole(Role.PI_ROLE));
    assertTrue(saved.isContentInitialized());
  }

  @Test
  public void revokePiRoleFromPiWhoNeverLoggedIn() {
    User sysadmin = logoutAndLoginAsSysAdmin();
    User neverLoggedIn = createAndSaveUser(getRandomAlphabeticString("oldpi"), Constants.PI_ROLE);
    User loaded = userMgr.get(neverLoggedIn.getId());
    assertFalse(loaded.isContentInitialized());

    userRoleHandler.revokeGlobalPiRoleFromUser(sysadmin, loaded);

    assertFalse(userMgr.get(neverLoggedIn.getId()).hasRole(Role.PI_ROLE));
  }
}
