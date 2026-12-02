package com.researchspace.service.impl;

import static com.researchspace.model.apps.App.APP_DATAVERSE;
import static com.researchspace.model.apps.App.APP_ZENODO;
import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.researchspace.archive.ArchiveResult;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.apps.App;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.model.dtos.RaidGroupAssociationDTO;
import com.researchspace.model.dtos.RaidUpdateResult;
import com.researchspace.model.repository.RepoDepositConfig;
import com.researchspace.model.repository.RepoDepositMeta;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.LicenseDefs;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.DMPManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.dmp.DepositReport;
import com.researchspace.service.dmp.PlanReportResult;
import com.researchspace.service.dmp.PlanReportStatus;
import com.researchspace.service.dmp.ValueOutcome;
import com.researchspace.service.raid.RaIDDoiNotFoundException;
import com.researchspace.service.raid.RaIDServiceClientAdapter;
import com.researchspace.testutils.SystemPropertyTestFactory;
import com.researchspace.testutils.VelocityTestUtils;
import com.researchspace.webapp.integrations.raid.RaIDReferenceDTO;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import org.apache.commons.lang3.StringUtils;
import org.apache.velocity.app.VelocityEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
public class AsyncDepositorImplTest {
  private static final String DRYAD_DOI = "doi%3A10.5061%2Fdryad.abc123";

  @Mock CommunicationManager comm;
  private @Mock RaIDServiceClientAdapter mockRaidServiceClientAdapter;
  private @Mock DMPUpdateHandler dmpUpdateHandler;
  private @Mock DMPManager dmpManager;
  private @Mock FileStore fileStore;
  private @Mock IRepository repository;
  AsyncDepositorImpl depositor;

  VelocityEngine engine;
  AsyncDepositorImplTSS underTest;
  User anyUser;
  File testFile;

  class AsyncDepositorImplTSS extends AsyncDepositorImpl {

    boolean updateDMPsCalled = false;

    @Override
    void updateDMPS(
        RepositoryOperationResult result,
        App app,
        User subject,
        RepoDepositConfig repoDepositConfig) {
      this.updateDMPsCalled = true;
    }
  }

  @BeforeEach
  public void setUp() throws Exception {
    underTest = new AsyncDepositorImplTSS();
    engine =
        VelocityTestUtils.setupVelocity(
            "src/main/resources/velocityTemplates/messageAndNotificationEmails");
    underTest.setVelocity(engine);
    underTest.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    underTest.setCommMgr(comm);
    underTest.setRaIDServiceClientAdapter(mockRaidServiceClientAdapter);
    anyUser = createAnyUser("any");
    testFile = File.createTempFile("test", ".txt");

    depositor = new AsyncDepositorImpl();
    depositor.setVelocity(engine);
    depositor.setMessages(new MessageSourceUtils(new JsonMessageSource()));
    depositor.setCommMgr(comm);
    depositor.setDmpUpdateHandler(dmpUpdateHandler);
    depositor.setDoiHosts("doi.org, dx.doi.org");
  }

  @Test
  public void testMessageNoLink() {
    RepositoryOperationResult result = new RepositoryOperationResult(true, "hello", null, null);
    underTest.postDeposit(
        result,
        SystemPropertyTestFactory.createAnyApp(),
        anyUser,
        testFile,
        new RepoDepositConfig());
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            Mockito.contains("hello"),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    Mockito.verifyNoInteractions(mockRaidServiceClientAdapter);
    assertTrue(underTest.updateDMPsCalled);
  }

  @Test
  void depositMessageIsShownAsShortenedText() {
    RepositoryOperationResult result =
        new RepositoryOperationResult(false, "<b>refused</b>" + "x".repeat(2000), null, null);
    underTest.postDeposit(
        result,
        SystemPropertyTestFactory.createAnyApp(),
        anyUser,
        testFile,
        new RepoDepositConfig());
    ArgumentCaptor<String> notification = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            notification.capture(),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    assertThat(notification.getValue())
        .contains("&lt;b&gt;refused&lt;/b&gt;")
        .doesNotContain("<b>")
        .doesNotContain("x".repeat(1000));
  }

  @Test
  void messageIsShortenedAfterEscapingWithoutSplittingAnEscapedCharacter() {
    assertEquals("a &amp; b", AsyncDepositorImpl.escapedAndShortened("a & b"));
    assertEquals(
        "&lt;".repeat(249) + "...", AsyncDepositorImpl.escapedAndShortened("<".repeat(500)));
  }

  @Test
  void invalidLicenseUrlIsShownToTheUser() throws Exception {
    RepoDepositMeta meta = new RepoDepositMeta();
    meta.setAuthors(List.of());
    meta.setContacts(List.of());
    meta.setLicenseUrl("not a url");
    meta.setLicenseName("Custom");
    RepoDepositConfig config = new RepoDepositConfig();
    config.setMeta(meta);
    IRepository repository = Mockito.mock(IRepository.class);
    ArchiveResult archive = new ArchiveResult();

    RepositoryOperationResult result =
        underTest
            .depositArchive(
                SystemPropertyTestFactory.createAnyApp(),
                anyUser,
                repository,
                config,
                null,
                CompletableFuture.completedFuture(archive))
            .get();

    assertEquals(
        "Submitting the deposit failed: not a url is not a valid URL", result.getMessage());
    Mockito.verifyNoInteractions(repository);
  }

  @Test
  void dmpNotFoundIsShownToTheUser() throws Exception {
    IRepository repository = Mockito.mock(IRepository.class);
    RepoDepositConfig config = depositConfigWithArgosDmp(2L);

    RepositoryOperationResult result = depositArchive(repository, config);

    assertEquals(
        "Submitting the deposit failed: Could not find the selected DMP", result.getMessage());
    Mockito.verifyNoInteractions(repository);
  }

  @Test
  void dmpWithoutDoiIsShownToTheUser() throws Exception {
    File dmpJson = File.createTempFile("argos-dmp", ".json");
    dmpJson.deleteOnExit();
    Files.writeString(dmpJson.toPath(), "{\"dois\": []}");
    FileStore fileStore = Mockito.mock(FileStore.class);
    when(fileStore.findFile(any())).thenReturn(dmpJson);
    ReflectionTestUtils.setField(underTest, "fileStore", fileStore);
    IRepository repository = Mockito.mock(IRepository.class);
    RepoDepositConfig config = depositConfigWithArgosDmp(1L);

    RepositoryOperationResult result = depositArchive(repository, config);

    assertEquals(
        "Submitting the deposit failed: The selected DMP doesn't have a DOI", result.getMessage());
    Mockito.verifyNoInteractions(repository);
  }

  /** Enables Argos with one DMP (id 1) for the user, and selects the DMP with the given id. */
  private RepoDepositConfig depositConfigWithArgosDmp(long selectedDmpId) throws IOException {
    IntegrationsHandler integrations = Mockito.mock(IntegrationsHandler.class);
    when(integrations.getIntegration(anyUser, IntegrationsHandler.ARGOS_APP_NAME))
        .thenReturn(integration(true));
    when(integrations.getIntegration(anyUser, IntegrationsHandler.DMPTOOL_APP_NAME))
        .thenReturn(integration(false));
    ReflectionTestUtils.setField(underTest, "integrationsHandler", integrations);

    DMPUser dmp = Mockito.mock(DMPUser.class);
    when(dmp.getId()).thenReturn(1L);
    if (selectedDmpId == 1) {
      when(dmp.getDmpDownloadFile()).thenReturn(Mockito.mock(EcatDocumentFile.class));
    }
    DMPManager dmpManager = Mockito.mock(DMPManager.class);
    when(dmpManager.findDMPsForUser(eq(anyUser))).thenReturn(List.of(dmp));
    ReflectionTestUtils.setField(underTest, "dmpManager", dmpManager);

    RepoDepositMeta meta = new RepoDepositMeta();
    meta.setAuthors(List.of());
    meta.setContacts(List.of());
    meta.setLicenseUrl(LicenseDefs.NO_LICENSE_URL);
    meta.setTags(List.of());
    RepoDepositConfig config = new RepoDepositConfig();
    config.setMeta(meta);
    config.setSelectedDMPs(List.of(selectedDmpId));
    return config;
  }

  private static IntegrationInfo integration(boolean enabledAndAvailable) {
    IntegrationInfo info = new IntegrationInfo();
    info.setEnabled(enabledAndAvailable);
    info.setAvailable(enabledAndAvailable);
    return info;
  }

  private RepositoryOperationResult depositArchive(IRepository repository, RepoDepositConfig config)
      throws Exception {
    return underTest
        .depositArchive(
            SystemPropertyTestFactory.createAnyApp(),
            anyUser,
            repository,
            config,
            null,
            CompletableFuture.completedFuture(new ArchiveResult()))
        .get();
  }

  @Test
  public void testMessageLink() throws MalformedURLException {
    RepositoryOperationResult result =
        new RepositoryOperationResult(
            true,
            "hello",
            new URL("http://www.bbc.co.uk"),
            new URL("http://doi.org/10.12384/ACHFAT"));
    underTest.postDeposit(
        result,
        SystemPropertyTestFactory.createAnyApp(),
        anyUser,
        testFile,
        new RepoDepositConfig());
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            (Mockito.contains("http://www.bbc.co.uk")),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    Mockito.verifyNoMoreInteractions(comm);
    assertTrue(underTest.updateDMPsCalled);
    Mockito.verifyNoInteractions(mockRaidServiceClientAdapter);
  }

  @Test
  void repositoryUrlIsEscaped() throws MalformedURLException {
    RepositoryOperationResult result =
        new RepositoryOperationResult(
            true, "hello", new URL("https://repo.example/a\"><b>x</b>"), null);
    underTest.postDeposit(
        result,
        SystemPropertyTestFactory.createAnyApp(),
        anyUser,
        testFile,
        new RepoDepositConfig());
    ArgumentCaptor<String> notification = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            notification.capture(),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    assertThat(notification.getValue())
        .contains("href=\"https://repo.example/a&quot;&gt;&lt;b&gt;x&lt;/b&gt;\"")
        .doesNotContain("<b>");
  }

  @Test
  public void testMessageDoiLinkWithRaidAndDataverse()
      throws MalformedURLException,
          URISyntaxException,
          JsonProcessingException,
          ExecutionException,
          InterruptedException {
    // GIVEN
    String repoName = "Dataverse";
    String expectedResultUrl =
        "https://dataverse.org/dataset.xhtml?persistentId=doi:10.70122/FK2/FNGEGH";
    String expectedDoiLink = "https://doi.org/10.70122/FK2/FNGEGH";
    String expectedRaidIdentifier = "https://raid.org/10.12345/ERTY88";
    String expectedRaidUrl = "https://demo.app.raid.org.au/raid/10.12345/ERTY88";
    String originalRaidUrl = "https://demo.static.raid.org.au/raid/10.12345/ERTY88";
    RaIDReferenceDTO expectedRaidReference =
        new RaIDReferenceDTO("serverAlias1", "RaidTitle", expectedRaidIdentifier, originalRaidUrl);
    when(mockRaidServiceClientAdapter.addRaIDRelatedObject(
            anyUser.getUsername(), expectedRaidReference, expectedDoiLink))
        .thenReturn(true);

    RepoDepositConfig raidDepositConfig = new RepoDepositConfig();
    raidDepositConfig.setExportToRaid(true);
    raidDepositConfig.setAppName(APP_DATAVERSE);
    raidDepositConfig.setRaidAssociated(
        new RaidGroupAssociationDTO(1L, "RSpaceProjectName", expectedRaidReference));

    RaidUpdateResult expectedRaidUpdateResult =
        new RaidUpdateResult(
            true, repoName, expectedRaidIdentifier, expectedRaidUrl, expectedDoiLink);
    Future<RepositoryOperationResult> futureRepoOperationResult =
        CompletableFuture.completedFuture(
            new RepositoryOperationResult(
                true, "", new URL(expectedResultUrl), new URL(expectedDoiLink)));

    // WHEN
    Future<RaidUpdateResult> futureRaidUpdateResult =
        underTest.reportDoiToRaid(
            new App(APP_DATAVERSE, repoName, true),
            futureRepoOperationResult,
            anyUser,
            raidDepositConfig);

    // THEN
    Mockito.verify(mockRaidServiceClientAdapter)
        .addRaIDRelatedObject(anyUser.getUsername(), expectedRaidReference, expectedDoiLink);
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            (Mockito.contains(expectedDoiLink)),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    RaidUpdateResult actualRaidUpdateResult = futureRaidUpdateResult.get();
    assertEquals(expectedRaidUpdateResult, actualRaidUpdateResult);
  }

  @Test
  public void testMessageDoiLinkWithRaidAndZenodo()
      throws MalformedURLException,
          URISyntaxException,
          JsonProcessingException,
          ExecutionException,
          InterruptedException {
    // GIVEN
    String repoName = "Zenodo";
    String expectedResultUrl = "https://zenodo.org/records/18663592";
    String expectedDoiLink = "https://doi.org/10.70122/FK2/FNGEGH";
    String expectedRaidIdentifier = "https://raid.org/10.12345/ERTY88";
    String expectedRaidUrl = "https://demo.app.raid.org.au/raid/10.12345/ERTY88";
    String originalRaidUrl = "https://demo.static.raid.org.au/raid/10.12345/ERTY88";
    RaIDReferenceDTO expectedRaidReference =
        new RaIDReferenceDTO("serverAlias1", "RaidTitle", expectedRaidIdentifier, originalRaidUrl);
    when(mockRaidServiceClientAdapter.addRaIDRelatedObject(
            anyUser.getUsername(), expectedRaidReference, expectedDoiLink))
        .thenReturn(true);

    RepoDepositConfig raidDepositConfig = new RepoDepositConfig();
    raidDepositConfig.setExportToRaid(true);
    raidDepositConfig.setAppName(APP_ZENODO);
    raidDepositConfig.setRaidAssociated(
        new RaidGroupAssociationDTO(1L, "RSpaceProjectName", expectedRaidReference));

    RaidUpdateResult expectedRaidUpdateResult =
        new RaidUpdateResult(
            true, repoName, expectedRaidIdentifier, expectedRaidUrl, expectedDoiLink);
    Future<RepositoryOperationResult> futureRepoOperationResult =
        CompletableFuture.completedFuture(
            new RepositoryOperationResult(
                true, "", new URL(expectedResultUrl), new URL(expectedDoiLink)));

    // WHEN
    Future<RaidUpdateResult> futureRaidUpdateResult =
        underTest.reportDoiToRaid(
            new App(APP_ZENODO, repoName, true),
            futureRepoOperationResult,
            anyUser,
            raidDepositConfig);

    // THEN
    Mockito.verify(mockRaidServiceClientAdapter)
        .addRaIDRelatedObject(anyUser.getUsername(), expectedRaidReference, expectedDoiLink);
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            (Mockito.contains(expectedDoiLink)),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    RaidUpdateResult actualRaidUpdateResult = futureRaidUpdateResult.get();
    assertEquals(expectedRaidUpdateResult, actualRaidUpdateResult);
  }

  @Test
  public void testMessageDoiLinkWhenRaidUpdateFails()
      throws MalformedURLException,
          URISyntaxException,
          JsonProcessingException,
          ExecutionException,
          InterruptedException {
    // GIVEN
    String repoName = "Zenodo";
    String expectedResultUrl = "https://zenodo.org/records/18663592";
    String expectedDoiLink = "https://doi.org/10.5281/zenodo.18663592";
    String expectedRaidIdentifier = "https://raid.org/10.12345/ERTY88";
    String expectedRaidUrl = "https://demo.app.raid.org.au/raid/10.12345/ERTY88";
    String originalRaidUrl = "https://demo.static.raid.org.au/raid/10.12345/ERTY88";
    RaIDReferenceDTO expectedRaidReference =
        new RaIDReferenceDTO("serverAlias1", "RaidTitle", expectedRaidIdentifier, originalRaidUrl);
    when(mockRaidServiceClientAdapter.addRaIDRelatedObject(
            anyUser.getUsername(), expectedRaidReference, expectedDoiLink))
        .thenThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST));

    RepoDepositConfig raidDepositConfig = new RepoDepositConfig();
    raidDepositConfig.setExportToRaid(true);
    raidDepositConfig.setAppName(APP_ZENODO);
    raidDepositConfig.setRaidAssociated(
        new RaidGroupAssociationDTO(1L, "RSpaceProjectName", expectedRaidReference));

    RaidUpdateResult expectedRaidUpdateResult =
        new RaidUpdateResult(
            false, repoName, expectedRaidIdentifier, expectedRaidUrl, expectedDoiLink);
    Future<RepositoryOperationResult> futureRepoOperationResult =
        CompletableFuture.completedFuture(
            new RepositoryOperationResult(
                true, "", new URL(expectedResultUrl), new URL(expectedDoiLink)));

    // WHEN
    Future<RaidUpdateResult> futureRaidUpdateResult =
        underTest.reportDoiToRaid(
            new App(APP_ZENODO, repoName, true),
            futureRepoOperationResult,
            anyUser,
            raidDepositConfig);

    // THEN
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            (Mockito.contains(expectedDoiLink)),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    RaidUpdateResult actualRaidUpdateResult = futureRaidUpdateResult.get();
    assertEquals(expectedRaidUpdateResult, actualRaidUpdateResult);
  }

  @Test
  public void testMessageExplainsRefusedDoiWhenRaidCannotFindIt()
      throws MalformedURLException,
          URISyntaxException,
          JsonProcessingException,
          ExecutionException,
          InterruptedException {
    // GIVEN
    String repoName = "Zenodo";
    String expectedResultUrl = "https://zenodo.org/records/18663592";
    String expectedDoiLink = "https://doi.org/10.5281/zenodo.18663592";
    String expectedRaidIdentifier = "https://raid.org/10.12345/ERTY88";
    String expectedRaidUrl = "https://demo.app.raid.org.au/raid/10.12345/ERTY88";
    String originalRaidUrl = "https://demo.static.raid.org.au/raid/10.12345/ERTY88";
    RaIDReferenceDTO expectedRaidReference =
        new RaIDReferenceDTO("serverAlias1", "RaidTitle", expectedRaidIdentifier, originalRaidUrl);
    when(mockRaidServiceClientAdapter.addRaIDRelatedObject(
            anyUser.getUsername(), expectedRaidReference, expectedDoiLink))
        .thenThrow(
            new RaIDDoiNotFoundException(
                "uri not found", new HttpClientErrorException(HttpStatus.BAD_REQUEST)));

    RepoDepositConfig raidDepositConfig = new RepoDepositConfig();
    raidDepositConfig.setExportToRaid(true);
    raidDepositConfig.setAppName(APP_ZENODO);
    raidDepositConfig.setRaidAssociated(
        new RaidGroupAssociationDTO(1L, "RSpaceProjectName", expectedRaidReference));

    RaidUpdateResult expectedRaidUpdateResult =
        new RaidUpdateResult(
            false, repoName, expectedRaidIdentifier, expectedRaidUrl, expectedDoiLink, true);
    Future<RepositoryOperationResult> futureRepoOperationResult =
        CompletableFuture.completedFuture(
            new RepositoryOperationResult(
                true, "", new URL(expectedResultUrl), new URL(expectedDoiLink)));

    // WHEN
    Future<RaidUpdateResult> futureRaidUpdateResult =
        underTest.reportDoiToRaid(
            new App(APP_ZENODO, repoName, true),
            futureRepoOperationResult,
            anyUser,
            raidDepositConfig);

    // THEN
    Mockito.verify(comm)
        .systemNotify(
            Mockito.any(NotificationType.class),
            (Mockito.contains("RAiD refused the DOI because it could not find it")),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    RaidUpdateResult actualRaidUpdateResult = futureRaidUpdateResult.get();
    assertEquals(expectedRaidUpdateResult, actualRaidUpdateResult);
  }

  @Test
  void depositReportUsesDoiLinkOnlyWhenThereIsOne() throws Exception {
    RepositoryOperationResult result =
        new RepositoryOperationResult(
            true, "", new URL("https://figshare.com/s/abc"), new URL("https://doi.org/10.1/x"));

    DepositReport report = depositor.buildDepositReport(result, "Figshare", App.APP_FIGSHARE);

    assertEquals(
        new DepositReport("Figshare", new URL("https://doi.org/10.1/x"), null, true), report);
  }

  @Test
  void depositReportUsesRepositoryLinkWithoutDoi() throws Exception {
    RepositoryOperationResult result =
        new RepositoryOperationResult(true, "", new URL("https://figshare.com/s/abc"), null);

    DepositReport report = depositor.buildDepositReport(result, "Figshare", App.APP_FIGSHARE);

    assertEquals(
        new DepositReport("Figshare", null, new URL("https://figshare.com/s/abc"), false), report);
  }

  @ParameterizedTest
  @CsvSource({
    "https://doi.org/10.1/x, true",
    "https://DX.doi.org/10.1/x, true",
    "https://hdl.handle.net/1902.1/12345, false",
    "https://doi.org.example/10.1/x, false"
  })
  void depositReportCallsOnlyALinkOnAConfiguredHostADoiLink(String link, boolean doi)
      throws Exception {
    RepositoryOperationResult result = new RepositoryOperationResult(true, "", null, new URL(link));

    assertEquals(
        doi, depositor.buildDepositReport(result, "Dataverse", App.APP_DATAVERSE).sendsDoiLink());
  }

  @Test
  void upperCaseDoiHostIsADoiLinkUnderTurkishLocale() throws Exception {
    RepositoryOperationResult result =
        new RepositoryOperationResult(true, "", null, new URL("https://DOI.ORG/10.1/x"));
    Locale before = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag("tr-TR"));
    try {
      assertTrue(
          depositor.buildDepositReport(result, "Dataverse", App.APP_DATAVERSE).sendsDoiLink());
    } finally {
      Locale.setDefault(before);
    }
  }

  @Test
  void configuredDoiHostReplacesTheDefaultHosts() throws Exception {
    depositor.setDoiHosts("localhost");
    RepositoryOperationResult result =
        new RepositoryOperationResult(true, "", null, new URL("http://localhost:9099/doi/10.1/x"));

    assertTrue(depositor.buildDepositReport(result, "Zenodo", App.APP_ZENODO).sendsDoiLink());
  }

  @Test
  void depositReportIsEmptyWithoutDoiOrRepositoryLink() {
    RepositoryOperationResult result = new RepositoryOperationResult(true, "", null, null);

    assertEquals(
        new DepositReport("Figshare", null, null, false),
        depositor.buildDepositReport(result, "Figshare", App.APP_FIGSHARE));
  }

  @ParameterizedTest
  @CsvSource({
    "https://datadryad.org/stash/edit/"
        + DRYAD_DOI
        + "/editCode, https://datadryad.org/stash/dataset/"
        + DRYAD_DOI,
    "https://datadryad.org/stash/edit/"
        + DRYAD_DOI
        + ", https://datadryad.org/stash/dataset/"
        + DRYAD_DOI,
    "https://datadryad.org/edit/"
        + DRYAD_DOI
        + "/editCode, https://datadryad.org/dataset/"
        + DRYAD_DOI,
    "https://datadryad.org/edit/" + DRYAD_DOI + ", https://datadryad.org/dataset/" + DRYAD_DOI,
    "http://localhost:9154/edit/"
        + DRYAD_DOI
        + "/editCode, http://localhost:9154/dataset/"
        + DRYAD_DOI,
    "https://www.datadryad.org/stash/edit/"
        + DRYAD_DOI
        + "/editCode?x=1,"
        + " https://www.datadryad.org/stash/dataset/"
        + DRYAD_DOI,
  })
  void dryadEditLinkBecomesLandingPageOnItsOwnHost(String link, String expected) throws Exception {
    assertEquals(
        new URL(expected),
        depositor.buildDepositReport(dryadResult(link), "Dryad", App.APP_DRYAD).accessUrl());
  }

  @ParameterizedTest
  @CsvSource({
    "https://datadryad.org/dataset/" + DRYAD_DOI,
    "https://datadryad.org/stash/dataset/" + DRYAD_DOI,
  })
  void dryadLandingPageIsSentUnchanged(String link) throws Exception {
    assertEquals(
        new URL(link),
        depositor.buildDepositReport(dryadResult(link), "Dryad", App.APP_DRYAD).accessUrl());
  }

  @ParameterizedTest
  @CsvSource({
    "https://datadryad.org/stash/edit?doi=" + DRYAD_DOI + "&edit_code=secret",
    "https://datadryad.org/dataset/" + DRYAD_DOI + "?edit_code=secret",
    "https://datadryad.org/dataset/" + DRYAD_DOI + "#secret",
    "https://user:secret@datadryad.org/dataset/" + DRYAD_DOI,
    "https://datadryad.org/other/" + DRYAD_DOI,
  })
  void dryadLinkThatIsNotAKnownLandingPageSendsNothing(String link) throws Exception {
    assertNull(depositor.buildDepositReport(dryadResult(link), "Dryad", App.APP_DRYAD).accessUrl());
  }

  @ParameterizedTest
  @CsvSource({
    "https://datadryad.org/dryad/edit/" + DRYAD_DOI + "/editCode",
    "https://datadryad.org/stash/other/edit/" + DRYAD_DOI + "/editCode",
    "https://datadryad.org/edit/",
    "https://datadryad.org/stash/edit//editCode",
    "https://datadryad.org/stash/edit/dataset/" + DRYAD_DOI,
  })
  void unrecognisedDryadEditLinkSendsNothing(String link) throws Exception {
    assertNull(depositor.buildDepositReport(dryadResult(link), "Dryad", App.APP_DRYAD).accessUrl());
  }

  @Test
  void planNotificationFollowsDepositNotificationWithOneLinePerOutcome() throws Exception {
    URL doi = new URL("https://doi.org/10.1/x");
    RepoDepositConfig cfg = configWithPlans(App.APP_DATAVERSE, 1L);
    when(dmpUpdateHandler.report(
            new DepositReport("Dataverse", doi, null, true), anyUser, List.of(1L)))
        .thenReturn(
            List.of(
                reported("Written <plan>", new ValueOutcome(doi.toString(), true, null)),
                reported("Failed plan", new ValueOutcome(doi.toString(), false, "Denied.")),
                withStatus("Empty plan", DMPSource.DMP_TOOL, PlanReportStatus.NOTHING_TO_SEND),
                withStatus("Online plan", DMPSource.DMP_ONLINE, PlanReportStatus.NOT_SUPPORTED),
                withStatus("Off plan", DMPSource.DMP_TOOL, PlanReportStatus.PLATFORM_OFF),
                withStatus(
                    "Unconnected plan", DMPSource.DMP_TOOL, PlanReportStatus.NOT_CONNECTED)));

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", new URL("https://dv.example/ds"), doi),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        cfg);

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    InOrder inOrder = Mockito.inOrder(comm);
    inOrder
        .verify(comm, Mockito.times(2))
        .systemNotify(
            Mockito.eq(NotificationType.PROCESS_COMPLETED),
            messages.capture(),
            Mockito.eq(anyUser.getUsername()),
            Mockito.eq(true));
    assertThat(messages.getAllValues().get(0)).contains("Your deposit to repository Dataverse");
    String planMessage = messages.getAllValues().get(1);
    assertThat(planMessage)
        .contains(
            "Written &lt;plan&gt; (DMPTool)",
            "<a href=\"https://doi.org/10.1/x\">https://doi.org/10.1/x</a> was added to the plan.",
            "<a href=\"https://doi.org/10.1/x\">https://doi.org/10.1/x</a> could not be added."
                + " Denied. You can add this link to the plan by hand.",
            "Dataverse returned no link that RSpace could add to the plan, so nothing was added.",
            "Online plan (DMPonline)",
            "RSpace cannot yet update plans on DMPonline, so the plan was not updated.",
            "DMPTool is switched off, so the plan was not updated.",
            "DMPTool is not connected, so the plan was not updated.",
            "The DOI link for this deposit is <a href=\"https://doi.org/10.1/x\">"
                + "https://doi.org/10.1/x</a>.",
            "You can open your deposit on Dataverse at <a href=\"https://dv.example/ds\">"
                + "https://dv.example/ds</a>.")
        .doesNotContain("Written <plan>");
  }

  @Test
  void hostileTextIsEscapedInPlanNotification() throws Exception {
    String hostileLink = "https://repo.example/ds?x=\"><script>alert(1)</script>";
    when(dmpUpdateHandler.report(
            new DepositReport("Repo<b>", null, null, false), anyUser, List.of(1L)))
        .thenReturn(
            List.of(reported("A plan", new ValueOutcome(hostileLink, false, "<img src=x>."))));

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", null, null),
        new App(APP_DATAVERSE, "Repo<b>", true),
        anyUser,
        null,
        configWithPlans(App.APP_DATAVERSE, 1L));

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    assertThat(messages.getAllValues().get(1))
        .contains(
            "Repo&lt;b&gt;",
            "&lt;img src=x&gt;.",
            "https://repo.example/ds?x=&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;")
        .doesNotContain("Repo<b>", "<img", "<script>");
  }

  @Test
  void unknownSourcePlanIsNamedWithoutPlatformAndSaysItWasNotUpdated() throws Exception {
    String planMessage =
        planNotificationFor(
            List.of(withStatus("Old plan", DMPSource.UNKNOWN, PlanReportStatus.UNKNOWN_SOURCE)));

    assertThat(planMessage)
        .contains(
            "<li>Old plan<br/>RSpace does not know which service this plan came from, so it was"
                + " not updated.</li>")
        .doesNotContain("Old plan (");
  }

  @Test
  void dryadEditLinkIsMadePublicWhateverCaseTheRequestUsesForDryad() throws Exception {
    URL landing = new URL("https://datadryad.org/dataset/" + DRYAD_DOI);
    when(dmpUpdateHandler.report(Mockito.any(), Mockito.eq(anyUser), Mockito.eq(List.of(1L))))
        .thenReturn(List.of());

    depositor.postDeposit(
        dryadResult("https://datadryad.org/edit/" + DRYAD_DOI + "/editCode"),
        new App(App.APP_DRYAD, "Dryad", true),
        anyUser,
        null,
        configWithPlans(App.APP_DRYAD.toUpperCase(), 1L));

    Mockito.verify(dmpUpdateHandler)
        .report(new DepositReport("Dryad", null, landing, false), anyUser, List.of(1L));
  }

  @Test
  void planNotificationCallsAHandleAPersistentLinkNotADoi() throws Exception {
    URL landing = new URL("https://dv.example/ds");
    URL handle = new URL("https://hdl.handle.net/1902.1/12345");
    when(dmpUpdateHandler.report(
            new DepositReport("Dataverse", handle, null, false), anyUser, List.of(1L)))
        .thenReturn(List.of(reported("A plan", new ValueOutcome(handle.toString(), true, null))));

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", landing, handle),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        configWithPlans(App.APP_DATAVERSE, 1L));

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    assertThat(messages.getAllValues().get(1))
        .contains("The persistent link for this deposit is <a href=\"" + handle + "\">")
        .doesNotContain("DOI");
  }

  @Test
  void planNotificationHasNoDoiParagraphWithoutDoi() throws Exception {
    URL landing = new URL("https://dv.example/ds");
    when(dmpUpdateHandler.report(
            new DepositReport("Dataverse", null, landing, false), anyUser, List.of(1L)))
        .thenReturn(List.of(reported("A plan", new ValueOutcome(landing.toString(), true, null))));

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", landing, null),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        configWithPlans(App.APP_DATAVERSE, 1L));

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    assertThat(messages.getAllValues().get(1))
        .contains("was added to the plan.")
        .doesNotContain("The DOI link for this deposit is", "You can open your deposit");
  }

  @Test
  void failedOutcomeWithoutValueRendersNoEmptyLink() throws Exception {
    RepoDepositConfig cfg = configWithPlans(App.APP_DATAVERSE, 1L);
    when(dmpUpdateHandler.report(
            new DepositReport("Dataverse", null, null, false), anyUser, List.of(1L)))
        .thenReturn(List.of(reported("A plan", new ValueOutcome(null, false, "It failed."))));

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", null, null),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        cfg);

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    assertThat(messages.getAllValues().get(1))
        .contains("The plan could not be updated. It failed.")
        .doesNotContain("href=\"\"", "by hand");
  }

  @Test
  void everyPlanIsListedHoweverManyThereAre() throws Exception {
    List<PlanReportResult> results = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      results.add(
          reported(
              StringUtils.leftPad("plan " + i, 100, 'x'),
              new ValueOutcome("https://doi.org/10.1/x", true, null)));
    }

    String planMessage = planNotificationFor(results);

    assertThat(planMessage).contains("to the plans you selected.");
    for (int i = 0; i < 12; i++) {
      assertThat(planMessage).contains("xplan " + i + " (DMPTool)");
    }
  }

  @Test
  void introNamesASinglePlan() throws Exception {
    String planMessage =
        planNotificationFor(
            List.of(reported("A plan", new ValueOutcome("https://doi.org/10.1/x", true, null))));

    assertThat(planMessage)
        .contains("RSpace tried to add your deposit on \"Dataverse\" to the plan you selected.")
        .doesNotContain("no longer exist");
  }

  @Test
  void tickedPlanThatNoLongerExistsIsNamedNextToTheFoundPlan() throws Exception {
    String planMessage =
        planNotificationFor(
            List.of(reported("A plan", new ValueOutcome("https://doi.org/10.1/x", true, null))),
            1L,
            2L);

    assertThat(planMessage)
        .contains(
            "to the plans you selected.",
            "A plan (DMPTool)",
            "A plan you selected no longer exists, so it was not updated.");
  }

  @Test
  void noTickedPlanFoundGivesNotificationWithOnlyTheMissingPlansLine() throws Exception {
    String planMessage = planNotificationFor(List.of(), 1L, 2L);

    assertThat(planMessage)
        .contains("2 plans you selected no longer exist, so they were not updated.")
        .doesNotContain("<li>");
  }

  private String planNotificationFor(List<PlanReportResult> results, Long... ticked)
      throws Exception {
    List<Long> tickedIds = ticked.length == 0 ? List.of(1L) : List.of(ticked);
    URL doi = new URL("https://doi.org/10.1/x");
    when(dmpUpdateHandler.report(
            new DepositReport("Dataverse", doi, null, true), anyUser, tickedIds))
        .thenReturn(results);

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", null, doi),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        configWithPlans(App.APP_DATAVERSE, tickedIds.toArray(new Long[0])));

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    return messages.getAllValues().get(1);
  }

  @Test
  void noPlanNotificationWhenNoPlanIsTicked() throws Exception {
    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", new URL("https://dv.example/ds"), null),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        new RepoDepositConfig());

    Mockito.verify(comm)
        .systemNotify(Mockito.any(), Mockito.anyString(), Mockito.any(), Mockito.anyBoolean());
    Mockito.verifyNoInteractions(dmpUpdateHandler);
  }

  @Test
  void noPlanNotificationWhenDepositFailed() throws Exception {
    depositor.postDeposit(
        new RepositoryOperationResult(false, "failed", null, null),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        configWithPlans(App.APP_DATAVERSE, 1L));

    Mockito.verify(comm)
        .systemNotify(Mockito.any(), Mockito.anyString(), Mockito.any(), Mockito.anyBoolean());
    Mockito.verifyNoInteractions(dmpUpdateHandler);
  }

  @Test
  void writeBackErrorIsReportedToTheUserAndDoesNotEscapePostDeposit() throws Exception {
    when(dmpUpdateHandler.report(Mockito.any(), Mockito.eq(anyUser), Mockito.eq(List.of(1L))))
        .thenThrow(new IllegalStateException("boom"));

    assertDoesNotThrow(
        () ->
            depositor.postDeposit(
                new RepositoryOperationResult(true, "done", null, new URL("https://doi.org/1/x")),
                new App(APP_DATAVERSE, "Data<verse>", true),
                anyUser,
                null,
                configWithPlans(App.APP_DATAVERSE, 1L)));

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    assertEquals(
        "RSpace could not update the plan you selected after your deposit on"
            + " \"Data&lt;verse&gt;\". You can add the deposit to it by hand.",
        messages.getAllValues().get(1).trim());
  }

  @Test
  void writeBackErrorForTwoTickedPlansNamesThePlans() throws Exception {
    when(dmpUpdateHandler.report(Mockito.any(), Mockito.eq(anyUser), Mockito.eq(List.of(1L, 2L))))
        .thenThrow(new IllegalStateException("boom"));

    depositor.postDeposit(
        new RepositoryOperationResult(true, "done", null, new URL("https://doi.org/1/x")),
        new App(APP_DATAVERSE, "Dataverse", true),
        anyUser,
        null,
        configWithPlans(App.APP_DATAVERSE, 1L, 2L));

    ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), messages.capture(), Mockito.any(), Mockito.anyBoolean());
    assertEquals(
        "RSpace could not update the plans you selected after your deposit on"
            + " \"Dataverse\". You can add the deposit to them by hand.",
        messages.getAllValues().get(1).trim());
  }

  @Test
  void failureToSendTheWriteBackErrorDoesNotEscapePostDeposit() throws Exception {
    when(dmpUpdateHandler.report(Mockito.any(), Mockito.eq(anyUser), Mockito.eq(List.of(1L))))
        .thenThrow(new IllegalStateException("boom"));
    Mockito.doReturn(null)
        .doThrow(new IllegalStateException("no notification"))
        .when(comm)
        .systemNotify(Mockito.any(), Mockito.anyString(), Mockito.any(), Mockito.anyBoolean());

    assertDoesNotThrow(
        () ->
            depositor.postDeposit(
                new RepositoryOperationResult(true, "done", null, new URL("https://doi.org/1/x")),
                new App(APP_DATAVERSE, "Dataverse", true),
                anyUser,
                null,
                configWithPlans(App.APP_DATAVERSE, 1L)));
  }

  @Test
  void failureToSendThePlanUpdateNotificationDoesNotEscapePostDeposit() throws Exception {
    URL doi = new URL("https://doi.org/1/x");
    when(dmpUpdateHandler.report(Mockito.any(), Mockito.eq(anyUser), Mockito.eq(List.of(1L))))
        .thenReturn(List.of(reported("A plan", new ValueOutcome(doi.toString(), true, null))));
    Mockito.doReturn(null)
        .doThrow(new IllegalStateException("no notification"))
        .when(comm)
        .systemNotify(Mockito.any(), Mockito.anyString(), Mockito.any(), Mockito.anyBoolean());

    assertDoesNotThrow(
        () ->
            depositor.postDeposit(
                new RepositoryOperationResult(true, "done", null, doi),
                new App(APP_DATAVERSE, "Dataverse", true),
                anyUser,
                null,
                configWithPlans(App.APP_DATAVERSE, 1L)));

    Mockito.verify(comm, Mockito.times(2))
        .systemNotify(Mockito.any(), Mockito.anyString(), Mockito.any(), Mockito.anyBoolean());
  }

  @Test
  void twoTickedPlansOnDataverseAreDepositedWithoutPlanDoiAndBothAreReported() throws Exception {
    wireDepositor();
    givenDepositSucceeds();
    RepoDepositConfig cfg = depositConfigWithPlans(App.APP_DATAVERSE, 1L, 2L);

    RepositoryOperationResult result =
        depositor
            .depositArchive(
                new App(APP_DATAVERSE, "Dataverse", true),
                anyUser,
                repository,
                cfg,
                null,
                CompletableFuture.completedFuture(new ArchiveResult()))
            .get();

    assertTrue(result.isSucceeded());
    ArgumentCaptor<SubmissionMetadata> metadata = ArgumentCaptor.forClass(SubmissionMetadata.class);
    Mockito.verify(repository)
        .submitDeposit(Mockito.any(), Mockito.any(), metadata.capture(), Mockito.any());
    assertTrue(metadata.getValue().getDmpDoi().isEmpty());
    Mockito.verify(dmpUpdateHandler)
        .report(Mockito.any(), Mockito.eq(anyUser), Mockito.eq(List.of(1L, 2L)));
  }

  @Test
  void depositOutsideZenodoDoesNotLookUpTickedPlans() throws Exception {
    wireDepositor();
    givenDepositSucceeds();

    RepositoryOperationResult result =
        depositor
            .depositArchive(
                new App(APP_DATAVERSE, "Dataverse", true),
                anyUser,
                repository,
                depositConfigWithPlans(App.APP_DATAVERSE, 1L),
                null,
                CompletableFuture.completedFuture(new ArchiveResult()))
            .get();

    assertTrue(result.isSucceeded(), result.getMessage());
    Mockito.verifyNoInteractions(dmpManager, fileStore);
  }

  @Test
  void twoTickedPlansOnZenodoStillFailTheDeposit() throws Exception {
    givenDepositorWithPlans(plan(1L), plan(2L));

    RepositoryOperationResult result =
        depositor
            .depositArchive(
                new App(APP_ZENODO, "Zenodo", true),
                anyUser,
                repository,
                depositConfigWithPlans(APP_ZENODO, 1L, 2L),
                null,
                CompletableFuture.completedFuture(new ArchiveResult()))
            .get();

    assertFalse(result.isSucceeded());
    assertTrue(
        result.getMessage().endsWith("Only one DMP can be associated with an export to Zenodo."),
        result.getMessage());
    Mockito.verifyNoInteractions(repository);
  }

  @Test
  void missingPlanListIsDepositedWithoutPlanIdentifier() throws Exception {
    givenDepositSucceeds();
    RepoDepositConfig cfg = depositConfigWithPlans(APP_ZENODO);
    cfg.setSelectedDMPs(null);

    RepositoryOperationResult result =
        depositor
            .depositArchive(
                new App(APP_ZENODO, "Zenodo", true),
                anyUser,
                repository,
                cfg,
                null,
                CompletableFuture.completedFuture(new ArchiveResult()))
            .get();

    assertTrue(result.isSucceeded(), result.getMessage());
    Mockito.verifyNoInteractions(dmpManager, dmpUpdateHandler);
  }

  @Test
  void oneTickedPlanSetsPlanDoiOnDepositMetadata() throws Exception {
    DMPUser plan = plan(1L);
    givenDepositorWithPlans(plan);
    File dmpJson = File.createTempFile("dmp", ".json");
    Files.writeString(
        dmpJson.toPath(),
        "{\"items\":[{\"dmp\":{\"dmp_id\":{\"identifier\":\"https://doi.org/10.48321/D1X\"}}}]}");
    when(fileStore.findFile(Mockito.any())).thenReturn(dmpJson);
    givenDepositSucceeds();

    depositor
        .depositArchive(
            new App(APP_ZENODO, "Zenodo", true),
            anyUser,
            repository,
            depositConfigWithPlans(APP_ZENODO, 1L),
            null,
            CompletableFuture.completedFuture(new ArchiveResult()))
        .get();

    ArgumentCaptor<SubmissionMetadata> metadata = ArgumentCaptor.forClass(SubmissionMetadata.class);
    Mockito.verify(repository)
        .submitDeposit(Mockito.any(), Mockito.any(), metadata.capture(), Mockito.any());
    assertEquals(Optional.of("https://doi.org/10.48321/D1X"), metadata.getValue().getDmpDoi());
  }

  @ParameterizedTest
  @CsvSource({
    "DMP_TOOL, dmptool-plan.pdf",
    "DMP_ONLINE, dmptool-plan.pdf",
    "DMP_TOOL, argos-plan.json",
    "ARGOS, dmponline-plan.json",
    "DMP_TOOL, missing.json",
  })
  void planFileThatCannotBeReadIsDepositedWithoutPlanIdentifier(DMPSource source, String fileName)
      throws Exception {
    givenDepositorWithPlans(plan(1L, source));
    givenPlanFile(fileName);
    givenDepositSucceeds();

    assertTrue(depositedMetadata(App.APP_ZENODO).getDmpDoi().isEmpty());
  }

  @ParameterizedTest
  @EnumSource(
      value = DMPSource.class,
      names = {"UNKNOWN", "DSW", "DMP_ASSISTANT"})
  void planFromPlatformWithoutReaderIsDepositedWithoutPlanIdentifier(DMPSource source)
      throws Exception {
    givenDepositorWithPlans(plan(1L, source));
    givenDepositSucceeds();

    assertTrue(depositedMetadata(App.APP_ZENODO).getDmpDoi().isEmpty());
    Mockito.verifyNoInteractions(fileStore);
  }

  @ParameterizedTest
  @CsvSource({
    "DMP_TOOL, dmptool-plan.json, https://doi.org/10.48321/D1X",
    "DMP_TOOL, dmptool-plan-second-item.json, https://doi.org/10.48321/D1X",
    "DMP_ONLINE, dmponline-plan.json, https://dmponline.dcc.ac.uk/plans/12345",
    "DMP_ONLINE, dmponline-plan-v2.json, https://dmponline.dcc.ac.uk/plans/12345",
    "ARGOS, argos-plan.json, 10.5281/zenodo.123",
  })
  void planIdentifierIsReadByThePlansOwnPlatformWhateverIsSwitchedOn(
      DMPSource source, String fileName, String expected) throws Exception {
    givenDepositorWithPlans(plan(1L, source));
    givenPlanFile(fileName);
    givenDepositSucceeds();

    assertEquals(Optional.of(expected), depositedMetadata(App.APP_ZENODO).getDmpDoi());
  }

  @Test
  void tickedIdThatIsNotTheUsersPlanIsDepositedWithoutPlanIdentifier() throws Exception {
    givenDepositorWithPlans(plan(2L));
    givenDepositSucceeds();

    assertTrue(depositedMetadata(APP_ZENODO).getDmpDoi().isEmpty());
    Mockito.verifyNoInteractions(fileStore);
  }

  @Test
  void argosPlanWithoutDoiIsDepositedWithoutPlanIdentifier() throws Exception {
    givenDepositorWithPlans(plan(1L, DMPSource.ARGOS));
    givenPlanFile("argos-plan-without-doi.json");
    givenDepositSucceeds();

    assertTrue(depositedMetadata(APP_ZENODO).getDmpDoi().isEmpty());
  }

  private void givenPlanFile(String fileName) throws Exception {
    when(fileStore.findFile(Mockito.any()))
        .thenReturn(new File("src/test/resources/TestResources/dmpSources/" + fileName));
  }

  private SubmissionMetadata depositedMetadata(String appName) throws Exception {
    RepositoryOperationResult result =
        depositor
            .depositArchive(
                new App(appName, "Repo", true),
                anyUser,
                repository,
                depositConfigWithPlans(appName, 1L),
                null,
                CompletableFuture.completedFuture(new ArchiveResult()))
            .get();
    assertTrue(result.isSucceeded(), result.getMessage());
    ArgumentCaptor<SubmissionMetadata> metadata = ArgumentCaptor.forClass(SubmissionMetadata.class);
    Mockito.verify(repository)
        .submitDeposit(Mockito.any(), Mockito.any(), metadata.capture(), Mockito.any());
    return metadata.getValue();
  }

  private void givenDepositorWithPlans(DMPUser... plans) {
    when(dmpManager.findDMPsForUser(anyUser)).thenReturn(List.of(plans));
    wireDepositor();
  }

  private void wireDepositor() {
    ReflectionTestUtils.setField(depositor, "dmpManager", dmpManager);
    ReflectionTestUtils.setField(depositor, "fileStore", fileStore);
  }

  private void givenDepositSucceeds() throws Exception {
    when(repository.submitDeposit(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
        .thenReturn(new RepositoryOperationResult(true, "done", null, null));
  }

  private DMPUser plan(long id) {
    return plan(id, DMPSource.DMP_TOOL);
  }

  private DMPUser plan(long id, DMPSource source) {
    DMPUser plan = new DMPUser(anyUser, new DmpDto("id" + id, "title" + id, source, null, null));
    ReflectionTestUtils.setField(plan, "id", id);
    plan.setDmpDownloadFile(new EcatDocumentFile());
    return plan;
  }

  private RepoDepositConfig depositConfigWithPlans(String appName, Long... planIds) {
    RepoDepositConfig cfg = configWithPlans(appName, planIds);
    RepoDepositMeta meta = new RepoDepositMeta();
    meta.setAuthors(List.of());
    meta.setContacts(List.of());
    meta.setTags(List.of());
    meta.setLicenseUrl(LicenseDefs.NO_LICENSE_URL);
    cfg.setMeta(meta);
    return cfg;
  }

  private RepositoryOperationResult dryadResult(String link) throws MalformedURLException {
    return new RepositoryOperationResult(true, "", new URL(link), null);
  }

  private RepoDepositConfig configWithPlans(String appName, Long... planIds) {
    RepoDepositConfig cfg = new RepoDepositConfig();
    cfg.setAppName(appName);
    cfg.setSelectedDMPs(List.of(planIds));
    return cfg;
  }

  private PlanReportResult reported(String title, ValueOutcome outcome) {
    return new PlanReportResult(
        title, DMPSource.DMP_TOOL, PlanReportStatus.REPORTED, List.of(outcome));
  }

  private PlanReportResult withStatus(String title, DMPSource platform, PlanReportStatus status) {
    return PlanReportResult.withStatus(title, platform, status);
  }
}
