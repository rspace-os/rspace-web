package com.researchspace.service;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.Role;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.SignupSource;
import com.researchspace.model.TokenBasedVerification;
import com.researchspace.model.TokenBasedVerificationType;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.dto.UserBasicInfo;
import com.researchspace.model.dtos.UserSearchCriteria;
import com.researchspace.model.events.AccountEventType;
import com.researchspace.model.events.UserAccountEvent;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import com.researchspace.testutils.TestGroup;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

public class UserManagerTest extends SpringTransactionalTest {

  final int INDIVIDUAL_DEFAULT_VIEWABLE_USERS = 1;
  private static final String USER2 = "user1a";
  private Logger log = LoggerFactory.getLogger(UserManagerTest.class);

  private @Autowired IPermissionUtils permissionUtils;
  private @Autowired RoleManager roleManager;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  public void testGetUser() {
    User user = userMgr.getUserByUsername(USER2);
    assertNotNull(user);
    log.debug(user.getUsername());
    assertThat(user.getRoles()).hasSize(2);
  }

  @Test
  public void getFullNameByUsernameReturnsNullForUnknownUser() {
    User user = userMgr.getUserByUsername(USER2);
    assertEquals(user.getFullName(), userMgr.getFullNameByUsername(USER2));
    assertNull(userMgr.getFullNameByUsername("nonexistent" + getRandomName(8)));
  }

  @Test
  public void testSave2UsersWithSamePasswordHaveDifferentArgon2Hashes() throws UserExistsException {
    User u1 = TestFactory.createAnyUser("XXXXXX");
    u1.setPassword("password1");
    userMgr.saveNewUser(u1);

    User u2 = TestFactory.createAnyUser("XXXXXX2");
    u2.setPassword("password1");
    userMgr.saveNewUser(u2);

    u1 = userMgr.get(u1.getId());
    u2 = userMgr.get(u2.getId());
    assertNull(u1.getSalt());
    assertTrue(u1.getPassword().startsWith("{argon2@rspace_v1}"));
    assertFalse(u1.getPassword().equals(u2.getPassword()));
  }

  @Test
  public void testSaveUser() {
    final int n5 = 5;
    User user = userMgr.getUserByUsername(USER2);

    assertThat(user.getRoles()).hasSize(2);
    // has no roles
    User u1 = createAndSaveUserIfNotExists(getRandomName(n5));
    // set role
    u1.addRole(roleManager.getRole(Constants.PI_ROLE));
    u1 = userMgr.save(u1); // handles association to real roles

    // assert that pi has user role as well
    assertTrue(u1.hasRole(Role.PI_ROLE));
    assertTrue(u1.hasRole(Role.USER_ROLE));
  }

  @Test
  public void getAllUsersInAdminsCommunityTest() throws IllegalAddChildOperation {
    User admin = createAndSaveAdminUser();
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi1);
    logoutAndLoginAs(admin);
    createGroupAndAddToCommunity(admin, pi1);

    assertEquals(pi1, userMgr.getAllUsersInAdminsCommunity(admin.getUsername()).get(0));
  }

  private Group createGroupAndAddToCommunity(User admin, User pi1) throws IllegalAddChildOperation {
    Group g1 = createGroup("any", pi1);
    addUsersToGroup(pi1, g1);
    Community comm = createAndSaveCommunity(admin, "newComm");
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), admin);
    return g1;
  }

  @Test
  public void getAllUsersInAdminsCommunityTestthrowIAEIfNotAdmin() {
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    String username = pi1.getUsername();
    assertThrows(
        IllegalArgumentException.class, () -> userMgr.getAllUsersInAdminsCommunity(username));
  }

  @Test
  public void testGetViewableUsersByCommunityAdmin() {
    TestGroup testGroup1 = createTestGroup(3);
    TestGroup testGroup2 = createTestGroup(4);
    User admin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(admin, "newComm");
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(testGroup1.getGroup().getId(), comm.getId(), admin);
    communityMgr.addGroupToCommunity(testGroup2.getGroup().getId(), comm.getId(), admin);

    PaginationCriteria<User> pgcrit = PaginationCriteria.createDefaultForClass(User.class);
    pgcrit.setGetAllResults();
    UserSearchCriteria usc = new UserSearchCriteria();
    pgcrit.setSearchCriteria(usc);

    ISearchResults<User> viewable = userMgr.getViewableUsers(admin, pgcrit);
    assertEquals(9, viewable.getTotalHits().intValue());

    // enabled
    usc.setOnlyEnabled(true);
    assertEquals(9, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    User u1 = testGroup1.u1();
    u1.setEnabled(false);
    userDao.saveUser(u1);
    assertEquals(8, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    // private profiles excluded
    usc.setOnlyPublicProfiles(true);
    assertEquals(8, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());
    User u2 = testGroup1.u2();
    u2.setPrivateProfile(true);
    userDao.saveUser(u2);
    assertEquals(7, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    // temp account
    usc.setTempAccountsOnly(true);
    assertEquals(0, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());
    usc.setTempAccountsOnly(false);

    usc.setLastLoginEarlierThan(LocalDate.of(2022, 1, 1));
    // no-one has logged in, so all lastLoginDates are null, and null is included.
    assertEquals(7, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    // simulate last Login before cut-off - will be included
    User u4 = testGroup2.u1();
    u4.setLastLogin(new Date(Instant.now().minus(10_000, ChronoUnit.DAYS).toEpochMilli()));
    assertEquals(7, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    // simulate lastLogin after cut-off
    u4.setLastLogin(new Date(Instant.now().toEpochMilli()));
    assertEquals(6, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    // creationDate
    usc.setCreationDateEarlierThan(LocalDate.of(2022, 1, 1));
    assertEquals(0, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());
    usc.setCreationDateEarlierThan(LocalDate.of(2032, 1, 1));
    assertEquals(6, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());

    // exclude sso backdoor admins
    usc.setWithoutBackdoorSysadmins(false);
    assertEquals(6, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());
    User backDoorLogin = testGroup2.u3();
    usc.setWithoutBackdoorSysadmins(true);
    backDoorLogin.setSignupSource(SignupSource.SSO_BACKDOOR);
    assertEquals(5, userMgr.getViewableUsers(admin, pgcrit).getTotalHits().intValue());
  }

  @Test
  public void testGetViewableUsers() {
    User sysadmin1 =
        createAndSaveUserIfNotExists(
            getRandomAlphabeticString("sysadmin"), Constants.SYSADMIN_ROLE);
    User toDisable = createAndSaveUserIfNotExists("toDisable1");
    int totalUsers = userDao.getAll().size();
    // as ssyadmin
    logoutAndLoginAs(sysadmin1);
    PaginationCriteria<User> pgcrit = PaginationCriteria.createDefaultForClass(User.class);
    pgcrit.setGetAllResults();
    configureGetEnabledUsersOnly(pgcrit);
    ISearchResults<User> viewable = userMgr.getViewableUsers(sysadmin1, pgcrit);
    // anonymous user excluded
    assertEquals(totalUsers - 1, viewable.getTotalHits().intValue());

    // now disable a user - viewable count should decrease
    toDisable.setEnabled(false);
    userDao.save(toDisable);
    ISearchResults<User> viewable2 = userMgr.getViewableUsers(sysadmin1, pgcrit);
    // anonymous user excluded
    assertEquals(totalUsers - 2, viewable2.getTotalHits().intValue());

    // as admin
    User admin = createAndSaveAdminUser();
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi1);
    logoutAndLoginAs(admin);
    Group group = createGroupAndAddToCommunity(admin, pi1);

    ISearchResults<User> adminable2 = userMgr.getViewableUsers(admin, pgcrit);
    assertEquals(1, adminable2.getTotalHits().intValue());
    // now disable pi - viewable count should decrease
    pi1.setEnabled(false);
    userDao.save(pi1);
    ISearchResults<User> viewable3 = userMgr.getViewableUsers(admin, pgcrit);
    assertEquals(0, viewable3.getTotalHits().intValue());

    // as pi
    // add another user 2 group
    logoutAndLoginAs(pi1);
    User another = createAndSaveUserIfNotExists("another1");
    initialiseContentWithEmptyContent(another);
    grpMgr.addUserToGroup(another.getUsername(), group.getId(), RoleInGroup.DEFAULT);
    pi1 = userDao.getUserByUsername(pi1.getUniqueName());
    ISearchResults<User> adminable5 = userMgr.getViewableUsers(pi1, pgcrit);
    assertEquals(2, adminable5.getTotalHits().intValue());

    // as user
    User anyuser = createAndSaveUserIfNotExists("any1");
    logoutAndLoginAs(anyuser);
    ISearchResults<User> adminable3 = userMgr.getViewableUsers(anyuser, pgcrit);
    assertEquals(1, adminable3.getTotalHits().intValue());
  }

  private void configureGetEnabledUsersOnly(PaginationCriteria<User> pgcrit) {
    UserSearchCriteria srchCrit = new UserSearchCriteria();
    srchCrit.setOnlyEnabled(true);
    pgcrit.setSearchCriteria(srchCrit);
  }

  @Test
  public void setTokenComplete() {
    User u = createAndSaveUserIfNotExists("token");
    TokenBasedVerification token =
        userMgr.createTokenBasedVerificationRequest(
            u, u.getEmail(), "anything", TokenBasedVerificationType.PASSWORD_CHANGE);
    assertFalse(token.isResetCompleted());
    token = userMgr.setTokenCompleted(token);
    assertTrue(token.isResetCompleted());
  }

  @Test
  public void testViewableUserListSingleUser() throws IllegalAddChildOperation {
    User user = createAndSaveUserIfNotExists(getRandomName(10), Constants.USER_ROLE);
    initialiseContentWithEmptyContent(user);
    assertThat(userMgr.getViewableUserSet(user)).hasSize(1);
  }

  @Test
  public void testConnectedUsersAndGroups() throws IllegalAddChildOperation {

    // init users and group
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User user1 = createAndSaveUserIfNotExists("user1" + getRandomName(10));
    User user2 = createAndSaveUserIfNotExists("user2" + getRandomName(10));
    User user3 = createAndSaveUserIfNotExists("user3" + getRandomName(10));

    initialiseContentWithEmptyContent(pi, user1, user2, user3);

    // initially user1 is only connected to themselves
    Set<User> connectedUsers = userMgr.populateConnectedUserSet(user1);
    assertThat(connectedUsers).hasSize(1);
    assertEquals(user1.getUsername(), connectedUsers.iterator().next().getUsername());
    assertTrue(user1.isConnectedToUser(user1));
    assertFalse(user1.isConnectedToUser(user2));

    // create two groups, one belonging to a community
    User admin = createAndSaveAdminUser();
    logoutAndLoginAs(admin);
    Group group1 = createGroupAndAddToCommunity(admin, pi);
    addUsersToGroup(pi, group1, user1, user2);
    Group group2 = createGroup("group2", pi);
    addUsersToGroup(pi, group2, user3);

    // user is connected to first group and members, even if nothing is shared
    connectedUsers = userMgr.populateConnectedUserSet(user1);
    assertThat(connectedUsers).hasSize(3);
    assertTrue(user1.isConnectedToUser(pi));
    assertTrue(user1.isConnectedToUser(user2));
    assertFalse(user1.isConnectedToUser(user3));

    userMgr.populateConnectedGroupSet(user1);
    assertTrue(user1.isConnectedToGroup(group1));
    assertFalse(user1.isConnectedToGroup(group2));

    // pi of both groups is connected to all users, but not to community admin
    connectedUsers = userMgr.populateConnectedUserSet(pi);
    assertThat(connectedUsers).hasSize(4);
    assertTrue(pi.isConnectedToUser(user1));
    assertTrue(pi.isConnectedToUser(user2));
    assertTrue(pi.isConnectedToUser(user3));
    assertFalse(pi.isConnectedToUser(admin));

    userMgr.populateConnectedGroupSet(pi);
    assertTrue(pi.isConnectedToGroup(group1));
    assertTrue(pi.isConnectedToGroup(group2));

    // add and remove user1 from group2, confirm still not connected to user3
    logoutAndLoginAs(pi);
    grpMgr.addUserToGroup(user1.getUsername(), group2.getId(), RoleInGroup.DEFAULT);
    group2 = reloadGroup(group2);
    grpMgr.removeUserFromGroup(user1.getUsername(), group2.getId(), pi);
    group2 = reloadGroup(group2);
    connectedUsers = userMgr.populateConnectedUserSet(user1);
    assertThat(connectedUsers).hasSize(3);
    assertTrue(user1.isConnectedToUser(pi));
    assertTrue(user1.isConnectedToUser(user2));
    assertFalse(user1.isConnectedToUser(user3));

    // add user1 to group2, then let user3 share with user1
    grpMgr.addUserToGroup(user1.getUsername(), group2.getId(), RoleInGroup.DEFAULT);
    group2 = reloadGroup(group2);
    logoutAndLoginAs(user3);
    StructuredDocument docD1 = createBasicDocumentInRootFolderWithText(user3, "test");
    shareRecordWithUser(user3, docD1, user1);

    // due to individual share, user1 and user3 should stay connected even after user1 leaves the
    // group
    logoutAndLoginAs(pi);
    grpMgr.removeUserFromGroup(user1.getUsername(), group2.getId(), pi);
    group2 = reloadGroup(group2);
    connectedUsers = userMgr.populateConnectedUserSet(user1);
    assertThat(connectedUsers).hasSize(4);
    assertTrue(user1.isConnectedToUser(user3)); // connected now through share

    // community admin can see all users in their community, but not one from other
    connectedUsers = userMgr.populateConnectedUserSet(admin);
    assertThat(connectedUsers).hasSize(4);
    assertTrue(admin.isConnectedToUser(pi));
    assertTrue(admin.isConnectedToUser(user1));
    assertTrue(admin.isConnectedToUser(user2));
    assertFalse(admin.isConnectedToUser(user3));

    userMgr.populateConnectedGroupSet(admin);
    assertTrue(admin.isConnectedToGroup(group1));
    assertFalse(admin.isConnectedToGroup(group2));

    // sysadmin always connected to everyone, but connection list is not really populated
    User sysadmin = createAndSaveSysadminUser();
    Set<User> sysadminConnections = userMgr.populateConnectedUserSet(sysadmin);
    assertThat(sysadminConnections).hasSize(1); // just sysadmin
    assertTrue(sysadmin.isConnectedToUser(pi));
    assertTrue(sysadmin.isConnectedToUser(user1));
    assertTrue(sysadmin.isConnectedToUser(user2));
    assertTrue(sysadmin.isConnectedToUser(user3));
    assertTrue(sysadmin.isConnectedToUser(admin));

    userMgr.populateConnectedGroupSet(sysadmin);
    assertTrue(sysadmin.isConnectedToGroup(group1));
    assertTrue(sysadmin.isConnectedToGroup(group2));
  }

  @Test
  public void testViewableUserListGroup() throws IllegalAddChildOperation {

    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User user1 = createAndSaveUserIfNotExists("user1");
    User user2 = createAndSaveUserIfNotExists("user2");
    User user3 = createAndSaveUserIfNotExists("user3");

    initialiseContentWithEmptyContent(pi, user1, user2, user3);

    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, user1, user2, user3);
    final int TOTAL_GROUP_SIZE = 4;

    assertThat(userMgr.getViewableUserSet(pi)).hasSize(TOTAL_GROUP_SIZE);
    // individual users can only see themselves
    assertThat(userMgr.getViewableUserSet(user1)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    assertThat(userMgr.getViewableUserSet(user2)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    assertThat(userMgr.getViewableUserSet(user3)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);

    // user1 now shares with user2
    logoutAndLoginAs(user1);
    StructuredDocument docD1 = createBasicDocumentInRootFolderWithText(user1, "any");
    shareRecordWithUser(user1, docD1, user2);

    // This covers sharing a record individually within a group (stand alone and cloud environment)
    assertThat(userMgr.getViewableUserSet(user2)).hasSize(2);

    // user 3 now shares with everyone in the group
    logoutAndLoginAs(user3);
    StructuredDocument docD2 = createBasicDocumentInRootFolderWithText(user3, "any");
    shareRecordWithGroup(user3, group, docD2);
    // user 1 + user 3
    assertThat(userMgr.getViewableUserSet(user1)).hasSize(2);
    // user1, user2, user3
    assertThat(userMgr.getViewableUserSet(user2)).hasSize(3);
    // no-one has shared with user1, so can only see themselves
    assertThat(userMgr.getViewableUserSet(user3)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
  }

  @Test
  public void testViewableUserListGroupCollaborationGroup() throws IllegalAddChildOperation {

    String random = getRandomName(10);

    User piA = createAndSaveUserIfNotExists("piA", Constants.PI_ROLE);
    User user1 = createAndSaveUserIfNotExists("user1");
    User user2 = createAndSaveUserIfNotExists("user2");

    User piB = createAndSaveUserIfNotExists("piB", Constants.PI_ROLE);
    User user3 = createAndSaveUserIfNotExists("user3");
    User user4 = createAndSaveUserIfNotExists("user4");
    initialiseContentWithEmptyContent(piA, piB, user1, user2, user3, user4);

    Group groupA = createGroup("groupA", piA);
    addUsersToGroup(piA, groupA, user1, user2);

    Group groupB = createGroup("groupB", piB);
    addUsersToGroup(piB, groupB, user3, user4);

    logoutAndLoginAs(piA);
    Group collabGroup = createCollabGroupBetweenGroups(groupA, groupB);
    addUsersToGroup(piA, collabGroup, user1, user3);

    // piA can see user1 and user2 (Group Right) => BUG FIXED
    assertThat(userMgr.getViewableUserSet(piA)).hasSize(3);

    // piB can see user3 and user4 (Group Right) => BUG FIXED
    assertThat(userMgr.getViewableUserSet(piB)).hasSize(3);

    assertThat(userMgr.getViewableUserSet(user1)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    assertThat(userMgr.getViewableUserSet(user2)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    assertThat(userMgr.getViewableUserSet(user3)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    assertThat(userMgr.getViewableUserSet(user4)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);

    // user1 shares with collab group
    logoutAndLoginAs(user1);

    StructuredDocument docD1 = createBasicDocumentInRootFolderWithText(user1, random);
    shareRecordWithGroup(user1, collabGroup, docD1);

    // After sharing a record with the collaboration group.
    assertThat(userMgr.getViewableUserSet(piA)).hasSize(3);
    assertThat(userMgr.getViewableUserSet(piB)).hasSize(4);
    assertThat(userMgr.getViewableUserSet(user1)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    assertThat(userMgr.getViewableUserSet(user2)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS);
    // user3 is in collab group with user1 so can now potentially see his documents
    assertThat(userMgr.getViewableUserSet(user3)).hasSize(INDIVIDUAL_DEFAULT_VIEWABLE_USERS + 1);
    assertThat(userMgr.getViewableUserSet(user4)).hasSize(1);
  }

  @Test
  public void updatePreferenceInvalidValue() {
    User user = userMgr.getUserByUsername(USER2);
    String username = user.getUsername();
    assertThrows(
        IllegalArgumentException.class,
        () -> userMgr.setPreference(Preference.UI_PDF_PAGE_SIZE, "INVALID", username));
  }

  @Test
  public void saveUserAccountEvent() throws InterruptedException {
    // given
    User user = createAndSaveRandomUser();
    assertThat(userMgr.getAccountEventsForUser(user)).isEmpty();
    assertFalse(user.isLoginDisabled());
    Instant b4Save = Instant.now().minus(1, ChronoUnit.SECONDS);
    UserAccountEvent toSave = new UserAccountEvent(user, AccountEventType.DISABLED);

    // when
    UserAccountEvent savedAccountEvent = userMgr.saveUserAccountEvent(toSave);
    Instant afterSave = Instant.now().plus(1, ChronoUnit.SECONDS);

    // then
    assertNotNull(savedAccountEvent.getId());
    assertNotNull(savedAccountEvent.getTimestamp());
    // assert timestamp is 'now'
    assertTrue(savedAccountEvent.getTimestamp().before(new Date(afterSave.toEpochMilli())));
    assertTrue(savedAccountEvent.getTimestamp().after(new Date(b4Save.toEpochMilli())));

    assertThat(userMgr.getAccountEventsForUser(user)).hasSize(1);
  }

  @Test
  public void getOriginalUserForOperateAs() {
    User user = createInitAndLoginAnyUser();
    // returns same user;
    assertEquals(user, userMgr.getOriginalUserForOperateAs(user));

    // now run as, make sure we get sysadmin back.
    logoutAndLoginAsSysAdmin();
    permissionUtils.doRunAs(new MockHttpSession(), getSysAdminUser(), user);
    assertEquals(getSysAdminUser(), userMgr.getOriginalUserForOperateAs(user));
    RSpaceTestUtils.logout();

    // don't allow admin imposters to operate As!
    User adminImposter = createInitAndLoginAnyUser();
    permissionUtils.doRunAs(new MockHttpSession(), adminImposter, user);
    assertThrows(IllegalStateException.class, () -> userMgr.getOriginalUserForOperateAs(user));
  }

  @Test
  public void changeUsernameAlias() throws UserExistsException {
    final String testUsername = "testUsernameAliasUser";
    final String testAlias = "testAlias";

    User firstUser = doCreateAndInitUser(testUsername);
    assertNull(firstUser.getUsernameAlias());

    // user findable by username, not by alias
    assertEquals(testUsername, userMgr.findUsernameByUsernameOrAlias(testUsername));
    assertNull(userMgr.findUsernameByUsernameOrAlias(testAlias));

    // cannot save alias to an existing username
    Long firstUserId = firstUser.getId();
    UserExistsException exception =
        assertThrows(
            UserExistsException.class,
            () -> userMgr.changeUsernameAlias(firstUserId, testUsername));
    assertEquals(
        "There is already a user with username [testUsernameAliasUser]", exception.getMessage());

    // set unique alias, search again
    userMgr.changeUsernameAlias(firstUser.getId(), testAlias);
    assertEquals(testUsername, userMgr.findUsernameByUsernameOrAlias(testUsername));
    assertEquals(testUsername, userMgr.findUsernameByUsernameOrAlias(testAlias));

    // cannot save new user with username matching existing alias
    User secondUser = TestFactory.createAnyUser(testAlias);
    assertThrows(UserExistsException.class, () -> userMgr.saveNewUser(secondUser));

    // cannot save new user with alias matching existing username
    secondUser.setUsername(testUsername + ".2");
    secondUser.setUsernameAlias(testUsername);
    assertThrows(UserExistsException.class, () -> userMgr.saveNewUser(secondUser));

    // cannot save new user with alias matching existing alias
    secondUser.setUsernameAlias(testAlias);
    assertThrows(UserExistsException.class, () -> userMgr.saveNewUser(secondUser));

    // can save with unique username and alias
    secondUser.setUsernameAlias(testAlias + ".2");
    userMgr.saveNewUser(secondUser);
    assertEquals(testUsername + ".2", userMgr.findUsernameByUsernameOrAlias(testAlias + ".2"));
  }

  // searchViewableUsers (RSDEV-1989): audit trail user autocomplete

  private static final int AUTOCOMPLETE_LIMIT = 11;

  /** The audit trail autocomplete algorithm before RSDEV-1989, used as the oracle. */
  private List<UserBasicInfo> oldQueryableUsers(User subject, String term) {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setGetAllResults();
    configureGetEnabledUsersOnly(pgCrit);
    List<User> users = new ArrayList<>(userMgr.getViewableUsers(subject, pgCrit).getResults());
    if (StringUtils.isNotEmpty(term)) {
      users.retainAll(userMgr.searchUsers(term));
    }
    return users.stream().limit(AUTOCOMPLETE_LIMIT).map(User::toBasicInfo).collect(toList());
  }

  /** Every field the client receives; UserBasicInfo.equals compares only the username. */
  private static List<String> rows(List<UserBasicInfo> infos) {
    return infos.stream().map(UserManagerTest::row).collect(toList());
  }

  private static String row(UserBasicInfo info) {
    String roles =
        info.getRole() == null
            ? ""
            : Arrays.stream(info.getRole().split(",")).sorted().collect(joining(","));
    return String.join(
        "|",
        String.valueOf(info.getId()),
        info.getUsername(),
        info.getFirstName(),
        info.getLastName(),
        info.getEmail(),
        roles,
        info.getAffiliation());
  }

  private static String newKey() {
    return getRandomName(10).toLowerCase();
  }

  private User fixtureUser(String firstName, String lastName, String role) {
    User user = createAndSaveUserIfNotExists("mfx" + newKey(), role);
    user.setFirstName(firstName);
    user.setLastName(lastName);
    return userDao.save(user);
  }

  private User fixtureUser(String lastName) {
    return fixtureUser("first", lastName, Constants.USER_ROLE);
  }

  private Group labGroup(User pi, User... members) {
    Group group = createGroup(getRandomAlphabeticString("mfxg"), pi);
    group.addMember(pi, RoleInGroup.PI);
    for (User member : members) {
      group.addMember(member, RoleInGroup.DEFAULT);
    }
    return grpdao.save(group);
  }

  private User reload(User user) {
    flushDatabaseState();
    clearSessionAndEvictAll();
    return userDao.get(user.getId());
  }

  /** Users matching the fixture terms, in and out of a community admin's community. */
  private class ScopeFixture {
    final String key = newKey();
    final User admin = createAndSaveAdminUser();
    final User sysadmin = createAndSaveSysadminUser();
    final User pi = fixtureUser("pi", "pizeta" + key, Constants.PI_ROLE);
    final User mixedCase = fixtureUser("perfuser" + key);
    final User accented = fixtureUser("jos\u00e9" + key, "accent" + key, Constants.USER_ROLE);
    final User tagOnly = fixtureUser("tag", "only", Constants.USER_ROLE);
    final User wildcard = fixtureUser("wxz" + key);
    final User longTag = fixtureUser("long", "tagged", Constants.USER_ROLE);
    final User disabled = fixtureUser("disabled" + key);
    final User outOfScope = fixtureUser("outside" + key);
    final String longTagBody = key + "t".repeat(240);
    final List<String> terms =
        Arrays.asList(
            null,
            "",
            key,
            "PerfUSER" + key,
            "jose" + key,
            "lbl" + key,
            "w_z" + key,
            "rspace anonymous");

    ScopeFixture() {
      tagOnly.setTagsJsonString("[\"lbl" + key + "\"]");
      userDao.save(tagOnly);
      longTag.setTagsJsonString("[\"" + longTagBody + "\"]");
      userDao.save(longTag);
      disabled.setEnabled(false);
      userDao.save(disabled);
      Group group = labGroup(pi, mixedCase, accented, tagOnly, wildcard, longTag, disabled);
      Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("mfxc"));
      logoutAndLoginAs(admin);
      communityMgr.addGroupToCommunity(group.getId(), community.getId(), admin);
      flushDatabaseState();
    }

    /** A 260-character term that matches the long tag only if it is not abbreviated. */
    String longTerm() {
      return "%%%%%" + longTagBody + "%%%%%";
    }
  }

  private void assertMatchesOldAlgorithm(User subject, String term) {
    User fresh = reload(subject);
    List<String> expected = rows(oldQueryableUsers(fresh, term));
    fresh = reload(subject);
    assertEquals(
        expected,
        rows(userMgr.searchViewableUsers(fresh, term, AUTOCOMPLETE_LIMIT)),
        "term: " + term);
  }

  @Test
  public void searchViewableUsersMatchesOldAlgorithmSysadmin() {
    ScopeFixture fx = new ScopeFixture();
    for (String term : fx.terms) {
      assertMatchesOldAlgorithm(fx.sysadmin, term);
    }
    List<UserBasicInfo> found =
        userMgr.searchViewableUsers(reload(fx.sysadmin), fx.key, AUTOCOMPLETE_LIMIT);
    assertThat(found)
        .extracting(UserBasicInfo::getUsername)
        .contains(fx.outOfScope.getUsername(), fx.tagOnly.getUsername())
        .doesNotContain(fx.disabled.getUsername());
    assertThat(
            userMgr.searchViewableUsers(
                reload(fx.sysadmin), "rspace anonymous", AUTOCOMPLETE_LIMIT))
        .extracting(UserBasicInfo::getUsername)
        .doesNotContain(RecordGroupSharing.ANONYMOUS_USER);
  }

  @Test
  public void searchViewableUsersMatchesOldAlgorithmCommunityAdmin() {
    ScopeFixture fx = new ScopeFixture();
    for (String term : fx.terms) {
      assertMatchesOldAlgorithm(fx.admin, term);
    }
    List<UserBasicInfo> found =
        userMgr.searchViewableUsers(reload(fx.admin), fx.key, AUTOCOMPLETE_LIMIT);
    assertThat(found)
        .extracting(UserBasicInfo::getUsername)
        .containsExactly(
            fx.wildcard.getUsername(),
            fx.longTag.getUsername(),
            fx.pi.getUsername(),
            fx.mixedCase.getUsername(),
            fx.tagOnly.getUsername(),
            fx.accented.getUsername());
  }

  @Test
  public void searchViewableUsersLongTermsMatchAsToday() {
    ScopeFixture fx = new ScopeFixture();
    String longTerm = fx.longTerm();
    String wildcardPattern = "%".repeat(297) + "___";
    assertEquals(260, longTerm.length());
    assertEquals(300, wildcardPattern.length());
    for (User subject : List.of(fx.sysadmin, fx.admin)) {
      assertMatchesOldAlgorithm(subject, longTerm);
      assertMatchesOldAlgorithm(subject, wildcardPattern);
    }
    assertThat(userMgr.searchViewableUsers(reload(fx.admin), longTerm, AUTOCOMPLETE_LIMIT))
        .extracting(UserBasicInfo::getUsername)
        .containsExactly(fx.longTag.getUsername());
    assertThat(userMgr.searchViewableUsers(reload(fx.admin), wildcardPattern, AUTOCOMPLETE_LIMIT))
        .extracting(UserBasicInfo::getUsername)
        .contains(fx.pi.getUsername(), fx.tagOnly.getUsername());
  }

  @Test
  public void searchViewableUsersMatchesOldAlgorithmPi() {
    String key = newKey();
    User pi = fixtureUser("pi", "pi" + key, Constants.PI_ROLE);
    User shared = fixtureUser("shared" + key);
    User disabled = fixtureUser("disabled" + key);
    User inFirst = fixtureUser("first" + key);
    User inSecond = fixtureUser("second" + key);
    User otherPi = fixtureUser("pi", "otherpi" + key, Constants.PI_ROLE);
    User otherLabMember = fixtureUser("otherlab" + key);
    User outOfScope = fixtureUser("outside" + key);
    disabled.setEnabled(false);
    userDao.save(disabled);
    labGroup(pi, shared, disabled, inFirst);
    labGroup(pi, shared, inSecond);
    labGroup(otherPi, pi, otherLabMember);

    for (String term : Arrays.asList(null, key)) {
      List<String> expected =
          new ArrayList<>(new LinkedHashSet<>(rows(oldQueryableUsers(reload(pi), term))));
      List<UserBasicInfo> found = userMgr.searchViewableUsers(reload(pi), term, AUTOCOMPLETE_LIMIT);
      assertThat(rows(found)).containsExactlyInAnyOrderElementsOf(expected);
      assertThat(found)
          .extracting(UserBasicInfo::getUsername)
          .containsExactlyInAnyOrder(
              shared.getUsername(),
              inSecond.getUsername(),
              pi.getUsername(),
              inFirst.getUsername(),
              disabled.getUsername())
          .isSorted()
          .doesNotContain(
              otherPi.getUsername(), otherLabMember.getUsername(), outOfScope.getUsername());
    }
    List<UserBasicInfo> piOnly =
        userMgr.searchViewableUsers(reload(pi), pi.getLastName(), AUTOCOMPLETE_LIMIT);
    assertThat(piOnly).hasSize(1);
    // exact string: role names sorted and comma-joined
    assertEquals("ROLE_PI,ROLE_USER", piOnly.get(0).getRole());
  }

  @Test
  public void searchViewableUsersPiFirstPageIsUsernameOrderOfOneLab() {
    String key = newKey();
    User pi = fixtureUser("pi", "pi" + newKey(), Constants.PI_ROLE);
    // username ascending is a to l, surname descending is l to a
    List<User> members = new ArrayList<>();
    for (char c = 'a'; c <= 'l'; c++) {
      User member = createAndSaveUserIfNotExists("mfo" + key + c, Constants.USER_ROLE);
      member.setLastName("sn" + key + c);
      members.add(userDao.save(member));
    }
    labGroup(pi, members.toArray(new User[0]));

    List<UserBasicInfo> found = userMgr.searchViewableUsers(reload(pi), key, AUTOCOMPLETE_LIMIT);
    assertThat(found)
        .extracting(UserBasicInfo::getUsername)
        .containsExactlyElementsOf(
            members.subList(0, AUTOCOMPLETE_LIMIT).stream().map(User::getUsername).toList());
    assertEquals(rows(oldQueryableUsers(reload(pi), key)), rows(found));
  }

  @Test
  public void searchViewableUsersMatchesOldAlgorithmUser() {
    String key = newKey();
    User user = fixtureUser("plain" + key);
    fixtureUser("other" + key);
    for (String term : Arrays.asList(null, "", key, "nomatch" + key)) {
      assertMatchesOldAlgorithm(user, term);
    }
    assertThat(userMgr.searchViewableUsers(reload(user), key, AUTOCOMPLETE_LIMIT))
        .extracting(UserBasicInfo::getUsername)
        .containsExactly(user.getUsername());
    assertThat(userMgr.searchViewableUsers(reload(user), "nomatch" + key, AUTOCOMPLETE_LIMIT))
        .isEmpty();
  }

  @Test
  public void searchViewableUsersTermEdgeCases() {
    User sysadmin = reload(createAndSaveSysadminUser());
    assertThrows(
        IllegalArgumentException.class,
        () -> userMgr.searchViewableUsers(sysadmin, "ab", AUTOCOMPLETE_LIMIT));
    assertThrows(
        IllegalArgumentException.class,
        () -> userMgr.searchViewableUsers(sysadmin, "   ", AUTOCOMPLETE_LIMIT));
    User adminWithoutCommunity = reload(createAndSaveAdminUser());
    assertThrows(
        IllegalArgumentException.class, () -> oldQueryableUsers(adminWithoutCommunity, "ab"));
    assertThrows(
        IllegalArgumentException.class,
        () -> userMgr.searchViewableUsers(adminWithoutCommunity, "ab", AUTOCOMPLETE_LIMIT));
    assertMatchesOldAlgorithm(adminWithoutCommunity, "abc");
    assertMatchesOldAlgorithm(sysadmin, null);
    assertMatchesOldAlgorithm(sysadmin, "");
    assertThat(userMgr.searchViewableUsers(reload(sysadmin), null, AUTOCOMPLETE_LIMIT))
        .hasSize(AUTOCOMPLETE_LIMIT);
  }

  @Test
  public void searchViewableUsersCommunityAdminRoleRevoked() {
    ScopeFixture fx = new ScopeFixture();
    User sessionAdmin = reload(fx.admin);
    clearSessionAndEvictAll();
    User dbAdmin = userDao.get(fx.admin.getId());
    dbAdmin.addRole(roleManager.getRole(Constants.USER_ROLE));
    assertTrue(dbAdmin.removeRole(roleManager.getRole(Constants.ADMIN_ROLE)));
    userDao.save(dbAdmin);
    flushDatabaseState();
    clearSessionAndEvictAll();
    // the session copy still carries the role that was removed from the database
    assertTrue(sessionAdmin.hasRole(Role.ADMIN_ROLE));

    for (String term : Arrays.asList(null, fx.key)) {
      IllegalArgumentException before =
          assertThrows(IllegalArgumentException.class, () -> oldQueryableUsers(sessionAdmin, term));
      IllegalArgumentException after =
          assertThrows(
              IllegalArgumentException.class,
              () -> userMgr.searchViewableUsers(sessionAdmin, term, AUTOCOMPLETE_LIMIT));
      assertEquals("User must be an admin", before.getMessage());
      assertEquals(before.getMessage(), after.getMessage());
    }
  }

  /**
   * Statements and entity loads of one call, on a cleared session with a freshly loaded subject.
   */
  private record Work(
      List<UserBasicInfo> result, long statements, long userLoads, long userGroupLoads) {}

  private Work measure(User subject, Function<User, List<UserBasicInfo>> call) {
    User fresh = reload(subject);
    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    stats.clear();
    try {
      List<UserBasicInfo> result = call.apply(fresh);
      return new Work(
          result,
          stats.getPrepareStatementCount(),
          stats.getEntityStatistics(User.class.getName()).getLoadCount(),
          stats.getEntityStatistics(UserGroup.class.getName()).getLoadCount());
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
    }
  }

  private List<User> matchingUsers(String key, int count) {
    List<User> users = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      users.add(fixtureUser("bound" + key + i));
    }
    return users;
  }

  private void assertBoundedWork(User subject, String key, int statements, Runnable growScope) {
    Function<User, List<UserBasicInfo>> call =
        fresh -> userMgr.searchViewableUsers(fresh, key, AUTOCOMPLETE_LIMIT);
    Work small = measure(subject, call);
    growScope.run();
    Work large = measure(subject, call);
    for (Work work : List.of(small, large)) {
      assertEquals(0, work.userLoads());
      assertEquals(0, work.userGroupLoads());
      assertThat(work.result()).hasSize(AUTOCOMPLETE_LIMIT);
      assertThat(work.result()).allSatisfy(info -> assertThat(info.getLastName()).contains(key));
      assertEquals(statements, work.statements());
    }
  }

  @Test
  public void searchViewableUsersBoundsWorkSysadmin() {
    String key = newKey();
    User sysadmin = createAndSaveSysadminUser();
    matchingUsers(key, 30);
    assertBoundedWork(sysadmin, key, 2, () -> matchingUsers(key, 30));
  }

  @Test
  public void searchViewableUsersBoundsWorkCommunityAdmin() {
    String key = newKey();
    User admin = createAndSaveAdminUser();
    User pi = fixtureUser("pi", "pi" + key, Constants.PI_ROLE);
    Group group = labGroup(pi, matchingUsers(key, 30).toArray(new User[0]));
    Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("mfxc"));
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(group.getId(), community.getId(), admin);
    // role check, community lookup, page and roles
    assertBoundedWork(
        admin,
        key,
        4,
        () -> {
          Group reloaded = grpdao.get(group.getId());
          for (User member : matchingUsers(key, 30)) {
            reloaded.addMember(member, RoleInGroup.DEFAULT);
          }
          grpdao.save(reloaded);
        });
  }

  @Test
  public void searchViewableUsersBoundsWorkPi() {
    String key = newKey();
    User pi = fixtureUser("pi", "pi" + key, Constants.PI_ROLE);
    Group group = labGroup(pi, matchingUsers(key, 30).toArray(new User[0]));
    User otherPi = fixtureUser("pi", "other" + key, Constants.PI_ROLE);
    labGroup(otherPi, pi);
    assertBoundedWork(
        pi,
        key,
        2,
        () -> {
          Group reloaded = grpdao.get(group.getId());
          for (User member : matchingUsers(key, 30)) {
            reloaded.addMember(member, RoleInGroup.DEFAULT);
          }
          grpdao.save(reloaded);
        });
  }

  // searchRunAsCandidates (RSDEV-2087): run-as user autocomplete

  /** The run-as autocomplete algorithm before RSDEV-2087, used as the oracle. */
  private List<UserBasicInfo> oldRunAsCandidates(User subject, String term) {
    List<User> users = new ArrayList<>();
    if (subject.hasRole(Role.SYSTEM_ROLE)) {
      users = new ArrayList<>(userMgr.getAll());
    } else if (subject.hasRole(Role.ADMIN_ROLE)) {
      users = userMgr.getAllUsersInAdminsCommunity(subject.getUsername());
    }
    if (StringUtils.isNotEmpty(term)) {
      users.retainAll(userMgr.searchUsers(term));
    }
    return users.stream().limit(AUTOCOMPLETE_LIMIT).map(User::toBasicInfo).collect(toList());
  }

  private List<UserBasicInfo> runAsCandidates(User subject, String term) {
    return userMgr.searchRunAsCandidates(
        reload(subject), subject.getUsername(), term, AUTOCOMPLETE_LIMIT);
  }

  /** Same users and fields as before; the order changed, so terms match at most 11 users. */
  private void assertRunAsMatchesOldAlgorithm(User subject, String term) {
    List<String> expected = rows(oldRunAsCandidates(reload(subject), term));
    assertThat(expected).as("term: " + term).hasSizeLessThan(AUTOCOMPLETE_LIMIT);
    assertThat(rows(runAsCandidates(subject, term)))
        .as("term: " + term)
        .containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  public void runAsCandidatesMatchOldAlgorithm() {
    ScopeFixture fx = new ScopeFixture();
    List<String> terms = fx.terms.stream().filter(StringUtils::isNotEmpty).collect(toList());
    for (String term : terms) {
      assertRunAsMatchesOldAlgorithm(fx.sysadmin, term);
      assertRunAsMatchesOldAlgorithm(fx.admin, term);
    }
    assertThat(runAsCandidates(fx.sysadmin, fx.key))
        .extracting(UserBasicInfo::getUsername)
        .contains(fx.disabled.getUsername(), fx.outOfScope.getUsername(), fx.tagOnly.getUsername());
    assertThat(runAsCandidates(fx.sysadmin, "rspace anonymous"))
        .extracting(UserBasicInfo::getUsername)
        .contains(RecordGroupSharing.ANONYMOUS_USER);
    assertThat(runAsCandidates(fx.admin, fx.key))
        .extracting(UserBasicInfo::getUsername)
        .contains(fx.disabled.getUsername(), fx.pi.getUsername())
        .doesNotContain(fx.outOfScope.getUsername());
    // a multi-role user, so the field comparison covers comma-joined role names
    assertThat(runAsCandidates(fx.admin, fx.pi.getLastName()))
        .extracting(UserBasicInfo::getRole)
        .containsExactly("ROLE_PI,ROLE_USER");
  }

  @Test
  public void runAsCandidatesRejectShortOrBlankTerm() {
    ScopeFixture fx = new ScopeFixture();
    String expected =
        assertThrows(IllegalArgumentException.class, () -> userMgr.searchUsers("ab")).getMessage();
    for (User subject : List.of(fx.sysadmin, fx.admin, fx.mixedCase)) {
      for (String term : List.of("ab", "   ")) {
        User fresh = reload(subject);
        IllegalArgumentException thrown =
            assertThrows(
                IllegalArgumentException.class,
                () ->
                    userMgr.searchRunAsCandidates(
                        fresh, fresh.getUsername(), term, AUTOCOMPLETE_LIMIT));
        assertEquals(expected, thrown.getMessage());
      }
    }
  }

  @Test
  public void runAsCandidatesForAdminWithoutAdminRoleInDatabase() {
    ScopeFixture fx = new ScopeFixture();
    User sessionAdmin = reload(fx.admin);
    clearSessionAndEvictAll();
    User dbAdmin = userDao.get(fx.admin.getId());
    dbAdmin.addRole(roleManager.getRole(Constants.USER_ROLE));
    assertTrue(dbAdmin.removeRole(roleManager.getRole(Constants.ADMIN_ROLE)));
    userDao.save(dbAdmin);
    flushDatabaseState();
    clearSessionAndEvictAll();
    assertTrue(sessionAdmin.hasRole(Role.ADMIN_ROLE));

    for (String term : Arrays.asList(null, fx.key)) {
      IllegalArgumentException before =
          assertThrows(
              IllegalArgumentException.class, () -> oldRunAsCandidates(sessionAdmin, term));
      IllegalArgumentException after =
          assertThrows(
              IllegalArgumentException.class,
              () ->
                  userMgr.searchRunAsCandidates(
                      sessionAdmin, sessionAdmin.getUsername(), term, AUTOCOMPLETE_LIMIT));
      assertEquals("User must be an admin", after.getMessage());
      assertEquals(before.getMessage(), after.getMessage());
    }
  }

  @Test
  public void runAsCandidatesCommunityComesFromPrincipalNotSessionUser() {
    ScopeFixture fx = new ScopeFixture();
    User otherAdmin = createAndSaveAdminUser();
    User otherPi = fixtureUser("pi", "otherpi" + fx.key, Constants.PI_ROLE);
    User otherMember = fixtureUser("othermember" + fx.key);
    Group otherGroup = labGroup(otherPi, otherMember);
    Community otherCommunity =
        createAndSaveCommunity(otherAdmin, getRandomAlphabeticString("mfxo"));
    logoutAndLoginAs(otherAdmin);
    communityMgr.addGroupToCommunity(otherGroup.getId(), otherCommunity.getId(), otherAdmin);
    flushDatabaseState();

    // session user fx.admin, request principal otherAdmin, as after a run-as switch
    List<UserBasicInfo> found =
        userMgr.searchRunAsCandidates(
            reload(fx.admin), otherAdmin.getUsername(), fx.key, AUTOCOMPLETE_LIMIT);
    assertThat(found)
        .extracting(UserBasicInfo::getUsername)
        .containsExactlyInAnyOrder(otherPi.getUsername(), otherMember.getUsername());
  }

  @Test
  public void runAsCandidatesForAdminWithoutCommunityIsEmpty() {
    User admin = createAndSaveAdminUser();
    fixtureUser("nocomm" + newKey());
    for (String term : Arrays.asList(null, "nocomm")) {
      assertThat(oldRunAsCandidates(reload(admin), term)).isEmpty();
      assertThat(runAsCandidates(admin, term)).isEmpty();
    }
  }

  @Test
  public void runAsCandidatesForPlainUserIsEmpty() {
    String key = newKey();
    User user = fixtureUser("plain" + key);
    User pi = fixtureUser("pi", "pi" + key, Constants.PI_ROLE);
    for (User subject : List.of(user, pi)) {
      for (String term : Arrays.asList(null, key)) {
        assertThat(oldRunAsCandidates(reload(subject), term)).isEmpty();
        assertThat(runAsCandidates(subject, term)).isEmpty();
      }
    }
  }

  private Work measureRunAs(User subject, String term) {
    return measure(
        subject,
        fresh ->
            userMgr.searchRunAsCandidates(fresh, fresh.getUsername(), term, AUTOCOMPLETE_LIMIT));
  }

  private void assertRunAsWork(Work work, int statements, int results) {
    assertEquals(0, work.userLoads());
    assertEquals(0, work.userGroupLoads());
    assertEquals(statements, work.statements());
    assertThat(work.result()).hasSize(results);
  }

  @Test
  public void runAsCandidatesLoadNoUserEntities() {
    String key = newKey();
    User sysadmin = createAndSaveSysadminUser();
    User admin = createAndSaveAdminUser();
    User pi = fixtureUser("pi", "pi" + key, Constants.PI_ROLE);
    List<User> matching = matchingUsers(key, 30);
    matching.get(0).setEnabled(false);
    userDao.save(matching.get(0));
    Group group = labGroup(pi, matching.toArray(new User[0]));
    Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("mfxc"));
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(group.getId(), community.getId(), admin);
    String noMatch = "nomatch" + key;

    // page and roles; no roles query for an empty page
    assertRunAsWork(measureRunAs(sysadmin, key), 2, AUTOCOMPLETE_LIMIT);
    assertRunAsWork(measureRunAs(sysadmin, noMatch), 1, 0);
    // role check and community lookup, then page and roles
    assertRunAsWork(measureRunAs(admin, key), 4, AUTOCOMPLETE_LIMIT);
    assertRunAsWork(measureRunAs(admin, noMatch), 3, 0);
    // role check and community lookup only
    assertRunAsWork(measureRunAs(createAndSaveAdminUser(), key), 2, 0);
    assertRunAsWork(measureRunAs(pi, key), 0, 0);
  }
}
