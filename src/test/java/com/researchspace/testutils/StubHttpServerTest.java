package com.researchspace.testutils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Covers the matching rules {@link StubHttpServer} relies on. */
class StubHttpServerTest {

  private StubHttpServer server;
  private final HttpClient http = HttpClient.newHttpClient();

  @BeforeEach
  void setUp() throws Exception {
    server = new StubHttpServer();
  }

  @AfterEach
  void tearDown() {
    server.stop();
  }

  private HttpResponse<String> get(String pathAndQuery) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create(server.getBaseUrl() + pathAndQuery)).build(),
        BodyHandlers.ofString());
  }

  @Test
  void unmatchedRequestGets404() throws Exception {
    assertEquals(404, get("/nothing").statusCode());
  }

  @Test
  void matchesOnPath() throws Exception {
    server.get("/api").respond("version");
    HttpResponse<String> response = get("/api");
    assertEquals(200, response.statusCode());
    assertEquals("version", response.body());
  }

  @Test
  void pathMatchIsExact() throws Exception {
    server.get("/api").respond("version");
    assertEquals(404, get("/api/v0").statusCode());
  }

  @Test
  void methodMustMatch() throws Exception {
    server.post("/login").respond("posted");
    assertEquals(404, get("/login").statusCode());
  }

  @Test
  void declaredQueryParametersMustBePresent() throws Exception {
    server.get("/items").query("offset", "0").respond("first page");
    assertEquals("first page", get("/items?offset=0").body());
    assertEquals(404, get("/items?offset=200").statusCode());
  }

  @Test
  void undeclaredQueryParametersAreIgnored() throws Exception {
    server.get("/items").query("offset", "0").respond("first page");
    assertEquals("first page", get("/items?offset=0&childCount=true").body());
  }

  @Test
  void stubsOnOnePathAreDiscriminatedByQuery() throws Exception {
    server.get("/items").query("offset", "0").respond("page one");
    server.get("/items").query("offset", "200").respond("page two");
    assertEquals("page one", get("/items?offset=0").body());
    assertEquals("page two", get("/items?offset=200").body());
  }

  @Test
  void multiValuedQueryParameterRequiresEveryValue() throws Exception {
    server.get("/thumbnails").query("id", "1", "2").respond("both");
    assertEquals("both", get("/thumbnails?id=1&id=2").body());
    assertEquals(404, get("/thumbnails?id=1").statusCode());
  }

  @Test
  void onceStubStopsMatchingAfterOneRequest() throws Exception {
    server.get("/api").once().respond("version");
    assertEquals(200, get("/api").statusCode());
    assertEquals(404, get("/api").statusCode());
  }

  @Test
  void resetDropsEveryStub() throws Exception {
    server.get("/api").respond("version");
    server.reset();
    assertEquals(404, get("/api").statusCode());
  }

  @Test
  void stubAnswersJsonWithStatus200ByDefault() throws Exception {
    server.get("/api").respond("{}");
    HttpResponse<String> response = get("/api");
    assertEquals(200, response.statusCode());
    assertEquals("application/json", response.headers().firstValue("Content-Type").orElse(""));
  }

  @Test
  void statusAndContentTypeAreConfigurable() throws Exception {
    server.get("/page").status(500).contentType("text/html").respond("<html/>");
    HttpResponse<String> response = get("/page");
    assertEquals(500, response.statusCode());
    assertEquals("text/html", response.headers().firstValue("Content-Type").orElse(""));
    assertEquals("<html/>", response.body());
  }

  @Test
  void delayHoldsTheResponse() throws Exception {
    server.get("/slow").delay(Duration.ofMillis(300)).respond("late");
    long start = System.nanoTime();
    assertEquals("late", get("/slow").body());
    assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() >= 300);
  }

  @Test
  void requestCountCountsEveryRequestOnAPathUntilReset() throws Exception {
    server.get("/api").respond("version");
    get("/api");
    get("/api?x=1");
    get("/unmatched");
    assertEquals(2, server.requestCount("/api"));
    assertEquals(1, server.requestCount("/unmatched"));
    server.reset();
    assertEquals(0, server.requestCount("/api"));
  }
}
