package com.researchspace.dcd.rspaceadapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
class DigitalCommonsDataRepositoryTest {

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
    File file = new File("src/test/resources/files/test.txt");
    RepositoryOperationResult dataset =
        repoAdapter.submitDeposit(null, file, metadata, repositoryConfig);
    assertFalse(dataset.isSucceeded());
    assertEquals("Deposit to Digital Commons Data failed: upload refused", dataset.getMessage());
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
    md.setDmpDoi(Optional.of("10.5072/digitalCommonsData.1059996"));

    return md;
  }
}
