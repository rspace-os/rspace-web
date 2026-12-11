package com.researchspace.documentconversion.ext;

import com.researchspace.apiutils.ApiError;
import com.researchspace.apiutils.rest.utils.SimpleResilienceFacade;
import com.researchspace.core.util.IoUtils;
import com.researchspace.core.util.ZipUtils;
import com.researchspace.core.util.version.SemanticVersion;
import com.researchspace.core.util.version.Versionable;
import com.researchspace.documentconversion.spi.AbstractDocumentConversionService;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.documentconversion.spi.ConvertibleFile;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import io.vavr.control.Either;
import io.vavr.control.Try;
import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

@Slf4j
public class AsposeWebAppClient extends AbstractDocumentConversionService
    implements DocumentConversionService, Versionable {

  private static final String UNDEFINED_CUSTOMER = "undefined-customer";
  static final int DEFAULT_CONNECT_TIMEOUT_MS = 5_000;
  static final int DEFAULT_READ_TIMEOUT_MS = 120_000;
  private static final int STAGING_BUFFER_SIZE = 64 * 1024;
  private static final FileAttribute<Set<PosixFilePermission>> OWNER_ONLY =
      PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));

  private URI serviceURI;
  ConversionChecker conversionChecker;
  private RestTemplate template;

  private Supplier<String> customerIDSupplier;
  private String customerID = UNDEFINED_CUSTOMER;
  private SimpleResilienceFacade apiClientResilientFacade;

  public AsposeWebAppClient(
      URI uri, ConversionChecker conversionChecker, Supplier<String> customerIDSupplier) {
    this(
        uri,
        conversionChecker,
        customerIDSupplier,
        DEFAULT_CONNECT_TIMEOUT_MS,
        DEFAULT_READ_TIMEOUT_MS);
  }

  /**
   * @param connectTimeoutMs socket connect timeout
   * @param readTimeoutMs inactivity limit per socket read, not a cap on the whole transfer
   */
  public AsposeWebAppClient(
      URI uri,
      ConversionChecker conversionChecker,
      Supplier<String> customerIDSupplier,
      int connectTimeoutMs,
      int readTimeoutMs) {
    this(
        uri,
        conversionChecker,
        customerIDSupplier,
        timeoutTemplate(connectTimeoutMs, readTimeoutMs),
        new SimpleResilienceFacade("aspose", 1000, 50));
  }

  AsposeWebAppClient(
      URI uri,
      ConversionChecker conversionChecker,
      Supplier<String> customerIDSupplier,
      RestTemplate template,
      SimpleResilienceFacade simpleResilienceFacade) {
    this.serviceURI = uri;
    this.conversionChecker = conversionChecker;
    this.customerIDSupplier = customerIDSupplier;
    this.template = template;
    this.apiClientResilientFacade = simpleResilienceFacade;
  }

  private static RestTemplate timeoutTemplate(int connectTimeoutMs, int readTimeoutMs) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(connectTimeoutMs);
    factory.setReadTimeout(readTimeoutMs);
    return new RestTemplate(factory);
  }

  @PostConstruct
  void init() {
    if (StringUtils.isBlank(customerID) || customerID.equals(UNDEFINED_CUSTOMER)) {
      this.customerID = customerIDSupplier.get();
    }
  }

  @Override
  public ConversionResult convert(Convertible toConvert, String outputExtension) {
    try {
      Path secureTempDir = IoUtils.createOrGetSecureTempDirectory();
      File outFile =
          File.createTempFile(
              FilenameUtils.getBaseName(toConvert.getName()),
              "." + outputExtension,
              secureTempDir.toFile());
      return convert(toConvert, outputExtension, outFile);
    } catch (IOException ie) {
      return new ConversionResult("Couldn't create outfile for " + toConvert.getFileUri());
    }
  }

  @Override
  public ConversionResult convert(Convertible toConvert, String outputExtension, File outFile) {
    init();
    URI url = buildUrl(outputExtension);
    if (isHtmlToWord(toConvert, outputExtension)) {
      try {
        Path secureTempDir = IoUtils.createOrGetSecureTempDirectory();
        File zipOfHtmlAndImages =
            File.createTempFile(
                FilenameUtils.getBaseName(toConvert.getName()), ".zip", secureTempDir.toFile());
        File htmlFileToConvert = new File(getFilePathFromURI(toConvert));
        // zip the folder containing RSpace HTML + any images
        ZipUtils.createZip(zipOfHtmlAndImages, htmlFileToConvert.getParentFile());
        // we will send the zip file to Aspose-web
        toConvert = new ConvertibleFile(zipOfHtmlAndImages);
      } catch (IOException ie) {
        log.warn(
            "Could not generate zip of HTML content for HTML->word export for file {}",
            toConvert.getName());
        return new ConversionResult(ie.getMessage());
      }
    }
    LinkedMultiValueMap<String, Object> map =
        createFileMap(new File(getFilePathFromURI(toConvert)));
    HttpEntity<LinkedMultiValueMap<String, Object>> requestEntity =
        createFilePostRequestEntity(map);

    Path attemptDir = null;
    try {
      // Staging next to outFile keeps the final moves on one file system, so they can be atomic.
      attemptDir =
          Files.createTempDirectory(outFile.getAbsoluteFile().getParentFile().toPath(), ".aspose-");
      Path staged = attemptDir.resolve("response.part");
      AtomicReference<IOException> localError = new AtomicReference<>();
      // A 5xx is thrown by the error handler before the extractor runs, so a retry never follows a
      // partial write. Local write failures are kept out of the supplier so that the circuit
      // breaker and retries only see remote failures.
      Either<ApiError, Boolean> resp =
          apiClientResilientFacade.makeApiCall(
              () ->
                  ResponseEntity.ok(
                      template.execute(
                          url,
                          HttpMethod.POST,
                          template.httpEntityCallback(requestEntity, byte[].class),
                          response ->
                              stageBody(
                                  response.getBody(),
                                  response.getHeaders().getContentLength(),
                                  staged,
                                  localError))));
      if (resp.isLeft()) {
        return new ConversionResult(resp.getLeft().getMessage());
      }
      if (localError.get() != null) {
        log.warn(
            "Could not stage Aspose web response for {}: {}",
            toConvert.getName(),
            localError.get().getMessage());
        return new ConversionResult(localError.get().getMessage());
      }
      return publish(staged, attemptDir, outFile, outputExtension);
    } catch (IOException | RuntimeException e) {
      log.warn("Could not save Aspose web response for {}: {}", toConvert.getName(), e.toString());
      return new ConversionResult(e.getMessage() != null ? e.getMessage() : e.toString());
    } finally {
      deleteQuietly(attemptDir);
    }
  }

  /** Opens the staging file; overridden in tests to simulate local write failures. */
  OutputStream openStagingFile(Path staged) throws IOException {
    return openOwnerOnly(staged);
  }

  /**
   * Copies the response body to the staging file. Read errors and a body shorter or longer than the
   * declared Content-Length propagate (a remote failure); write errors are recorded in {@code
   * localError} so the call still counts as a remote success.
   */
  private Boolean stageBody(
      InputStream body, long declaredLength, Path staged, AtomicReference<IOException> localError)
      throws IOException {
    OutputStream out;
    try {
      out = openStagingFile(staged);
    } catch (IOException e) {
      localError.set(e);
      return Boolean.FALSE;
    }
    long total = 0;
    try {
      byte[] buffer = new byte[STAGING_BUFFER_SIZE];
      int read;
      while ((read = readOrClose(body, buffer)) != -1) {
        total += read;
        try {
          out.write(buffer, 0, read);
        } catch (IOException e) {
          localError.set(e);
          return Boolean.FALSE;
        }
      }
    } finally {
      try {
        out.close();
      } catch (IOException e) {
        localError.compareAndSet(null, e);
      }
    }
    if (declaredLength >= 0 && total != declaredLength) {
      throw new IOException(
          "Incomplete Aspose web response: " + total + " of " + declaredLength + " bytes");
    }
    return Boolean.TRUE;
  }

  /**
   * Reads from the response body and closes it if the read fails. Spring's response cleanup drains
   * a body that is still open, so after a read timeout it would wait a second full read timeout.
   */
  private static int readOrClose(InputStream body, byte[] buffer) throws IOException {
    try {
      return body.read(buffer);
    } catch (IOException e) {
      try {
        body.close();
      } catch (IOException closeError) {
        e.addSuppressed(closeError);
      }
      throw e;
    }
  }

  private boolean isHtmlToWord(Convertible toConvert, String outputExtension) {
    return FilenameUtils.getExtension(toConvert.getName()).equalsIgnoreCase("html")
        && outputExtension.toLowerCase().contains("doc");
  }

  /** Moves a complete, validated staged response into place; nothing visible changes before. */
  private ConversionResult publish(Path staged, Path attemptDir, File outFile, String outputExt)
      throws IOException {
    if (outputExt.equalsIgnoreCase("html")) {
      // we are getting HTML + images as a zip file.
      Path extracted = Files.createDirectory(attemptDir.resolve("out"));
      unzipWordToHtmlResponse(staged.toFile(), extracted.toFile(), outFile.getName());
      Path destDir = outFile.getAbsoluteFile().getParentFile().toPath();
      try (Stream<Path> files = Files.list(extracted)) {
        for (Path file : (Iterable<Path>) files::iterator) {
          moveIntoPlace(file, destDir.resolve(file.getFileName().toString()));
        }
      }
    } else {
      moveIntoPlace(staged, outFile.toPath());
    }
    return new ConversionResult(outFile, getContentTypeForExtension(outputExt));
  }

  private void moveIntoPlace(Path source, Path target) throws IOException {
    try {
      Files.move(
          source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private void deleteQuietly(Path dir) {
    if (dir != null) {
      try {
        FileUtils.deleteDirectory(dir.toFile());
      } catch (IOException e) {
        log.warn("Could not delete Aspose staging directory {}: {}", dir, e.getMessage());
      }
    }
  }

  /** Opens a file for writing, creating it readable and writable by the owner only on POSIX. */
  private static OutputStream openOwnerOnly(Path file) throws IOException {
    if (!Files.exists(file)) {
      if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
        Files.createFile(file, OWNER_ONLY);
      } else {
        Files.createFile(file);
      }
    }
    return Files.newOutputStream(file);
  }

  /**
   * Unzips entries into a flat folder; the html entry is written as htmlFileName. {@link ZipFile}
   * reads the central directory first, so a truncated or malformed archive fails before anything is
   * extracted, an entry whose size or CRC differs from the central directory is rejected, and an
   * archive without an html entry is rejected.
   */
  void unzipWordToHtmlResponse(File zipFile, File destDir, String htmlFileName) throws IOException {
    boolean htmlFound = false;
    try (ZipFile zip = new ZipFile(zipFile)) {
      for (ZipEntry zipEntry : Collections.list(zip.entries())) {
        // don't write directories. Write all zip files in flat list.
        if (zipEntry.isDirectory()) {
          continue;
        }
        File newFile = newFile(destDir, zipEntry);
        // this html file is the main content and is set to be the defined outfile
        if (zipEntry.getName().endsWith(".html")) {
          newFile = new File(destDir, htmlFileName);
          htmlFound = true;
        }
        CheckedInputStream in = new CheckedInputStream(zip.getInputStream(zipEntry), new CRC32());
        long written;
        try (in;
            OutputStream out = openOwnerOnly(newFile.toPath())) {
          written = IOUtils.copyLarge(in, out, new byte[STAGING_BUFFER_SIZE]);
        }
        // ZipFile, unlike ZipInputStream, does not check an entry's CRC
        if (written != zipEntry.getSize() || in.getChecksum().getValue() != zipEntry.getCrc()) {
          throw new IOException("Aspose web response entry is damaged: " + zipEntry.getName());
        }
      }
    }
    if (!htmlFound) {
      throw new IOException("Aspose web response has no html entry");
    }
  }

  File newFile(File destinationDir, ZipEntry zipEntry) throws IOException {
    String zipname = FilenameUtils.getName(zipEntry.getName());
    File destFile = new File(destinationDir, zipname);

    String destDirPath = destinationDir.getCanonicalPath();
    String destFilePath = destFile.getCanonicalPath();
    // zip slip protection in case zip entry has path outside zip file
    if (!destFilePath.startsWith(destDirPath + File.separator)) {
      throw new IOException("Entry is outside of the target dir: " + zipEntry.getName());
    }

    return destFile;
  }

  @Override
  public boolean supportsConversion(Convertible toBeConverted, String toFormat) {
    String fromFormat = FilenameUtils.getExtension(toBeConverted.getName());
    return conversionChecker.supportsConversion(fromFormat, toFormat);
  }

  @Override
  public SemanticVersion getVersion() {
    URI infoUri = infoURI();

    return Try.ofCallable(() -> this.template.getForEntity(infoUri, Map.class))
        .toEither()
        .map(ResponseEntity::getBody)
        .map(m -> ((Map<String, Object>) m.get("app")).get("version"))
        .map(s -> s != null ? new SemanticVersion(s.toString()) : SemanticVersion.UNKNOWN_VERSION)
        .getOrElse(SemanticVersion.UNKNOWN_VERSION);
  }

  @Override
  public String getVersionMessage() {
    return getVersion().toString();
  }

  @Override
  public String getDescription() {
    return "Aspose Document converter web service";
  }

  private URI infoURI() {
    return UriComponentsBuilder.fromUri(serviceURI).path("/actuator/info").build().toUri();
  }

  private URI buildUrl(String format) {
    return UriComponentsBuilder.fromUri(serviceURI)
        .path("/aspose/files")
        .queryParam("format", format)
        .queryParam("customerId", customerID)
        .build()
        .encode()
        .toUri();
  }

  private HttpEntity<LinkedMultiValueMap<String, Object>> createFilePostRequestEntity(
      LinkedMultiValueMap<String, Object> map) {
    return new HttpEntity<>(map);
  }

  private LinkedMultiValueMap<String, Object> createFileMap(File file) {
    LinkedMultiValueMap<String, Object> map = new LinkedMultiValueMap<>();
    map.add("file", new FileSystemResource(file.getAbsolutePath()));
    return map;
  }
}
