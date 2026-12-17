package com.researchspace.auth;

import static com.researchspace.model.Role.PI_ROLE;
import static com.researchspace.testutils.TestFactory.createAnyGroup;
import static com.researchspace.testutils.TestFactory.createAnyUser;
import static com.researchspace.testutils.TestFactory.createAnyUserWithRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.ConstraintPermissionResolver;
import com.researchspace.service.GroupManager;
import com.researchspace.service.UserManager;
import java.util.List;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RSpaceRealmTest {

  private @Mock UserManager userMgr;
  private @Mock GroupManager groupMgr;
  private @InjectMocks RSpaceRealm realm;

  private User member;

  @BeforeEach
  void setUp() {
    member = createAnyUser("member");
    member.setId(1L);
    createAnyGroup(createAnyUserWithRole("pi", PI_ROLE.getName()), member);
    when(userMgr.getUserByUsername("member", true)).thenReturn(member);
  }

  @Test
  void membershipsAreNotLoadedWhenTheCountMatches() {
    when(groupMgr.countByUserId(1L)).thenReturn((long) member.getUserGroups().size());

    realm.doGetAuthorizationInfo(principals());

    verify(groupMgr, never()).findByUserId(any());
  }

  @Test
  void membershipsMissingFromTheUserAddTheirPermissions() {
    Group otherGroup = createAnyGroup(createAnyUserWithRole("otherPi", PI_ROLE.getName()));
    otherGroup.addPermission("RECORD:READ:id=2");
    UserGroup missing = new UserGroup(member, otherGroup, RoleInGroup.DEFAULT);
    missing.addPermission(
        (ConstraintBasedPermission)
            new ConstraintPermissionResolver().resolvePermission("RECORD:WRITE:id=3"));
    when(groupMgr.countByUserId(1L)).thenReturn(member.getUserGroups().size() + 1L);
    when(groupMgr.findByUserId(1L)).thenReturn(List.of(missing));

    AuthorizationInfo info = realm.doGetAuthorizationInfo(principals());

    assertThat(info.getObjectPermissions())
        .containsAll(otherGroup.getPermissions())
        .containsAll(missing.getPermissions());
  }

  private SimplePrincipalCollection principals() {
    return new SimplePrincipalCollection("member", realm.getName());
  }
}
