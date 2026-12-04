package com.researchspace.zenodo.rspaceadapter;

import static com.researchspace.repository.spi.SubmissionMetadata.RAID_METADATA_PROPERTY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.zenodo.client.ZenodoClient;
import com.researchspace.zenodo.model.RelatedIdentifier;
import com.researchspace.zenodo.model.ZenodoDeposition;
import com.researchspace.zenodo.model.ZenodoFile;
import com.researchspace.zenodo.model.ZenodoSubmission;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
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
class ZenodoRSpaceRepositoryTest {

  @Mock private ZenodoClient zenodoClient;
  @InjectMocks private ZenodoRSpaceRepository repoAdapter;
  @Mock private IDepositor author;
  private ObjectMapper mapper = new ObjectMapper();

  @BeforeEach
  public void setUp() throws MalformedURLException {
    RepositoryConfig config =
        new RepositoryConfig(
            new URL("https://sandbox.zenodo.org/api"), "<api-token>", null, "app.zenodo");
    repoAdapter = new ZenodoRSpaceRepository();
    repoAdapter.configure(config);
    repoAdapter.setZenodoClient(zenodoClient);
    repoAdapter.setMessages(new MessageSourceUtils(new JsonMessageSource()));
  }

  @Test
  void testTestConnection() throws IOException {
    when(zenodoClient.getDepositions()).thenReturn(Collections.emptyList());
    RepositoryOperationResult result = repoAdapter.testConnection();
    assertTrue(result.isSucceeded());
    assertEquals("Test connection OK!", result.getMessage());
  }

  @Test
  void testSubmitDeposit() throws IOException {
    ZenodoSubmission expectedSubmission = getExpectedZenodoSubmission();

    when(zenodoClient.createDeposition(expectedSubmission)).thenReturn(getZenodoDeposition());
    when(zenodoClient.depositFile(any(ZenodoDeposition.class), any(String.class), any(File.class)))
        .thenReturn(getZenodoFile());
    SubmissionMetadata metadata = getTestSubmissionMetadata();
    File file = new File("src/test/resources/test.txt");
    RepositoryOperationResult dataset = repoAdapter.submitDeposit(null, file, metadata, null);
    assertTrue(dataset.isSucceeded());
    assertEquals("Export uploaded to Zenodo successfully.", dataset.getMessage());
  }

  @Test
  void zenodoErrorReplyIsShown() throws IOException {
    when(zenodoClient.createDeposition(any(ZenodoSubmission.class)))
        .thenThrow(
            HttpClientErrorException.create(
                "400 Bad Request: Validation error.",
                HttpStatus.BAD_REQUEST,
                "Bad Request",
                null,
                null,
                null));
    File file = new File("src/test/resources/test.txt");

    RepositoryOperationResult result =
        repoAdapter.submitDeposit(null, file, getTestSubmissionMetadata(), null);

    assertFalse(result.isSucceeded());
    assertEquals(
        "Deposit to Zenodo failed: 400 Bad Request: Validation error.", result.getMessage());
  }

  private static ZenodoSubmission getExpectedZenodoSubmission() {
    return new ZenodoSubmission(
        "title",
        "desc",
        "other",
        true,
        List.of(
            new RelatedIdentifier(
                "10.5072/zenodo.1059996", "isDocumentedBy", "publication-datamanagementplan"),
            new RelatedIdentifier("https://raid.org/10.12345/NICO26", "isPartOf", "other")),
        new LinkedList<>());
  }

  private ZenodoFile getZenodoFile() throws IOException {
    mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    return mapper.readValue(
        IOUtils.resourceToString("/fileDepositResponse.json", StandardCharsets.UTF_8),
        ZenodoFile.class);
  }

  private ZenodoDeposition getZenodoDeposition() throws IOException {
    mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    return mapper.readValue(
        IOUtils.resourceToString("/depositionCreationResponse.json", StandardCharsets.UTF_8),
        ZenodoDeposition.class);
  }

  private SubmissionMetadata getTestSubmissionMetadata() throws IOException {
    SubmissionMetadata md = new SubmissionMetadata();

    md.setAuthors(List.of(author));
    md.setContacts(List.of(author));
    md.setDescription("desc");
    md.setPublish(false);
    md.setSubjects(List.of("Other natural sciences"));
    md.setLicense(Optional.of(new URL("https://creativecommons.org/publicdomain/zero/1.0/")));
    md.setTitle("title");
    md.setDmpDoi(Optional.of("10.5072/zenodo.1059996"));
    md.setOtherProperties(Map.of(RAID_METADATA_PROPERTY, "https://raid.org/10.12345/NICO26"));

    return md;
  }
}
