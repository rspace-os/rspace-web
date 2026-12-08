package com.researchspace.core.util.http;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * Builds {@link RestTemplate}s whose connections cannot wait forever.
 *
 * <p>A plain {@code new RestTemplate()} uses {@link SimpleClientHttpRequestFactory}, whose {@code
 * HttpURLConnection} defaults to no connect and no read timeout, so a stalled remote server holds
 * the calling thread indefinitely.
 *
 * <p>The read timeout is an inactivity limit for each socket read, not a cap on the total time of a
 * request: a server that keeps sending data slowly can take longer than the read timeout overall.
 *
 * <p>Both timeouts must be between 1 ms and {@link Integer#MAX_VALUE} ms. {@code HttpURLConnection}
 * treats zero as "no timeout", and Spring narrows the value to an {@code int}, so zero, negative or
 * larger values would silently restore the unbounded wait. They are rejected instead.
 */
public final class TimeoutRestTemplates {

  static final Duration MAX_TIMEOUT = Duration.ofMillis(Integer.MAX_VALUE);

  private TimeoutRestTemplates() {}

  /**
   * @param connect maximum time to establish the connection
   * @param read maximum time to wait for data on each socket read
   * @return a request factory with both timeouts set
   * @throws IllegalArgumentException if either timeout is outside 1 to {@link Integer#MAX_VALUE} ms
   */
  public static SimpleClientHttpRequestFactory requestFactory(Duration connect, Duration read) {
    requireBounded("connect", connect);
    requireBounded("read", read);
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(connect);
    factory.setReadTimeout(read);
    return factory;
  }

  /**
   * @param connect maximum time to establish the connection
   * @param read maximum time to wait for data on each socket read
   * @return a {@link RestTemplate} on a {@link #requestFactory(Duration, Duration)}
   * @throws IllegalArgumentException if either timeout is outside 1 to {@link Integer#MAX_VALUE} ms
   */
  public static RestTemplate create(Duration connect, Duration read) {
    return new RestTemplate(requestFactory(connect, read));
  }

  private static void requireBounded(String name, Duration timeout) {
    // compare whole milliseconds: Spring drops anything below a millisecond
    if (timeout == null || timeout.compareTo(MAX_TIMEOUT) > 0 || timeout.toMillis() < 1) {
      throw new IllegalArgumentException(
          String.format(
              "HTTP %s timeout must be between 1 and %d ms, but was %s",
              name, Integer.MAX_VALUE, timeout));
    }
  }
}
