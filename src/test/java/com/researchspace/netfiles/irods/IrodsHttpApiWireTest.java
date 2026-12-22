// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.netfiles.NfsAuthException;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the HTTP stack the public constructor builds, which MockRestServiceServer replaces. */
class IrodsHttpApiWireTest {

  private static final String INFO_070 =
      "{\"api_version\":\"0.7.0\",\"max_size_of_request_body_in_bytes\":8388608}";

  private HttpServer server;
  private String baseUrl;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private void serve(String path, int status, String body) {
    server.createContext(
        path,
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
  }

  @Test
  void aWrongPasswordOnTheRealHttpStackIsAnAuthenticationFailure() {
    serve("/api/info", 200, INFO_070);
    serve("/api/authenticate", 401, "");

    assertThrows(
        NfsAuthException.class, () -> new IrodsHttpApi(baseUrl + "/api", "alice", "wrong").login());
  }

  // an expired token on an upload or a delete is renewed as on a read, over the real HTTP stack
  @Test
  void anExpiredTokenOnAPostWithABodyIsRenewedOnTheRealHttpStack() throws IOException {
    AtomicInteger logins = new AtomicInteger();
    AtomicInteger removes = new AtomicInteger();
    serve("/api/info", 200, INFO_070);
    server.createContext(
        "/api/authenticate",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          byte[] token = ("t" + logins.incrementAndGet()).getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, token.length);
          exchange.getResponseBody().write(token);
          exchange.close();
        });
    server.createContext(
        "/api/data-objects",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          if (removes.incrementAndGet() == 1) {
            exchange.sendResponseHeaders(401, -1);
          } else {
            byte[] ok = "{\"irods_response\":{\"status_code\":0}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            exchange.getResponseBody().write(ok);
          }
          exchange.close();
        });

    new IrodsHttpApi(baseUrl + "/api", "alice", "pw").remove("/tempZone/home/alice/a.txt");

    assertEquals(2, logins.get());
    assertEquals(2, removes.get());
  }

  @Test
  void aRedirectIsNeverFollowed() {
    AtomicInteger elsewhere = new AtomicInteger();
    server.createContext(
        "/api/info",
        exchange -> {
          exchange.getResponseHeaders().add("Location", baseUrl + "/elsewhere/info");
          exchange.sendResponseHeaders(302, -1);
          exchange.close();
        });
    server.createContext(
        "/elsewhere/info",
        exchange -> {
          elsewhere.incrementAndGet();
          byte[] body = INFO_070.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });

    LocalizedIOException refused =
        assertThrows(
            LocalizedIOException.class,
            () -> new IrodsHttpApi(baseUrl + "/api", "alice", "pw").info());

    assertEquals("netFileStores.irods.httpApi.notFound", refused.getMessage());
    assertEquals(0, elsewhere.get());
  }
}
