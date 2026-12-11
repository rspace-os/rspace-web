package com.researchspace.webapp.controller;

import static org.apache.commons.lang3.RandomStringUtils.randomAlphabetic;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.Organisation;
import com.researchspace.model.Role;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.permissions.IGroupPermissionUtils;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.GroupManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageOrRequestCreatorManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import java.security.Principal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.ui.ExtendedModelMap;

@ExtendWith(MockitoExtension.class)
public class GroupControllerTest {
  @Mock UserManager userMgr;
  @Mock GroupManager grpMgr;
  @Mock IPermissionUtils permissionUtils;
  @Mock ApplicationEventPublisher publisher;
  @Mock Principal principal;
  @Mock IPropertyHolder properties;
  @Mock IGroupPermissionUtils groupPermissionUtils;
  @Mock SystemPropertyPermissionManager systemPropertyPermissionUtils;
  @Mock SystemPropertyPermissionManager systemPropertyPermissionManager;
  @Mock MessageOrRequestCreatorManager requestCreateMgr;

  @InjectMocks GroupController grpController;

  User userPI = TestFactory.createAnyUserWithRole("pi", Role.PI_ROLE.getName());
  User userA = TestFactory.createAnyUserWithRole("userA", Role.USER_ROLE.getName());
  User userB = TestFactory.createAnyUserWithRole("userB", Role.USER_ROLE.getName());
  Group group = TestFactory.createAnyGroup(userPI, new User[] {userA});
  MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());

  @BeforeEach
  public void setUp() throws Exception {
    grpController.setMessageSource(messages);

    Set<Group> cononectedGroups = new HashSet<>();
    cononectedGroups.add(group);
    userA.setConnectedGroups(cononectedGroups);
    userB.setConnectedGroups(new HashSet<>());
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void renameGroup() {
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(userPI);
    when(grpMgr.getGroup(1L)).thenReturn(group);
    AjaxReturnObject<String> response = grpController.renameGroup(new ExtendedModelMap(), 1L, "");
    assertNotNull(response.getError());

    response =
        grpController.renameGroup(
            new ExtendedModelMap(), 1L, randomAlphabetic(BaseRecord.DEFAULT_VARCHAR_LENGTH + 1));
    assertNotNull(response.getError());
    assertEquals(
        messages.getMessage(
            "errors.maxLength",
            new Object[] {
              messages.getMessage("label.name"), Organisation.MAX_INDEXABLE_UTF_LENGTH
            }),
        response.getError().getAllErrorMessagesAsStringsSeparatedBy(""));
    Mockito.verifyNoInteractions(publisher);
    verify(grpMgr, never()).saveGroup(group, false, userPI);

    response =
        grpController.renameGroup(
            new ExtendedModelMap(), 1L, randomAlphabetic(BaseRecord.DEFAULT_VARCHAR_LENGTH));
    assertNull(response.getError());
    verify(grpMgr).saveGroup(group, false, userPI);
  }

  @Test
  public void getGroupForPI() {
    when(userMgr.getUserByUsername(any())).thenReturn(userPI);
    when(grpMgr.getGroupWithCommunities(1L)).thenReturn(group);
    when(properties.isProfileHidingEnabled()).thenReturn(false);
    when(groupPermissionUtils.subjectCanAlterGroupRole(any(), any(), any())).thenReturn(false);
    when(permissionUtils.isPermitted(any(), any(), any())).thenReturn(true);
    when(systemPropertyPermissionUtils.isPropertyAllowed(any(Group.class), anyString()))
        .thenReturn(true);

    String response = null;

    try {
      response = grpController.viewGroup(new ExtendedModelMap(), 1L, principal);
    } catch (Exception e) {
      fail(e.getMessage());
    }

    assertEquals(GroupController.GROUPS_VIEW_NAME, response);
  }

  @Test
  public void getGroupForGroupMember() {
    when(userMgr.getUserByUsername(any())).thenReturn(userA);
    when(grpMgr.getGroupWithCommunities(1L)).thenReturn(group);
    when(properties.isProfileHidingEnabled()).thenReturn(false);
    when(groupPermissionUtils.subjectCanAlterGroupRole(any(), any(), any())).thenReturn(false);
    when(permissionUtils.isPermitted(any(), any(), any())).thenReturn(true);
    when(systemPropertyPermissionUtils.isPropertyAllowed(any(Group.class), anyString()))
        .thenReturn(true);

    String response = null;

    try {
      response = grpController.viewGroup(new ExtendedModelMap(), 1L, principal);
    } catch (Exception e) {
      fail(e.getMessage());
    }

    assertEquals(GroupController.GROUPS_VIEW_NAME, response);
  }

  @Test
  public void getGroupForNonGroupMember() {
    when(userMgr.getUserByUsername(any())).thenReturn(userB);
    when(grpMgr.getGroupWithCommunities(1L)).thenReturn(group);
    when(properties.isProfileHidingEnabled()).thenReturn(false);
    when(groupPermissionUtils.subjectCanAlterGroupRole(any(), any(), any())).thenReturn(false);
    when(permissionUtils.isPermitted(any(), any(), any())).thenReturn(false);
    when(systemPropertyPermissionUtils.isPropertyAllowed(any(Group.class), anyString()))
        .thenReturn(false);

    String response = null;

    try {
      response = grpController.viewGroup(new ExtendedModelMap(), 1L, principal);
    } catch (Exception e) {
      fail(e.getMessage());
    }

    assertEquals(GroupController.GROUPS_VIEW_PUBLIC_NAME, response);
  }

  @Test
  public void changeRoleToLabAdminInCollabGroupSkipsViewAll() {
    group.setGroupType(GroupType.COLLABORATION_GROUP);
    stubChangeRole();

    grpController.changeRole(1L, 2L, RoleInGroup.RS_LAB_ADMIN.name(), true);

    verify(grpMgr).setRoleForUser(1L, 2L, RoleInGroup.RS_LAB_ADMIN.name(), userPI);
    verify(grpMgr, never())
        .authorizeLabAdminToViewAll(anyLong(), any(User.class), anyLong(), anyBoolean());
  }

  @Test
  public void changeRoleToLabAdminInLabGroupAuthorisesViewAll() {
    stubChangeRole();

    grpController.changeRole(1L, 2L, RoleInGroup.RS_LAB_ADMIN.name(), true);

    verify(grpMgr).authorizeLabAdminToViewAll(2L, userPI, 1L, true);
  }

  @Test
  public void addUserSkipsAutoshareForExistingMember() {
    Group form = stubSysadminAddsUserBToAutoshareGroup();
    when(grpMgr.addUserToGroupIfNotMember("userB", 1L, RoleInGroup.DEFAULT)).thenReturn(false);

    String response = grpController.addUser(principal, form, null);

    assertEquals(messages.getMessage("groups.edit.addUsers.success"), response);
    verify(grpMgr, never()).enableAutoshareForUser(any(), any());
  }

  @Test
  public void addUserTreatsDuplicateKeyFromConcurrentAddAsExistingMember() {
    Group form = stubSysadminAddsUserBToAutoshareGroup();
    when(grpMgr.addUserToGroupIfNotMember("userB", 1L, RoleInGroup.DEFAULT))
        .thenThrow(new DataIntegrityViolationException("Duplicate entry"));
    when(grpMgr.findByUserId(3L))
        .thenReturn(List.of(new UserGroup(userB, group, RoleInGroup.DEFAULT)));

    String response = grpController.addUser(principal, form, null);

    assertEquals(messages.getMessage("groups.edit.addUsers.success"), response);
    verify(grpMgr, never()).enableAutoshareForUser(any(), any());
  }

  @Test
  public void addUserRethrowsDuplicateKeyErrorWhenUserIsNotAMember() {
    Group form = stubSysadminAddsUserBToAutoshareGroup();
    when(grpMgr.addUserToGroupIfNotMember("userB", 1L, RoleInGroup.DEFAULT))
        .thenThrow(new DataIntegrityViolationException("Duplicate entry"));
    when(grpMgr.findByUserId(3L)).thenReturn(List.of());

    assertThrows(
        DataIntegrityViolationException.class, () -> grpController.addUser(principal, form, null));
  }

  @Test
  public void addUserInvitesToCollabGroupWhenRequestOmitsGroupType() {
    Group form = stubSysadminAddsUserBToAutoshareGroup();
    group.setGroupType(GroupType.COLLABORATION_GROUP);

    grpController.addUser(principal, form, null);

    verify(grpMgr, never()).addUserToGroupIfNotMember(anyString(), anyLong(), any());
    verify(requestCreateMgr).createRequest(any(), any(), any(), any(), any());
  }

  private Group stubSysadminAddsUserBToAutoshareGroup() {
    group.setId(1L);
    group.setAutoshareEnabled(true);
    userB.setId(3L);
    userB.setContentInitialized(true);
    User sysadmin = TestFactory.createAnyUserWithRole("sysadmin", Role.SYSTEM_ROLE.getName());
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(sysadmin);
    when(userMgr.getUserByUsername("userB")).thenReturn(userB);
    when(grpMgr.getGroup(1L)).thenReturn(group);
    Group form = new Group();
    form.setId(1L);
    form.setMemberString(List.of("userB"));
    return form;
  }

  private void stubChangeRole() {
    userA.setId(2L);
    when(grpMgr.getGroup(1L)).thenReturn(group);
    when(userMgr.getAuthenticatedUserInSession()).thenReturn(userPI);
    when(userMgr.get(2L)).thenReturn(userA);
    when(groupPermissionUtils.subjectCanAlterGroupRole(group, userPI, userA)).thenReturn(true);
  }
}
