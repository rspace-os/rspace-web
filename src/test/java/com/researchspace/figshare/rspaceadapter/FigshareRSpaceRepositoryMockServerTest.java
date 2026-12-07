package com.researchspace.figshare.rspaceadapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.figshare.impl.FigshareTemplate;
import com.researchspace.figshare.impl.FileOperationsImpl;
import com.researchspace.figshare.impl.LoggingResponseErrorHandler;
import com.researchspace.figshare.model.FigshareCategory;
import com.researchspace.figshare.model.FigshareLicense;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * Integration tests for FigshareRSpaceRepository using MockRestServiceServer.
 *
 * <p>These tests reproduce a past bug: the adapter's submitDeposit flow calls figshare-client-java
 * POST endpoints that were missing Content-Type: application/json, causing the Figshare API to
 * reject requests and close the connection with "java.io.IOException: stream is closed".
 */
public class FigshareRSpaceRepositoryMockServerTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String BASE_URL = "https://api.figshare.com/v3";
  private static final long ARTICLE_ID = 12345L;
  private static final long FILE_ID = 67890L;
  private static final String UPLOAD_TOKEN = "test-upload-token";
  private static final String UPLOAD_URL = "https://fup.figshare.com/upload/" + UPLOAD_TOKEN;

  private FigshareRSpaceRepository repo;
  private MockRestServiceServer mockServer;
  private File tempFile;

  @BeforeEach
  void setUp() throws IOException {
    RestTemplate restTemplate =
        new RestTemplate(
            new BufferingClientHttpRequestFactory(new SimpleClientHttpRequestFactory()));
    restTemplate.setErrorHandler(new LoggingResponseErrorHandler());

    FigshareTemplate figshareTemplate = new FigshareTemplate("test-token");
    figshareTemplate.setRestTemplate(restTemplate);
    figshareTemplate.setFileOps(new FileOperationsImpl(restTemplate, "test-token"));

    repo = new FigshareRSpaceRepository();
    repo.setFigshare(figshareTemplate);
    repo.setMessages(new MessageSourceUtils(new JsonMessageSource()));

    // Pre-populate categories and licenses to avoid additional GET requests
    repo.setCategories(new ArrayList<>(List.of(new FigshareCategory(25219L, 300L, "Algebra"))));
    try {
      repo.setFigshareLicenses(
          new ArrayList<>(
              List.of(
                  new FigshareLicense(
                      new URL("https://creativecommons.org/licenses/by/4.0/"), "CC BY", 1, true))));
    } catch (MalformedURLException e) {
      throw new RuntimeException(e);
    }

    mockServer = MockRestServiceServer.createServer(restTemplate);

    // small non-zip test file
    tempFile = File.createTempFile("figshare-adapter-test", ".dat");
    tempFile.deleteOnExit();
    Files.write(tempFile.toPath(), new byte[] {1, 2, 3, 4, 5});
  }

  /**
   * The POST to /account/items must include Content-Type: application/json. Before the fix in
   * figshare-client-java 0.7.1 this header was absent and Figshare rejected the request, closing
   * the connection and causing IOException: stream is closed on the client.
   */
  @Test
  @DisplayName(
      "submitDeposit sends Content-Type: application/json on article and file creation POSTs")
  void testSubmitDeposit_sendsCorrectContentTypeOnPostRequests() {
    expectCreateArticle();
    expectCreatePrivateLink();
    expectCreateFile();
    expectGetFileUploadInfo();
    expectGetUploadProcess();
    expectUploadPart();
    expectMarkFileUploadComplete();

    RepositoryOperationResult result =
        repo.submitDeposit(mockDepositor(), tempFile, testMetadata(), null);

    assertTrue(result.isSucceeded());
    assertEquals("https://figshare.com/s/abc123", result.getUrl().toString());
    mockServer.verify();
  }

  @Test
  @DisplayName("A refused private link falls back to the item's private URL")
  void privateLinkRefusedFallsBackToPrivateUrl() {
    expectCreateArticle();
    mockServer
        .expect(requestTo(BASE_URL + "/account/items/" + ARTICLE_ID + "/private_links"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"message\": \"Insufficient permissions\", \"code\": \"Forbidden\"}"));
    mockServer
        .expect(requestTo(BASE_URL + "/account/items/" + ARTICLE_ID))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withStatus(HttpStatus.OK)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"url_private_html\": \"https://figshare.com/account/articles/"
                        + ARTICLE_ID
                        + "\", \"url_public_html\": \"https://figshare.com/articles/dataset/_/"
                        + ARTICLE_ID
                        + "\", \"fields\": {\"title\": \"Test deposit\"}}"));
    expectCreateFile();
    expectGetFileUploadInfo();
    expectGetUploadProcess();
    expectUploadPart();
    expectMarkFileUploadComplete();

    RepositoryOperationResult result =
        repo.submitDeposit(mockDepositor(), tempFile, testMetadata(), null);

    assertTrue(result.isSucceeded());
    assertEquals("https://figshare.com/account/articles/" + ARTICLE_ID, result.getUrl().toString());
    mockServer.verify();
  }

  /**
   * The client throws on a 500 with Figshare's own error message; the deposit fails and shows that
   * message instead of throwing.
   */
  @Test
  @DisplayName("500 response on article creation fails the deposit")
  void serverErrorOnArticleCreationFailsTheDeposit() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"message\": \"Internal Server Error\", \"code\": 500}"));

    RepositoryOperationResult result =
        repo.submitDeposit(mockDepositor(), tempFile, testMetadata(), null);

    assertFalse(result.isSucceeded());
    assertEquals("Deposit to Figshare failed: Internal Server Error", result.getMessage());
    mockServer.verify();
  }

  @Test
  @DisplayName("A refused article creation shows Figshare's own message")
  void refusedArticleCreationShowsFigsharesMessage() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"message\": \"Item type not available\", \"code\": \"InvalidItemType\"}"));

    RepositoryOperationResult result =
        repo.submitDeposit(mockDepositor(), tempFile, testMetadata(), null);

    assertFalse(result.isSucceeded());
    assertEquals("Deposit to Figshare failed: Item type not available", result.getMessage());
    mockServer.verify();
  }

  // --- mock server expectation helpers ---

  private void expectCreateArticle() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(
            request ->
                assertEquals(
                    JSON.readTree(
                        "{\"item_type_id\":3,\"fields\":{"
                            + "\"title\":\"Test deposit\",\"description\":\"Test description\","
                            + "\"authors\":[{\"type\":1,\"last_name\":\"testuser\"}],"
                            + "\"categories\":[{\"id\":25219}],"
                            + "\"keywords\":[\"RSpace\"],"
                            + "\"licence\":{\"id\":1}}}"),
                    JSON.readTree(((MockClientHttpRequest) request).getBodyAsString())))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"location\": \"" + BASE_URL + "/account/items/" + ARTICLE_ID + "\"}"));
  }

  private void expectCreatePrivateLink() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items/" + ARTICLE_ID + "/private_links"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"location\": \""
                        + BASE_URL
                        + "/account/items/"
                        + ARTICLE_ID
                        + "/private_links/999\", \"html_location\":"
                        + " \"https://figshare.com/s/abc123\", \"token\": \"abc123\"}"));
  }

  private void expectCreateFile() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items/" + ARTICLE_ID + "/files"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"location\": \""
                        + BASE_URL
                        + "/account/items/"
                        + ARTICLE_ID
                        + "/files/"
                        + FILE_ID
                        + "\"}"));
  }

  private void expectGetFileUploadInfo() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items/" + ARTICLE_ID + "/files/" + FILE_ID))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withStatus(HttpStatus.OK)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"id\": "
                        + FILE_ID
                        + ", \"upload_url\": \""
                        + UPLOAD_URL
                        + "\","
                        + "\"upload_token\": \""
                        + UPLOAD_TOKEN
                        + "\","
                        + "\"status\": \"pending\", \"name\": \"test.dat\", \"size\": 5}"));
  }

  private void expectGetUploadProcess() {
    mockServer
        .expect(requestTo(UPLOAD_URL))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withStatus(HttpStatus.OK)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"token\": \""
                        + UPLOAD_TOKEN
                        + "\","
                        + "\"parts\": [{\"partNo\": 1, \"startOffset\": 0, \"endOffset\": 4,"
                        + "\"status\": \"PENDING\", \"locked\": false}],"
                        + "\"status\": \"PENDING\"}"));
  }

  private void expectUploadPart() {
    mockServer
        .expect(requestTo(UPLOAD_URL + "/1"))
        .andExpect(method(HttpMethod.PUT))
        .andRespond(withStatus(HttpStatus.OK).body(""));
  }

  private void expectMarkFileUploadComplete() {
    mockServer
        .expect(requestTo(BASE_URL + "/account/items/" + ARTICLE_ID + "/files/" + FILE_ID))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withStatus(HttpStatus.ACCEPTED).body(""));
  }

  private IDepositor mockDepositor() {
    return new Depositor("test@example.com", "testuser", Collections.emptyList());
  }

  private SubmissionMetadata testMetadata() {
    SubmissionMetadata meta = new SubmissionMetadata();
    IDepositor depositor = mockDepositor();
    meta.setAuthors(List.of(depositor));
    meta.setContacts(List.of(depositor));
    meta.setTitle("Test deposit");
    meta.setDescription("Test description");
    meta.setSubjects(List.of("Algebra"));
    meta.setPublish(false);
    meta.setLicense(Optional.empty());
    return meta;
  }
}
