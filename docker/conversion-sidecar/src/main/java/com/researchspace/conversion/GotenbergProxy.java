package com.researchspace.conversion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
class GotenbergProxy {

  private final ConverterProperties properties;
  private final RestClient client;

  private static final Logger LOG = LoggerFactory.getLogger(GotenbergProxy.class);

  GotenbergProxy(ConverterProperties properties) {
    this.properties = properties;
    this.client = client(httpClient());
  }

  private org.apache.hc.client5.http.impl.classic.CloseableHttpClient httpClient() {
    RequestConfig requestConfig =
        RequestConfig.custom()
            .setConnectionRequestTimeout(Timeout.of(properties.connectionRequestTimeout()))
            .setConnectTimeout(Timeout.of(properties.connectTimeout()))
            .setResponseTimeout(Timeout.of(properties.responseTimeout()))
            .build();
    return HttpClients.custom()
        .setDefaultRequestConfig(requestConfig)
        .disableAutomaticRetries()
        .disableCookieManagement()
        .disableRedirectHandling()
        .disableContentCompression()
        .build();
  }

  RestClient client(org.apache.hc.client5.http.impl.classic.CloseableHttpClient apacheClient) {
    return RestClient.builder()
        .baseUrl("http://gotenberg:3000")
        .requestFactory(new HttpComponentsClientHttpRequestFactory(apacheClient))
        .defaultHeader(HttpHeaders.ACCEPT_ENCODING, "identity")
        .build();
  }

  boolean isReady() {
    try {
      return client
          .get()
          .uri("/health")
          .retrieve()
          .toBodilessEntity()
          .getStatusCode()
          .is2xxSuccessful();
    } catch (RuntimeException e) {
      LOG.warn("Gotenberg readiness check failed", e);
      return false;
    }
  }

  ConvertedFile convert(
      Path uploadedFile, String extension, String correlationId, ConversionDeadline deadline) {
    try (var requestClient = httpClient()) {
      deadline.abortOnTimeout(
          () -> requestClient.close(org.apache.hc.core5.io.CloseMode.IMMEDIATE));
      try {
        ConvertedFile result =
            convertBeforeDeadline(uploadedFile, extension, correlationId, client(requestClient));
        try {
          deadline.check();
          return result;
        } catch (RuntimeException e) {
          result.close();
          throw e;
        }
      } catch (Exception e) {
        deadline.check();
        if (e instanceof ConversionException conversion) {
          throw conversion;
        }
        throw new ConversionException(
            HttpStatus.BAD_GATEWAY,
            ConversionError.SERVICE_UNAVAILABLE,
            "The PDF converter is unavailable",
            e);
      }
    } catch (IOException e) {
      throw new ConversionException(
          HttpStatus.BAD_GATEWAY,
          ConversionError.SERVICE_UNAVAILABLE,
          "Could not close the PDF request",
          e);
    }
  }

  private ConvertedFile convertBeforeDeadline(
      Path uploadedFile, String extension, String correlationId, RestClient requestClient) {
    Path directory = null;
    boolean completed = false;
    try {
      Files.createDirectories(properties.workingDirectory());
      directory = Files.createTempDirectory(properties.workingDirectory(), "pdf-");
      // Gotenberg does not list Markdown as an Office input. LibreOffice can still provide the
      // existing readable preview when the same UTF-8 content is handled by its text filter.
      String converterExtension = "md".equals(extension) ? "txt" : extension;
      Path input = directory.resolve("input." + converterExtension);
      Path output = directory.resolve("output.pdf");
      Files.move(uploadedFile, input, StandardCopyOption.REPLACE_EXISTING);
      var body = new LinkedMultiValueMap<String, Object>();
      body.add("files", new FileSystemResource(input));
      requestClient
          .post()
          .uri("/forms/libreoffice/convert")
          .contentType(MediaType.MULTIPART_FORM_DATA)
          .header("Gotenberg-Trace", correlationId)
          .body(body)
          .exchange((request, response) -> {
            if (response.getStatusCode() != HttpStatus.OK) {
              throw upstreamFailure(response.getStatusCode().value());
            }
            if (!MediaType.APPLICATION_PDF.isCompatibleWith(
                response.getHeaders().getContentType())) {
              throw new ConversionException(
                  HttpStatus.BAD_GATEWAY,
                  ConversionError.OUTPUT_INVALID,
                  "The PDF converter returned an unexpected content type");
            }
            try (var inputStream = response.getBody()) {
              copyBounded(inputStream, output);
            }
            return null;
          });
      if (!Files.isRegularFile(output)
          || Files.size(output) < 5
          || Files.size(output) > properties.maxOutputBytes()
          || !hasPdfSignature(output)) {
        throw new ConversionException(
            HttpStatus.BAD_GATEWAY,
            ConversionError.OUTPUT_INVALID,
            "The PDF converter returned an invalid PDF");
      }
      completed = true;
      return new ConvertedFile(directory, output, MediaType.APPLICATION_PDF_VALUE);
    } catch (ConversionException e) {
      LOG.warn("Gotenberg did not return a usable PDF", e);
      throw e;
    } catch (Exception e) {
      LOG.warn("Gotenberg conversion failed", e);
      throw new ConversionException(
          HttpStatus.BAD_GATEWAY,
          ConversionError.SERVICE_UNAVAILABLE,
          "The PDF converter is unavailable",
          e);
    } finally {
      if (!completed && directory != null) {
        deleteQuietly(directory);
      }
    }
  }

  /**
   * Maps Gotenberg's LibreOffice route errors. It answers 400 for a document LibreOffice cannot
   * read (corrupt or password-protected), 413 for a request over its body limit, 422 when
   * LibreOffice exceeds its memory limit, 429 when its queue is full, and 503 when its own request
   * timeout expires. Its messages name the file, so only the code reaches RSpace.
   */
  static ConversionException upstreamFailure(int status) {
    return switch (status) {
      case 400 ->
          new ConversionException(
              HttpStatus.BAD_REQUEST,
              ConversionError.INPUT_INVALID,
              "The PDF converter could not read the document");
      case 413, 422 ->
          new ConversionException(
              HttpStatus.PAYLOAD_TOO_LARGE,
              ConversionError.INPUT_TOO_LARGE,
              "The document is too large for the PDF converter");
      case 429 ->
          new ConversionException(
              HttpStatus.TOO_MANY_REQUESTS,
              ConversionError.SERVICE_BUSY,
              "The PDF converter is busy");
      case 503, 504 ->
          new ConversionException(
              HttpStatus.GATEWAY_TIMEOUT, ConversionError.TIMEOUT, "The PDF converter timed out");
      default ->
          new ConversionException(
              HttpStatus.BAD_GATEWAY,
              ConversionError.SERVICE_UNAVAILABLE,
              "The PDF converter rejected the request");
    };
  }

  private void copyBounded(java.io.InputStream input, Path output) throws IOException {
    try (var target = Files.newOutputStream(output)) {
      byte[] buffer = new byte[8192];
      long total = 0;
      int read;
      while ((read = input.read(buffer)) != -1) {
        total += read;
        if (total > properties.maxOutputBytes()) {
          throw new ConversionException(
              HttpStatus.PAYLOAD_TOO_LARGE,
              ConversionError.OUTPUT_TOO_LARGE,
              "The PDF output exceeds the configured limit");
        }
        target.write(buffer, 0, read);
      }
    }
  }

  private void deleteQuietly(Path directory) {
    try {
      new ConvertedFile(directory, directory, "").close();
    } catch (IOException e) {
      LOG.warn("Could not remove a failed PDF conversion directory", e);
    }
  }

  private boolean hasPdfSignature(Path output) throws IOException {
    try (var input = Files.newInputStream(output)) {
      return new String(input.readNBytes(5), java.nio.charset.StandardCharsets.US_ASCII)
          .equals("%PDF-");
    }
  }
}
