package com.researchspace.service.impl;

import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.core.util.TransformerUtils.toSet;
import static com.researchspace.model.Role.SYSTEM_ROLE;
import static com.researchspace.testutils.TestFactory.createACommunity;
import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.Constants;
import com.researchspace.analytics.service.AnalyticsManager;
import com.researchspace.auth.password.RSpacePasswordEncoder;
import com.researchspace.dao.CommunityDao;
import com.researchspace.dao.RoleDao;
import com.researchspace.dao.UserAccountEventDao;
import com.researchspace.dao.UserDao;
import com.researchspace.model.Community;
import com.researchspace.model.Role;
import com.researchspace.model.TokenBasedVerification;
import com.researchspace.model.TokenBasedVerificationType;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.IVerificationPasswordValidator;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserExistsException;
import com.researchspace.testutils.TestFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.CacheManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectRetrievalFailureException;

@ExtendWith(MockitoExtension.class)
public class UserManagerImplTest extends BaseManagerMockTestCase {

  private UserManagerImpl userManager;
  private @InjectMocks RoleManagerImpl roleManager;
  private @Mock UserDao userDao;
  private @Mock CacheManager cacheManager;
  private @Mock RoleDao roleDao;
  private @Mock CommunityDao communityDao;
  private @Mock UserAccountEventDao accountEventDao;
  private @Mock IPermissionUtils permissionUtils;
  private @Mock AnalyticsManager analyticsManager;
  private @Mock IPropertyHolder properties;
  private @Mock IVerificationPasswordValidator verificationPasswordValidator;
  private final RSpacePasswordEncoder passwordEncoder = new RSpacePasswordEncoder();

  @BeforeEach
  public void setUp() throws Exception {
    userManager =
        new UserManagerImpl(
            userDao,
            cacheManager,
            communityDao,
            roleDao,
            accountEventDao,
            permissionUtils,
            analyticsManager,
            properties,
            verificationPasswordValidator,
            new MessageSourceUtils(new JsonMessageSource()),
            passwordEncoder);
  }

  @Test
  public void saveEncodesChangedPasswordOnlyOnce() {
    User user = createAnyUser("any");
    user.setId(1L);
    user.setVersion(1);
    user.setPassword("newPassword1");
    user.setSalt("old salt");
    when(userDao.getUserPassword(user.getUsername())).thenReturn("{argon2@rspace_v1}old");
    when(userDao.saveUser(user)).thenReturn(user);

    userManager.saveUser(user);
    String encoded = user.getPassword();
    assertTrue(passwordEncoder.matches("newPassword1", encoded));
    assertNull(user.getSalt());

    // stored value now equals the in-memory one, so a second save leaves it alone
    when(userDao.getUserPassword(user.getUsername())).thenReturn(encoded);
    userManager.saveUser(user);
    assertEquals(encoded, user.getPassword());
  }

  /** The notification is recorded before the role changes, in the same transactional call. */
  @Test
  public void revokeGlobalPiRoleNotifiesBeforeTheChangeAndKeepsTheUserRole() {
    User pi = TestFactory.createAnyUserWithRole("pi", Role.PI_ROLE.getName());
    pi.addRole(Role.USER_ROLE);
    when(roleDao.getRoleByName(Constants.PI_ROLE)).thenReturn(Role.PI_ROLE);
    when(userDao.save(pi)).thenReturn(pi);
    List<Boolean> wasPiWhenNotified = new ArrayList<>();
    Mockito.doAnswer(invocation -> wasPiWhenNotified.add(pi.hasRole(Role.PI_ROLE)))
        .when(permissionUtils)
        .notifyUserOrGroupToRefreshCache(pi);

    userManager.revokeGlobalPiRole(pi);

    assertEquals(List.of(true), wasPiWhenNotified);
    assertFalse(pi.hasRole(Role.PI_ROLE));
    assertTrue(pi.hasRole(Role.USER_ROLE));
    verify(userDao).save(pi);
  }

  @Test
  public void revokeGlobalPiRoleAddsTheUserRoleToAPiWithoutIt() {
    User pi = TestFactory.createAnyUserWithRole("pi", Role.PI_ROLE.getName());
    when(roleDao.getRoleByName(Constants.PI_ROLE)).thenReturn(Role.PI_ROLE);
    when(roleDao.getRoleByName(Constants.USER_ROLE)).thenReturn(Role.USER_ROLE);
    when(userDao.save(pi)).thenReturn(pi);

    userManager.revokeGlobalPiRole(pi);

    assertFalse(pi.hasRole(Role.PI_ROLE));
    assertTrue(pi.hasRole(Role.USER_ROLE));
  }

  @Test
  public void testGetUser() throws Exception {
    final User testData = new User("1");
    testData.getRoles().add(Role.USER_ROLE);

    when(userDao.get(1L)).thenReturn(testData);

    User user = userManager.getUser("1");
    assertTrue(user != null);
    assert user != null;
    assertThat(user.getRoles()).hasSize(1);
  }

  @Test
  public void testSaveUser() throws Exception {
    final User testData = new User("1");
    testData.setPassword("pwprd");
    testData.getRoles().add(Role.USER_ROLE);

    // set expected behavior on dao
    when(userDao.get(1L)).thenReturn(testData);

    final User user = userManager.getUser("1");
    when(userDao.saveUser(user)).thenReturn(user);

    User returned = userManager.saveNewUser(user);
    Mockito.verify(userDao, Mockito.times(1)).saveUser(user);
    Mockito.verify(analyticsManager, Mockito.times(1)).userCreated(user);
    assertThat(returned.getRoles()).hasSize(1);
  }

  @Test
  public void testAddAndRemoveUser() throws Exception {
    User user = TestFactory.createAnyUser("any");
    final String uname = user.getUsername();

    // set expected behavior on role dao
    when(roleDao.getRoleByName(Constants.SYSADMIN_ROLE)).thenReturn(Role.SYSTEM_ROLE);

    Role role = roleManager.getRole(Constants.SYSADMIN_ROLE);
    user.addRole(role);

    // set expected behavior on user dao

    final User user1 = user;
    when(userDao.saveUser(user)).thenReturn(user1);
    when(userDao.getUserByEmail(user1.getEmail())).thenReturn(Collections.emptyList());

    user.setTempAccount(true);
    user = userManager.saveNewUser(user);

    assertTrue(user.getUsername().equals(uname));
    assertThat(user.getRoles()).hasSize(1);
  }

  @Test
  public void testUserExistsException() throws Exception {
    // set expectations
    final User user = new User("admin");
    user.setEmail("matt@raibledesigns.com");
    user.setPassword("pwprd");
    final Exception ex = new DataIntegrityViolationException("");
    when(userDao.saveUser(user)).thenThrow(ex);

    // run test
    assertThrows(UserExistsException.class, () -> userManager.saveNewUser(user));

    verify(analyticsManager, never()).userCreated(Mockito.any(User.class));
  }

  @Test
  public void saveNewUserRejectsUserThatAlreadyHasAnId() {
    User user = createAnyUser("any");
    user.setId(1L);

    assertThrows(IllegalArgumentException.class, () -> userManager.saveNewUser(user));

    verifyNoInteractions(userDao, analyticsManager);
  }

  @Test
  public void checkAnalyticsNotCalledForTemporaryUser() throws UserExistsException {

    final User testData = new User("1");
    testData.setPassword("pwprd");
    testData.setTempAccount(true);

    // set expected behavior on dao
    when(userDao.get(1L)).thenReturn(testData);

    final User user = userManager.getUser("1");
    when(userDao.saveUser(user)).thenReturn(user);

    userManager.saveNewUser(user);
    verify(analyticsManager, never()).userCreated(Mockito.any(User.class));
  }

  @Test
  public void getUserByUsernameOrAliasWithBlankKeySkipsDbLookup() {
    assertThrows(
        ObjectRetrievalFailureException.class, () -> userManager.getUserByUsernameOrAlias(null));
    assertThrows(
        ObjectRetrievalFailureException.class, () -> userManager.getUserByUsernameOrAlias("  "));
    verifyNoInteractions(userDao);
  }

  @Test
  public void findUsernameByUsernameOrAliasWithBlankKeySkipsDbLookup() {
    assertNull(userManager.findUsernameByUsernameOrAlias(null));
    assertNull(userManager.findUsernameByUsernameOrAlias(""));
    verifyNoInteractions(userDao);
  }

  @Test
  public void isUserInAdminsCommunityThrowsIAEIfNotAdmin() {
    User nonAdmin = createAnyUser("any");
    User any = createAnyUser("any");
    String username = any.getUsername();

    assertThrows(
        IllegalArgumentException.class,
        () -> userManager.isUserInAdminsCommunity(nonAdmin, username));
  }

  @Test
  public void isUserInAdminsCommunitySysAdminReturnsTrue() {
    User sysAdmin = createAnyUser("any");
    sysAdmin.setRoles(toSet(SYSTEM_ROLE));
    User any = createAnyUser("any");
    assertTrue(userManager.isUserInAdminsCommunity(sysAdmin, any.getUsername()));
  }

  @Test
  public void isUserInAdminsCommunityFalseIfNoCommunities() {
    User admin = createAdminUser();
    User any = createAnyUser("any");
    when(communityDao.listCommunitiesForAdmin(admin.getId())).thenReturn(Collections.emptyList());
    assertFalse(userManager.isUserInAdminsCommunity(admin, any.getUsername()));
  }

  @Test
  public void isUserInAdminsCommunityTrueIfInCommunity() {
    List<Community> comms = createCommunityWithId();
    User admin = createAdminUser();
    User any = createAnyUser("any");
    when(communityDao.listCommunitiesForAdmin(admin.getId())).thenReturn(comms);
    when(userDao.isUserInAdminsCommunity(any.getUsername(), comms.get(0).getId())).thenReturn(true);
    assertTrue(userManager.isUserInAdminsCommunity(admin, any.getUsername()));
  }

  @Test
  public void isUserInAdminsCommunityFalseIfNotInCommunity() {
    List<Community> comms = createCommunityWithId();
    User admin = createAdminUser();
    User any = createAnyUser("any");
    when(communityDao.listCommunitiesForAdmin(admin.getId())).thenReturn(comms);
    when(userDao.isUserInAdminsCommunity(any.getUsername(), comms.get(0).getId()))
        .thenReturn(false);
    assertFalse(userManager.isUserInAdminsCommunity(admin, any.getUsername()));
  }

  @Test
  public void passwordResetIsRefusedWhenAConcurrentSubmitClaimedTheTokenFirst() {
    TokenBasedVerification token = resetToken();
    when(userDao.getByToken(token.getToken())).thenReturn(token);
    when(userDao.getUserByEmail(token.getEmail())).thenReturn(List.of(createAnyUser("any")));
    when(userDao.claimTokenBasedVerification(token.getToken())).thenReturn(0);

    assertNull(userManager.applyLoginPasswordChange("newPassword1", token.getToken()));
    verify(userDao, never()).save(any(User.class));
  }

  @Test
  public void resetForAnEmailWithNoUserDoesNotClaimTheToken() {
    TokenBasedVerification token = resetToken();
    when(userDao.getByToken(token.getToken())).thenReturn(token);
    when(userDao.getUserByEmail(token.getEmail())).thenReturn(List.of());

    assertNull(userManager.applyLoginPasswordChange("newPassword1", token.getToken()));
    verify(userDao, never()).claimTokenBasedVerification(anyString());
  }

  @Test
  public void passwordResetWithAUsedOrExpiredTokenIsRefusedBeforeClaiming() {
    TokenBasedVerification used = resetToken();
    used.setResetCompleted(true);
    when(userDao.getByToken(used.getToken())).thenReturn(used);
    assertNull(userManager.applyLoginPasswordChange("newPassword1", used.getToken()));

    TokenBasedVerification expired =
        new TokenBasedVerification(
            "a@b.com", new Date(0), TokenBasedVerificationType.PASSWORD_CHANGE);
    when(userDao.getByToken(expired.getToken())).thenReturn(expired);
    assertNull(userManager.applyVerificationPasswordChange("newPassword1", expired.getToken()));

    verify(userDao, never()).claimTokenBasedVerification(anyString());
    verify(userDao, never()).save(any(User.class));
  }

  @Test
  public void passwordResetThatClaimsTheTokenAppliesTheChange() {
    TokenBasedVerification token = resetToken();
    User user = createAnyUser("any");
    when(userDao.getByToken(token.getToken())).thenReturn(token);
    when(userDao.claimTokenBasedVerification(token.getToken())).thenReturn(1);
    when(userDao.getUserByEmail(token.getEmail())).thenReturn(List.of(user));

    TokenBasedVerification applied =
        userManager.applyLoginPasswordChange("newPassword1", token.getToken());

    assertTrue(applied.isResetCompleted());
    assertTrue(passwordEncoder.matches("newPassword1", user.getPassword()));
    verify(userDao).save(user);
    verify(userDao, never()).saveTokenBasedVerification(any());
  }

  private TokenBasedVerification resetToken() {
    return new TokenBasedVerification("a@b.com", null, TokenBasedVerificationType.PASSWORD_CHANGE);
  }

  private User createAdminUser() {
    User admin = createAnyUser("any");
    admin.setRoles(toSet(Role.ADMIN_ROLE));
    return admin;
  }

  private List<Community> createCommunityWithId() {
    List<Community> comms = toList(createACommunity());
    comms.get(0).setId(1L);
    return comms;
  }

  @Test
  void loginLockKeyOfAnAliasIsTheKeyOfItsAccount() {
    User alice = TestFactory.createAnyUser("alice");
    when(userDao.getUserByUsernameAlias("al")).thenReturn(Optional.of(alice));
    when(userDao.usernameLockKey("alice")).thenReturn("K");

    assertEquals("K", userManager.loginLockKey(" al "));
  }

  @Test
  void loginLockKeyOfAnAbsentNameIsTheKeyOfTheTrimmedSubmission() {
    when(userDao.getUserByUsernameAlias("ghost")).thenReturn(Optional.empty());
    when(userDao.usernameLockKey("ghost")).thenReturn("G");

    assertEquals("G", userManager.loginLockKey("ghost "));
  }
}
