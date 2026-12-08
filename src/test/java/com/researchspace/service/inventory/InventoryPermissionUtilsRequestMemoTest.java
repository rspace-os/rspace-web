package com.researchspace.service.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.Constants;
import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.inventory.InventoryRecord.InventorySharingMode;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.permissions.RecordSharingACL;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@ExtendWith(MockitoExtension.class)
class InventoryPermissionUtilsRequestMemoTest {

  @Mock private UserManager userMgr;
  @InjectMocks private InventoryPermissionUtils invPermissionUtils;

  private User admin;
  private User communityMember;
  private User outsider;

  @BeforeEach
  void setUp() {
    admin = TestFactory.createAnyUserWithRole("commAdmin", Constants.ADMIN_ROLE);
    communityMember = TestFactory.createAnyUser("communityMember");
    outsider = TestFactory.createAnyUser("outsider");
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.resetRequestAttributes();
  }

  private static void bindNewRequest() {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
  }

  private static List<Sample> samplesOwnedBy(User owner, int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> TestFactory.createBasicSampleOutsideContainer(owner))
        .collect(Collectors.toList());
  }

  private void stubCommunity(User... members) {
    when(userMgr.getAllUsersInAdminsCommunity(admin.getUsername()))
        .thenReturn(new ArrayList<>(List.of(members)));
  }

  @Test
  void communityMembersLoadedOncePerRequestForAdmin() {
    stubCommunity(communityMember);
    bindNewRequest();

    for (Sample memberSample : samplesOwnedBy(communityMember, 50)) {
      assertTrue(invPermissionUtils.canUserReadInventoryRecord(memberSample, admin));
    }
    Sample outsiderSample = TestFactory.createBasicSampleOutsideContainer(outsider);
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(outsiderSample, admin));

    verify(userMgr, times(1)).getAllUsersInAdminsCommunity(admin.getUsername());
  }

  @Test
  void withoutRequestContextMembershipIsLoadedPerCheck() {
    stubCommunity(communityMember);

    for (Sample memberSample : samplesOwnedBy(communityMember, 2)) {
      assertTrue(invPermissionUtils.canUserReadInventoryRecord(memberSample, admin));
    }

    verify(userMgr, times(2)).getAllUsersInAdminsCommunity(admin.getUsername());
  }

  @Test
  void adminWithNoCommunityLoadsOnce() {
    stubCommunity();
    bindNewRequest();

    Sample adminSample = TestFactory.createBasicSampleOutsideContainer(admin);
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(adminSample, admin));
    Sample otherSample = TestFactory.createBasicSampleOutsideContainer(communityMember);
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(otherSample, admin));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(otherSample, admin));

    verify(userMgr, times(1)).getAllUsersInAdminsCommunity(admin.getUsername());
  }

  @Test
  void throwingLoaderIsNotCached() {
    when(userMgr.getAllUsersInAdminsCommunity(admin.getUsername()))
        .thenThrow(new IllegalArgumentException("User must be an admin"))
        .thenReturn(new ArrayList<>(List.of(communityMember)));
    bindNewRequest();
    Sample memberSample = TestFactory.createBasicSampleOutsideContainer(communityMember);

    assertThrows(
        IllegalArgumentException.class,
        () -> invPermissionUtils.canUserReadInventoryRecord(memberSample, admin));
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(memberSample, admin));

    verify(userMgr, times(2)).getAllUsersInAdminsCommunity(admin.getUsername());
  }

  @Test
  void freshRequestSeesChangedMembership() {
    when(userMgr.getAllUsersInAdminsCommunity(admin.getUsername()))
        .thenReturn(new ArrayList<>(List.of(communityMember)))
        .thenReturn(new ArrayList<>(List.of(outsider)));
    Sample memberSample = TestFactory.createBasicSampleOutsideContainer(communityMember);
    Sample outsiderSample = TestFactory.createBasicSampleOutsideContainer(outsider);

    bindNewRequest();
    assertEquals(
        List.of(admin.getUsername(), communityMember.getUsername()),
        invPermissionUtils.getOwnersVisibleWithUserRole(admin));
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(memberSample, admin));

    bindNewRequest();
    assertEquals(
        List.of(admin.getUsername(), outsider.getUsername()),
        invPermissionUtils.getOwnersVisibleWithUserRole(admin));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(memberSample, admin));
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(outsiderSample, admin));
  }

  @Test
  void regularUserGroupAndSharingChecksUnchanged() {
    User pi = TestFactory.createAnyUserWithRole("pi", Constants.PI_ROLE);
    User member = TestFactory.createAnyUser("member");
    TestFactory.createAnyGroup(pi, member);
    User otherPi = TestFactory.createAnyUserWithRole("otherPi", Constants.PI_ROLE);
    Group whitelistedGroup = TestFactory.createAnyGroup(otherPi, outsider);
    User stranger = TestFactory.createAnyUser("stranger");

    Sample groupSample = TestFactory.createBasicSampleOutsideContainer(member);
    Sample whitelistSample = TestFactory.createBasicSampleOutsideContainer(member);
    whitelistSample.setSharingMode(InventorySharingMode.WHITELIST);
    whitelistSample.setSharingACL(
        RecordSharingACL.createACLForUserOrGroup(whitelistedGroup, PermissionType.READ));

    bindNewRequest();
    assertTrue(invPermissionUtils.canUserEditInventoryRecord(groupSample, pi));
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(groupSample, pi));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(groupSample, outsider));
    assertFalse(invPermissionUtils.canUserEditInventoryRecord(groupSample, stranger));

    // the PI keeps read access through their role but loses edit access through sharing
    assertTrue(invPermissionUtils.canUserReadInventoryRecord(whitelistSample, pi));
    assertFalse(invPermissionUtils.canUserEditInventoryRecord(whitelistSample, pi));
    assertTrue(invPermissionUtils.canUserEditInventoryRecord(whitelistSample, outsider));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(whitelistSample, stranger));

    verifyNoInteractions(userMgr);
  }

  @Test
  void regularUserGroupMembershipBuiltOncePerRequest() {
    User user = TestFactory.createAnyUser("user");
    User member1 = TestFactory.createAnyUser("member1");
    User member2 = TestFactory.createAnyUser("member2");
    Group spyGroup1 =
        spy(
            TestFactory.createAnyGroup(
                TestFactory.createAnyUserWithRole("pi1", Constants.PI_ROLE), member1));
    Group spyGroup2 =
        spy(
            TestFactory.createAnyGroup(
                TestFactory.createAnyUserWithRole("pi2", Constants.PI_ROLE), member2));
    joinAsDefaultMember(user, spyGroup1);
    joinAsDefaultMember(user, spyGroup2);

    bindNewRequest();
    for (Sample sample : samplesOwnedBy(member1, 10)) {
      assertTrue(invPermissionUtils.canUserReadInventoryRecord(sample, user));
    }
    for (Sample sample : samplesOwnedBy(member2, 10)) {
      assertTrue(invPermissionUtils.canUserReadInventoryRecord(sample, user));
    }
    Sample outsiderSample = TestFactory.createBasicSampleOutsideContainer(outsider);
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(outsiderSample, user));

    verify(spyGroup1, times(1)).getMembers();
    verify(spyGroup2, times(1)).getMembers();
    verifyNoInteractions(userMgr);
  }

  /** Adds the user to the group through the given (spied) group instance. */
  private static void joinAsDefaultMember(User user, Group group) {
    UserGroup ug = new UserGroup(user, group, RoleInGroup.DEFAULT);
    group.getUserGroups().add(ug);
    user.getUserGroups().add(ug);
  }
}
