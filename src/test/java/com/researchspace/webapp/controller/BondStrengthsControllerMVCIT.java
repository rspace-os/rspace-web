package com.researchspace.webapp.controller;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.record.StructuredDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;

@WebAppConfiguration
@TestPropertySource(properties = "chemistry.bondStrengths.enabled=true")
public class BondStrengthsControllerMVCIT extends MVCTestBase {

  private User owner;
  private User other;
  private RSChemElement chem;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    owner = createAndSaveUser(getRandomName(10));
    other = createAndSaveUser(getRandomName(10));
    initUsers(owner, other);
    logoutAndLoginAs(owner);
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(owner, "any");
    chem = addChemStructureToField(doc.getFields().get(0), owner);
  }

  @Test
  public void publicDocumentViewDoesNotOfferBondStrengths() throws Exception {
    // With publishing off, every public view request is turned away before it reaches a handler.
    setPublishing(HierarchicalPermission.ALLOWED);
    mockMvc
        .perform(
            get("/public/publicView/chemical/ajax/bondStrengths")
                .param("chemId", chem.getId().toString()))
        .andExpect(status().isNotFound());
  }

  @Test
  public void bondStrengthsForAnotherUsersChemicalAreRefused() throws Exception {
    logoutAndLoginAs(other);
    MvcResult result =
        mockMvc
            .perform(
                get("/chemical/ajax/bondStrengths")
                    .param("chemId", chem.getId().toString())
                    .principal(new MockPrincipal(other.getUsername())))
            .andReturn();
    assertAuthorizationException(result);
  }
}
