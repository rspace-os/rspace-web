package com.researchspace.service.dmp;

import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.model.repository.PlanReference;
import com.researchspace.service.DMPManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PlanReferenceResolverTest {

  private static final String FIXTURES = "src/test/resources/TestResources/dmpSources/";

  @Mock private DMPManager dmpManager;
  @Mock private FileStore fileStore;

  private final User user = createAnyUser("planOwner");
  private PlanReferenceResolver resolver;

  @BeforeEach
  void setUp() {
    resolver =
        new PlanReferenceResolver(
            dmpManager, fileStore, new MessageSourceUtils(new JsonMessageSource()));
  }

  @ParameterizedTest
  @CsvSource({
    "DMP_TOOL, dmptool-plan.json, https://doi.org/10.48321/D1X",
    "DMP_TOOL, dmptool-plan-second-item.json, https://doi.org/10.48321/D1X",
    "DMP_ONLINE, dmponline-plan.json, https://dmponline.dcc.ac.uk/api/v1/plans/12345",
    "DMP_ONLINE, dmponline-plan-v2.json, https://dmponline.dcc.ac.uk/api/v2/plans/12345",
    "ARGOS, argos-plan.json, https://doi.org/10.5281/zenodo.123",
    "DMP_ASSISTANT, dmp-assistant-plan-root-dmp.json, https://dmp-pgd.ca/api/v2/plans/12",
  })
  void identifierIsReadFromThePlansStoredFileAsPublished(
      DMPSource source, String file, String expected) throws Exception {
    givenPlans(plan(1L, source, null, null));
    givenPlanFile(file);

    assertEquals(expected, resolveOne().identifier());
  }

  @Test
  void argosFileWithoutDoiAndNoStoredLinksIsListedWithoutIdentifier() throws Exception {
    givenPlans(plan(1L, DMPSource.ARGOS, null, null));
    givenPlanFile("argos-plan-without-doi.json");

    PlanReference reference = resolveOne();

    assertNull(reference.identifier());
    assertEquals("title1", reference.title());
    assertEquals("Argos", reference.platformName());
  }

  @Test
  void dmpAssistantPlanWithoutStoredLinkIsReadFromItsSavedResponse() throws Exception {
    givenPlans(plan(1L, DMPSource.DMP_ASSISTANT, null, null));
    givenPlanFile("dmp-assistant-plan.json");

    assertEquals("https://dmp-pgd.ca/api/v2/plans/12", resolveOne().identifier());
  }

  @Test
  void dmpAssistantPlanFallsBackToItsStoredPlanLinkAsStored() throws Exception {
    givenPlans(plan(1L, DMPSource.DMP_ASSISTANT, null, "https://dmp-pgd.ca/api/v2/plans/12"));
    givenPlanFile("empty-plan.json");

    assertEquals("https://dmp-pgd.ca/api/v2/plans/12", resolveOne().identifier());
  }

  @Test
  void dswPlanOnAnInternalHostKeepsItsLink() {
    givenPlans(plan(1L, DMPSource.DSW, null, "https://dsw.internal/projects/abc"));

    assertEquals("https://dsw.internal/projects/abc", resolveOne().identifier());
  }

  @Test
  void dswPlanUsesItsStoredPlanLinkAsStored() {
    givenPlans(plan(1L, DMPSource.DSW, null, "https://dsw.example.org/projects/abc"));

    assertEquals("https://dsw.example.org/projects/abc", resolveOne().identifier());
  }

  @Test
  void storedDoiLinkThatIsNotAWebAddressFallsBackToThePlanLink() {
    givenPlans(plan(1L, DMPSource.DSW, "not a link", "https://dsw.example.org/projects/abc"));

    assertEquals("https://dsw.example.org/projects/abc", resolveOne().identifier());
  }

  @ParameterizedTest
  @ValueSource(strings = {"ftp://x/y", "javascript:alert(1)"})
  void storedPlanLinkThatIsNotAnHttpAddressGivesNoIdentifier(String link) {
    givenPlans(plan(1L, DMPSource.DSW, null, link));

    assertNull(resolveOne().identifier());
  }

  @Test
  void unreadableFileFallsBackToTheStoredDoiLink() throws Exception {
    givenPlans(plan(1L, DMPSource.DMP_TOOL, "https://doi.org/10.48321/D2Y", null));
    givenPlanFile("dmptool-plan.pdf");

    assertEquals("https://doi.org/10.48321/D2Y", resolveOne().identifier());
  }

  @Test
  void unreadableFileAndNoStoredLinksIsListedWithoutIdentifier() throws Exception {
    givenPlans(plan(1L, DMPSource.DMP_TOOL, null, null));
    givenPlanFile("dmptool-plan.pdf");

    PlanReference reference = resolveOne();

    assertNull(reference.identifier());
    assertEquals("DMPTool", reference.platformName());
  }

  @Test
  void bareStoredDoiBecomesADoiLink() {
    givenPlans(plan(1L, DMPSource.DSW, "10.48321/D3Z", null));

    assertEquals("https://doi.org/10.48321/D3Z", resolveOne().identifier());
  }

  @Test
  void unknownSourceUsesStoredLinksWithoutReadingTheFileAndHasNoPlatformName() {
    givenPlans(plan(1L, DMPSource.UNKNOWN, null, "https://plans.example.org/7"));

    PlanReference reference = resolveOne();

    assertEquals("https://plans.example.org/7", reference.identifier());
    assertEquals("", reference.platformName());
    verifyNoInteractions(fileStore);
  }

  @Test
  void tickedIdThatIsNotTheUsersPlanIsLeftOut() {
    givenPlans(
        plan(1L, DMPSource.DSW, null, "https://dsw.example.org/1"),
        plan(2L, DMPSource.DSW, null, "https://dsw.example.org/2"));

    List<PlanReference> references = resolver.resolve(user, List.of(2L, 99L));

    assertEquals(1, references.size());
    assertEquals("title2", references.get(0).title());
  }

  @Test
  void noTickedPlanFoundGivesAnEmptyList() {
    givenPlans(plan(1L, DMPSource.DSW, null, null));

    assertTrue(resolver.resolve(user, List.of(99L)).isEmpty());
  }

  @Test
  void noTickedIdsReadsNothing() {
    assertTrue(resolver.resolve(user, List.of()).isEmpty());
    assertTrue(resolver.resolve(user, null).isEmpty());
    verifyNoInteractions(dmpManager, fileStore);
  }

  private PlanReference resolveOne() {
    List<PlanReference> references = resolver.resolve(user, List.of(1L));
    assertEquals(1, references.size());
    return references.get(0);
  }

  private void givenPlans(DMPUser... plans) {
    when(dmpManager.findDMPsForUser(user)).thenReturn(List.of(plans));
  }

  private void givenPlanFile(String fileName) throws Exception {
    when(fileStore.findFile(any())).thenReturn(new File(FIXTURES + fileName));
  }

  private DMPUser plan(long id, DMPSource source, String doiLink, String dmpLink) {
    DMPUser plan = new DMPUser(user, new DmpDto("id" + id, "title" + id, source, doiLink, dmpLink));
    ReflectionTestUtils.setField(plan, "id", id);
    plan.setDmpDownloadFile(new EcatDocumentFile());
    return plan;
  }
}
