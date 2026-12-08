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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
      attemptDir = Files.createTempDirectory(stagingRoot(), "aspose-");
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
                          response -> stageBody(response.getBody(), staged, localError))));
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
    } catch (IOException ie) {
      log.warn(
          "Could not save Aspose web response for {}: {}", toConvert.getName(), ie.getMessage());
      return new ConversionResult(ie.getMessage());
    } finally {
      deleteQuietly(attemptDir);
    }
  }

  /** Parent of the per-call staging directories; overridden in tests. */
  Path stagingRoot() throws IOException {
    return IoUtils.createOrGetSecureTempDirectory();
  }

  /** Opens the staging file; overridden in tests to simulate local write failures. */
  OutputStream openStagingFile(Path staged) throws IOException {
    return Files.newOutputStream(staged);
  }

  /**
   * Copies the response body to the staging file. Read errors propagate (a remote failure); write
   * errors are recorded in {@code localError} so the call still counts as a remote success.
   */
  private Boolean stageBody(InputStream body, Path staged, AtomicReference<IOException> localError)
      throws IOException {
    OutputStream out;
    try {
      out = openStagingFile(staged);
    } catch (IOException e) {
      localError.set(e);
      return Boolean.FALSE;
    }
    try {
      byte[] buffer = new byte[STAGING_BUFFER_SIZE];
      int read;
      while ((read = body.read(buffer)) != -1) {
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
    return Boolean.TRUE;
  }

  private boolean isHtmlToWord(Convertible toConvert, String outputExtension) {
    return FilenameUtils.getExtension(toConvert.getName()).equalsIgnoreCase("html")
        && outputExtension.toLowerCase().contains("doc");
  }

  /** Moves a complete staged response into place; nothing visible changes before this. */
  private ConversionResult publish(Path staged, Path attemptDir, File outFile, String outputExt)
      throws IOException {
    if (outputExt.equalsIgnoreCase("html")) {
      // we are getting HTML + images as a zip file.
      Path extracted = Files.createDirectory(attemptDir.resolve("out"));
      try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(staged))) {
        unzipWordToHtmlResponse(zis, extracted.toFile(), outFile.getName());
      }
      File destDir = outFile.getParentFile();
      try (Stream<Path> files = Files.list(extracted)) {
        for (Path file : (Iterable<Path>) files::iterator) {
          moveIntoPlace(file, destDir.toPath().resolve(file.getFileName().toString()));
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

  // unzips entries into a flat folder structure; the html entry is written as htmlFileName.
  void unzipWordToHtmlResponse(ZipInputStream zis, File destDir, String htmlFileName)
      throws IOException {
    ZipEntry zipEntry = null;
    while ((zipEntry = zis.getNextEntry()) != null) {
      // don't write directories. Write all zip files in flat list.
      if (zipEntry.isDirectory()) {
        zis.closeEntry();
        continue;
      }

      File newFile = newFile(destDir, zipEntry);
      // this html file is the main content and is set to be the defined outfile
      if (zipEntry.getName().endsWith(".html")) {
        newFile = new File(destDir, htmlFileName);
      }
      try (FileOutputStream fos = new FileOutputStream(newFile)) {
        IOUtils.copy(zis, fos, 4096);
      }
      zis.closeEntry();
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
