package com.researchspace.service.impl;

import static com.researchspace.model.apps.App.APP_DATAVERSE;
import static com.researchspace.model.apps.App.APP_ZENODO;
import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.researchspace.model.dtos.RaidGroupAssociationDTO;
import com.researchspace.model.dtos.RaidUpdateResult;
import com.researchspace.model.repository.RepoDepositConfig;
import com.researchspace.model.repository.RepoDepositMeta;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.LicenseDefs;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.DMPManager;
import com.researchspace.service.IntegrationsHandler;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import org.apache.velocity.app.VelocityEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
public class AsyncDepositorImplTest {
  @Mock CommunicationManager comm;
  private @Mock RaIDServiceClientAdapter mockRaidServiceClientAdapter;

  VelocityEngine engine;
  AsyncDepositorImplTSS underTest;
  User anyUser;
  File testFile;

  class AsyncDepositorImplTSS extends AsyncDepositorImpl {

    boolean updateDMPsCalled = false;

    void updateDMPS(
        RepositoryOperationResult result, User subject, RepoDepositConfig repoDepositConfig) {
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
}
