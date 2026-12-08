package com.researchspace.documentconversion.ext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.researchspace.apiutils.rest.utils.SimpleResilienceFacade;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.ConvertibleFile;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class AsposeWebAppClientTest {

  private static final URI SERVICE = URI.create("http://aspose.test");
  private static final String PDF_URL = "http://aspose.test/aspose/files?format=pdf&customerId=c1";
  private static final String HTML_URL =
      "http://aspose.test/aspose/files?format=html&customerId=c1";

  @TempDir Path tempDir;
  private Path stagingRoot;
  private Path outDir;
  private ConvertibleFile input;
  private SimpleResilienceFacade facade;

  @BeforeEach
  void setUp() throws IOException {
    stagingRoot = Files.createDirectory(tempDir.resolve("staging"));
    outDir = Files.createDirectory(tempDir.resolve("out"));
    // MockRestServiceServer buffers the request, so keep the upload tiny
    input = new ConvertibleFile(Files.writeString(tempDir.resolve("input.docx"), "x").toFile());
    facade = new SimpleResilienceFacade("aspose-test", 10, 50);
  }

  @Test
  void pdfResponseWrittenToOutFile() throws IOException {
    RestTemplate template = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
    byte[] body = randomBytes(5 * 1024 * 1024);
    server
        .expect(requestTo(PDF_URL))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess(body, MediaType.APPLICATION_PDF));
    File outFile = outDir.resolve("result.pdf").toFile();

    ConversionResult result = client(template).convert(input, "pdf", outFile);

    assertTrue(result.isSuccessful());
    assertArrayEquals(body, Files.readAllBytes(outFile.toPath()));
    assertStagingCleanedUp();
    server.verify();
  }

  @Test
  void pdfResponseIsNotBufferedOnHeap() {
    RestTemplate template = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
    byte[] body = new byte[32 * 1024 * 1024];
    server.expect(requestTo(PDF_URL)).andRespond(withSuccess(body, MediaType.APPLICATION_PDF));
    AsposeWebAppClient client = client(template);
    File outFile = outDir.resolve("result.pdf").toFile();
    com.sun.management.ThreadMXBean threads =
        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    long before = threads.getCurrentThreadAllocatedBytes();
    ConversionResult result = client.convert(input, "pdf", outFile);
    long allocated = threads.getCurrentThreadAllocatedBytes() - before;

    assertTrue(result.isSuccessful());
    assertEquals(body.length, outFile.length());
    assertThat(allocated).isLessThan(8L * 1024 * 1024);
  }

  @Test
  void htmlZipResponseUnzipped() throws IOException {
    RestTemplate template = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
    byte[] html = "<html>converted</html>".getBytes(StandardCharsets.UTF_8);
    byte[] image = randomBytes(1024);
    server
        .expect(requestTo(HTML_URL))
        .andRespond(withSuccess(zip(html, image), MediaType.APPLICATION_OCTET_STREAM));
    File outFile = outDir.resolve("result.html").toFile();

    ConversionResult result = client(template).convert(input, "html", outFile);

    assertTrue(result.isSuccessful());
    assertArrayEquals(html, Files.readAllBytes(outFile.toPath()));
    assertArrayEquals(image, Files.readAllBytes(outDir.resolve("image1.png")));
    assertFalse(Files.exists(outDir.resolve("doc.html")));
    assertStagingCleanedUp();
  }

  @Test
  void readErrorAfterFirstZipEntryLeavesExistingOutputs() throws IOException {
    byte[] html = "<html>new</html>".getBytes(StandardCharsets.UTF_8);
    ByteArrayOutputStream zipBytes = new ByteArrayOutputStream();
    int afterFirstEntry;
    try (ZipOutputStream zos = new ZipOutputStream(zipBytes)) {
      zos.putNextEntry(new ZipEntry("doc.html"));
      zos.write(html);
      zos.closeEntry();
      afterFirstEntry = zipBytes.size();
      zos.putNextEntry(new ZipEntry("image1.png"));
      zos.write(randomBytes(512 * 1024));
      zos.closeEntry();
    }
    File outFile = Files.writeString(outDir.resolve("result.html"), "old html").toFile();
    Path image = Files.writeString(outDir.resolve("image1.png"), "old image");

    ConversionResult result =
        client(failingTemplate(zipBytes.toByteArray(), afterFirstEntry + 1024))
            .convert(input, "html", outFile);

    assertFalse(result.isSuccessful());
    assertEquals("old html", Files.readString(outFile.toPath()));
    assertEquals("old image", Files.readString(image));
    assertStagingCleanedUp();
  }

  @Test
  void readErrorMidPdfLeavesExistingOutFile() throws IOException {
    File outFile = Files.writeString(outDir.resolve("result.pdf"), "old pdf").toFile();

    ConversionResult result =
        client(failingTemplate(randomBytes(1024 * 1024), 256 * 1024))
            .convert(input, "pdf", outFile);

    assertFalse(result.isSuccessful());
    assertEquals("old pdf", Files.readString(outFile.toPath()));
    assertStagingCleanedUp();
  }

  @Test
  void localWriteFailureIsNotARemoteFailure() throws IOException {
    RestTemplate template = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
    server
        .expect(requestTo(PDF_URL))
        .andRespond(withSuccess(randomBytes(1024), MediaType.APPLICATION_PDF));
    AsposeWebAppClient client =
        new AsposeWebAppClient(SERVICE, null, () -> "c1", template, facade) {
          @Override
          Path stagingRoot() {
            return stagingRoot;
          }

          @Override
          OutputStream openStagingFile(Path staged) {
            return new OutputStream() {
              @Override
              public void write(int b) throws IOException {
                throw new IOException("disk full");
              }
            };
          }
        };
    File outFile = Files.writeString(outDir.resolve("result.pdf"), "old pdf").toFile();

    ConversionResult result = client.convert(input, "pdf", outFile);

    assertFalse(result.isSuccessful());
    assertEquals("old pdf", Files.readString(outFile.toPath()));
    server.verify();
    CircuitBreaker breaker = (CircuitBreaker) ReflectionTestUtils.getField(facade, "circuitBreaker");
    assertEquals(0, breaker.getMetrics().getNumberOfFailedCalls());
    assertStagingCleanedUp();
  }

  @Test
  void serverErrorThenSuccessLeavesCompleteFile() throws IOException {
    RestTemplate template = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
    byte[] body = randomBytes(64 * 1024);
    server.expect(requestTo(PDF_URL)).andRespond(withServiceUnavailable());
    server.expect(requestTo(PDF_URL)).andRespond(withSuccess(body, MediaType.APPLICATION_PDF));
    File outFile = outDir.resolve("result.pdf").toFile();

    ConversionResult result = client(template).convert(input, "pdf", outFile);

    assertTrue(result.isSuccessful());
    assertArrayEquals(body, Files.readAllBytes(outFile.toPath()));
    assertThat(outDir.toFile().list()).containsExactly("result.pdf");
    assertStagingCleanedUp();
    server.verify();
  }

  /**
   * {@code MockRestServiceServer.bindTo} replaces the request factory, so the timeouts are only
   * visible on a client built through the public constructor.
   */
  @Test
  void connectAndReadTimeoutsSet() {
    AsposeWebAppClient client = new AsposeWebAppClient(SERVICE, null, () -> "c1");

    RestTemplate template = (RestTemplate) ReflectionTestUtils.getField(client, "template");
    SimpleClientHttpRequestFactory factory =
        assertInstanceOf(SimpleClientHttpRequestFactory.class, template.getRequestFactory());
    assertEquals(5_000, ReflectionTestUtils.getField(factory, "connectTimeout"));
    assertEquals(120_000, ReflectionTestUtils.getField(factory, "readTimeout"));
  }

  private AsposeWebAppClient client(RestTemplate template) {
    return new AsposeWebAppClient(SERVICE, null, () -> "c1", template, facade) {
      @Override
      Path stagingRoot() {
        return stagingRoot;
      }
    };
  }

  /** A template whose response body throws after {@code failAfter} bytes. */
  private RestTemplate failingTemplate(byte[] body, int failAfter) {
    ClientHttpRequestFactory factory =
        (uri, httpMethod) -> {
          MockClientHttpRequest request = new MockClientHttpRequest(httpMethod, uri);
          request.setResponse(
              new MockClientHttpResponse(new FailingInputStream(body, failAfter), HttpStatus.OK));
          return request;
        };
    return new RestTemplate(factory);
  }

  private void assertStagingCleanedUp() {
    assertThat(stagingRoot.toFile().list()).isEmpty();
  }

  private static byte[] zip(byte[] html, byte[] image) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
      zos.putNextEntry(new ZipEntry("doc.html"));
      zos.write(html);
      zos.closeEntry();
      zos.putNextEntry(new ZipEntry("image1.png"));
      zos.write(image);
      zos.closeEntry();
    }
    return bytes.toByteArray();
  }

  private static byte[] randomBytes(int size) {
    byte[] bytes = new byte[size];
    new Random(42).nextBytes(bytes);
    return bytes;
  }

  private static class FailingInputStream extends InputStream {
    private final byte[] body;
    private final int failAfter;
    private int position;

    FailingInputStream(byte[] body, int failAfter) {
      this.body = body;
      this.failAfter = failAfter;
    }

    @Override
    public int read() throws IOException {
      byte[] one = new byte[1];
      return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (position >= failAfter) {
        throw new IOException("connection reset");
      }
      int n = Math.min(len, failAfter - position);
      System.arraycopy(body, position, b, off, n);
      position += n;
      return n;
    }
  }
}
