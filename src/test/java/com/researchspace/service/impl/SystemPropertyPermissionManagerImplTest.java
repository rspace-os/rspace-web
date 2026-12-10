package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.dao.CommunityDao;
import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.system.SystemProperty;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.PropertyAudience;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SystemPropertyPermissionManagerImplTest {

  private static final String PUBLISHING = "public_sharing";

  private static final HierarchicalPermission ALLOWED = HierarchicalPermission.ALLOWED;
  private static final HierarchicalPermission DENIED_BY_DEFAULT =
      HierarchicalPermission.DENIED_BY_DEFAULT;
  private static final HierarchicalPermission DENIED = HierarchicalPermission.DENIED;
  private static final Set<Long> USER_COMMUNITIES = Set.of(2L, 3L);

  @Mock SystemPropertyDao syspropdao;
  @Mock CommunityDao communityDao;
  @InjectMocks SystemPropertyPermissionManagerImpl manager;

  /** System-wide value (null: property missing), community values, expected result. */
  static Stream<Arguments> userPermissions() {
    return Stream.of(
        Arguments.of(ALLOWED, List.of(), true),
        Arguments.of(ALLOWED, List.of(ALLOWED), true),
        Arguments.of(ALLOWED, List.of(DENIED_BY_DEFAULT), false),
        Arguments.of(ALLOWED, List.of(DENIED), false),
        Arguments.of(ALLOWED, List.of(ALLOWED, DENIED), false),
        Arguments.of(DENIED_BY_DEFAULT, List.of(), false),
        Arguments.of(DENIED_BY_DEFAULT, List.of(ALLOWED), true),
        Arguments.of(DENIED_BY_DEFAULT, List.of(ALLOWED, ALLOWED), true),
        Arguments.of(DENIED_BY_DEFAULT, List.of(DENIED_BY_DEFAULT), false),
        Arguments.of(DENIED_BY_DEFAULT, List.of(DENIED, ALLOWED), false),
        Arguments.of(null, List.of(), false),
        Arguments.of(null, List.of(ALLOWED), true),
        Arguments.of(null, List.of(ALLOWED, DENIED_BY_DEFAULT), false));
  }

  @ParameterizedTest
  @MethodSource("userPermissions")
  void userInCommunitiesCombinesSystemAndCommunityValues(
      HierarchicalPermission systemWide,
      List<HierarchicalPermission> communityValues,
      boolean expected) {
    User user = user();
    setSystemWideOrMissing(systemWide);
    when(communityDao.getNonDefaultCommunityIdsForUser(user.getId())).thenReturn(USER_COMMUNITIES);
    when(syspropdao.findByPropertyNameAndCommunityIds(PUBLISHING, USER_COMMUNITIES))
        .thenReturn(communityValues.stream().map(Enum::name).toList());

    assertEquals(expected, manager.isPropertyAllowed(user, PUBLISHING));
  }

  @ParameterizedTest
  @MethodSource("systemWideNotDenied")
  void userWithNoCommunitiesGetsTheSystemValueWithoutReadingCommunityValues(
      HierarchicalPermission systemWide, boolean expected) {
    User user = user();
    setSystemWideOrMissing(systemWide);
    when(communityDao.getNonDefaultCommunityIdsForUser(user.getId())).thenReturn(Set.of());

    assertEquals(expected, manager.isPropertyAllowed(user, PUBLISHING));
    verify(syspropdao, never()).findByPropertyNameAndCommunityIds(any(), any());
  }

  @ParameterizedTest
  @MethodSource("systemWideOnly")
  void nullUserGetsTheSystemValueWithoutCommunityQueries(
      HierarchicalPermission systemWide, boolean expected) {
    setSystemWideOrMissing(systemWide);

    assertEquals(expected, manager.isPropertyAllowed((User) null, PUBLISHING));
    verifyNoInteractions(communityDao);
  }

  static Stream<Arguments> systemWideNotDenied() {
    return Stream.of(
        Arguments.of(ALLOWED, true),
        Arguments.of(DENIED_BY_DEFAULT, false),
        Arguments.of(null, false));
  }

  static Stream<Arguments> systemWideOnly() {
    return Stream.of(
        Arguments.of(ALLOWED, true),
        Arguments.of(DENIED_BY_DEFAULT, false),
        Arguments.of(DENIED, false),
        Arguments.of(null, false));
  }

  @Test
  void systemDeniedIsFalseWithoutCommunityQueries() {
    setSystemWide(DENIED);

    assertFalse(manager.isPropertyAllowed(user(), PUBLISHING));
    verifyNoInteractions(communityDao);
  }

  /** System-wide value, group's community id (null: no community), its value, expected result. */
  static Stream<Arguments> groupPermissions() {
    return Stream.of(
        Arguments.of(ALLOWED, null, null, true),
        Arguments.of(DENIED_BY_DEFAULT, null, null, false),
        Arguments.of(ALLOWED, 2L, null, true),
        Arguments.of(ALLOWED, 2L, DENIED, false),
        Arguments.of(ALLOWED, 2L, DENIED_BY_DEFAULT, false),
        Arguments.of(DENIED_BY_DEFAULT, 2L, ALLOWED, true),
        Arguments.of(DENIED, 2L, null, false));
  }

  @ParameterizedTest
  @MethodSource("groupPermissions")
  void groupCombinesSystemAndItsCommunityValue(
      HierarchicalPermission systemWide,
      Long communityId,
      HierarchicalPermission communityValue,
      boolean expected) {
    setSystemWide(systemWide);
    Group group = new Group();
    if (communityId != null) {
      communityOf(communityId).addLabGroup(group);
      if (!systemWide.equals(DENIED)) {
        when(syspropdao.findByPropertyNameAndCommunity(PUBLISHING, communityId))
            .thenReturn(
                communityValue == null ? null : communityValue(communityId, communityValue));
      }
    }

    assertEquals(expected, manager.isPropertyAllowed(group, PUBLISHING));
    if (communityId != null && systemWide.equals(DENIED)) {
      verify(syspropdao, never()).findByPropertyNameAndCommunity(PUBLISHING, communityId);
    }
  }

  @Test
  void groupInTheDefaultCommunityGetsTheSystemValue() {
    setSystemWide(DENIED_BY_DEFAULT);
    Group group = new Group();
    communityOf(Community.DEFAULT_COMMUNITY_ID).addLabGroup(group);

    assertFalse(manager.isPropertyAllowed(group, PUBLISHING));
    verify(syspropdao, never())
        .findByPropertyNameAndCommunity(PUBLISHING, Community.DEFAULT_COMMUNITY_ID);
  }

  @Test
  void allowedWithNoCommunityValuesIsAllowedForEveryone() {
    setSystemWide(HierarchicalPermission.ALLOWED);
    setCommunityValues();
    assertTrue(manager.isPropertyAllowedAnywhere(PUBLISHING));
    assertTrue(manager.getPropertyAudience(PUBLISHING).isEveryone());
  }

  @Test
  void communitiesDenyingOrDeniedByDefaultExcludeTheirMembers() {
    setSystemWide(HierarchicalPermission.ALLOWED);
    setCommunityValues(
        communityValue(1L, HierarchicalPermission.ALLOWED),
        communityValue(2L, HierarchicalPermission.DENIED_BY_DEFAULT),
        communityValue(3L, HierarchicalPermission.DENIED));

    PropertyAudience audience = manager.getPropertyAudience(PUBLISHING);
    assertEquals(new PropertyAudience(true, List.of(1L), List.of(2L, 3L)), audience);
    assertFalse(audience.isEveryone());
  }

  @Test
  void allowedIsAllowedAnywhereWithoutReadingCommunities() {
    setSystemWide(HierarchicalPermission.ALLOWED);
    assertTrue(manager.isPropertyAllowedAnywhere(PUBLISHING));
    verify(syspropdao, never()).getAllCommunityValues(PUBLISHING);
  }

  @Test
  void defaultCommunityValueIsIgnored() {
    setSystemWide(HierarchicalPermission.ALLOWED);
    setCommunityValues(
        communityValue(Community.DEFAULT_COMMUNITY_ID, HierarchicalPermission.DENIED));
    assertTrue(manager.getPropertyAudience(PUBLISHING).isEveryone());
  }

  @Test
  void deniedByDefaultIsAllowedAnywhereOnlyWithAnAllowingCommunity() {
    setSystemWide(HierarchicalPermission.DENIED_BY_DEFAULT);
    setCommunityValues(
        communityValue(Community.DEFAULT_COMMUNITY_ID, HierarchicalPermission.ALLOWED),
        communityValue(2L, HierarchicalPermission.DENIED_BY_DEFAULT));
    assertFalse(manager.isPropertyAllowedAnywhere(PUBLISHING));
    assertTrue(manager.getPropertyAudience(PUBLISHING).isNobody());

    setCommunityValues(communityValue(3L, HierarchicalPermission.ALLOWED));
    assertTrue(manager.isPropertyAllowedAnywhere(PUBLISHING));
    assertEquals(
        new PropertyAudience(false, List.of(3L), List.of()),
        manager.getPropertyAudience(PUBLISHING));
  }

  @Test
  void deniedIsAllowedForNobodyWhateverTheCommunities() {
    setSystemWide(HierarchicalPermission.DENIED);
    assertFalse(manager.isPropertyAllowedAnywhere(PUBLISHING));
    assertTrue(manager.getPropertyAudience(PUBLISHING).isNobody());
    verify(syspropdao, never()).getAllCommunityValues(PUBLISHING);
  }

  private Community communityOf(Long id) {
    Community community = new Community();
    community.setId(id);
    return community;
  }

  private User user() {
    User user = new User("anyUser");
    user.setId(5L);
    return user;
  }

  private void setSystemWideOrMissing(HierarchicalPermission permission) {
    if (permission == null) {
      when(syspropdao.findByPropertyNameAndCommunity(PUBLISHING, null)).thenReturn(null);
    } else {
      setSystemWide(permission);
    }
  }

  private void setSystemWide(HierarchicalPermission permission) {
    when(syspropdao.findByPropertyNameAndCommunity(PUBLISHING, null))
        .thenReturn(new SystemPropertyValue(new SystemProperty(null), permission.name()));
  }

  private void setCommunityValues(SystemPropertyValue... values) {
    when(syspropdao.getAllCommunityValues(PUBLISHING)).thenReturn(List.of(values));
  }

  private SystemPropertyValue communityValue(Long communityId, HierarchicalPermission permission) {
    return new SystemPropertyValue(
        new SystemProperty(null), permission.name(), communityOf(communityId));
  }
}
