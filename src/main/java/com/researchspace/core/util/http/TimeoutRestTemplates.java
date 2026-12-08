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
 */
public final class TimeoutRestTemplates {

  private TimeoutRestTemplates() {}

  /**
   * @param connect maximum time to establish the connection
   * @param read maximum time to wait for data on each socket read
   * @return a request factory with both timeouts set
   */
  public static SimpleClientHttpRequestFactory requestFactory(Duration connect, Duration read) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(connect);
    factory.setReadTimeout(read);
    return factory;
  }

  /**
   * @param connect maximum time to establish the connection
   * @param read maximum time to wait for data on each socket read
   * @return a {@link RestTemplate} on a {@link #requestFactory(Duration, Duration)}
   */
  public static RestTemplate create(Duration connect, Duration read) {
    return new RestTemplate(requestFactory(connect, read));
  }
}
