package com.researchspace.dao;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import com.researchspace.Constants;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.ImageBlob;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.Role;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.TokenBasedVerification;
import com.researchspace.model.TokenBasedVerificationType;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.UserProfile;
import com.researchspace.model.dto.UserBasicInfo;
import com.researchspace.model.dtos.UserRoleView;
import com.researchspace.model.dtos.UserSearchCriteria;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.sort.UnknownSortKeyException;
import com.researchspace.model.views.UserStatistics;
import com.researchspace.model.views.UserView;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import com.researchspace.testutils.TestGroup;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.apache.commons.io.IOUtils;
import org.hibernate.Hibernate;
import org.hibernate.proxy.HibernateProxy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

public class UserDaoTest extends BaseDaoTestCase {

  private @Autowired RoleDao rdao;
  private @Autowired GroupDao grpdao;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  public void testGetUserInvalid() throws Exception {
    assertThrows(DataAccessException.class, () -> userDao.get(1000L));
  }

  @Test
  public void testGetUser() throws Exception {
    User user = userDao.get(-1L);

    assertNotNull(user);
    assertThat(user.getRoles()).hasSize(2); // pi and user
    assertTrue(user.isEnabled());
  }

  @Test
  public void getUsersByUsernamesSkipsUnknownUsernames() {
    assertThat(userDao.getUsersByUsernames(List.of("user1a", "user2b", "noSuchUser")))
        .extracting(User::getUsername)
        .containsExactlyInAnyOrder("user1a", "user2b");
    assertThat(userDao.getUsersByUsernames(List.of())).isEmpty();
  }

  @Test
  public void testGetUserBasicInfoWithRole() throws Exception {

    List<UserRoleView> users = userDao.getUsersBasicInfoWithRoles();
    List<User> userEntities = userDao.getAll();
    // anonymous user excluded from getUsersBasicInfoWithRoles()
    assertEquals(users.size(), userEntities.size() - 1);
    assertEquals(2, actualRoleCountForUser(users, "user1a")); // pi; user + pi role
    assertEquals(1, actualRoleCountForUser(users, "user2b"));
  }

  private int actualRoleCountForUser(List<UserRoleView> users, String username) {
    return users.stream()
        .filter(view -> view.getUsername().equals(username))
        .findFirst()
        .get()
        .getRoles()
        .size();
  }

  @Test
  public void testGetUserPassword() throws Exception {
    User user = userDao.get(-1L);
    String password = userDao.getUserPassword(user.getUsername());
    assertNotNull(password);
    log.debug("password: " + password);
  }

  @Test
  public void testUpdateUser() throws Exception {
    User user = userDao.get(-1L);
    userDao.saveUser(user);
    flush();
    user = userDao.get(-1L);
    // verify that violation occurs when adding new user with same username
    user.setId(null);
    final User duplicate = user;
    assertThrows(DataAccessException.class, () -> userDao.saveUser(duplicate));
  }

  @Test
  public void saveUserOfDetachedUserKeepsCallersVersionInStep() {
    User user = userDao.saveUser(TestFactory.createAnyUser(getRandomAlphabeticString("u")));
    flushDatabaseState();
    sessionFactory.getCurrentSession().evict(user);

    user.setFirstName("changed");
    userDao.saveUser(user);
    assertEquals(versionInDatabase(user.getId()), user.getVersion());

    user.setFirstName("changed again");
    userDao.saveUser(user);
    assertEquals(versionInDatabase(user.getId()), user.getVersion());
  }

  @Test
  public void saveUserOfDetachedUserWithAddedRoleCanBeSavedAgain() {
    User user = detachedUserWithUserRole();
    user.addRole(rdao.getRoleByName(Constants.PI_ROLE));
    userDao.saveUser(user);
    clearSession();

    user.setFirstName("changed later");
    userDao.saveUser(user);
    clearSession();

    assertThat(roleNamesInDatabase(user.getId()))
        .containsExactlyInAnyOrder(Constants.USER_ROLE, Constants.PI_ROLE);
  }

  @Test
  public void saveUserOfDetachedUserCanAddThenRemoveRole() {
    User user = detachedUserWithUserRole();
    Role pi = rdao.getRoleByName(Constants.PI_ROLE);
    user.addRole(pi);
    userDao.saveUser(user);
    clearSession();

    user.removeRole(pi);
    userDao.saveUser(user);
    clearSession();

    assertThat(roleNamesInDatabase(user.getId())).containsExactly(Constants.USER_ROLE);
  }

  @Test
  public void saveUserOfDetachedUserWhoseMembershipWasDeleted() {
    StaleMember stale = detachedMemberOfTwoGroupsWithOneMembershipDeleted();
    User staleMember = stale.user();

    staleMember.setFirstName("changed");
    userDao.saveUser(staleMember);
    clearSession();

    assertEquals("changed", userDao.get(staleMember.getId()).getFirstName());
    assertThat(staleMember.getUserGroups())
        .extracting(ug -> ug.getGroup().getId())
        .containsExactly(stale.keptGroupId());
    clearSession();

    staleMember.setFirstName("changed again");
    userDao.saveUser(staleMember);
    clearSession();

    assertEquals("changed again", userDao.get(staleMember.getId()).getFirstName());
  }

  @Test
  public void saveUserOfDetachedUserWhoseDeletedMembershipIsOnlyInTheSnapshot() {
    StaleMember stale = detachedMemberOfTwoGroupsWithOneMembershipDeleted();
    User staleMember = stale.user();
    staleMember
        .getUserGroups()
        .removeIf(ug -> ug.getGroup().getId().equals(stale.removedGroupId()));

    staleMember.setFirstName("changed");
    userDao.saveUser(staleMember);
    clearSession();

    assertEquals("changed", userDao.get(staleMember.getId()).getFirstName());
  }

  @Test
  public void saveUserOfDetachedUserKeepsMembershipAddedButNotYetSaved() {
    StaleMember stale = detachedMemberOfTwoGroupsWithOneMembershipDeleted();
    User staleMember = stale.user();
    User otherPi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    Group joined = createGroup(getRandomAlphabeticString("g"), otherPi);
    joined.addMember(staleMember, RoleInGroup.DEFAULT);

    userDao.saveUser(staleMember);

    assertThat(staleMember.getUserGroups())
        .extracting(ug -> ug.getGroup().getId())
        .containsExactlyInAnyOrder(stale.keptGroupId(), joined.getId());
  }

  private record StaleMember(User user, Long removedGroupId, Long keptGroupId) {}

  private StaleMember detachedMemberOfTwoGroupsWithOneMembershipDeleted() {
    User pi = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User member = createAndSaveUserIfNotExists(getRandomAlphabeticString("m"));
    Long removedGroupId = groupWithMember(pi, member).getId();
    Long keptGroupId = groupWithMember(pi, member).getId();
    clearSession();
    User staleMember = userDao.get(member.getId());
    sessionFactory.getCurrentSession().evict(staleMember);
    sessionFactory
        .getCurrentSession()
        .createMutationQuery(
            "delete from UserGroup ug where ug.user.id = :userId and ug.group.id = :groupId")
        .setParameter("userId", member.getId())
        .setParameter("groupId", removedGroupId)
        .executeUpdate();
    clearSession();
    return new StaleMember(staleMember, removedGroupId, keptGroupId);
  }

  private Group groupWithMember(User pi, User member) {
    Group group = createGroup(getRandomAlphabeticString("g"), pi);
    group.addMember(pi, RoleInGroup.PI);
    group.addMember(member, RoleInGroup.DEFAULT);
    return grpdao.save(group);
  }

  @Test
  public void saveUserOfDetachedProxy() {
    Long id = detachedUserWithUserRole().getId();
    User proxy = sessionFactory.getCurrentSession().getReference(User.class, id);
    assertInstanceOf(HibernateProxy.class, proxy);
    Hibernate.initialize(proxy);
    sessionFactory.getCurrentSession().evict(proxy);

    proxy.setFirstName("changed");
    userDao.saveUser(proxy);
    clearSession();

    assertEquals("changed", userDao.get(id).getFirstName());
  }

  @Test
  public void saveUserOfDetachedProxyThatWasNeverLoaded() {
    Long id = detachedUserWithUserRole().getId();
    User proxy = sessionFactory.getCurrentSession().getReference(User.class, id);
    sessionFactory.getCurrentSession().evict(proxy);
    assertFalse(Hibernate.isInitialized(proxy));

    assertEquals(id, userDao.saveUser(proxy).getId());
  }

  private User detachedUserWithUserRole() {
    User user = TestFactory.createAnyUser(getRandomAlphabeticString("u"));
    user.addRole(rdao.getRoleByName(Constants.USER_ROLE));
    Long id = userDao.saveUser(user).getId();
    clearSession();
    user = userDao.get(id);
    sessionFactory.getCurrentSession().evict(user);
    return user;
  }

  private void clearSession() {
    flushDatabaseState();
    sessionFactory.getCurrentSession().clear();
  }

  private List<String> roleNamesInDatabase(Long userId) {
    return sessionFactory
        .getCurrentSession()
        .createQuery("select r.name from User u join u.roles r where u.id = :id", String.class)
        .setParameter("id", userId)
        .list();
  }

  @Test
  public void saveUserOfNewUserReturnsSameObject() {
    User user = TestFactory.createAnyUser(getRandomAlphabeticString("u"));
    User saved = userDao.saveUser(user);
    assertSame(user, saved);
    assertNotNull(saved.getId());
  }

  @Test
  public void saveUserOfTrackedUserReturnsSameObject() {
    User user = userDao.get(-1L);
    user.setFirstName("changed");
    assertSame(user, userDao.saveUser(user));
  }

  private Integer versionInDatabase(Long userId) {
    return sessionFactory
        .getCurrentSession()
        .createQuery("select u.version from User u where u.id = :id", Integer.class)
        .setParameter("id", userId)
        .getSingleResult();
  }

  @Test
  public void testAddUserRole() throws Exception {
    User user = userDao.get(-1L);
    final int INITIAL_ROLE_COUNT = user.getRoles().size();

    Role role = rdao.getRoleByName(Constants.ADMIN_ROLE);
    user.addRole(role);
    userDao.saveUser(user);
    flush();

    user = userDao.get(-1L);
    assertThat(user.getRoles()).hasSize(INITIAL_ROLE_COUNT + 1);

    // add the same role twice - should result in no additional role
    user.addRole(role);
    userDao.saveUser(user);
    flush();

    user = userDao.get(-1L);
    assertThat(user.getRoles()).as("more than 2 roles").hasSize(INITIAL_ROLE_COUNT + 1);

    user.getRoles().remove(role);
    userDao.saveUser(user);
    flush();

    user = userDao.get(-1L);
    assertThat(user.getRoles()).hasSize(INITIAL_ROLE_COUNT);
  }

  @Test
  public void testAddAndRemoveUser() throws Exception {
    flush();
    User user = TestFactory.createAnyUser("testuser");
    Role role = rdao.getRoleByName(Constants.USER_ROLE);
    assertNotNull(role.getId());
    user.addRole(role);
    user = userDao.saveUser(user);
    assertNotNull(user.getId());
    user = userDao.get(user.getId());
    userDao.remove(user.getId());
    flush();
    final Long removedId = user.getId();
    assertThrows(DataAccessException.class, () -> userDao.get(removedId));
  }

  @Test
  public void testPreferences() {
    User user = userDao.get(-1L);
    assertThat(user.getUserPreferences()).isEmpty();
    UserPreference up =
        new UserPreference(Preference.NOTIFICATION_DOCUMENT_EDITED_PREF, user, "true");
    user.setPreference(up);
    userDao.save(user);

    User u2 = userDao.get(-1L);
    assertThat(u2.getUserPreferences()).hasSize(1);
    assertThat(u2.getUserPreferences().iterator().next().getValue())
        .isEqualToIgnoringCase(Boolean.TRUE.toString());

    // alter prefs
    up.setValue("false");
    userDao.save(u2);
    User u3 = userDao.get(-1L);
    assertThat(u3.getUserPreferences()).hasSize(1);
    assertThat(u3.getUserPreferences().iterator().next().getValue())
        .isEqualToIgnoringCase(Boolean.FALSE.toString());
  }

  @Test
  public void testUserExists() throws Exception {
    boolean b = userDao.exists(-1L);
    assertTrue(b);
  }

  @Test
  public void testUserNotExists() throws Exception {
    boolean b = userDao.exists(111L);
    assertFalse(b);
  }

  @Test
  public void testGetAllUsers() {
    int enabledB4 = userDao.getUsers().size();
    User pi1 = TestFactory.createAnyUser("pi1");
    // not retrieved
    pi1.setEnabled(true);
    userDao.save(pi1);
    assertThat(userDao.getUsers()).hasSize(enabledB4 + 1);
    // now is retrieved
    pi1.setEnabled(false);

    userDao.save(pi1);
    assertThat(userDao.getUsers()).hasSize(enabledB4);
  }

  @Test
  public void testGetPis() {
    // test depends on other tests for a clean set up, this addition allows the test to pass
    // standalone
    Set<User> pisAndAdminsPriorToTest = userDao.getAllGroupPis(null);
    User pi1 = createAndSaveUserIfNotExists("uniquePI", Constants.PI_ROLE);
    User u1 = createAndSaveUserIfNotExists("u1");
    User pi2 = createAndSaveUserIfNotExists("pi2", Constants.PI_ROLE);
    User u2 = createAndSaveUserIfNotExists("u2");
    // create 2 groups each with a pi and a user
    Group g1 = createGroup("g1", pi1);

    g1.addMember(pi1, RoleInGroup.PI);
    g1.addMember(u1, RoleInGroup.DEFAULT);
    Group g2 = createGroup("g2", pi2);
    g2.addMember(pi2, RoleInGroup.PI);
    g2.addMember(u2, RoleInGroup.RS_LAB_ADMIN);
    grpdao.save(g1);
    grpdao.save(g2);

    Set<User> pisAndAdmins = userDao.getAllGroupPis(null);
    assertThat(pisAndAdmins).hasSize(pisAndAdminsPriorToTest.size() + 2);
    assertThat(pisAndAdmins).contains(pi2);
    assertThat(pisAndAdmins).contains(pi1);
    assertThat(pisAndAdmins).doesNotContain(u2);

    Set<User> matchingPisAndAdmins = userDao.getAllGroupPis("uniquePI");
    assertThat(matchingPisAndAdmins).hasSize(1);
    assertThat(matchingPisAndAdmins).contains(pi1);
  }

  @Test
  public void testDBPaginatedSearch() throws Exception {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setResultsPerPage(5); //
    pgCrit.setSortOrder(SortOrder.DESC);
    pgCrit.setOrderBy("lastName");
    ISearchResults<User> results = userDao.searchUsers(pgCrit);
    // anonymous user excluded from search
    assertEquals(userDao.getAll().size() - 1, results.getTotalHits().intValue());
    // assumes we get more users than can be paginated
    assertThat(results.getResults()).hasSize(pgCrit.getResultsPerPage().intValue());

    pgCrit.setResultsPerPage(50000); // make sure we get all users so we get genuine first and
    // last by sort order
    ISearchResults<User> results3 = userDao.searchUsers(pgCrit);
    User first = results3.getResults().get(0);

    User last = getLastUserInResultList(pgCrit, results3);
    // swap sort order, check order is done in search
    pgCrit.setSortOrder(SortOrder.ASC);
    ISearchResults<User> results2 = userDao.searchUsers(pgCrit);
    assertEquals(last, results2.getResults().get(0));
    assertEquals(first, getLastUserInResultList(pgCrit, results2));
  }

  @Test
  public void testApplyOrderTiebreaksByFirstNameThenUsername() {
    // Unique surname per run isolates these three users from the rest of the DB.
    String sharedSurname = getRandomAlphabeticString("RSDEV1096");

    // aliceLow and aliceHigh collide on both lastName and firstName — only the
    // tertiary (username) sort can order them deterministically.
    User aliceLow = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzaaa"));
    aliceLow.setFirstName("Alice");
    aliceLow.setLastName(sharedSurname);
    userDao.save(aliceLow);

    User aliceHigh = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzzzz"));
    aliceHigh.setFirstName("Alice");
    aliceHigh.setLastName(sharedSurname);
    userDao.save(aliceHigh);

    // bob shares only the lastName — the secondary (firstName) sort places him
    // relative to the Alices.
    User bob = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzbob"));
    bob.setFirstName("Bob");
    bob.setLastName(sharedSurname);
    userDao.save(bob);
    flush();

    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy("lastName");
    UserSearchCriteria criteria = new UserSearchCriteria();
    criteria.setAllFields(sharedSurname);
    pgCrit.setSearchCriteria(criteria);

    pgCrit.setSortOrder(SortOrder.ASC);
    List<User> asc = userDao.searchUsers(pgCrit).getResults();
    assertEquals(Arrays.asList(aliceLow, aliceHigh, bob), asc);

    pgCrit.setSortOrder(SortOrder.DESC);
    List<User> desc = userDao.searchUsers(pgCrit).getResults();
    assertEquals(Arrays.asList(bob, aliceHigh, aliceLow), desc);
  }

  @Test
  public void usageSortKeysAreNotAcceptedByUserColumnListings() {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setOrderBy("fileUsage");
    assertThrows(UnknownSortKeyException.class, () -> userDao.searchUsers(pgCrit));

    pgCrit.setOrderBy("recordCount");
    assertThrows(UnknownSortKeyException.class, () -> userDao.searchUsers(pgCrit));
  }

  @Test
  public void testSaveRetrieveUserPasswordToken() throws Exception {
    TokenBasedVerification upc =
        new TokenBasedVerification("a@b.com", null, TokenBasedVerificationType.PASSWORD_CHANGE);
    upc = userDao.saveTokenBasedVerification(upc);
    assertNotNull(upc.getId());
    TokenBasedVerification retrieved = userDao.getByToken(upc.getToken());
    assertNotNull(retrieved);
    assertEquals(retrieved, upc);
    assertNull(userDao.getByToken("anytoken"));
  }

  /**
   * Two concurrent claims cannot be shown in one test transaction; the conditional update itself is
   * what lets exactly one of them match the row.
   */
  @Test
  public void tokenCanBeClaimedOnlyOnce() {
    TokenBasedVerification upc =
        userDao.saveTokenBasedVerification(
            new TokenBasedVerification(
                "a@b.com", null, TokenBasedVerificationType.PASSWORD_CHANGE));
    flushDatabaseState();

    assertEquals(1, userDao.claimTokenBasedVerification(upc.getToken()));
    assertEquals(0, userDao.claimTokenBasedVerification(upc.getToken()));
    sessionFactory.getCurrentSession().clear();
    assertTrue(userDao.getByToken(upc.getToken()).isResetCompleted());
  }

  @Test
  public void testGetSaveProfile() throws IOException {
    User pi1 = TestFactory.createAnyUser("pi1");
    userDao.saveUser(pi1);
    UserProfile profile = userDao.getUserProfileByUser(pi1);
    assertNull(profile); // not set yet

    UserProfile defaultProfile = new UserProfile(pi1);
    defaultProfile = userDao.saveUserProfile(defaultProfile);
    assertNotNull(defaultProfile.getId());

    byte[] image = getAnyImageByteArray();
    ImageBlob blob = new ImageBlob(image);
    defaultProfile.setProfilePicture(blob);
    defaultProfile = userDao.saveUserProfile(defaultProfile);
    assertNotNull(defaultProfile.getProfilePicture());

    assertEquals(defaultProfile, userDao.getUserProfileById(defaultProfile.getId()));
    final long UNKNOWNID = -1234;
    assertNull(userDao.getUserProfileById(UNKNOWNID));
  }

  /**
   * Gets an image byte array
   *
   * @return
   * @throws IOException
   */
  protected byte[] getAnyImageByteArray() throws IOException {
    return IOUtils.toByteArray(
        RSpaceTestUtils.getInputStreamOnFromTestResourcesFolder("tester.png"));
  }

  /**
   * Gets total count of users with the specified role
   *
   * @param role
   * @return
   */
  private int getNumUsersInRole(Role role) {
    return userDao
        .listUsersByRole(role, PaginationCriteria.createDefaultForClass(User.class))
        .getTotalHits()
        .intValue();
  }

  @Test
  public void testListUsersByRole() {
    int B4count_admins = getNumUsersInRole(Role.ADMIN_ROLE);
    int B4count_users = getNumUsersInRole(Role.USER_ROLE);
    createAndSaveAdminUser();
    assertEquals(B4count_admins + 1, getNumUsersInRole(Role.ADMIN_ROLE));
    // Add another user in default role
    createAndSaveUserIfNotExists("useralpr");
    // Admin count is unaffected
    assertEquals(B4count_admins + 1, getNumUsersInRole(Role.ADMIN_ROLE));
    // User count is incremented
    assertEquals(B4count_users + 1, getNumUsersInRole(Role.USER_ROLE));
  }

  @Test
  public void testListAvailableAdmins() {
    int B4count_admins = userDao.getAvailableAdminsForCommunity().size();
    User newAdmin = createAndSaveAdminUser();

    List<User> availableAdmins = userDao.getAvailableAdminsForCommunity();
    assertThat(availableAdmins).hasSize(B4count_admins + 1);
    assertThat(availableAdmins).contains(newAdmin);
    // now disable admin account, should not be retrieved
    newAdmin.setEnabled(false);
    userDao.save(newAdmin);
    assertEquals(B4count_admins, getAvailableAdminCount());

    // now lock admin account, should not be retrieved
    newAdmin.setEnabled(true);
    newAdmin.setAccountLocked(true);
    userDao.save(newAdmin);
    assertEquals(B4count_admins, getAvailableAdminCount());

    // now unlock user
    newAdmin.setAccountLocked(false);
    userDao.save(newAdmin);

    // now add admin to a community
    createAndSaveCommunity(newAdmin, "commid1");
    // admins
    List<User> availableAdminsAfter = userDao.getAvailableAdminsForCommunity();
    assertEquals(B4count_admins, getAvailableAdminCount());
    assertThat(availableAdminsAfter).doesNotContain(newAdmin);
  }

  int getAvailableAdminCount() {
    List<User> availableAdmins = userDao.getAvailableAdminsForCommunity();
    return availableAdmins.size();
  }

  private User getLastUserInResultList(
      PaginationCriteria<User> pgCrit, ISearchResults<User> results) {
    return results.getResults().get(results.getHits() - 1);
  }

  @Test
  public void testListUsersByCommunity() {
    TestGroup tg = createTestGroup(3);
    TestGroup tg2 = createTestGroup(4);

    User pi = createAndSaveAPi();
    User u2 = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, u2);
    Group g1 = createGroup("g1", pi);
    addUsersToGroup(pi, g1, u2);
    User admin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(admin, getRandomAlphabeticString("newCommunity"));
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), admin);
    communityMgr.addGroupToCommunity(tg.getGroup().getId(), comm.getId(), admin);
    communityMgr.addGroupToCommunity(tg2.getGroup().getId(), comm.getId(), admin);

    User outsidePI = createAndSaveAPi();
    initialiseContentWithEmptyContent(outsidePI);
    assertFalse(userDao.isUserInAdminsCommunity(outsidePI.getUsername(), comm.getId()));

    Group otherGrp = createGroup("other", outsidePI);
    addUsersToGroup(outsidePI, otherGrp);

    RSpaceTestUtils.logout();
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setResultsPerPage(20);
    ISearchResults<User> results = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    final int EXPECTED_HITS = 11;
    assertEquals(EXPECTED_HITS, results.getTotalHits().longValue());
    assertThat(results.getResults()).hasSize(EXPECTED_HITS);
    // no duplicates
    assertThat(new HashSet<>(results.getResults())).hasSize(EXPECTED_HITS);
    assertThat(results.getResults()).contains(pi);
    assertThat(results.getResults()).contains(tg.getPi());
    assertThat(results.getResults()).contains(tg2.getPi());
    assertThat(results.getResults()).contains(u2);

    assertTrue(userDao.isUserInAdminsCommunity(pi.getUsername(), comm.getId()));

    assertThat(userDao.getUserIdsInAdminsCommunity(admin)).hasSize(EXPECTED_HITS);

    UserSearchCriteria sc = new UserSearchCriteria();
    sc.setAllFields(tg.getUserByPrefix("u1").getUsername());
    pgCrit.setSearchCriteria(sc);
    ISearchResults<User> filtered = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    assertEquals(1, filtered.getTotalHits().intValue());
    assertThat(filtered.getResults()).hasSize(1);

    sc.setAllFields(tg.getUserByPrefix("u1").getUsername().substring(1, 7));
    ISearchResults<User> filtered2 = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    assertEquals(1, filtered2.getTotalHits().intValue());
    assertThat(filtered2.getResults()).hasSize(1);

    // test ordering
    pgCrit.setSortOrder(SortOrder.DESC);
    pgCrit.setOrderBy("email");
    pgCrit.setSearchCriteria(null);
    ISearchResults<User> orderedByEmailDesc = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    List<String> emails =
        orderedByEmailDesc.getResults().stream().map(User::getEmail).collect(Collectors.toList());
    assertStringsInDescendingOrder(emails);
    pgCrit.setSortOrder(SortOrder.ASC);
    ISearchResults<User> orderedByEmailAsc = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    List<String> emailsAsc =
        orderedByEmailAsc.getResults().stream().map(User::getEmail).collect(Collectors.toList());
    assertStringsInAscendingOrder(emailsAsc);
  }

  @Test
  public void listUsersInCommunityBindsSearchTermAsParameter() {
    User pi = createAndSaveAPi();
    User quotedName = createAndSaveRandomUser();
    quotedName.setLastName("O'Brien");
    quotedName = userDao.save(quotedName);
    User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, quotedName, other);
    Group g1 = createGroup("g1", pi);
    addUsersToGroup(pi, g1, quotedName, other);
    User admin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(admin, getRandomAlphabeticString("newCommunity"));
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(g1.getId(), comm.getId(), admin);
    RSpaceTestUtils.logout();

    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    UserSearchCriteria sc = new UserSearchCriteria();
    sc.setWithoutBackdoorSysadmins(true);
    pgCrit.setSearchCriteria(sc);

    // a quote in the term is matched as text, case-insensitively, not parsed as HQL
    sc.setAllFields("o'bri");
    ISearchResults<User> byQuotedName = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    assertEquals(1, byQuotedName.getTotalHits().intValue());
    assertEquals(1, byQuotedName.getResults().size());
    assertTrue(byQuotedName.getResults().contains(quotedName));

    // an injection payload matches nothing rather than widening the query
    sc.setAllFields("' or '1'='1");
    ISearchResults<User> byPayload = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    assertEquals(0, byPayload.getTotalHits().intValue());
    assertTrue(byPayload.getResults().isEmpty());
  }

  void assertStringsInDescendingOrder(List<String> strings) {
    for (int i = 0; i < strings.size() - 1; i++) {
      assertFalse(strings.get(i).toLowerCase().compareTo(strings.get(i + 1).toLowerCase()) < 0);
    }
  }

  void assertStringsInAscendingOrder(List<String> strings) {
    for (int i = 0; i < strings.size() - 1; i++) {
      assertFalse(strings.get(i).toLowerCase().compareTo(strings.get(i + 1).toLowerCase()) > 0);
    }
  }

  @Test
  public void testGetUserStatistics() throws IllegalAddChildOperation {
    final int ANY_TIME_RANGE = 7;
    UserStatistics b4Stats = userDao.getUserStats(ANY_TIME_RANGE);

    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzuser12345"));
    UserStatistics afterCreationStats = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalUsers() + 1, afterCreationStats.getTotalUsers());
    assertEquals(b4Stats.getTotalEnabledUsers() + 1, afterCreationStats.getTotalEnabledUsers());
    assertEquals(b4Stats.getTotalLockedUsers(), afterCreationStats.getTotalLockedUsers());

    // set user 'active'
    user.setLastLogin(new Date());
    userDao.save(user);
    UserStatistics afterLoginStats = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalActiveUsers() + 1, afterLoginStats.getTotalActiveUsers());

    // disable user, check counts
    user.setEnabled(false);
    userDao.save(user);
    UserStatistics afterDisableStats = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalEnabledUsers(), afterDisableStats.getTotalEnabledUsers());
    assertEquals(b4Stats.getTotalUsers() + 1, afterDisableStats.getTotalUsers());

    // reenable user, check counts
    user.setEnabled(true);
    userDao.save(user);
    UserStatistics afterReenableStats = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalEnabledUsers() + 1, afterReenableStats.getTotalEnabledUsers());
    assertEquals(b4Stats.getTotalUsers() + 1, afterReenableStats.getTotalUsers());

    // check admin users
    createAndSaveUserIfNotExists("sysadminXX", Constants.SYSADMIN_ROLE);
    UserStatistics stats = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalEnabledSysAdmins() + 1, stats.getTotalEnabledSysAdmins());

    User rspaceAdmin = createAndSaveUserIfNotExists("adminXX", Constants.ADMIN_ROLE);
    UserStatistics stats2 = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalEnabledRSpaceAdmins() + 1, stats2.getTotalEnabledRSpaceAdmins());
    // disable am
    rspaceAdmin.setEnabled(false);
    userDao.save(user);
    stats2 = userDao.getUserStats(ANY_TIME_RANGE);
    assertEquals(b4Stats.getTotalEnabledRSpaceAdmins(), stats2.getTotalEnabledRSpaceAdmins());
  }

  @Test
  public void testSearchUsersByTerm() throws IllegalAddChildOperation {

    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzuser"));
    user.setFirstName(getRandomAlphabeticString("ooooaaaggg"));
    user.setLastName(getRandomAlphabeticString("ooooaaaggg"));
    user.setEmail(getRandomAlphabeticString("ooooaaaggg") + "@rspace.com");
    // check user can be identified
    List<User> foundByFirstName = userDao.searchUsers(user.getFirstName().substring(1, 16));
    assertThat(foundByFirstName).hasSize(1);
    assertEquals(user, foundByFirstName.get(0));
    List<User> foundByLastName = userDao.searchUsers(user.getLastName().substring(1, 16));
    assertThat(foundByLastName).hasSize(1);
    assertEquals(user, foundByLastName.get(0));
    List<User> foundByEmail = userDao.searchUsers(user.getEmail().substring(1, 16));
    assertThat(foundByEmail).hasSize(1);
    assertEquals(user, foundByEmail.get(0));
    List<User> foundByUsername = userDao.searchUsers(user.getUsername().substring(1, 12));
    assertThat(foundByUsername).hasSize(1);
    assertEquals(user, foundByUsername.get(0));
  }

  @Test
  public void testSearchUsers() throws IllegalAddChildOperation {
    // create 6 users
    List<User> created = new ArrayList<User>();
    for (int i = 0; i < 6; i++) {
      User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzuser" + i));
      user.setLastName(i + "");
      userDao.save(user);
      created.add(user);
    }
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    UserSearchCriteria userSearchCriteria = new UserSearchCriteria();

    pgCrit.setResultsPerPage(5); // should get 2 pages
    pgCrit.setOrderBy("username");
    pgCrit.setSortOrder(SortOrder.ASC);

    userSearchCriteria.setOnlyEnabled(true);
    pgCrit.setSearchCriteria(userSearchCriteria);

    ISearchResults<User> res1 = userDao.searchUsers(pgCrit);
    assertEquals(5, res1.getHitsPerPage());
    assertThat(res1.getResults()).hasSize(5);
    long totalCount = res1.getTotalHits();
    assertEquals("admin", res1.getResults().get(0).getUsername());

    // test account locked filter, now using enabled attribute instead of locked
    created.get(0).setEnabled(false);
    userDao.save(created.get(0));

    // get onlyEnabled users
    userSearchCriteria.setOnlyEnabled(true);
    pgCrit.setSearchCriteria(userSearchCriteria);
    assertEquals(totalCount - 1, userDao.searchUsers(pgCrit).getTotalHits().intValue());

    userSearchCriteria.setOnlyEnabled(false);
    pgCrit.setSearchCriteria(userSearchCriteria);
    assertEquals(totalCount, userDao.searchUsers(pgCrit).getTotalHits().intValue());

    // test filter
    userSearchCriteria.setAllFields("sysadm");
    userSearchCriteria.setOnlyEnabled(true);
    pgCrit.setSearchCriteria(userSearchCriteria);

    assertEquals(SYS_ADMIN_UNAME, userDao.searchUsers(pgCrit).getResults().get(0).getUsername());

    pgCrit.setOrderBy("lastName");
    pgCrit.setSortOrder(SortOrder.DESC);
    userSearchCriteria.setAllFields(null);
    userSearchCriteria.setOnlyEnabled(true);
    pgCrit.setSearchCriteria(userSearchCriteria);

    // make sure there are no duplicates
    assertThat(userDao.searchUsers(pgCrit).getResults()).hasSize(5);

    // check no results handled gracefully
    userSearchCriteria.setAllFields("xxxxxxx");
    pgCrit.setSearchCriteria(userSearchCriteria);
    assertThat(userDao.searchUsers(pgCrit).getResults()).isEmpty();

    // filter by temp users - none yet
    userSearchCriteria = new UserSearchCriteria();
    userSearchCriteria.setTempAccountsOnly(true);
    pgCrit.setSearchCriteria(userSearchCriteria);
    assertThat(userDao.searchUsers(pgCrit).getResults()).isEmpty();
    createAndSaveTmpUserIfNotExists("tmp");
    assertThat(userDao.searchUsers(pgCrit).getResults()).hasSize(1);

    pgCrit.setSearchCriteria(null);
    flush();
    long totalUsers = userDao.searchUsers(pgCrit).getTotalHits();
    userSearchCriteria = new UserSearchCriteria();
    userSearchCriteria.setCreationDateEarlierThan(LocalDate.now().plusDays(10));
    pgCrit.setSearchCriteria(userSearchCriteria);

    assertTrue(userDao.searchUsers(pgCrit).getTotalHits() > 0);
    userSearchCriteria.setCreationDateEarlierThan(LocalDate.now().minusYears(20));
    assertEquals(0, userDao.searchUsers(pgCrit).getTotalHits().intValue());
  }

  @Test
  public void testSearchUsersByTags() throws IllegalAddChildOperation {
    // create 3 users
    List<User> created = new ArrayList<User>();
    for (int i = 0; i < 3; i++) {
      User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("zzuser" + i));
      user.setTagsList(List.of("zzTestTag", "zzTestUserTag" + i));
      userDao.save(user);
      created.add(user);
    }
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setResultsPerPage(5); // should get 2 pages
    pgCrit.setOrderBy("username");
    pgCrit.setSortOrder(SortOrder.ASC);

    UserSearchCriteria userSearchCriteria = new UserSearchCriteria();
    pgCrit.setSearchCriteria(userSearchCriteria);
    userSearchCriteria.setTags(new String[] {"zzTestTag"});

    // by common tag
    ISearchResults<User> res1 = userDao.searchUsers(pgCrit);
    assertEquals(3, res1.getTotalHits().intValue());

    userSearchCriteria.setTags(new String[] {"zzTestTag", "zzTestUserTag2"});
    pgCrit.setSearchCriteria(userSearchCriteria);

    // by two tags
    ISearchResults<User> res2 = userDao.searchUsers(pgCrit);
    assertEquals(1, res2.getTotalHits().intValue());
  }

  @Test
  public void testGetViewableUserList() {
    final int n3 = 3;
    User pi = createAndSaveUserIfNotExists("pi1", Constants.PI_ROLE);
    User u1 = createAndSaveUserIfNotExists("u1");
    User u2 = createAndSaveUserIfNotExists("u2");

    Group g1 = createGroup("g1", pi);
    g1.addMember(pi, RoleInGroup.PI);
    g1.addMember(u1, RoleInGroup.DEFAULT);
    g1.addMember(u2, RoleInGroup.DEFAULT);
    grpdao.save(g1);
    List<User> userList = userDao.getViewableUsersByRole(pi);
    assertThat(userList).hasSize(n3);
    List<User> ownerList = userDao.getViewableSharedRecordOwners(pi);
    assertThat(ownerList).isEmpty();

    User admin = createAndSaveAdminUser();
    initialiseContentWithEmptyContent(admin);
    logoutAndLoginAs(admin);
    assertThat(userDao.getViewableUsersByRole(admin)).hasSize(1);
  }

  @Test
  public void testGetUsernameByToken() {
    User user = createAndSaveRandomUser();
    TokenBasedVerification upc =
        new TokenBasedVerification(
            user.getEmail(), null, TokenBasedVerificationType.PASSWORD_CHANGE);
    upc = userDao.saveTokenBasedVerification(upc);
    assertThat(userDao.getUsernameByToken(upc.getToken())).contains(user.getUsername());
  }

  @Test
  public void testGetUsersView() {
    List<UserView> userView = userDao.getAllUsersView();
    assertTrue(userView.size() > 0);
  }

  @Test
  public void getUserViewByUsername() {
    User user = createAndSaveRandomUser();
    UserView userView = userDao.getUserViewByUsername(user.getUsername());
    assertEquals(user.getEmail(), userView.getEmail());
  }

  @Test
  void usernameLockKeyIsEqualForSpellingsTheUsernameCollationTreatsAsEqual() {
    assertEquals(userDao.usernameLockKey("jose"), userDao.usernameLockKey("José"));
    assertEquals(userDao.usernameLockKey("jose"), userDao.usernameLockKey("JOSE "));
    assertEquals(userDao.usernameLockKey("strasse"), userDao.usernameLockKey("Straße"));
    assertNotEquals(userDao.usernameLockKey("alice"), userDao.usernameLockKey("alicf"));
    assertEquals("", userDao.usernameLockKey("  "));
    assertEquals("", userDao.usernameLockKey(null));
  }

  @Test
  void usernameCollationIsTheOneUsernameLockKeyHardcodes() {
    Object collation =
        sessionFactory
            .getCurrentSession()
            .createNativeQuery(
                "select collation_name from information_schema.columns where table_schema ="
                    + " database() and table_name = 'User' and column_name = 'username'")
            .uniqueResult();
    assertEquals(
        "utf8mb4_unicode_ci",
        collation,
        "usernameLockKey hardcodes this collation; change both together");
  }

  // run-as autocomplete scopes (RSDEV-2087)

  private static final int AUTOCOMPLETE_LIMIT = 11;

  /**
   * {@code count} users whose last names are {@code key} plus a, b, c..., saved in reverse name
   * order; every fourth one from b is disabled. Returned in ascending last name order.
   */
  private List<User> usersNamed(String key, int count) {
    List<User> users = new ArrayList<>();
    for (int i = count - 1; i >= 0; i--) {
      User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("rau"));
      user.setFirstName("first");
      user.setLastName(key + (char) ('a' + i));
      user.setEnabled(i % 4 != 1);
      users.add(0, userDao.save(user));
    }
    return users;
  }

  private static List<String> usernames(List<User> users) {
    return users.stream().map(User::getUsername).collect(Collectors.toList());
  }

  private static List<String> infoUsernames(List<UserBasicInfo> infos) {
    return infos.stream().map(UserBasicInfo::getUsername).collect(Collectors.toList());
  }

  private Group labGroup(User pi, List<User> members) {
    Group group = createGroup(getRandomAlphabeticString("rag"), pi);
    group.addMember(pi, RoleInGroup.PI);
    members.forEach(member -> group.addMember(member, RoleInGroup.DEFAULT));
    return grpdao.save(group);
  }

  /** A community of two lab groups: {@code members}, and one of them again in the second group. */
  private Community communityOf(List<User> members) {
    User admin = createAndSaveAdminUser();
    Group first = labGroup(createAndSaveAPi(), members);
    Group second = labGroup(createAndSaveAPi(), List.of(members.get(0)));
    Community community = createAndSaveCommunity(admin, getRandomAlphabeticString("rac"));
    logoutAndLoginAs(admin);
    communityMgr.addGroupToCommunity(first.getId(), community.getId(), admin);
    communityMgr.addGroupToCommunity(second.getId(), community.getId(), admin);
    flushDatabaseState();
    return community;
  }

  @Test
  public void searchUserInfoInScopeAllAnyStatusIncludesDisabledAndAnonymous() {
    String key = getRandomName(10).toLowerCase();
    List<User> users = usersNamed(key, 13);
    flushDatabaseState();

    List<UserBasicInfo> page =
        userDao.searchUserInfoInScope(UserSearchScope.allAnyStatus(), key, AUTOCOMPLETE_LIMIT);
    assertEquals(usernames(users.subList(0, AUTOCOMPLETE_LIMIT)), infoUsernames(page));
    assertFalse(users.get(1).isEnabled());

    List<UserBasicInfo> everyone =
        userDao.searchUserInfoInScope(UserSearchScope.allAnyStatus(), null, Integer.MAX_VALUE);
    assertThat(infoUsernames(everyone))
        .contains(RecordGroupSharing.ANONYMOUS_USER)
        .containsAll(usernames(users))
        .doesNotHaveDuplicates();
  }

  @Test
  public void searchUserInfoInScopeCommunityAnyStatus() {
    String key = getRandomName(10).toLowerCase();
    List<User> members = usersNamed(key, 13);
    // sorts before every member, but is in a group outside the community
    User outsider = createAndSaveUserIfNotExists(getRandomAlphabeticString("rao"));
    outsider.setLastName(key + "0");
    labGroup(createAndSaveAPi(), List.of(userDao.save(outsider)));
    Community community = communityOf(members);

    UserSearchScope scope = UserSearchScope.communityAnyStatus(community.getId());
    assertEquals(
        usernames(members.subList(0, AUTOCOMPLETE_LIMIT)),
        infoUsernames(userDao.searchUserInfoInScope(scope, key, AUTOCOMPLETE_LIMIT)));
    // members.get(0) is in both groups and appears once; disabled members are kept
    assertEquals(
        usernames(members),
        infoUsernames(userDao.searchUserInfoInScope(scope, key, Integer.MAX_VALUE)));
  }

  @Test
  public void emptyTermInBothNewScopesReturnsFirstPageIncludingDisabled() {
    String key = getRandomName(10).toLowerCase();
    List<User> members = usersNamed(key, 13);
    UserSearchScope community = UserSearchScope.communityAnyStatus(communityOf(members).getId());
    UserSearchScope all = UserSearchScope.allAnyStatus();
    List<UserBasicInfo> everyone = userDao.searchUserInfoInScope(all, null, Integer.MAX_VALUE);
    List<String> communityMembers =
        infoUsernames(userDao.searchUserInfoInScope(community, null, Integer.MAX_VALUE));
    assertThat(communityMembers).containsAll(usernames(members)).doesNotHaveDuplicates();

    for (String term : Arrays.asList(null, "")) {
      assertEquals(
          infoUsernames(everyone.subList(0, AUTOCOMPLETE_LIMIT)),
          infoUsernames(userDao.searchUserInfoInScope(all, term, AUTOCOMPLETE_LIMIT)));
      List<UserBasicInfo> communityPage =
          userDao.searchUserInfoInScope(community, term, AUTOCOMPLETE_LIMIT);
      assertEquals(communityMembers.subList(0, AUTOCOMPLETE_LIMIT), infoUsernames(communityPage));
      assertThat(infoUsernames(communityPage)).contains(members.get(1).getUsername());
    }
  }
}
