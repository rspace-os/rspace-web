package com.researchspace.auth;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;

/**
 * Authorisation info stamped with the {@link AuthorizationCacheVersions} epoch it was loaded at,
 * and the user it belongs to.
 */
public class VersionedAuthorizationInfo extends SimpleAuthorizationInfo {
  private static final long serialVersionUID = 1L;
  private final String username;
  private final long version;

  public VersionedAuthorizationInfo(String username, long version, AuthorizationInfo from) {
    super(asSet(from.getRoles()));
    setStringPermissions(asSet(from.getStringPermissions()));
    setObjectPermissions(asSet(from.getObjectPermissions()));
    this.username = username;
    this.version = version;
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
}
