package com.researchspace.auth;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;

/**
 * Authorisation info stamped with the {@link AuthorizationCacheVersions} epoch it was loaded at,
 * the user it belongs to, and the groups it was built from.
 */
public class VersionedAuthorizationInfo extends SimpleAuthorizationInfo {
  private static final long serialVersionUID = 1L;
  private final String username;
  private final long version;
  private final Set<Long> groupIds;

  public VersionedAuthorizationInfo(String username, long version, AuthorizationInfo from) {
    super(asSet(from.getRoles()));
    setStringPermissions(asSet(from.getStringPermissions()));
    setObjectPermissions(asSet(from.getObjectPermissions()));
    this.username = username;
    this.version = version;
    this.groupIds =
        from instanceof UserAuthorizationInfo user ? Set.copyOf(user.getGroupIds()) : Set.of();
  }

  private static <T> Set<T> asSet(Collection<T> values) {
    if (values == null || values instanceof Set) {
      return (Set<T>) values;
    }
    return new HashSet<>(values);
  }

  public String getUsername() {
    return username;
  }

  public long getVersion() {
    return version;
  }

  public Set<Long> getGroupIds() {
    return groupIds;
  }
}
