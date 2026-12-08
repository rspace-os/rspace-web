package com.researchspace.service;

import java.util.List;

/**
 * Who a hierarchical system property is allowed for, in a form a query can filter by. A user is
 * allowed when they belong to none of the denying communities, and either the property is allowed
 * by default or they belong to one of the allowing communities. A user belongs to a community
 * through one of its lab groups, or as one of its admins.
 *
 * @param allowedByDefault whether users outside the allowing communities are allowed
 * @param allowingCommunityIds communities that allow the property
 * @param denyingCommunityIds communities whose members are never allowed
 */
public record PropertyAudience(
    boolean allowedByDefault, List<Long> allowingCommunityIds, List<Long> denyingCommunityIds) {

  public boolean isNobody() {
    return !allowedByDefault && allowingCommunityIds.isEmpty();
  }

  public boolean isEveryone() {
    return allowedByDefault && denyingCommunityIds.isEmpty();
  }
}
