package com.researchspace.figshare.rspaceadapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.figshare.impl.FigshareTemplate;
import com.researchspace.figshare.impl.FileOperationsImpl;
import com.researchspace.figshare.impl.LoggingResponseErrorHandler;
import com.researchspace.figshare.model.FigshareCategory;
import com.researchspace.figshare.model.FigshareLicense;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestTemplate;

/**
 * Deposits a real RSpace HTML export to a stubbed Figshare API and publishes it. The Figshare
 * client hard-codes api.figshare.com, so the stub sits behind the client's RestTemplate rather than
 * on a local port.
 */
class FigshareRSpaceRepositoryExportDepositTest {

  private static final String API = "https://api.figshare.com/v2";
  private static final String ARTICLE = API + "/account/articles/12345";
  private static final String FILE = ARTICLE + "/files/67890";
  private static final String UPLOAD_URL = "https://fup.figshare.com/upload/upload-token";
  private static final String PUBLISHED = "https://api.figshare.com/v2/articles/12345";

  /** The zip itself, plus every entry outside the export's resources/ folder, with their sizes. */
  private static final Map<String, Long> EXPECTED_UPLOADS =
      Map.of(
          "HTMLExportWithAttachments.zip", 752669L,
          "1403865083408_video.flv", 669036L,
          "1481555862861_curl_request.rtf", 708L,
          "1474640706638_200.jpg", 5910L,
          "doc_CopyPErm1093-24291.html", 4088L,
          "1474362555770_GENOMIC-DNA-1.pdf", 3919L,
          "1474628785300_stormpathboot.txt", 1211L,
          "index.html", 1426L,
          "a-zIndex.html", 341L,
          "manifest.txt", 306L);

  /** Name and size of each file Figshare is asked to create, in request order. */
  private final Map<String, Long> uploads = Collections.synchronizedMap(new LinkedHashMap<>());

  private MockRestServiceServer figshareApi;
  private FigshareRSpaceRepository repo;

  @BeforeEach
  void setUp() throws Exception {
    RestTemplate restTemplate =
        new RestTemplate(
            new BufferingClientHttpRequestFactory(new SimpleClientHttpRequestFactory()));
    restTemplate.setErrorHandler(new LoggingResponseErrorHandler());
    figshareApi = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(true).build();

    FigshareTemplate figshare = new FigshareTemplate("test-token");
    figshare.setRestTemplate(restTemplate);
    figshare.setFileOps(new FileOperationsImpl(restTemplate, "test-token"));

    repo = new FigshareRSpaceRepository();
    repo.setFigshare(figshare);
    repo.setCategories(new ArrayList<>(List.of(new FigshareCategory(25219L, 300L, "Algebra"))));
    repo.setFigshareLicenses(
        new ArrayList<>(
            List.of(
                new FigshareLicense(
                    new URL("https://creativecommons.org/licenses/by/4.0/"), "CC BY", 1, true))));
  }

  @Test
  void exportZipIsUploadedWholeAndFileByFileThenPublished() {
    int fileCount = EXPECTED_UPLOADS.size();
    expect(once(), HttpMethod.POST, API + "/account/articles")
        .andRespond(json(HttpStatus.CREATED, "{\"location\": \"" + ARTICLE + "\"}"));
    expect(once(), HttpMethod.POST, ARTICLE + "/private_links")
        .andRespond(json(HttpStatus.CREATED, "{\"location\": \"https://figshare.com/s/abc123\"}"));
    expect(times(fileCount), HttpMethod.POST, ARTICLE + "/files")
        .andExpect(this::recordUpload)
        .andRespond(json(HttpStatus.CREATED, "{\"location\": \"" + FILE + "\"}"));
    expect(times(fileCount), HttpMethod.GET, FILE)
        .andRespond(
            json(
                HttpStatus.OK,
                "{\"id\": 67890, \"upload_url\": \""
                    + UPLOAD_URL
                    + "\", \"upload_token\": \"upload-token\", \"status\": \"created\"}"));
    expect(times(fileCount), HttpMethod.GET, UPLOAD_URL)
        .andRespond(
            json(
                HttpStatus.OK,
                "{\"token\": \"upload-token\", \"status\": \"PENDING\", \"parts\":"
                    + " [{\"partNo\": 1, \"startOffset\": 0, \"endOffset\": 4,"
                    + " \"status\": \"PENDING\", \"locked\": false}]}"));
    expect(times(fileCount), HttpMethod.PUT, UPLOAD_URL + "/1")
        .andRespond(withStatus(HttpStatus.OK));
    expect(times(fileCount), HttpMethod.POST, FILE).andRespond(withStatus(HttpStatus.ACCEPTED));
    expect(once(), HttpMethod.POST, ARTICLE + "/publish")
        .andRespond(json(HttpStatus.CREATED, "{\"location\": \"" + PUBLISHED + "\"}"));

    File export = new File("src/test/resources/HTMLExportWithAttachments.zip");
    RepositoryOperationResult result = repo.submitDeposit(depositor(), export, metadata(), null);

    assertTrue(result.isSucceeded(), result.getMessage());
    assertThat(result.getMessage()).contains("Publishing succeeded");
    assertEquals(PUBLISHED, result.getUrl().toString());
    assertEquals(EXPECTED_UPLOADS, uploads);
    assertEquals("HTMLExportWithAttachments.zip", uploads.keySet().iterator().next());
    figshareApi.verify();
  }

  private ResponseActions expect(ExpectedCount count, HttpMethod httpMethod, String url) {
    return figshareApi.expect(count, requestTo(url)).andExpect(method(httpMethod));
  }

  private static ResponseCreator json(HttpStatus status, String body) {
    return withStatus(status).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  private void recordUpload(ClientHttpRequest request) throws IOException {
    String body = ((MockClientHttpRequest) request).getBodyAsString();
    JsonNode file = new ObjectMapper().readTree(body);
    uploads.put(file.get("name").asText(), file.get("size").asLong());
  }

  private static IDepositor depositor() {
    return new Depositor("test@example.com", "testuser", Collections.emptyList());
  }

  private static SubmissionMetadata metadata() {
    SubmissionMetadata meta = new SubmissionMetadata();
    meta.setAuthors(List.of(depositor()));
    meta.setContacts(List.of(depositor()));
    meta.setTitle("Export deposit");
    meta.setDescription("An RSpace HTML export");
    meta.setSubjects(List.of("Algebra"));
    meta.setPublish(true);
    meta.setLicense(Optional.empty());
    return meta;
  }
}
