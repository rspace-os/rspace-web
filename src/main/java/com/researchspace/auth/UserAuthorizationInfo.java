package com.researchspace.auth;

import java.util.HashSet;
import java.util.Set;
import org.apache.shiro.authz.SimpleAuthorizationInfo;

/**
 * Authorisation info loaded for a user, with the IDs of the groups whose memberships and
 * permissions it was built from. {@link AuthorizationCacheVersions} uses the group IDs to
 * invalidate the entry when one of those groups changes.
 */
public class UserAuthorizationInfo extends SimpleAuthorizationInfo {
  private static final long serialVersionUID = 1L;
  private final Set<Long> groupIds = new HashSet<>();

  public Set<Long> getGroupIds() {
    return groupIds;
  }

  void addGroupId(Long groupId) {
    if (groupId != null) {
      groupIds.add(groupId);
    }
  }
}
