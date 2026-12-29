package com.researchspace.service.impl;

import static java.lang.String.format;

import com.researchspace.CacheNames;
import com.researchspace.Constants;
import com.researchspace.analytics.service.AnalyticsManager;
import com.researchspace.auth.password.RSpacePasswordEncoder;
import com.researchspace.booking.service.BookingCalendarRevocationCoordinator;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.dao.CommunityDao;
import com.researchspace.dao.RoleDao;
import com.researchspace.dao.UserAccountEventDao;
import com.researchspace.dao.UserDao;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.Role;
import com.researchspace.model.TokenBasedVerification;
import com.researchspace.model.TokenBasedVerificationType;
import com.researchspace.model.User;
import com.researchspace.model.UserPreference;
import com.researchspace.model.collection.FilterExpression;
import com.researchspace.model.collection.Operator;
import com.researchspace.model.collection.ResourcePage;
import com.researchspace.model.collection.ResourceRequest;
import com.researchspace.model.dto.UserBasicInfo;
import com.researchspace.model.dtos.UserRoleView;
import com.researchspace.model.events.UserAccountEvent;
import com.researchspace.model.field.LocalizedIllegalArgumentException;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.SecurityLogger;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.IActiveUserStrategy;
import com.researchspace.model.views.UserView;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.IVerificationPasswordValidator;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserExistsException;
import com.researchspace.service.UserManager;
import com.researchspace.session.SessionAttributeUtils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.session.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Implementation of UserManager interface. */
@Service("userManager")
public class UserManagerImpl extends GenericManagerImpl<User, Long> implements UserManager {

  private static final Logger SECURITY_LOG = LoggerFactory.getLogger(SecurityLogger.class);

  private final UserDao userDao;

  private final CacheManager cacheManager;

  /*
   * Orders the cache publication of preference saves. The upsert holds the preference row's lock
   * until commit, so saves of one user's preference commit in the order they draw from this
   * sequence; a save whose commit callback runs late must not publish over a later save's value.
   */
  private final AtomicLong preferenceSaveSequence = new AtomicLong();
  private final ConcurrentMap<String, Long> publishedPreferenceSaves = new ConcurrentHashMap<>();

  private final CommunityDao communityDao;
  private final RoleDao roleDao;
  private final UserAccountEventDao accountEventDao;
  private final IPermissionUtils permissnUtils;
  private final AnalyticsManager analyticsManager;
  private final IPropertyHolder properties;
  private final IVerificationPasswordValidator verificationPasswordValidator;
  private final MessageSourceUtils messages;
  private final RSpacePasswordEncoder passwordEncoder;

  public UserManagerImpl(
      UserDao userDao,
      CacheManager cacheManager,
      CommunityDao communityDao,
      RoleDao roleDao,
      UserAccountEventDao accountEventDao,
      IPermissionUtils permissnUtils,
      AnalyticsManager analyticsManager,
      IPropertyHolder properties,
      IVerificationPasswordValidator verificationPasswordValidator,
      MessageSourceUtils messages,
      RSpacePasswordEncoder passwordEncoder) {
    this.userDao = userDao;
    this.cacheManager = cacheManager;
    this.dao = userDao;
    this.communityDao = communityDao;
    this.roleDao = roleDao;
    this.accountEventDao = accountEventDao;
    this.permissnUtils = permissnUtils;
    this.analyticsManager = analyticsManager;
    this.properties = properties;
    this.verificationPasswordValidator = verificationPasswordValidator;
    this.messages = messages;
    this.passwordEncoder = passwordEncoder;
  }

  private @Autowired BookingCalendarRevocationCoordinator calendarRevocations;

  @Autowired private LoginBookkeeping loginBookkeeping;

  @Override
  public void recordLoginSuccess(User subject) {
    User state = loginBookkeeping.recordSuccess(subject.getUsername());
    subject.setLastLogin(state.getLastLogin());
    subject.setLoginFailure(state.getLoginFailure());
    subject.setNumConsecutiveLoginFailures(state.getNumConsecutiveLoginFailures());
    subject.setAccountLocked(state.isAccountLocked());
  }

  @Override
  public void recordLoginFailure(String usernameOrAlias) {
    loginBookkeeping.recordFailure(usernameOrAlias);
  }

  /** {@inheritDoc} */
  public User getUser(String userId) {
    return userDao.get(Long.valueOf(userId));
  }

  /** {@inheritDoc} */
  public List<User> getUsers() {
    return userDao.getUsers();
  }

  @Override
  public User saveUser(User toChange) {
    calendarRevocations.affectUser(toChange.getId());
    encryptPasswordIfRequired(toChange);
    try {
      return doSave(toChange);
    } catch (UserExistsException e) {
      String msg = "This method should not be called for new users ... user saveNewUser instead!";
      log.error(msg);
      throw new IllegalStateException(msg);
    }
  }

  @Override
  public User save(User user) {
    calendarRevocations.affectUser(user.getId());
    return super.save(user);
  }

  @Override
  public void checkEmailUnique(String email) throws UserExistsException {
    List<User> users = userDao.getUserByEmail(email);
    if (!users.isEmpty()) {
      throw new UserExistsException("There is already a user registered with that email!");
    }
  }

  private void checkUsernameAndAliasUnique(String username, String usernameAlias)
      throws UserExistsException {
    String foundByUsername = findUsernameByUsernameOrAlias(username);
    String foundByAlias = findUsernameByUsernameOrAlias(usernameAlias);
    if (foundByUsername != null || foundByAlias != null) {
      UserExistsException uee =
          new UserExistsException(
              "There is already a username with usernameAlias matching proposed username, "
                  + "or with username matching proposed usernameAlias!");
      if ((foundByUsername != null && foundByUsername.equals(username))
          || (foundByAlias != null && !foundByAlias.equals(usernameAlias))) {
        uee.setExistingUsername(true);
      } else {
        uee.setExistingUsernameAlias(true);
      }
      throw uee;
    }
  }

  /** {@inheritDoc} */
  public User saveNewUser(User user) throws UserExistsException {
    if (user.getId() != null) {
      throw new IllegalArgumentException("A new user must not have an id");
    }
    checkEmailUnique(user.getEmail());
    checkUsernameAndAliasUnique(user.getUsername(), user.getUsernameAlias());
    encryptPasswordIfRequired(user);

    // set up roles if not already done.
    if (user.getRoles().isEmpty()) {
      if (user.getRole() != null) {
        if (Role.isRoleStringIdentifiable(user.getRole())) {
          user.addRole(roleDao.getRoleByName(user.getRole()));
          // if it's a pi role ,pi's have a user role as well
          if (user.getRole().equals(Constants.PI_ROLE)) {
            user.addRole(roleDao.getRoleByName(Constants.USER_ROLE));
          }
        } else {
          // default -set to user role
          user.addRole(roleDao.getRoleByName(Constants.USER_ROLE));
        }
      }
    }

    User savedUser = doSave(user);
    if (!savedUser.isTempAccount()) {
      analyticsManager.userCreated(savedUser);
    }
    return savedUser;
  }

  private User doSave(User user) throws UserExistsException {
    try {
      return userDao.saveUser(user);
    } catch (DataIntegrityViolationException | JpaSystemException e) {
      log.warn(e.getMessage());
      throw new UserExistsException("User '" + user.getUsername() + "' already exists!");
    }
  }

  private void encryptPasswordIfRequired(User user) {
    // Get and prepare password management-related artifacts
    boolean passwordChanged = false;

    // Check whether we have to encrypt (or re-encrypt) the password
    if (user.getVersion() == null) {
      // New user, always encrypt
      passwordChanged = true;
    } else {
      // Existing user, check password in DB
      String currentPassword = userDao.getUserPassword(user.getUsername());
      if (currentPassword == null) {
        passwordChanged = true;
      } else {
        if (!currentPassword.equals(user.getPassword())) {
          passwordChanged = true;
        }
      }
    }

    // If password was changed (or new user), encrypt it
    if (passwordChanged) {
      changePassword(user.getPassword(), user);
    }
  }

  private void changePassword(String plainText, User user) {
    user.setPassword(passwordEncoder.encode(plainText));
    user.setSalt(null);
  }

  // session may be null if it's api call
  public User getUserByUsername(String username, boolean forceRefresh) {
    Session session = SecurityUtils.getSubject().getSession(false);

    Object sessionUser = null;
    if (session != null) {
      sessionUser = session.getAttribute(SessionAttributeUtils.USER);
    }

    if (!forceRefresh
        && sessionUser != null
        && ((User) sessionUser).getUsername().equals(username)) {
      return (User) session.getAttribute(SessionAttributeUtils.USER);
    } else {
      User u = userDao.getUserByUsername(username);
      if (u.getUsername().equals(SecurityUtils.getSubject().getPrincipal()) && session != null) {
        session.setAttribute(SessionAttributeUtils.USER, u);
      }
      return u;
    }
  }

  @Override
  public void updateSessionUser(Long userID) {
    Session session = SecurityUtils.getSubject().getSession();
    session.setAttribute(SessionAttributeUtils.USER, this.get(userID));
  }

  /**
   * {@inheritDoc}
   *
   * @param username the login name of the human
   * @return User the populated user object
   */
  public User getUserByUsername(String username) {
    return getUserByUsername(username, false);
  }

  @Override
  public User getUserByUsernameOrAlias(String usernameOrAlias) {
    if (StringUtils.isBlank(usernameOrAlias)) {
      // a blank key can never match a user; fail as getUserByUsername would, but
      // without the three database round trips the lookup chain would otherwise issue
      throw new ObjectRetrievalFailureException(User.class, usernameOrAlias);
    }
    String usernameToUse = findUsernameByUsernameOrAlias(usernameOrAlias);
    if (usernameToUse == null) {
      // probably not found, but let the downstream method deal with it
      usernameToUse = usernameOrAlias;
    }
    return getUserByUsername(usernameToUse);
  }

  public String findUsernameByUsernameOrAlias(String usernameOrAlias) {
    if (StringUtils.isBlank(usernameOrAlias)) {
      return null;
    }
    if (userExists(usernameOrAlias)) {
      return usernameOrAlias;
    }
    Optional<User> userWithAlias = userDao.getUserByUsernameAlias(usernameOrAlias);
    if (userWithAlias.isPresent()) {
      return userWithAlias.get().getUsername();
    }
    return null;
  }

  @Override
  public String loginLockKey(String submittedUsername) {
    String trimmed = StringUtils.trimToEmpty(submittedUsername);
    String found = findUsernameByUsernameOrAlias(trimmed);
    return userDao.usernameLockKey(found != null ? found : trimmed);
  }

  public List<User> getUserByEmail(String userEmail) {
    return userDao.getUserByEmail(userEmail);
  }

  public List<User> searchUsers(String term) {
    final int minLength = 3;
    if (StringUtils.isBlank(term) || term.trim().length() < minLength) {
      throw new IllegalArgumentException(
          messages.getMessage("errors.searchTermMinLength", new Object[] {minLength}));
    }
    return userDao.searchUsers(term);
  }

  @Override
  public List<UserBasicInfo> searchPublicUserInfoList(String term) {
    User userInSession = getAuthenticatedUserInSession();
    if (properties.isProfileHidingEnabled()) {
      populateConnectedUserSet(userInSession);
    }
    List<User> users = searchUsers(term);
    return getPublicOrPrivateButConnectedUserBasicInfos(userInSession, users);
  }

  /*
   * Get UserBasicInfo from users with public profile or (if profile hiding enabled) from private profile
   * if the user is connected to the logged in user.
   */
  private List<UserBasicInfo> getPublicOrPrivateButConnectedUserBasicInfos(
      User userInSession, List<User> users) {
    List<UserBasicInfo> userInfos = new ArrayList<>();
    users.remove(userInSession);
    for (User user : users) {
      if (user.isPrivateProfile()
          && properties.isProfileHidingEnabled()
          && !userInSession.isConnectedToUser(user)) {
        continue;
      }
      userInfos.add(user.toPublicInfo());
    }
    return userInfos;
  }

  @Override
  public void addPermission(ConstraintBasedPermission permission, String username) {
    User u = getUserByUsername(username, true);
    u.addPermission(permission);
    dao.save(u);
    permissnUtils.refreshCache();
  }

  @Override
  public void removePermission(ConstraintBasedPermission permission, String username) {
    User u = getUserByUsername(username);
    u.removePermission(permission);
    dao.save(u);
    permissnUtils.refreshCache();
  }

  @Override
  public Set<UserPreference> getUserAndPreferencesForUser(String username) {
    User u = getUserByUsername(username, true);
    return u.getAllUserPreferences();
  }

  @Override
  public UserPreference setPreference(Preference preference, String value, String username) {
    User subject = getUserByUsername(username, true);
    Validate.notNull(preference, "preference can't be null");
    LocalizedIllegalArgumentException validationException =
        preference.getInvalidExceptionForValue(value);
    if (validationException != null) {
      throw validationException;
    }
    UserPreference stored = userDao.upsertPreference(subject, preference, value);
    long save = preferenceSaveSequence.incrementAndGet();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            publishPreference(username, stored, save);
            cacheManager.getCache(CacheNames.INTEGRATION_INFO).evict(username + preference.name());
          }
        });
    return stored;
  }

  @Override
  public int resetLanguageChoices(User subject) {
    if (subject == null || !subject.hasRole(Role.SYSTEM_ROLE)) {
      throw new AuthorizationException("Only a sysadmin can reset everyone's language");
    }
    List<String> usernames = userDao.resetPreferenceToDefault(Preference.UI_LANGUAGE);
    // drawn while the rows are locked, as for a single save
    long save = preferenceSaveSequence.incrementAndGet();
    UserPreference automatic = new UserPreference(Preference.UI_LANGUAGE, null, "");
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            usernames.forEach(username -> publishPreference(username, automatic, save));
            log.info(
                "UI language choices of {} users reset by [{}]",
                usernames.size(),
                subject.getUsername());
          }
        });
    return usernames.size();
  }

  /**
   * Caches a committed preference value, unless a later save has already been cached. It puts
   * rather than evicts: reads only fill empty entries, so a read that overlapped the save cannot
   * replace the saved value with the one it read before the commit.
   */
  private void publishPreference(String username, UserPreference stored, long save) {
    String key = username + stored.getPreference().name();
    String usernameKey = preferenceKeyForUsername(username, stored.getPreference());
    publishedPreferenceSaves.compute(
        key,
        (ignored, published) -> {
          if (published != null && published > save) {
            return published;
          }
          Cache preferences = cacheManager.getCache(CacheNames.USER_PREFERENCE);
          preferences.put(key, stored);
          if (!usernameKey.equals(key)) {
            preferences.put(usernameKey, stored);
          }
          return save;
        });
  }

  @Override
  @Cacheable(
      value = CacheNames.USER_PREFERENCE,
      key = "#user.username + #preference.name()",
      cacheResolver = "userPreferenceCacheResolver")
  public UserPreference getPreferenceForUser(User user, Preference preference) {
    user = get(user.getId());
    return user.getValueForPreference(preference);
  }

  @Override
  @Cacheable(
      value = CacheNames.USER_PREFERENCE,
      key =
          "T(com.researchspace.service.impl.UserManagerImpl).preferenceKeyForUsername(#username,"
              + " #preference)",
      cacheResolver = "userPreferenceCacheResolver")
  public UserPreference getPreferenceForUsername(String username, Preference preference) {
    return userDao
        .getPreferenceForUsername(username, preference)
        .orElseGet(() -> new UserPreference(preference, null, null));
  }

  /**
   * The {@code USER_PREFERENCE} key for a lookup by username. Usernames match case-insensitively,
   * and a principal (SSO header, API realm) can differ in case from the stored username, so the key
   * is lower-cased; {@link #setPreference} replaces it as well as the stored-username key.
   */
  public static String preferenceKeyForUsername(String username, Preference preference) {
    return username.toLowerCase(Locale.ROOT) + preference.name();
  }

  @Override
  public User getAuthenticatedUserInSession() {
    Session session = SecurityUtils.getSubject().getSession();
    User user = (User) session.getAttribute(SessionAttributeUtils.USER);
    if (user == null) {
      // can happen e.g. in SSO environment, see RSPAC-2679
      if (SecurityUtils.getSubject().getPrincipal() instanceof String) {
        String currentSubject = (String) SecurityUtils.getSubject().getPrincipal();
        user = getUserByUsername(currentSubject); // updates session user
      }
    }
    return user;
  }

  @Override
  public TokenBasedVerification createTokenBasedVerificationRequest(
      User user, String email, String remoteHost, TokenBasedVerificationType type) {
    if (StringUtils.isBlank(email)) {
      throw new IllegalArgumentException(
          messages.getMessage(
              "errors.emptyString.polite", new Object[] {messages.getMessage("label.email")}));
    }
    if (user == null) {
      List<User> found = userDao.getUserByEmail(email);
      if (found == null || found.isEmpty()) {
        return null;
      }
    }
    TokenBasedVerification upc = new TokenBasedVerification(email, null, type);
    upc.setIpAddressOfRequestor(remoteHost);
    upc.setUser(user);
    return userDao.saveTokenBasedVerification(upc);
  }

  @Override
  public TokenBasedVerification getUserVerificationToken(String token) {
    if (StringUtils.isBlank(token)) {
      throw new IllegalArgumentException(
          messages.getMessage(
              "errors.emptyString.polite", new Object[] {messages.getMessage("label.token")}));
    }
    TokenBasedVerification upc = userDao.getByToken(token);
    return upc;
  }

  @Override
  public TokenBasedVerification applyLoginPasswordChange(String newPassword, String token) {
    return applyPasswordChange(newPassword, token, false);
  }

  @Override
  public TokenBasedVerification applyVerificationPasswordChange(String newPassword, String token) {
    return applyPasswordChange(newPassword, token, true);
  }

  private TokenBasedVerification applyPasswordChange(
      String newPassword, String token, boolean isVerificationPassword) {
    TokenBasedVerification upwChange = userDao.getByToken(token);
    if (upwChange == null
        || !upwChange.isValidLink(token, TokenBasedVerificationType.PASSWORD_CHANGE)) {
      return null;
    }
    List<User> users = userDao.getUserByEmail(upwChange.getEmail());
    if (users == null || users.isEmpty() || userDao.claimTokenBasedVerification(token) == 0) {
      return null;
    }
    upwChange.setResetCompleted(true);
    User toChange = users.get(0);

    if (isVerificationPassword) {
      toChange.setVerificationPassword(
          verificationPasswordValidator.hashVerificationPassword(newPassword));
    } else {
      changePassword(newPassword, toChange);
    }
    userDao.save(toChange);
    return upwChange;
  }

  @Override
  public Optional<String> getUsernameByToken(String token) {
    return userDao.getUsernameByToken(token);
  }

  @Override
  public List<User> getAvailableAdminUsers() {
    return userDao.getAvailableAdminsForCommunity();
  }

  @Override
  public boolean isUserInAdminsCommunity(User admin, String usernameToTest) {
    if (admin.hasRole(Role.SYSTEM_ROLE)) {
      return true;
    }
    assertAdminHasAdminRole(admin);

    List<Community> comms = communityDao.listCommunitiesForAdmin(admin.getId());
    if (comms.isEmpty()) {
      return false;
    }
    return userDao.isUserInAdminsCommunity(usernameToTest, comms.get(0).getId());
  }

  private void assertAdminHasAdminRole(User admin) {
    if (!admin.hasAdminRole()) {
      throw new IllegalArgumentException("User must be an admin");
    }
  }

  @Override
  public List<User> getAllUsersInAdminsCommunity(String adminUsername) {

    PaginationCriteria<User> pgcrit = PaginationCriteria.createDefaultForClass(User.class);
    pgcrit.setResultsPerPage(Integer.MAX_VALUE); // get all
    ISearchResults<User> usersInCommunity = listUsersInAdminsCommunity(adminUsername, pgcrit);
    // avoid returning immutable EMPTY_LIST if no users in community
    return usersInCommunity == null || usersInCommunity.getTotalHits() == 0
        ? new ArrayList<>()
        : usersInCommunity.getResults();
  }

  private ISearchResults<User> listUsersInAdminsCommunity(
      String adminUsername, PaginationCriteria<User> pgCrit) {
    User admin = userDao.getUserByUsername(adminUsername);
    assertAdminHasAdminRole(admin);
    List<Community> comms = communityDao.listCommunitiesForAdmin(admin.getId());
    if (comms.isEmpty()) {
      return SearchResultsImpl.emptyResult(pgCrit);
    }
    Community comm = comms.get(0);

    ISearchResults<User> usersInCommunity = userDao.listUsersInCommunity(comm.getId(), pgCrit);
    return usersInCommunity;
  }

  @Override
  public ISearchResults<User> getViewableUsers(User subject, PaginationCriteria<User> pgCrit) {
    if (subject.hasRole(Role.SYSTEM_ROLE)) {
      return userDao.searchUsers(pgCrit);
    }
    if (subject.hasRole(Role.ADMIN_ROLE)) {
      return listUsersInAdminsCommunity(subject.getUsername(), pgCrit);
    }
    if (subject.hasRole(Role.PI_ROLE)) {
      List<User> users = new ArrayList<User>();
      for (Group g : subject.getGroups()) {
        if (g.isLabGroup() && g.getUserGroupForUser(subject).isPIRole()) {
          users.addAll(g.getMembers());
        }
      }
      return new SearchResultsImpl<User>(users, pgCrit, users.size());
    }

    List<User> user = new ArrayList<User>();
    user.add(subject);
    return new SearchResultsImpl<>(user, pgCrit, 1);
  }

  @Override
  public boolean userExists(String username) {
    return userDao.userExists(username);
  }

  @Override
  public TokenBasedVerification setTokenCompleted(TokenBasedVerification token) {
    token.setResetCompleted(true);
    return userDao.saveTokenBasedVerification(token);
  }

  @Override
  public Set<User> getViewableUserSet(User subject) {
    Set<User> distinctUsers = new HashSet<>();
    distinctUsers.addAll(userDao.getViewableUsersByRole(subject));
    distinctUsers.addAll(userDao.getViewableSharedRecordOwners(subject));
    return distinctUsers;
  }

  @Override
  public Set<User> populateConnectedUserSet(User subject) {
    Set<User> distinctUsers = new HashSet<>(getViewableUserSet(subject));
    for (Group g : subject.getGroups()) {
      distinctUsers.addAll(g.getMembers());
    }
    subject.setConnectedUsers(distinctUsers);
    return distinctUsers;
  }

  @Override
  public Set<Group> populateConnectedGroupSet(User subject) {
    Set<Group> distinctGroups = new HashSet<>();
    // groups where subject is a member
    distinctGroups.addAll(subject.getGroups());
    // groups in subject's community
    if (subject.hasAdminRole()) {
      List<Community> comms = communityDao.listCommunitiesForAdmin(subject.getId());
      for (Community c : comms) {
        distinctGroups.addAll(c.getLabGroups());
      }
    }
    subject.setConnectedGroups(distinctGroups);
    return distinctGroups;
  }

  @Override
  public User changeEmail(User user, String email) {
    user.setEmail(email);
    user = saveUser(user);
    SECURITY_LOG.info("User [{}] changed email to [{}]", user.getUsername(), email);
    return user;
  }

  @Override
  public User changeUsernameAlias(Long userId, String newAlias) throws UserExistsException {

    String aliasToSave = StringUtils.trimToNull(newAlias);
    if (aliasToSave != null) {
      if (userExists(aliasToSave)) {
        UserExistsException uee =
            new UserExistsException(
                String.format("There is already a user with username [%s]", aliasToSave));
        uee.setExistingUsername(true);
        throw uee;
      }
      Optional<User> userWithAlias = userDao.getUserByUsernameAlias(aliasToSave);
      if (userWithAlias.isPresent()) {
        UserExistsException uee =
            new UserExistsException(
                String.format(
                    "usernameAlias [%s] is already used by user [%s]",
                    aliasToSave, userWithAlias.get().getUsername()));
        uee.setExistingUsernameAlias(true);
        throw uee;
      }
    }

    User user = get(userId);
    user.setUsernameAlias(aliasToSave);
    log.info(
        String.format(
            "Changed usernameAlias of user [%s] to [%s]", user.getUsername(), aliasToSave));
    return user;
  }

  /*
   * for testing
   */
  @Override
  public User getUserByUsernameNoSession(String username) {
    return userDao.getUserByUsername(username);
  }

  @Override
  public User setAsPrivateProfile(boolean newValue, User user) {
    if (user.isPrivateProfile() != newValue) {
      user.setPrivateProfile(newValue);
      return userDao.save(user);
    }
    return user;
  }

  @Override
  public UserView getUserViewByUsername(String username) {
    return userDao.getUserViewByUsername(username);
  }

  @Override
  public List<UserView> getAllUsersView() {
    return userDao.getAllUsersView();
  }

  @Override
  @Cacheable(value = "com.researchspace.model.User.fullName")
  public String getFullNameByUsername(String username) {
    return userDao.getOptionalUserByUsername(username).map(User::getFullName).orElse(null);
  }

  @Override
  public List<UserRoleView> getAllUsersViewWithRoles() {
    return userDao.getUsersBasicInfoWithRoles();
  }

  @Override
  public UserAccountEvent saveUserAccountEvent(UserAccountEvent event) {
    return accountEventDao.save(event);
  }

  @Override
  public List<UserAccountEvent> getAccountEventsForUser(User toQuery) {
    return accountEventDao.getAccountEventsForUser(toQuery);
  }

  @Override
  public User getOriginalUserForOperateAs(User subject) {
    String originalUsername =
        IActiveUserStrategy.CHECK_OPERATE_AS.getOriginalUser(subject.getUsername());
    if (!originalUsername.equals(subject.getUsername())) {
      subject = getUserByUsername(originalUsername);
      if (!subject.hasAdminRole()) {
        throw new IllegalStateException(
            format(
                "User %s is operating as another user but is not an admin!",
                subject.getUniqueName()));
      }
    }
    return subject;
  }

  @Override
  public ResourcePage<User> getUsers(ResourceRequest request, User actor) {
    return userDao.getUsers(authorizeUserResourceRead(request, actor));
  }

  @Override
  public long countUsers(ResourceRequest request, User actor) {
    return userDao.countUsers(authorizeUserResourceRead(request, actor));
  }

  @Override
  public Optional<User> getUserResource(Long id, User actor) {
    requireActor(actor);
    if (!actor.hasSysadminRole() && !id.equals(actor.getId())) {
      return Optional.empty();
    }
    return userDao.getSafeNull(id);
  }

  private ResourceRequest authorizeUserResourceRead(ResourceRequest request, User actor) {
    requireActor(actor);
    if (actor.hasSysadminRole()) {
      return request;
    }
    FilterExpression self =
        new FilterExpression.Comparison("id", Operator.EQUAL, List.of(actor.getId()), false);
    FilterExpression filter =
        request.filter() == null ? self : new FilterExpression.And(List.of(self, request.filter()));
    return new ResourceRequest(
        filter,
        request.serverConstraint(),
        request.sort(),
        request.page(),
        request.fieldSelections(),
        request.includes(),
        request.runtime(),
        request.countMax());
  }

  private static void requireActor(User actor) {
    if (actor == null) {
      throw new AuthorizationException("User resource read refused");
    }
  }
}
