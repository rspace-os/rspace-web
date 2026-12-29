package com.researchspace.core.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URLConnection;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class LimitedBytesFromURLRetrieverTest {
  public static final String VALID_URL = "https://www.google.com";
  public static final String INVALID_URL = "https://www.g12345oogle.com";
  Supplier<byte[]> defaultSupplier = () -> new byte[] {-22};

  static class LimitedBytesFromURLRetrieverTSS extends LimitedBytesFromURLRetriever {
    static byte[] source;

    public LimitedBytesFromURLRetrieverTSS(int timeoutMillis, long maxByteSize) {
      super(timeoutMillis, maxByteSize);
    }

    InputStream getInputStream(URLConnection urlConnection) {
      return new ByteArrayInputStream(source);
    }
  }

  @Test
  void assertConstructorArgs() {
    assertThrows(IllegalArgumentException.class, () -> new LimitedBytesFromURLRetriever(0, 0));
    assertThrows(IllegalArgumentException.class, () -> new LimitedBytesFromURLRetriever(-1, 1));
    assertThrows(IllegalArgumentException.class, () -> new LimitedBytesFromURLRetriever(1, -1));
  }

  @Test
  void limitExceededReturnsDefault() {
    LimitedBytesFromURLRetrieverTSS urlRetriever = new LimitedBytesFromURLRetrieverTSS(100, 10);
    urlRetriever.source = new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}; // 1 too big
    byte[] bytes = urlRetriever.retrieveUrlBytesQuietly(VALID_URL, defaultSupplier);
    assertThat(bytes).containsExactly(defaultSupplier.get());
  }

  @Test
  void limitNotExceededReturnsBytes() {
    LimitedBytesFromURLRetrieverTSS urlRetriever = new LimitedBytesFromURLRetrieverTSS(100, 10);
    urlRetriever.source = new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10}; // 10 is max allowed length
    byte[] bytes = urlRetriever.retrieveUrlBytesQuietly(VALID_URL, defaultSupplier);
    assertThat(bytes).containsExactly(urlRetriever.source);
  }

  @Test
  // DNS resolution of the invalid host is not bounded by the retriever's connect
  // timeout and can stall for seconds when the suite runs under load
  @Timeout(10)
  void timeoutTriggeredForInvalidURL() {
    int timeoutMillis = 100;
    LimitedBytesFromURLRetriever urlRetriever = new LimitedBytesFromURLRetriever(timeoutMillis, 10);
    byte[] bytes = urlRetriever.retrieveUrlBytesQuietly(INVALID_URL, defaultSupplier);
    assertThat(bytes).containsExactly(defaultSupplier.get());
  }
}
