package com.researchspace.documentconversion.ext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.researchspace.apiutils.rest.utils.SimpleResilienceFacade;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.ConvertibleFile;
import com.sun.management.ThreadMXBean;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.zip.CRC32;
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
  private Path outDir;
  private ConvertibleFile input;
  private SimpleResilienceFacade facade;

  @BeforeEach
  void setUp() throws IOException {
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
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    long before = threads.getCurrentThreadAllocatedBytes();
    ConversionResult result = client.convert(input, "pdf", outFile);
    long allocated = threads.getCurrentThreadAllocatedBytes() - before;

    assertTrue(result.isSuccessful());
    assertEquals(body.length, outFile.length());
    assertThat(allocated).isLessThan(16L * 1024 * 1024);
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
    assertThat(outDir.toFile().list()).containsExactlyInAnyOrder("result.html", "image1.png");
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
    File outFile = existingOutputs("result.html");

    ConversionResult result =
        client(failingTemplate(zipBytes.toByteArray(), afterFirstEntry + 1024))
            .convert(input, "html", outFile);

    assertFalse(result.isSuccessful());
    assertExistingOutputsUntouched(outFile);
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
    CircuitBreaker breaker =
        (CircuitBreaker) ReflectionTestUtils.getField(facade, "circuitBreaker");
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

  @Test
  void bodyShorterThanContentLengthLeavesExistingOutputs() throws IOException {
    byte[] body = randomBytes(64 * 1024);
    File outFile = existingOutputs("result.pdf");

    ConversionResult result =
        client(stubTemplate(() -> new ByteArrayInputStream(body), body.length + 1024L))
            .convert(input, "pdf", outFile);

    assertFalse(result.isSuccessful());
    assertExistingOutputsUntouched(outFile);
  }

  @Test
  void zipWithoutCentralDirectoryLeavesExistingOutputs() throws IOException {
    byte[] body =
        zipWithoutCentralDirectory(
            "<html>new</html>".getBytes(StandardCharsets.UTF_8), randomBytes(1024));
    File outFile = existingOutputs("result.html");

    ConversionResult result =
        client(stubTemplate(() -> new ByteArrayInputStream(body), body.length))
            .convert(input, "html", outFile);

    assertFalse(result.isSuccessful());
    assertExistingOutputsUntouched(outFile);
  }

  @Test
  void zipWithoutHtmlEntryLeavesExistingOutputs() throws IOException {
    byte[] body = zip(null, randomBytes(1024));
    File outFile = existingOutputs("result.html");

    ConversionResult result =
        client(stubTemplate(() -> new ByteArrayInputStream(body), body.length))
            .convert(input, "html", outFile);

    assertFalse(result.isSuccessful());
    assertExistingOutputsUntouched(outFile);
  }

  @Test
  void zipEntryFailingCrcCheckLeavesExistingOutputs() throws IOException {
    byte[] body =
        zipWithDamagedStoredImage(
            "<html>new</html>".getBytes(StandardCharsets.UTF_8), randomBytes(1024));
    File outFile = existingOutputs("result.html");

    ConversionResult result =
        client(stubTemplate(() -> new ByteArrayInputStream(body), body.length))
            .convert(input, "html", outFile);

    assertFalse(result.isSuccessful());
    assertExistingOutputsUntouched(outFile);
  }

  @Test
  void replacedOutputsAreOwnerOnly() throws IOException {
    assumeTrue(outDir.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Set<PosixFilePermission> ownerOnly = PosixFilePermissions.fromString("rw-------");
    File pdfOut = existingOutputs("result.pdf");
    Files.setPosixFilePermissions(pdfOut.toPath(), ownerOnly);
    byte[] html = "<html>converted</html>".getBytes(StandardCharsets.UTF_8);
    byte[] htmlZip = zip(html, randomBytes(1024));
    File htmlOut = outDir.resolve("result.html").toFile();

    assertTrue(
        client(stubTemplate(() -> new ByteArrayInputStream(html), html.length))
            .convert(input, "pdf", pdfOut)
            .isSuccessful());
    assertTrue(
        client(stubTemplate(() -> new ByteArrayInputStream(htmlZip), htmlZip.length))
            .convert(input, "html", htmlOut)
            .isSuccessful());

    assertEquals(ownerOnly, Files.getPosixFilePermissions(pdfOut.toPath()));
    assertEquals(ownerOnly, Files.getPosixFilePermissions(htmlOut.toPath()));
    assertEquals(ownerOnly, Files.getPosixFilePermissions(outDir.resolve("image1.png")));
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

  /**
   * Spring drains an open response body during cleanup, so without closing it a stalled download
   * waits a second read timeout before the call returns.
   */
  @Test
  void stalledDownloadReturnsAfterOneReadTimeout() throws Exception {
    int readTimeoutMs = 1_000;
    CountDownLatch release = new CountDownLatch(1);
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    ExecutorService executor = Executors.newCachedThreadPool();
    server.setExecutor(executor);
    server.createContext(
        "/aspose/files",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          exchange.sendResponseHeaders(200, 1024 * 1024);
          exchange.getResponseBody().write(new byte[1024]);
          exchange.getResponseBody().flush();
          try {
            release.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          exchange.close();
        });
    server.start();
    try {
      URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
      AsposeWebAppClient client =
          new AsposeWebAppClient(uri, null, () -> "c1", 1_000, readTimeoutMs);
      File outFile = Files.writeString(outDir.resolve("result.pdf"), "old pdf").toFile();

      long start = System.nanoTime();
      ConversionResult result = client.convert(input, "pdf", outFile);
      long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

      assertFalse(result.isSuccessful());
      assertEquals("old pdf", Files.readString(outFile.toPath()));
      assertThat(elapsedMs).isLessThan(readTimeoutMs * 2L - 300);
    } finally {
      release.countDown();
      server.stop(0);
      executor.shutdownNow();
    }
  }

  private AsposeWebAppClient client(RestTemplate template) {
    return new AsposeWebAppClient(SERVICE, null, () -> "c1", template, facade);
  }

  /** A template whose response body throws after {@code failAfter} bytes. */
  private RestTemplate failingTemplate(byte[] body, int failAfter) {
    return stubTemplate(() -> new FailingInputStream(body, failAfter), -1);
  }

  /** A template answering every call with {@code body} and an optional Content-Length. */
  private RestTemplate stubTemplate(Supplier<InputStream> body, long contentLength) {
    ClientHttpRequestFactory factory =
        (uri, httpMethod) -> {
          MockClientHttpRequest request = new MockClientHttpRequest(httpMethod, uri);
          MockClientHttpResponse response = new MockClientHttpResponse(body.get(), HttpStatus.OK);
          if (contentLength >= 0) {
            response.getHeaders().setContentLength(contentLength);
          }
          request.setResponse(response);
          return request;
        };
    return new RestTemplate(factory);
  }

  /** Writes an old html (or pdf) output and an old image, as left by an earlier conversion. */
  private File existingOutputs(String outName) throws IOException {
    Files.writeString(outDir.resolve("image1.png"), "old image");
    return Files.writeString(outDir.resolve(outName), "old output").toFile();
  }

  private void assertExistingOutputsUntouched(File outFile) throws IOException {
    assertEquals("old output", Files.readString(outFile.toPath()));
    assertEquals("old image", Files.readString(outDir.resolve("image1.png")));
    assertStagingCleanedUp();
  }

  private void assertStagingCleanedUp() {
    assertThat(outDir.toFile().list()).noneMatch(name -> name.startsWith(".aspose-"));
  }

  private static byte[] zip(byte[] html, byte[] image) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
      if (html != null) {
        zos.putNextEntry(new ZipEntry("doc.html"));
        zos.write(html);
        zos.closeEntry();
      }
      zos.putNextEntry(new ZipEntry("image1.png"));
      zos.write(image);
      zos.closeEntry();
    }
    return bytes.toByteArray();
  }

  /**
   * A valid zip whose last entry, a stored image, has one data byte flipped after its CRC was
   * recorded, so the central directory and length are intact but the entry fails its CRC check.
   */
  private static byte[] zipWithDamagedStoredImage(byte[] html, byte[] image) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
      zos.putNextEntry(new ZipEntry("doc.html"));
      zos.write(html);
      zos.closeEntry();
      ZipEntry stored = new ZipEntry("image1.png");
      CRC32 crc = new CRC32();
      crc.update(image);
      stored.setMethod(ZipEntry.STORED);
      stored.setSize(image.length);
      stored.setCrc(crc.getValue());
      zos.putNextEntry(stored);
      zos.write(image);
      zos.closeEntry();
    }
    byte[] raw = bytes.toByteArray();
    // the end-of-central-directory record (no comment) holds the central directory offset at +16
    int eocd = raw.length - 22;
    int centralDirectory =
        (raw[eocd + 16] & 0xFF)
            | (raw[eocd + 17] & 0xFF) << 8
            | (raw[eocd + 18] & 0xFF) << 16
            | (raw[eocd + 19] & 0xFF) << 24;
    raw[centralDirectory - 1] ^= 0x01;
    return raw;
  }

  /** The local entries of a zip without its central directory. */
  private static byte[] zipWithoutCentralDirectory(byte[] html, byte[] image) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ZipOutputStream zos = new ZipOutputStream(bytes);
    zos.putNextEntry(new ZipEntry("doc.html"));
    zos.write(html);
    zos.closeEntry();
    zos.putNextEntry(new ZipEntry("image1.png"));
    zos.write(image);
    zos.closeEntry();
    zos.flush();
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
