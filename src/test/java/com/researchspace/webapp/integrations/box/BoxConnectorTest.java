package com.researchspace.webapp.integrations.box;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIException;
import com.box.sdk.BoxFileVersion;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BoxConnectorTest {

  private static final String FILE_ID = "1234";
  private static final String VERSION_ID = "222";
  private static final int CHUNK = 64 * 1024;

  private final BoxConnector connector = new BoxConnector();
  private final ExecutorService serverThreads = Executors.newCachedThreadPool();
  private HttpServer server;
  private BoxFileVersion version;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(serverThreads);
    server.start();
    BoxAPIConnection api = new BoxAPIConnection("token");
    api.setBaseURL("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    api.setMaxRequestAttempts(1);
    version = new BoxFileVersion(api, "{\"type\":\"file_version\",\"id\":\"222\"}", FILE_ID);
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
    serverThreads.shutdownNow();
  }

  @Test
  void copiesTheRequestedVersion() throws Exception {
    byte[] content = "file content".getBytes(StandardCharsets.UTF_8);
    AtomicReference<String> requested = new AtomicReference<>();
    server.createContext(
        "/files",
        exchange -> {
          requested.set(exchange.getRequestURI().toString());
          exchange.sendResponseHeaders(200, content.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(content);
          }
        });
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    connector.downloadFileVersion(version, out);

    assertEquals("/files/" + FILE_ID + "/content?version=" + VERSION_ID, requested.get());
    assertArrayEquals(content, out.toByteArray());
  }

  @Test
  void acceptedButNotReadyThrowsWithRetryAfterAndWritesNothing() {
    server.createContext(
        "/files",
        exchange -> {
          exchange.getResponseHeaders().add("Retry-After", "5");
          exchange.sendResponseHeaders(202, -1);
          exchange.close();
        });
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    BoxConnector.FileNotReadyException thrown =
        assertThrows(
            BoxConnector.FileNotReadyException.class,
            () -> connector.downloadFileVersion(version, out));

    assertEquals("5", thrown.getRetryAfter());
    assertEquals(0, out.size());
  }

  @Test
  void zeroByteFileServedWith200CopiesNothing() throws Exception {
    server.createContext(
        "/files",
        exchange -> {
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    connector.downloadFileVersion(version, out);

    assertEquals(0, out.size());
  }

  @Test
  void downstreamWriteFailureClosesUpstreamConnection() throws Exception {
    long advertised = 256L * 1024 * 1024;
    AtomicLong served = new AtomicLong();
    CountDownLatch upstreamClosed = new CountDownLatch(1);
    server.createContext(
        "/files",
        exchange -> {
          exchange.sendResponseHeaders(200, advertised);
          byte[] chunk = new byte[CHUNK];
          try (OutputStream body = exchange.getResponseBody()) {
            while (served.get() < advertised) {
              body.write(chunk);
              served.addAndGet(chunk.length);
            }
          } catch (IOException clientWentAway) {
            upstreamClosed.countDown();
          }
        });
    OutputStream failingClient =
        new OutputStream() {
          @Override
          public void write(int b) throws IOException {
            throw new IOException("client aborted");
          }

          @Override
          public void write(byte[] b, int off, int len) throws IOException {
            throw new IOException("client aborted");
          }
        };

    BoxAPIException thrown =
        assertThrows(
            BoxAPIException.class, () -> connector.downloadFileVersion(version, failingClient));

    assertInstanceOf(IOException.class, thrown.getCause());
    // without the close, the stub blocks on a full socket buffer until the test times out
    assertTrue(upstreamClosed.await(10, TimeUnit.SECONDS), "upstream connection left open");
    assertTrue(served.get() < advertised / 4, "served " + served.get() + " bytes");
  }
}
