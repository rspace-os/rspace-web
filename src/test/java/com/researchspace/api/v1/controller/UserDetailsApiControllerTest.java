package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiUser;
import com.researchspace.licensews.LicenseServerUnavailableException;
import com.researchspace.model.User;
import com.researchspace.service.LicenseService;
import com.researchspace.service.inventory.ContainerApiManager;
import com.researchspace.testutils.TestFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class UserDetailsApiControllerTest {

  @Mock ContainerApiManager containerMgr;
  @Mock LicenseService licenseService;
  @InjectMocks UserDetailsApiController controller;

  @Test
  public void whoamiReturnsUserWithUnknownLicenseStatusWhenLicenseServerIsUnavailable() {
    User user = TestFactory.createAnyUser("anyUser");
    when(containerMgr.getWorkbenchIdForUser(user)).thenReturn(5L);
    when(licenseService.isLicenseActive()).thenThrow(new LicenseServerUnavailableException());

    ApiUser apiUser = controller.getCurrentUserDetails(user);

    assertEquals(user.getUsername(), apiUser.getUsername());
    assertEquals(5L, apiUser.getWorkbenchId());
    assertNull(apiUser.getLicenseActive());
  }
}
