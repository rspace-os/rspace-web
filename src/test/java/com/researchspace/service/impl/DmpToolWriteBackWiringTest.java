package com.researchspace.service.impl;

import static com.researchspace.service.IntegrationsHandler.DMPTOOL_APP_NAME;
import static com.researchspace.service.IntegrationsHandler.PROVIDER_USER_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.oauth.UserConnection;
import com.researchspace.model.oauth.UserConnectionId;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.repository.LinkedDMP;
import com.researchspace.service.DMPManager;
import com.researchspace.service.IntegrationsHandler;
import com.researchspace.service.SystemPropertyManager;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.UserConnectionManager;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The application context wires the DMPtool reporter into plan write-back. */
class DmpToolWriteBackWiringTest extends SpringTransactionalTest {

  private @Autowired DMPUpdateHandler dmpUpdateHandler;
  private @Autowired DMPManager dmpManager;
  private @Autowired IntegrationsHandler integrationsHandler;
  private @Autowired SystemPropertyManager systemPropertyManager;
  private @Autowired UserConnectionManager userConnectionManager;

  @Test
  void connectedDmpToolPlanCanBeUpdated() {
    User sysadmin = logoutAndLoginAsSysAdmin();
    systemPropertyManager.save(
        SystemPropertyName.DMPTOOL_AVAILABLE, HierarchicalPermission.ALLOWED, sysadmin);
    User user = createInitAndLoginAnyUser();
    IntegrationInfo info = integrationsHandler.getIntegration(user, DMPTOOL_APP_NAME);
    info.setEnabled(true);
    integrationsHandler.updateIntegrationInfo(user, info);
    UserConnection connection = new UserConnection();
    connection.setId(new UserConnectionId(user.getUsername(), DMPTOOL_APP_NAME, PROVIDER_USER_ID));
    connection.setAccessToken("made-up-token");
    userConnectionManager.save(connection);
    DMPUser plan =
        dmpManager.save(
            new DMPUser(user, new DmpDto("12345", "A plan", DMPSource.DMP_TOOL, null, null)));

    List<LinkedDMP> linkable = dmpUpdateHandler.linkablePlans(user);

    assertEquals(1, linkable.size());
    assertEquals(plan.getId(), linkable.get(0).getDmpUserInternalId());
    assertEquals("OK", linkable.get(0).getWriteBackStatus());
  }
}
