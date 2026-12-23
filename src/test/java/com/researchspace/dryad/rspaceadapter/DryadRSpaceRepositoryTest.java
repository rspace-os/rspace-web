package com.researchspace.dryad.rspaceadapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.dryad.client.DryadClient;
import com.researchspace.dryad.model.DryadDataset;
import com.researchspace.dryad.model.DryadFile;
import com.researchspace.dryad.model.DryadRelatedWork;
import com.researchspace.dryad.model.DryadSubmission;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.LicenseConfigInfo;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.Subject;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
class DryadRSpaceRepositoryTest {

  @Mock private DryadClient dryadClient;
  private DryadRSpaceRepository repoAdapter;
  @Mock private IDepositor author;
  private ObjectMapper mapper = new ObjectMapper();
  private RepositoryConfig config;

  @BeforeEach
  public void setUp() throws MalformedURLException {
    config =
        new RepositoryConfig(
            new URL("https://dryad-stg.cdlib.org/api/v2"), "token", "", "app.dryad");
    repoAdapter = new DryadRSpaceRepository();
    repoAdapter.clientFactory = cfg -> dryadClient;
    repoAdapter.setMessages(new MessageSourceUtils(new JsonMessageSource()));
  }

  @Test
  void testTestConnection() {
    when(dryadClient.testConnection()).thenReturn(true);
    assertTrue(repoAdapter.testConnection(config).isSucceeded());
  }

  @Test
  void testSubmitDeposit() throws IOException {
    when(dryadClient.createSubmission(any(DryadSubmission.class))).thenReturn(getDryadDataset());
    when(dryadClient.stageFile(any(String.class), any(String.class), any(File.class)))
        .thenReturn(new DryadFile());
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    File file = new File("src/test/resources/test.txt");
    RepositoryOperationResult dataset = repoAdapter.submitDeposit(null, file, metadata, config);
    assertTrue(dataset.isSucceeded());
    assertEquals("Export uploaded to Dryad successfully.", dataset.getMessage());
    assertEquals(
        "https://dryad-stg.cdlib.org/stash/edit/doi%3A10.7959%2Fdryad.5dv41ns2h/9pnE2U9VVe3mMQ",
        dataset.getUrl().toString());
  }

  @Test
  void licenseIsSentAsItsUrl() throws IOException {
    when(dryadClient.createSubmission(any(DryadSubmission.class))).thenReturn(getDryadDataset());

    repoAdapter.submitDeposit(
        null, new File("src/test/resources/test.txt"), getTestSubmissionMetaData(), config);

    ArgumentCaptor<DryadSubmission> submission = ArgumentCaptor.forClass(DryadSubmission.class);
    verify(dryadClient).createSubmission(submission.capture());
    assertEquals(
        "https://creativecommons.org/publicdomain/zero/1.0/", submission.getValue().getLicense());
  }

  @Test
  void planLinksAreSentAsDataManagementPlanRelatedWorks() throws IOException {
    repoAdapter.setDoiHosts("doi.org, dx.doi.org");
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(
        List.of("https://doi.org/10.48321/D1X", "https://dmponline.dcc.ac.uk/api/v1/plans/12"));

    assertEquals(
        List.of(
            relatedWork("https://doi.org/10.48321/D1X", "DOI"),
            relatedWork("https://dmponline.dcc.ac.uk/api/v1/plans/12", "URL")),
        submissionSent(metadata).getRelatedWorks());
  }

  @Test
  void configuredDoiHostsDecideWhichPlanLinksAreDois() throws IOException {
    repoAdapter.setDoiHosts("localhost");
    SubmissionMetadata metadata = getTestSubmissionMetaData();
    metadata.setDmpIdentifiers(
        List.of("http://localhost:9099/doi/10.1/x", "https://doi.org/10.48321/D1X"));

    assertEquals(
        List.of(
            relatedWork("http://localhost:9099/doi/10.1/x", "DOI"),
            relatedWork("https://doi.org/10.48321/D1X", "URL")),
        submissionSent(metadata).getRelatedWorks());
  }

  @Test
  void noPlanLinksSendsNoRelatedWorks() throws IOException {
    assertNull(submissionSent(getTestSubmissionMetaData()).getRelatedWorks());
  }

  private DryadSubmission submissionSent(SubmissionMetadata metadata) throws IOException {
    when(dryadClient.createSubmission(any(DryadSubmission.class))).thenReturn(getDryadDataset());
    repoAdapter.submitDeposit(null, new File("src/test/resources/test.txt"), metadata, config);
    ArgumentCaptor<DryadSubmission> submission = ArgumentCaptor.forClass(DryadSubmission.class);
    verify(dryadClient).createSubmission(submission.capture());
    return submission.getValue();
  }

  private static DryadRelatedWork relatedWork(String link, String identifierType) {
    DryadRelatedWork work = new DryadRelatedWork();
    work.setRelationship("data_management_plan");
    work.setIdentifier(link);
    work.setIdentifierType(identifierType);
    return work;
  }

  @Test
  void dryadErrorReplyIsShown() throws IOException {
    when(dryadClient.createSubmission(any(DryadSubmission.class)))
        .thenThrow(
            HttpClientErrorException.create(
                "422 Unprocessable Entity: Title is required",
                HttpStatus.UNPROCESSABLE_ENTITY,
                "Unprocessable Entity",
                null,
                null,
                null));
    File file = new File("src/test/resources/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetaData(), config);

    assertFalse(result.isSucceeded());
    assertEquals(
        "Deposit to Dryad failed: 422 Unprocessable Entity: Title is required",
        result.getMessage());
  }

  @Test
  void testGetSubjects() {
    List<Subject> subjects = repoAdapter.getSubjects();
    assertFalse(subjects.isEmpty());
    assertEquals(48, subjects.size());
    assertEquals("Natural sciences", subjects.get(0).getName());
  }

  @Test
  void testGetLicenseConfigInfo() {
    LicenseConfigInfo licenseConfigInfo = repoAdapter.getLicenseConfigInfo();
    assertNotEquals(0, licenseConfigInfo.getLicenses().size());
    assertEquals(
        "https://creativecommons.org/publicdomain/zero/1.0/",
        licenseConfigInfo.getLicenses().get(0).getLicenseDefinition().getUrl().toString());
  }

  private DryadDataset getDryadDataset() throws IOException {
    mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    return mapper.readValue(
        IOUtils.resourceToString("/datasetCreationResponse.json", StandardCharsets.UTF_8),
        DryadDataset.class);
  }

  private SubmissionMetadata getTestSubmissionMetaData() throws IOException {
    SubmissionMetadata md = new SubmissionMetadata();
    when(author.getEmail()).thenReturn("email@somewhere.com");
    when(author.getUniqueName()).thenReturn("anyone");

    md.setAuthors(List.of(author));
    md.setContacts(List.of(author));
    md.setDescription("desc");
    md.setPublish(false);
    md.setSubjects(List.of("Other natural sciences"));
    md.setLicense(Optional.of(new URL("https://creativecommons.org/publicdomain/zero/1.0/")));
    md.setTitle("title");
    md.setOtherProperties(getTestOtherProperties());
    return md;
  }

  private Map<String, String> getTestOtherProperties() throws IOException {
    Map<String, String> otherProperties = new HashMap<>();
    otherProperties.put(
        "funder", IOUtils.resourceToString("/otherProperties.json", StandardCharsets.UTF_8));
    return otherProperties;
  }
}
