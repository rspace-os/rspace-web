package com.researchspace.dao;

import java.util.Objects;

/**
 * The set of users a {@link UserDao#searchUserInfoInScope} query may return. Each scope maps to a
 * fixed query restriction in the DAO.
 */
public final class UserSearchScope {

  /**
   * The kinds of scope; each has a fixed query restriction. The audit trail autocomplete uses
   * {@link #ALL_ENABLED}, {@link #COMMUNITY}, {@link #PI_OF} and {@link #SELF}; the run-as
   * autocomplete uses {@link #ALL_ANY_STATUS} and {@link #COMMUNITY_ANY_STATUS}, which keep
   * disabled users.
   */
  public enum Kind {
    /** Every enabled user except the anonymous user. */
    ALL_ENABLED,
    /** Enabled members of the lab groups in one community. */
    COMMUNITY,
    /** Members, enabled or not, of every lab group where one user is PI. */
    PI_OF,
    /** One user. */
    SELF,
    /** Every user, enabled or not, the anonymous user included. */
    ALL_ANY_STATUS,
    /** Members, enabled or not, of the lab groups in one community. */
    COMMUNITY_ANY_STATUS
  }

  private final Kind kind;
  private final Long id;

  private UserSearchScope(Kind kind, Long id) {
    this.kind = kind;
    this.id = id;
  }

  /** Every enabled user except the anonymous user. */
  public static UserSearchScope allEnabled() {
    return new UserSearchScope(Kind.ALL_ENABLED, null);
  }

  /** Enabled members of the lab groups in the community with this id. */
  public static UserSearchScope community(Long communityId) {
    return new UserSearchScope(Kind.COMMUNITY, Objects.requireNonNull(communityId));
  }

  /** Members, enabled or not, of every lab group where the user with this id is PI. */
  public static UserSearchScope piOf(Long subjectId) {
    return new UserSearchScope(Kind.PI_OF, Objects.requireNonNull(subjectId));
  }

  /** The user with this id. */
  public static UserSearchScope self(Long userId) {
    return new UserSearchScope(Kind.SELF, Objects.requireNonNull(userId));
  }

  /** Every user, enabled or not, the anonymous user included. */
  public static UserSearchScope allAnyStatus() {
    return new UserSearchScope(Kind.ALL_ANY_STATUS, null);
  }

  /** Members, enabled or not, of the lab groups in the community with this id. */
  public static UserSearchScope communityAnyStatus(Long communityId) {
    return new UserSearchScope(Kind.COMMUNITY_ANY_STATUS, Objects.requireNonNull(communityId));
  }

  public Kind getKind() {
    return kind;
  }

  /**
   * The community or user id the scope is restricted to; null for {@link Kind#ALL_ENABLED} and
   * {@link Kind#ALL_ANY_STATUS}.
   */
  public Long getId() {
    return id;
  }
}
