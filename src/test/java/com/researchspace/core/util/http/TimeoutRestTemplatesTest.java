package com.researchspace.core.util.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

class TimeoutRestTemplatesTest {

  @Test
  void createSetsBothTimeouts() {
    RestTemplate template =
        TimeoutRestTemplates.create(Duration.ofMillis(1234), Duration.ofMillis(5678));

    SimpleClientHttpRequestFactory factory =
        assertInstanceOf(SimpleClientHttpRequestFactory.class, template.getRequestFactory());
    assertEquals(1234, ReflectionTestUtils.getField(factory, "connectTimeout"));
    assertEquals(5678, ReflectionTestUtils.getField(factory, "readTimeout"));
  }

  /** A server that accepts the connection and never answers must not hold the caller forever. */
  @Test
  void stalledResponseTimesOut() throws Exception {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      Thread acceptor =
          new Thread(
              () -> {
                try (Socket ignored = server.accept()) {
                  Thread.sleep(10_000);
                } catch (Exception e) {
                  // the test closes the server socket when it finishes
                }
              });
      acceptor.setDaemon(true);
      acceptor.start();
      RestTemplate template =
          TimeoutRestTemplates.create(Duration.ofSeconds(1), Duration.ofSeconds(1));
      String url = "http://127.0.0.1:" + server.getLocalPort() + "/stalled";

      assertTimeoutPreemptively(
          Duration.ofSeconds(3),
          () ->
              assertThrows(
                  ResourceAccessException.class, () -> template.getForObject(url, String.class)));
      acceptor.interrupt();
    }
  }
}
