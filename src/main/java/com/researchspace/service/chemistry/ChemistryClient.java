package com.researchspace.service.chemistry;

import com.researchspace.model.RSChemElement;
import com.researchspace.model.dtos.chemistry.ChemicalExportFormat;
import com.researchspace.model.dtos.chemistry.ChemicalExportType;
import com.researchspace.model.dtos.chemistry.ChemicalSearchResultsDTO;
import com.researchspace.model.dtos.chemistry.ElementalAnalysisDTO;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Slf4j
public class ChemistryClient {

  @Value("${chemistry.service.url}")
  private String chemistryServiceUrl;

  /**
   * Bound on connecting to and on waiting for the chemistry service in {@link #convertWithTimeout}.
   * A conversion normally answers in well under a second, so this only cuts off a service that is
   * unreachable or stalled, while leaving room for large files.
   */
  static final Duration CONVERT_TIMEOUT = Duration.ofSeconds(10);

  private final RestTemplate restTemplate;
  private final RestTemplate boundedRestTemplate;

  public ChemistryClient(RestTemplate restTemplate) {
    this(restTemplate, boundedRestTemplate(CONVERT_TIMEOUT));
  }

  private ChemistryClient(RestTemplate restTemplate, RestTemplate boundedRestTemplate) {
    this.restTemplate = restTemplate;
    this.boundedRestTemplate = boundedRestTemplate;
  }

  static ChemistryClient withConvertTimeout(RestTemplate restTemplate, Duration timeout) {
    return new ChemistryClient(restTemplate, boundedRestTemplate(timeout));
  }

  private static RestTemplate boundedRestTemplate(Duration timeout) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(timeout);
    requestFactory.setReadTimeout(timeout);
    return new RestTemplate(requestFactory);
  }

  public String convert(String chemical, String inputFormat, String outputFormat) {
    return convert(restTemplate, chemical, inputFormat, outputFormat);
  }

  /**
   * As {@link #convert(String, String, String)}, but gives up after {@link #CONVERT_TIMEOUT} to
   * connect and again to read the answer, throwing a {@link ChemistryClientException}.
   */
  public String convertWithTimeout(String chemical, String inputFormat, String outputFormat) {
    return convert(boundedRestTemplate, chemical, inputFormat, outputFormat);
  }

  private String convert(
      RestTemplate template, String chemical, String inputFormat, String outputFormat) {
    Map<String, Object> body = new HashMap<>();
    body.put("input", chemical);
    body.put("inputFormat", inputFormat);
    body.put("outputFormat", outputFormat);

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(body, headers);
    String url = chemistryServiceUrl + "/chemistry/convert";
    try {
      ResponseEntity<String> response = template.postForEntity(url, httpEntity, String.class);
      HttpStatusCode responseStatus = response.getStatusCode();
      if (!responseStatus.is2xxSuccessful()) {
        log.warn("Unsuccessful conversion with url: " + url + ", code " + responseStatus.value());
        throw new ChemistryClientException(
            "errors.chemistry.conversionRequestFailed", new Object[] {responseStatus.value()});
      }
      return response.getBody();

    } catch (RestClientException e) {
      log.warn(
          "Problem with chemistry service converting the chemical at {}: {}", url, e.getMessage());
      if (isConversionRejected(e, outputFormat)) {
        throw new ChemistryConversionRejectedException(e);
      }
      throw new ChemistryClientException("errors.chemistry.convertFailed", e);
    }
  }

  // rspace-os/chemistry ConvertService answers input it can't parse with exactly this 500 body
  private static boolean isConversionRejected(RestClientException e, String outputFormat) {
    return e instanceof HttpServerErrorException se
        && se.getStatusCode().value() == 500
        && se.getResponseBodyAsString()
            .equals(String.format("Unable to perform conversion to %s.", outputFormat));
  }

  public Optional<ElementalAnalysisDTO> extract(String chem) {
    Map<String, Object> body = new HashMap<>();
    body.put("input", chem);
    String url = chemistryServiceUrl + "/chemistry/extract";
    return postForElementalAnalysis(body, url);
  }

  private Optional<ElementalAnalysisDTO> postForElementalAnalysis(
      Map<String, Object> body, String url) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(body, headers);

    try {
      ResponseEntity<ElementalAnalysisDTO> response =
          restTemplate.postForEntity(url, httpEntity, ElementalAnalysisDTO.class);
      return Optional.ofNullable(response.getBody());
    } catch (HttpStatusCodeException e) {
      String errorReason = e.getResponseBodyAsString();
      HttpStatus status = toHttpStatus(e.getStatusCode());
      log.error(
          "Chemistry error response from request to {}. Status: {}, Reason: {}",
          url,
          status.value(),
          errorReason,
          e);

      throw new ChemistryClientException("errors.chemistry.requestRejected", status, e);
    } catch (RestClientException e) {
      log.error("Error calling chemistry service at url={} requestBody={}", url, body, e);
      throw new ChemistryClientException("errors.chemistry.serviceCallFailed");
    }
  }

  public Optional<ElementalAnalysisDTO> extractStoichiometry(RSChemElement chemicalElement) {
    Map<String, Object> body = new HashMap<>();

    String chemString = chemicalElement.getChemElements();
    if (StringUtils.isNotEmpty(chemicalElement.getSmilesString())) {
      log.info(
          "rsChemElement "
              + chemicalElement.getId()
              + " has smiles representation, using it for stoichiometry");
      chemString = chemicalElement.getSmilesString();
    }
    body.put("input", chemString);
    String url = chemistryServiceUrl + "/chemistry/stoichiometry";

    return postForElementalAnalysis(body, url);
  }

  public byte[] exportImage(
      String chemical, String inputFormat, ChemicalExportFormat outputFormat) {
    String imageFormat =
        outputFormat.getExportType() == null
            ? ChemicalExportType.PNG.getType()
            : outputFormat.getExportType().getType();
    Map<String, Object> body = new HashMap<>();
    body.put("input", chemical);
    body.put("inputFormat", inputFormat);
    body.put("outputFormat", imageFormat);
    body.put("height", outputFormat.getHeight());
    body.put("width", outputFormat.getWidth());
    String url = chemistryServiceUrl + "/chemistry/image";

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(body, headers);
    try {
      ResponseEntity<byte[]> response = restTemplate.postForEntity(url, httpEntity, byte[].class);
      HttpStatusCode responseStatus = response.getStatusCode();
      if (!responseStatus.is2xxSuccessful()) {
        log.warn("Unsuccessful image export with url: " + url + ", code " + responseStatus.value());
        throw new ChemistryClientException(
            "errors.chemistry.imageExportRequestFailed", new Object[] {responseStatus.value()});
      }
      return response.getBody();

    } catch (RestClientException e) {
      log.warn("Problem with chemistry service exporting image at {}: {}", url, e.getMessage());
      throw new ChemistryClientException("errors.chemistry.imageExportFailed", e);
    }
  }

  public void save(RSChemElement chemical) {
    save(chemical.getChemElements(), chemical.getId());
  }

  public void save(String chemical, Long chemicalId) {
    Map<String, Object> body = new HashMap<>();
    body.put("chemical", chemical);
    body.put("chemicalId", chemicalId);
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(body, headers);
    String url = chemistryServiceUrl + "/chemistry/save";
    try {
      ResponseEntity<String> response = restTemplate.postForEntity(url, httpEntity, String.class);
      HttpStatusCode responseStatus = response.getStatusCode();
      if (!responseStatus.is2xxSuccessful()) {
        log.warn("Unsuccessful saving with url: " + url + ", code " + responseStatus.value());
        throw new ChemistryClientException(
            "errors.chemistry.saveRequestFailed", new Object[] {responseStatus.value()});
      }
    } catch (RestClientException e) {
      log.warn(
          "Problem with chemistry service saving the chemical {} at {}: {} ",
          chemicalId,
          url,
          e.getMessage());
      throw new ChemistryClientException("errors.chemistry.saveFailed", e);
    }
  }

  public ChemicalSearchResultsDTO search(String chemQuery, String chemicalSearchType) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    String url = chemistryServiceUrl + "/chemistry/search";
    Map<String, Object> body = new HashMap<>();
    body.put("chemicalSearchTerm", chemQuery);
    body.put("searchType", chemicalSearchType);
    body.put("searchTermFormat", "smiles");
    HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
    try {
      ResponseEntity<List<String>> response =
          restTemplate.exchange(
              url, HttpMethod.POST, request, new ParameterizedTypeReference<>() {});
      HttpStatusCode responseStatus = response.getStatusCode();
      if (!responseStatus.is2xxSuccessful()) {
        log.warn("Unsuccessful searching with url: " + url + ", code " + responseStatus.value());
        throw new ChemistryClientException(
            "errors.chemistry.searchRequestFailed", new Object[] {responseStatus.value()});
      }
      List<String> responseBody =
          Optional.ofNullable(response.getBody()).orElseGet(Collections::emptyList);
      return ChemicalSearchResultsDTO.builder()
          .chemicalHits(
              responseBody.stream()
                  .map(
                      str -> {
                        try {
                          return Long.valueOf(str);
                        } catch (NumberFormatException e) {
                          return null;
                        }
                      })
                  .filter(Objects::nonNull)
                  .collect(Collectors.toList()))
          .totalHits(responseBody.size())
          .build();

    } catch (RestClientException e) {
      log.warn(
          "Problem with chemistry service searching for the chemical at {}: {}",
          url,
          e.getMessage());
      throw new ChemistryClientException("errors.chemistry.searchFailed", e);
    }
  }

  public void clearSearchIndexes() {
    String url = chemistryServiceUrl + "/chemistry/clearSearchIndexes";
    try {
      ResponseEntity<String> response =
          restTemplate.exchange(url, HttpMethod.DELETE, HttpEntity.EMPTY, String.class);
      HttpStatusCode responseStatus = response.getStatusCode();
      if (!responseStatus.is2xxSuccessful()) {
        log.warn("Unsuccessful call with url: " + url + ", code " + responseStatus.value());
        throw new ChemistryClientException(
            "errors.chemistry.clearIndexesRequestFailed", new Object[] {responseStatus.value()});
      }
    } catch (RestClientException e) {
      log.warn(
          "Problem with chemistry service clearing search indexes at {}: {} ", url, e.getMessage());
      throw new ChemistryClientException("errors.chemistry.clearIndexesFailed", e);
    }
  }

  public void callFastSearchIndexing() {
    String url = chemistryServiceUrl + "/chemistry/index";
    try {
      ResponseEntity<String> response =
          restTemplate.exchange(url, HttpMethod.POST, HttpEntity.EMPTY, String.class);
      HttpStatusCode responseStatus = response.getStatusCode();
      if (!responseStatus.is2xxSuccessful()) {
        log.warn("Unsuccessful call with url: " + url + ", code " + responseStatus.value());
        throw new ChemistryClientException(
            "errors.chemistry.indexingRequestFailed", new Object[] {responseStatus.value()});
      }
    } catch (RestClientException e) {
      log.warn(
          "Problem with chemistry service  fast search indexing at {}: {} ", url, e.getMessage());
      throw new ChemistryClientException("errors.chemistry.indexingFailed", e);
    }
  }

  private HttpStatus toHttpStatus(HttpStatusCode statusCode) {
    HttpStatus status = HttpStatus.resolve(statusCode.value());
    return status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
  }
}
