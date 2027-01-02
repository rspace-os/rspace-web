package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.researchspace.model.User;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.ChemistryService;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import java.security.Principal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
public class BondStrengthsControllerTest {
  @Mock private UserManager userMgr;
  @Mock private ChemistryService chemistryService;
  @Mock private IPropertyHolder properties;
  @InjectMocks private BondStrengthsController controller;
  private User user;
  private Principal principal;

  @BeforeEach
  public void setUp() {
    user = TestFactory.createAnyUser("user");
    principal = user::getUsername;
  }

  @Test
  public void bondStrengthsAreHiddenWhileTheDeploymentPropertyIsOff() {
    when(properties.isBondStrengthsEnabled()).thenReturn(false);

    ResponseEntity<AjaxReturnObject<JsonNode>> response =
        controller.getBondStrengths(1L, null, principal);

    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    verifyNoInteractions(chemistryService);
  }

  @Test
  public void bondStrengthsAreReturnedWhenTheDeploymentPropertyIsOn() {
    JsonNode result = JsonNodeFactory.instance.objectNode().put("supported", true);
    when(userMgr.getUserByUsername(user.getUsername())).thenReturn(user);
    when(properties.isBondStrengthsEnabled()).thenReturn(true);
    when(chemistryService.getBondStrengths(1L, 3, user)).thenReturn(result);

    assertEquals(result, controller.getBondStrengths(1L, 3, principal).getBody().getData());
  }
}
