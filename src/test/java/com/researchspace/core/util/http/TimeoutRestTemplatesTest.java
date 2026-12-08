package com.researchspace.core.util.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

  @ParameterizedTest
  @ValueSource(longs = {0, -1, Integer.MAX_VALUE + 1L})
  void rejectsTimeoutsThatWouldDisableOrOverflow(long millis) {
    Duration valid = Duration.ofSeconds(1);
    Duration invalid = Duration.ofMillis(millis);

    assertThrows(IllegalArgumentException.class, () -> TimeoutRestTemplates.create(invalid, valid));
    assertThrows(IllegalArgumentException.class, () -> TimeoutRestTemplates.create(valid, invalid));
  }

  @Test
  void acceptsTheIntRangeBounds() {
    Duration max = Duration.ofMillis(Integer.MAX_VALUE);
    SimpleClientHttpRequestFactory factory =
        TimeoutRestTemplates.requestFactory(Duration.ofMillis(1), max);

    assertEquals(1, ReflectionTestUtils.getField(factory, "connectTimeout"));
    assertEquals(Integer.MAX_VALUE, ReflectionTestUtils.getField(factory, "readTimeout"));
  }

  /** A server that accepts the connection and never answers must not hold the caller forever. */
  @Test
  void stalledResponseTimesOut() throws Exception {
    InetAddress loopback = InetAddress.getLoopbackAddress();
    try (ServerSocket server = new ServerSocket(0, 1, loopback)) {
      CountDownLatch accepted = new CountDownLatch(1);
      Thread acceptor =
          new Thread(
              () -> {
                try (Socket ignored = server.accept()) {
                  accepted.countDown();
                  Thread.sleep(30_000);
                } catch (Exception e) {
                  // the test interrupts this thread and closes the server socket when it finishes
                }
              });
      acceptor.setDaemon(true);
      acceptor.start();
      RestTemplate template =
          TimeoutRestTemplates.create(Duration.ofSeconds(1), Duration.ofSeconds(1));
      URI url =
          new URI("http", null, loopback.getHostAddress(), server.getLocalPort(), "/", null, null);

      ResourceAccessException thrown =
          assertTimeoutPreemptively(
              Duration.ofSeconds(10),
              () ->
                  assertThrows(
                      ResourceAccessException.class,
                      () -> template.getForObject(url, String.class)));

      assertTrue(accepted.await(0, TimeUnit.SECONDS), "the stalled server accepted the connection");
      assertInstanceOf(SocketTimeoutException.class, thrown.getCause());
      acceptor.interrupt();
    }
  }
}
