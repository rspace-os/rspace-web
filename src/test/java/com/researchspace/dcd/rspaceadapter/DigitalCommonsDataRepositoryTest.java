package com.researchspace.dcd.rspaceadapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.dcd.client.DigitalCommonsDataClient;
import com.researchspace.dcd.model.DigitalCommonDataSubmission;
import com.researchspace.dcd.model.DigitalCommonsDataDataset;
import com.researchspace.dcd.model.DigitalCommonsDataFile;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.Optional;
import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
class DigitalCommonsDataRepositoryTest {

  private static final String PLAN_LINK_1 = "https://doi.org/10.48321/D1X";
  private static final String PLAN_LINK_2 = "https://dmponline.example.org/api/v2/plans/42";

  @Mock private DigitalCommonsDataClient digitalCommonsDataClient;
  @InjectMocks private DigitalCommonsDataRepository repoAdapter;
  @Mock private IDepositor author;
  private ObjectMapper mapper = new ObjectMapper();
  private RepositoryConfig repositoryConfig;

  @BeforeEach
  public void setUp() throws MalformedURLException {
    this.repositoryConfig =
        new RepositoryConfig(
            new URL("https://data.mendeley.com"),
            "API_ACCESS_TOKEN",
            null,
            "app.digital_commons_data");
    this.repoAdapter = new DigitalCommonsDataRepository();
    this.repoAdapter.configure(repositoryConfig);
    this.repoAdapter.setDigitalCommonsDataClient(digitalCommonsDataClient);
    this.repoAdapter.setMessages(new MessageSourceUtils(new JsonMessageSource()));
  }

  @Test
  void testTestConnectionSucceed() {
    when(digitalCommonsDataClient.testConnection()).thenReturn(true);
    assertTrue(repoAdapter.testConnection().isSucceeded());
  }

  @Test
  void testTestConnectionFails() {
    when(digitalCommonsDataClient.testConnection()).thenReturn(false);
    RepositoryOperationResult result = repoAdapter.testConnection();
    assertFalse(result.isSucceeded());
    assertEquals("Test connection failed - please check settings.", result.getMessage());
  }

  @Test
  void testGetSubjectIsEmpty() {
    assertTrue(repoAdapter.getSubjects().isEmpty());
  }

  @Test
  void testGetLicenseConfigIsRequired() {
    assertTrue(repoAdapter.getLicenseConfigInfo().isLicenseRequired());
  }

  @Test
  void testGetOtherPropertiesIsEmpty() {
    assertTrue(repoAdapter.getOtherProperties().isEmpty());
  }

  @Test
  void testSubmitDepositSucceed() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    when(digitalCommonsDataClient.depositFile(
            any(DigitalCommonsDataDataset.class), any(String.class), any(File.class)))
        .thenReturn(getDigitalCommonsDataFile());
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult dataset =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);
    assertTrue(dataset.isSucceeded());
    assertEquals(new URL("https://data.mendeley.com/drafts/d7s7hypvt4"), dataset.getUrl());
    assertEquals(new URL("https://doi.org/10.17632/d7s7hypvt4.1"), dataset.getDoiUrl());
  }

  @Test
  void submitDepositWithoutDoiSucceedsWithEmptyDoiLink() throws IOException {
    DigitalCommonsDataDataset datasetWithoutDoi = getDigitalCommonsDataDatasetResponse();
    datasetWithoutDoi.setDoi(null);
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(datasetWithoutDoi);
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetaData(), repositoryConfig);
    assertTrue(result.isSucceeded());
    assertEquals(new URL("https://data.mendeley.com/drafts/d7s7hypvt4"), result.getUrl());
    assertNull(result.getDoiUrl());
  }

  @Test
  void submitDepositWithDoiButNoDoiIdSucceedsWithEmptyDoiLink() throws IOException {
    DigitalCommonsDataDataset datasetWithoutDoiId = getDigitalCommonsDataDatasetResponse();
    datasetWithoutDoiId.getDoi().setId(null);
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(datasetWithoutDoiId);
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetaData(), repositoryConfig);
    assertTrue(result.isSucceeded());
    assertNull(result.getDoiUrl());
  }

  @Test
  void submitDepositWithBlankDoiIdSucceedsWithEmptyDoiLink() throws IOException {
    DigitalCommonsDataDataset datasetWithBlankDoiId = getDigitalCommonsDataDatasetResponse();
    datasetWithBlankDoiId.getDoi().setId("  ");
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(datasetWithBlankDoiId);
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetaData(), repositoryConfig);
    assertTrue(result.isSucceeded());
    assertNull(result.getDoiUrl());
  }

  @Test
  void testSubmitDepositFailCreatingDataset() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenThrow(HttpClientErrorException.class);
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult dataset =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);
    assertFalse(dataset.isSucceeded());
    verify(digitalCommonsDataClient, never()).depositFile(any(), any(), any());
  }

  @Test
  void testSubmitDepositFailDepositingFile() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    when(digitalCommonsDataClient.depositFile(
            any(DigitalCommonsDataDataset.class), any(String.class), any(File.class)))
        .thenThrow(
            HttpClientErrorException.create(
                "upload refused", HttpStatus.BAD_REQUEST, "Bad Request", null, null, null));
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(List.of(PLAN_LINK_1));
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult dataset =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);
    assertFalse(dataset.isSucceeded());
    assertEquals("Deposit to Digital Commons Data failed: upload refused", dataset.getMessage());
    verify(digitalCommonsDataClient, never()).addRelatedLink(any(), any(), any(), any());
  }

  @Test
  void localFileErrorIsNotShownToTheUser() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    when(digitalCommonsDataClient.depositFile(
            any(DigitalCommonsDataDataset.class), any(String.class), any(File.class)))
        .thenThrow(new NoSuchFileException("/srv/rspace/archives/export.zip"));
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult dataset =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetaData(), repositoryConfig);
    assertEquals(
        "Deposit to Digital Commons Data failed: an unexpected error occurred. Ask your"
            + " administrator to check the server log.",
        dataset.getMessage());
  }

  @Test
  void planLinksAreAttachedToTheDraftAfterTheFileIsUploaded() throws IOException {
    DigitalCommonsDataDataset draft = getDigitalCommonsDataDatasetResponse();
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(draft);
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(List.of(PLAN_LINK_1, PLAN_LINK_2));
    File file = new File("src/test/resources/files/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);

    assertTrue(result.isSucceeded());
    assertEquals("Export uploaded to Digital Commons Data successfully.", result.getMessage());
    InOrder inOrder = inOrder(digitalCommonsDataClient);
    inOrder.verify(digitalCommonsDataClient).createDataset(any(DigitalCommonDataSubmission.class));
    inOrder.verify(digitalCommonsDataClient).depositFile(draft, file.getName(), file);
    inOrder
        .verify(digitalCommonsDataClient)
        .addRelatedLink("d7s7hypvt4", PLAN_LINK_1, "related_to", "dataset");
    inOrder
        .verify(digitalCommonsDataClient)
        .addRelatedLink("d7s7hypvt4", PLAN_LINK_2, "related_to", "dataset");
  }

  @Test
  void noPlanLinksAttachesNothing() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    File file = new File("src/test/resources/files/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetaData(), repositoryConfig);

    assertTrue(result.isSucceeded());
    assertEquals("Export uploaded to Digital Commons Data successfully.", result.getMessage());
    verify(digitalCommonsDataClient, never()).addRelatedLink(any(), any(), any(), any());
  }

  @Test
  void aRefusedPlanLinkDoesNotFailTheDeposit() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    when(digitalCommonsDataClient.addRelatedLink(
            "d7s7hypvt4", PLAN_LINK_1, "related_to", "dataset"))
        .thenThrow(
            HttpClientErrorException.create(
                "link refused", HttpStatus.BAD_REQUEST, "Bad Request", null, null, null));
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(List.of(PLAN_LINK_1, PLAN_LINK_2));
    File file = new File("src/test/resources/files/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);

    verify(digitalCommonsDataClient)
        .addRelatedLink("d7s7hypvt4", PLAN_LINK_2, "related_to", "dataset");
    assertTrue(result.isSucceeded());
    assertEquals(new URL("https://data.mendeley.com/drafts/d7s7hypvt4"), result.getUrl());
    assertEquals(new URL("https://doi.org/10.17632/d7s7hypvt4.1"), result.getDoiUrl());
    assertEquals(
        "Export uploaded to Digital Commons Data successfully, but 1 plan link could not be added"
            + " to the dataset. You can add it to the dataset by hand.",
        result.getMessage());
  }

  @Test
  void aRefusedPlanLinkIsLoggedByStatusWithoutTheServiceReply() throws IOException {
    StringAppenderForTestLogging log =
        CoreTestUtils.configureStringLogger(
            LogManager.getLogger(DigitalCommonsDataRepository.class));
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    String reply = "{\"message\":\"invalid href " + PLAN_LINK_1 + "\"}";
    when(digitalCommonsDataClient.addRelatedLink(any(), any(), any(), any()))
        .thenThrow(
            HttpClientErrorException.create(
                "400 Bad Request: \"" + reply + "\"",
                HttpStatus.BAD_REQUEST,
                "Bad Request",
                null,
                reply.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8));
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(List.of(PLAN_LINK_1));
    File file = new File("src/test/resources/files/test.txt");

    repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);

    assertThat(log.logContents)
        .contains("Plan link 1 of 1", "d7s7hypvt4", "HTTP 400")
        .doesNotContain(PLAN_LINK_1);
  }

  @Test
  void aPlanLinkAcceptedWithoutAReplyDoesNotFailTheDeposit() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    when(digitalCommonsDataClient.addRelatedLink(
            "d7s7hypvt4", PLAN_LINK_1, "related_to", "dataset"))
        .thenThrow(new IllegalStateException("no body"));
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(List.of(PLAN_LINK_1));
    File file = new File("src/test/resources/files/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);

    assertTrue(result.isSucceeded());
    assertEquals(
        "Export uploaded to Digital Commons Data successfully, but 1 plan link could not be added"
            + " to the dataset. You can add it to the dataset by hand.",
        result.getMessage());
  }

  @Test
  void everyPlanLinkRefusedStillSucceedsAndSaysHowMany() throws IOException {
    when(digitalCommonsDataClient.createDataset(any(DigitalCommonDataSubmission.class)))
        .thenReturn(getDigitalCommonsDataDatasetResponse());
    when(digitalCommonsDataClient.addRelatedLink(any(), any(), any(), any()))
        .thenThrow(
            HttpClientErrorException.create(
                "link refused", HttpStatus.BAD_REQUEST, "Bad Request", null, null, null));
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(List.of(PLAN_LINK_1, PLAN_LINK_2));
    File file = new File("src/test/resources/files/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);

    assertTrue(result.isSucceeded());
    assertEquals(
        "Export uploaded to Digital Commons Data successfully, but 2 plan links could not be added"
            + " to the dataset. You can add them to the dataset by hand.",
        result.getMessage());
  }

  private DigitalCommonsDataFile getDigitalCommonsDataFile() throws IOException {
    mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    return mapper.readValue(
        IOUtils.resourceToString("/json/fileDepositResponse.json", StandardCharsets.UTF_8),
        DigitalCommonsDataFile.class);
  }

  private DigitalCommonsDataDataset getDigitalCommonsDataDatasetResponse() throws IOException {
    mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    return mapper.readValue(
        IOUtils.resourceToString("/json/depositionCreationResponse.json", StandardCharsets.UTF_8),
        DigitalCommonsDataDataset.class);
  }

  private SubmissionMetadata getTestSubmissionMetaData() throws IOException {
    SubmissionMetadata md = new SubmissionMetadata();

    md.setAuthors(List.of(author));
    md.setContacts(List.of(author));
    md.setDescription("desc");
    md.setPublish(false);
    md.setSubjects(List.of("Other natural sciences"));
    md.setLicense(Optional.of(new URL("https://creativecommons.org/publicdomain/zero/1.0/")));
    md.setTitle("title");

    return md;
  }
}
