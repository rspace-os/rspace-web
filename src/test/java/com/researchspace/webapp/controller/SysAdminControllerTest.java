package com.researchspace.webapp.controller;

import static com.researchspace.Constants.SYSADMIN_ROLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.Constants;
import com.researchspace.admin.service.SysAdminManager;
import com.researchspace.admin.service.UsageListingDTO;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.licenseserver.model.License;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.dto.UserBasicInfo;
import com.researchspace.model.dtos.IControllerInputValidator;
import com.researchspace.model.dtos.UserRoleChangeCmnd;
import com.researchspace.model.views.GroupListResult;
import com.researchspace.model.views.ServiceOperationResult;
import com.researchspace.model.views.UserStatistics;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.CommunityServiceManager;
import com.researchspace.service.FormsAndTemplatesUsage;
import com.researchspace.service.IReauthenticator;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.LicenseService;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.ReauthenticationResult;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.UserDeletionManager;
import com.researchspace.service.UserDeletionPolicy;
import com.researchspace.service.UserDeletionPolicy.UserTypeRestriction;
import com.researchspace.service.UserManager;
import com.researchspace.service.UserRoleHandler;
import com.researchspace.service.UserStatisticsManager;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.testutils.TestFactory;
import java.security.Principal;
import java.util.Collections;
import java.util.List;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockServletContext;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;

@ExtendWith(MockitoExtension.class)
public class SysAdminControllerTest {
  @Mock UserManager userManager;
  @Mock SysAdminManager sysMgr;
  @Mock private SystemPropertyPermissionManager systemPropertyPermissionManager;
  @Mock LicenseService licenseService;
  @Mock UserStatisticsManager userStatisticsManager;
  @Mock IPropertyHolder properties;
  @Mock UserDeletionManager delMgr;
  @Mock UserExportHandler userExportHandler;
  @Mock CommunityServiceManager commService;
  @Mock IReauthenticator reauthenticator;
  @Mock IControllerInputValidator inputValidator;
  @Mock UserRoleHandler userRoleHandler;
  @InjectMocks SysAdminController ctrller;
  private User sysadmin;

  @BeforeEach
  public void setUp() throws Exception {
    ctrller.messages = new MessageSourceUtils(new JsonMessageSource());
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void busyPasswordCheckOnAPromptSaysBusyAndChangesNothing() {
    sysadmin = TestFactory.createAnyUserWithRole("sys", SYSADMIN_ROLE);
    MockServletContext context = new MockServletContext();
    context.setAttribute(UserSessionTracker.USERS_KEY, new UserSessionTracker());
    ctrller.setServletContext(context);
    when(userManager.getAuthenticatedUserInSession()).thenReturn(sysadmin);
    when(reauthenticator.reauthenticate(sysadmin, "pw")).thenReturn(ReauthenticationResult.BUSY);
    UserRoleChangeCmnd cmd = new UserRoleChangeCmnd();
    cmd.setUserId(2L);
    cmd.setSysadminPassword("pw");
    BindingResult errors = new BeanPropertyBindingResult(cmd, "cmd");

    ctrller.grantPIRoleSubmit(cmd, errors);

    assertEquals(
        "errors.reauthentication.busy", errors.getFieldError("sysadminPassword").getCode());
    Mockito.verifyNoInteractions(userRoleHandler);
  }

  @Test
  public void listRunAsUsersAsksForElevenCandidates() {
    sysadmin = TestFactory.createAnyUserWithRole("sys", SYSADMIN_ROLE);
    List<UserBasicInfo> candidates = List.of(TestFactory.createAnyUser("user1").toBasicInfo());
    when(userManager.getAuthenticatedUserInSession()).thenReturn(sysadmin);
    when(userManager.searchRunAsCandidates(sysadmin, "principal", "abc", 11))
        .thenReturn(candidates);

    assertEquals(candidates, ctrller.getAllUsers(() -> "principal", "abc").getData());
    verify(userManager, never()).getAll();
    verify(userManager, never()).searchUsers(any());
  }

  @Test
  public void noUserExportIfUserRemovableCheckFails() {
    sysadmin = TestFactory.createAnyUserWithRole("sys", SYSADMIN_ROLE);

    when(userManager.getAuthenticatedUserInSession()).thenReturn(sysadmin);
    when(properties.getDeleteUser()).thenReturn(Boolean.TRUE.toString());
    when(delMgr.isUserRemovable(2L, noRestriction(), sysadmin))
        .thenReturn(new ServiceOperationResult<User>(null, false, "failed"));
    ctrller.removeUserAccount(2L);
    Mockito.verifyNoInteractions(userExportHandler);
    verify(delMgr, Mockito.never()).removeUser(2L, noRestriction(), sysadmin);
  }

  @Test
  public void deleteUserRequiresSetDeploymentProperty() {
    sysadmin = TestFactory.createAnyUserWithRole("sys", SYSADMIN_ROLE);

    when(properties.getDeleteUser()).thenReturn(Boolean.FALSE.toString());
    assertThrows(IllegalStateException.class, () -> ctrller.removeUserAccount(2L));
    Mockito.verifyNoInteractions(userExportHandler);
    verify(delMgr, Mockito.never()).removeUser(2L, noRestriction(), sysadmin);
  }

  @Test
  public void formsAndTemplatesUsageIsReturned() {
    sysadmin = TestFactory.createAnyUserWithRole("sys", SYSADMIN_ROLE);
    when(properties.getDeleteUser()).thenReturn(Boolean.TRUE.toString());
    when(userManager.getAuthenticatedUserInSession()).thenReturn(sysadmin);
    when(delMgr.getFormsAndTemplatesUsage(2L)).thenReturn(new FormsAndTemplatesUsage(true, false));

    assertEquals(new FormsAndTemplatesUsage(true, false), ctrller.getFormsAndTemplatesUsage(2L));
  }

  @Test
  public void formsAndTemplatesUsageRequiresSetDeploymentProperty() {
    when(properties.getDeleteUser()).thenReturn(Boolean.FALSE.toString());

    assertThrows(IllegalStateException.class, () -> ctrller.getFormsAndTemplatesUsage(2L));
    Mockito.verifyNoInteractions(delMgr);
  }

  @Test
  public void formsAndTemplatesUsageRequiresSysadmin() {
    User communityAdmin = TestFactory.createAnyUserWithRole("admin", Constants.ADMIN_ROLE);
    when(properties.getDeleteUser()).thenReturn(Boolean.TRUE.toString());
    when(userManager.getAuthenticatedUserInSession()).thenReturn(communityAdmin);

    assertThrows(AuthorizationException.class, () -> ctrller.getFormsAndTemplatesUsage(2L));
    Mockito.verifyNoInteractions(delMgr);
  }

  @Test
  public void groupListResult() {
    Community comm = TestFactory.createACommunity();
    User piUser = TestFactory.createAnyUserWithRole("pi", Constants.PI_ROLE);
    Group grpGroup = TestFactory.createAnyGroup(piUser);
    comm.addLabGroup(grpGroup);
    when(commService.getCommunityWithAdminsAndGroups(1L)).thenReturn(comm);
    AjaxReturnObject<List<GroupListResult>> resultAjaxReturnObject = ctrller.getLabGroups(1L);
    assertThat(resultAjaxReturnObject.getData()).hasSize(1);
    assertNotNull(resultAjaxReturnObject.getData().get(0).getPiFullname());

    // handle group with no PI. e.g. an empty group
    assertTrue(grpGroup.removeMember(piUser));
    resultAjaxReturnObject = ctrller.getLabGroups(1L);
    assertThat(resultAjaxReturnObject.getData()).hasSize(1);
    assertEquals("No PI set", resultAjaxReturnObject.getData().get(0).getPiAffiliation());
    assertEquals("No PI set", resultAjaxReturnObject.getData().get(0).getPiFullname());
  }

  private UserDeletionPolicy noRestriction() {
    return new UserDeletionPolicy(UserTypeRestriction.NO_RESTRICTION);
  }

  @Test
  public void testNullLicenseIsOK() {
    sysadmin = TestFactory.createAnyUserWithRole("sys", SYSADMIN_ROLE);
    Principal mockPrincipal = sysadmin::getUsername;
    PaginationCriteria<User> pgcrit = PaginationCriteria.createDefaultForClass(User.class);
    when(userManager.getUserByUsername(sysadmin.getUniqueName())).thenReturn(sysadmin);
    when(sysMgr.getUserUsageInfo(sysadmin, pgcrit))
        .thenReturn(new SearchResultsImpl<>(Collections.emptyList(), pgcrit, 0));
    final int totalEnabledusers = 4;
    when(userStatisticsManager.getUserStats(Mockito.anyInt()))
        .thenReturn(new UserStatistics(5, totalEnabledusers, 1, 3));
    when(licenseService.getLicense()).thenReturn(null);
    UsageListingDTO usage = ctrller.getUsersAndUsageListing(mockPrincipal, pgcrit, null);
    assertNotNull(usage);
    assertEquals(SysAdminController.UNKNOWN, usage.getUserStats().getAvailableSeats());
    // and ok case
    License license = new License();
    license.setTotalUserSeats(20);
    when(licenseService.getLicense()).thenReturn(license);
    usage = ctrller.getUsersAndUsageListing(mockPrincipal, pgcrit, null);
    assertEquals("16", usage.getUserStats().getAvailableSeats());
  }
}
