package com.researchspace.webapp.controller;

import static com.researchspace.testutils.TestFactory.createAnyGroup;
import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.auth.UserPermissionUtils;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.service.IContentInitializer;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RoleManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class UserRoleHandlerImplTest {
  @Mock UserManager userManager;
  @Mock UserPermissionUtils userPermUtils;
  @Mock IPermissionUtils permUtils;
  @Mock IContentInitializer contentInitialiser;
  @Mock RoleManager roleMgr;
  @InjectMocks UserRoleHandlerImpl roleHandler;
  User admin;

  @BeforeEach
  public void setUp() throws Exception {
    admin = TestFactory.createAnyUserWithRole("admin", Role.SYSTEM_ROLE.getName());
    ReflectionTestUtils.setField(
        roleHandler, "messages", new MessageSourceUtils(new JsonMessageSource()));
  }

  @Test
  public void grantPiRoleToUser() {
    stubPiRole();
    User toPromote = TestFactory.createAnyUser("user");
    stubReload(toPromote);
    roleHandler.grantGlobalPiRoleToUser(admin, toPromote);
    verify(userManager).save(toPromote);
  }

  @Test
  public void grantPiRoleSavesUserReloadedAfterContentInitialisation() {
    stubPiRole();
    User neverLoggedIn = TestFactory.createAnyUser("user");
    neverLoggedIn.setId(5L);
    User reloaded = TestFactory.createAnyUser("user");
    stubReload(reloaded);

    roleHandler.grantGlobalPiRoleToUser(admin, neverLoggedIn);

    verify(contentInitialiser).init(5L);
    // User.equals compares usernames, so match the instance
    verify(userManager).save(same(reloaded));
  }

  @Test
  public void grantPiRoleToPiDoesNothing() {
    User toPromote = createAPi();
    stubReload(toPromote);
    roleHandler.grantGlobalPiRoleToUser(admin, toPromote);
    verify(userManager, never()).save(toPromote);
  }

  private User createAPi() {
    User u = TestFactory.createAnyUserWithRole("user", Role.PI_ROLE.getName());
    u.addRole(Role.USER_ROLE); // pi's always have user role too
    return u;
  }

  @Test
  public void grantPiRoleRequiresAuth() {
    User toPromote = TestFactory.createAnyUser("user");
    setUpThrowAuthException(toPromote);

    assertThrows(
        AuthorizationException.class, () -> roleHandler.grantGlobalPiRoleToUser(admin, toPromote));
    verify(userManager, never()).save(toPromote);
  }

  private void setUpThrowAuthException(User target) {
    doThrow(AuthorizationException.class)
        .when(userPermUtils)
        .assertHasPermissionsOnTargetUser(
            Mockito.eq(admin), Mockito.eq(target), Mockito.anyString());
  }

  @Test
  public void revokePiRole() {
    stubPiRole();
    User toDemote = createAPi();
    stubReload(toDemote);
    when(userManager.save(toDemote)).thenReturn(toDemote);
    toDemote = roleHandler.revokeGlobalPiRoleFromUser(admin, toDemote);
    verify(userManager).save(toDemote);
    assertFalse(toDemote.hasRole(Role.PI_ROLE));
    assertTrue(toDemote.hasRole(Role.USER_ROLE));
  }

  @Test
  public void revokePiRoleFromNonPiDoesNothing() {
    User user = createAnyUser("any");
    user.addRole(Role.USER_ROLE);
    stubReload(user);
    user = roleHandler.revokeGlobalPiRoleFromUser(admin, user);
    verify(userManager, never()).save(user);
    assertFalse(user.hasRole(Role.PI_ROLE));
    assertTrue(user.hasRole(Role.USER_ROLE));
  }

  @Test
  public void revokePiRoleFailsIfPiIsPiOfGroup() {
    User toDemote = createAPi();
    createAnyGroup(toDemote, (User[]) null);
    stubReload(toDemote);

    assertThrows(
        IllegalStateException.class, () -> roleHandler.revokeGlobalPiRoleFromUser(admin, toDemote));
  }

  @Test
  public void revokePiRoleRequiresAuth() {
    User toDemote = createAPi();
    toDemote.addRole(Role.USER_ROLE); // pi's always have user role too
    setUpThrowAuthException(toDemote);

    assertThrows(
        AuthorizationException.class,
        () -> roleHandler.revokeGlobalPiRoleFromUser(admin, toDemote));
    verify(userManager, never()).save(toDemote);
    assertTrue(toDemote.hasRole(Role.PI_ROLE));
  }

  private void stubReload(User reloaded) {
    when(userManager.getUserByUsername(reloaded.getUsername(), true)).thenReturn(reloaded);
  }

  private void stubPiRole() {
    when(roleMgr.getRole(Role.PI_ROLE.getName())).thenReturn(Role.PI_ROLE);
  }
}
