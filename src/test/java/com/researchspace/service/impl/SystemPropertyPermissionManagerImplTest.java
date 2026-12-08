package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.dao.SystemPropertyDao;
import com.researchspace.model.Community;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.system.SystemProperty;
import com.researchspace.model.system.SystemPropertyValue;
import com.researchspace.service.PropertyAudience;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SystemPropertyPermissionManagerImplTest {

  private static final String PUBLISHING = "public_sharing";

  @Mock SystemPropertyDao syspropdao;
  @InjectMocks SystemPropertyPermissionManagerImpl manager;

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

  private void setSystemWide(HierarchicalPermission permission) {
    when(syspropdao.findByPropertyNameAndCommunity(PUBLISHING, null))
        .thenReturn(new SystemPropertyValue(new SystemProperty(null), permission.name()));
  }

  private void setCommunityValues(SystemPropertyValue... values) {
    when(syspropdao.getAllCommunityValues(PUBLISHING)).thenReturn(List.of(values));
  }

  private SystemPropertyValue communityValue(Long communityId, HierarchicalPermission permission) {
    Community community = new Community();
    community.setId(communityId);
    return new SystemPropertyValue(new SystemProperty(null), permission.name(), community);
  }
}
