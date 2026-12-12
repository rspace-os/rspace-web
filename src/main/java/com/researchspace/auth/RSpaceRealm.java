package com.researchspace.auth;

import static org.apache.commons.collections.CollectionUtils.isEmpty;

import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.service.GroupManager;
import com.researchspace.service.UserManager;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.cache.Cache;
import org.apache.shiro.cache.CacheManager;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Base class for RSpace realms, with the common authorisation lookup.
 *
 * <p>Authorisation info is cached per realm in Shiro's authorisation cache, but every lookup goes
 * through {@link AuthorizationCacheVersions}, which decides whether a cached or freshly loaded
 * value may be served or shared. That is how a change to a user's permissions reaches the user's
 * next check, in any realm, without waiting for the cache entry to expire.
 */
@Slf4j
public class RSpaceRealm extends AuthorizingRealm {

  protected @Autowired UserManager userMgr;
  private @Autowired GroupManager groupMgr;
  private @Autowired AuthorizationCacheVersions cacheVersions;

  private final AtomicBoolean warnedNoCache = new AtomicBoolean();

  void setCacheVersions(AuthorizationCacheVersions cacheVersions) {
    this.cacheVersions = cacheVersions;
  }

  AuthorizationCacheVersions getCacheVersions() {
    return cacheVersions;
  }

  /**
   * Replaces Shiro's cache-or-load. See {@link AuthorizationCacheVersions#getOrLoad} for which
   * values are served and shared. Returns null, as Shiro does, when these principals have no
   * principal from this realm; Shiro then denies the check for this realm.
   */
  @Override
  protected AuthorizationInfo getAuthorizationInfo(PrincipalCollection principals) {
    String username = usernameFor(principals);
    if (username == null) {
      return null;
    }
    return cacheVersions.getOrLoad(this, username, principals);
  }

  /** The shared authorisation cache, created the way Shiro creates it lazily; null if none. */
  Cache<Object, AuthorizationInfo> sharedAuthorizationCache() {
    Cache<Object, AuthorizationInfo> cache = getAuthorizationCache();
    if (cache == null && isAuthorizationCachingEnabled()) {
      CacheManager cacheManager = getCacheManager();
      if (cacheManager != null) {
        cache = cacheManager.getCache(getAuthorizationCacheName());
        setAuthorizationCache(cache);
      } else if (warnedNoCache.compareAndSet(false, true)) {
        log.warn("Realm {} has no cache manager, so authorisation info is not cached", getName());
      }
    }
    return cache;
  }

  Object authorizationCacheKey(PrincipalCollection principals) {
    return getAuthorizationCacheKey(principals);
  }

  AuthorizationInfo loadAuthorizationInfo(PrincipalCollection principals) {
    return doGetAuthorizationInfo(principals);
  }

  private String usernameFor(PrincipalCollection principals) {
    if (principals == null) {
      return null;
    }
    Collection<?> fromRealm = principals.fromRealm(getName());
    return isEmpty(fromRealm) ? null : (String) fromRealm.iterator().next();
  }

  protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {
    String username = usernameFor(principals);
    if (username == null) {
      log.debug("Principal collection is null for realm {}", getName());
      return null;
    }
    return loadUserAuthorizationInfo(username);
  }

  /** Loads the user's roles and permissions from the database. */
  protected AuthorizationInfo loadUserAuthorizationInfo(String username) {
    log.info("Reloading authorisation info for {} from realm {}", username, getName());
    User user = userMgr.getUserByUsername(username, true);

    UserAuthorizationInfo info = new UserAuthorizationInfo();
    for (Role role : user.getRoles()) {
      info.addRole(role.getName());
      info.addObjectPermissions(role.getPermissions());
    }
    log.debug(
        "Loading user {} has loaded {} usergroups: {}",
        username,
        user.getUserGroups().size(),
        StringUtils.join(
            user.getUserGroups().stream()
                .map(ug -> ug.getGroup().getUniqueName())
                .collect(Collectors.toList()),
            ","));
    info.addObjectPermissions(user.getAllPermissions(false, true));
    user.getUserGroups().forEach(ug -> info.addGroupId(ug.getGroup().getId()));
    List<UserGroup> allUserGroups = groupMgr.findByUserId(user.getId());
    allUserGroups.forEach(ug -> info.addGroupId(ug.getGroup().getId()));
    log.debug("ExplicitlyLoaded {} usergroups for {}", allUserGroups.size(), username);
    if (user.getUserGroups().size() != allUserGroups.size()) {
      log.warn(
          "Mismatch between eagerly laoded usergroups  ({})and explicit user groups ({})",
          user.getUserGroups().size(),
          allUserGroups.size());
      log.info("Adding in extra permissions");
      for (UserGroup ug : allUserGroups) {
        info.addObjectPermissions(ug.getPermissions());
        info.addObjectPermissions(ug.getGroup().getPermissions());
      }
    }

    log.debug(
        "Loaded {} permissions: {}",
        info.getObjectPermissions().size(),
        StringUtils.join(info.getObjectPermissions(), ","));
    return info;
  }

  public void clearCache(PrincipalCollection principals) {
    clearCachedAuthorizationInfo(principals);
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token)
      throws AuthenticationException {
    return null;
  }
}
