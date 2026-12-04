package com.researchspace.dryad.rspaceadapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.dryad.client.DryadClient;
import com.researchspace.dryad.client.DryadClientImpl;
import com.researchspace.dryad.model.DryadAuthor;
import com.researchspace.dryad.model.DryadDataset;
import com.researchspace.dryad.model.DryadFunder;
import com.researchspace.dryad.model.DryadRelatedWork;
import com.researchspace.dryad.model.DryadSubmission;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.LicenseConfigInfo;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryConfigurer;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.ResearchDomainDefaults;
import com.researchspace.repository.spi.Subject;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.repository.spi.properties.RepoProperty;
import com.researchspace.service.DepositFailureReason;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.Getter;
import lombok.Setter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClientException;

@Getter
@Setter
@Slf4j
public class DryadRSpaceRepository implements IRepository, RepositoryConfigurer {

  private DryadClient dryadClient;
  @Autowired private MessageSourceUtils messages;
  private String dryadBaseUrl;
  private final ObjectMapper objectMapper = new ObjectMapper();

  /** Comma-separated hosts whose links are DOI links, such as {@code doi.org}. */
  @Value("${deposit.doi.hosts}")
  private String doiHosts;

  @Override
  public void configure(RepositoryConfig repositoryConfig) {
    this.dryadClient =
        new DryadClientImpl(repositoryConfig.getServerURL(), repositoryConfig.getIdentifier());
    URL apiUrl = repositoryConfig.getServerURL();
    this.dryadBaseUrl = apiUrl.getProtocol() + "://" + apiUrl.getHost();
  }

  @Override
  public RepositoryOperationResult submitDeposit(
      IDepositor iDepositor,
      File file,
      SubmissionMetadata submissionMetadata,
      RepositoryConfig repositoryConfig) {
    // Create submission from metadata.
    DryadSubmission submission = createDryadSubmission(submissionMetadata);
    // Create an in-progress dataset from submission.
    try {
      DryadDataset inProgressDataset = dryadClient.createSubmission(submission);
      // Upload file to in-progress dataset.
      dryadClient.stageFile(inProgressDataset.getIdentifier(), file.getName(), file);
      String editUrl = dryadBaseUrl + inProgressDataset.getEditLink();
      log.debug("editUrl: {}", editUrl);
      URL editURL = new URL(editUrl);

      return new RepositoryOperationResult(
          true,
          messages.getMessage("repository.deposit.uploaded", new Object[] {"Dryad"}),
          editURL);

    } catch (RestClientException | IOException e) {
      log.error("Exception occurred while submitting to Dryad", e);
      return new RepositoryOperationResult(
          false,
          messages.getMessage(
              "repository.deposit.failed",
              new Object[] {"Dryad", DepositFailureReason.of(messages, e)}),
          null);
    }
  }

  private DryadSubmission createDryadSubmission(SubmissionMetadata submissionMetadata) {
    DryadSubmission dryadSubmission = new DryadSubmission();
    dryadSubmission.setTitle(submissionMetadata.getTitle());
    dryadSubmission.setDryadAbstract(submissionMetadata.getDescription());
    dryadSubmission.setFieldOfScience(submissionMetadata.getSubjects().get(0));
    dryadSubmission.setAuthors(getDryadAuthors(submissionMetadata.getAuthors()));
    dryadSubmission.setFunders(getDryadFunders(submissionMetadata.getOtherProperties()));
    Optional<URL> license = submissionMetadata.getLicense();
    dryadSubmission.setLicense(license == null ? null : license.map(URL::toString).orElse(null));
    if (!submissionMetadata.getDmpIdentifiers().isEmpty()) {
      dryadSubmission.setRelatedWorks(
          submissionMetadata.getDmpIdentifiers().stream().map(this::planRelatedWork).toList());
    }
    return dryadSubmission;
  }

  private DryadRelatedWork planRelatedWork(String planLink) {
    DryadRelatedWork work = new DryadRelatedWork();
    work.setRelationship("data_management_plan");
    work.setIdentifier(planLink);
    work.setIdentifierType(isOnDoiHost(planLink) ? "DOI" : "URL");
    return work;
  }

  private boolean isOnDoiHost(String link) {
    String host;
    try {
      host = new URI(link).getHost();
    } catch (URISyntaxException e) {
      log.warn("Plan link {} is not a valid address, so it is sent to Dryad as a URL", link);
      return false;
    }
    return host != null
        && Arrays.stream(doiHosts.split(","))
            .map(configured -> configured.trim().toLowerCase(Locale.ROOT))
            .anyMatch(host.toLowerCase(Locale.ROOT)::equals);
  }

  private List<DryadFunder> getDryadFunders(Map<String, String> otherProperties) {
    List<DryadFunder> dryadFunders;
    try {
      dryadFunders =
          new ArrayList<>(
              List.of(objectMapper.readValue(otherProperties.get("funder"), DryadFunder.class)));
    } catch (JsonProcessingException e) {
      log.error("JsonProcessingException occurred while getting funders", e);
      return new ArrayList<>();
    }

    return dryadFunders;
  }

  private List<DryadAuthor> getDryadAuthors(List<IDepositor> authors) {
    List<DryadAuthor> dryadAuthors = new ArrayList<>();
    for (IDepositor author : authors) {
      DryadAuthor dryadAuthor = new DryadAuthor();
      dryadAuthor.setFirstName(author.getUniqueName());
      dryadAuthor.setEmail(author.getEmail());
      dryadAuthors.add(dryadAuthor);
    }
    return dryadAuthors;
  }

  @Override
  public RepositoryOperationResult testConnection() {
    try {
      if (dryadClient.testConnection()) {
        return new RepositoryOperationResult(
            true, messages.getMessage("repository.connection.ok"), null);
      } else {
        return new RepositoryOperationResult(
            false, messages.getMessage("repository.connection.checkSettings"), null);
      }
    } catch (RestClientException e) {
      log.error("Couldn't perform test action {}", e.getMessage());
      return new RepositoryOperationResult(
          false,
          messages.getMessage(
              "repository.connection.failedWithReason",
              new Object[] {DepositFailureReason.of(messages, e)}),
          null);
    }
  }

  @Override
  public RepositoryConfigurer getConfigurer() {
    return this;
  }

  @Override
  public List<Subject> getSubjects() {
    return ResearchDomainDefaults.getSubjects();
  }

  @SneakyThrows
  @Override
  public LicenseConfigInfo getLicenseConfigInfo() {
    return new LicenseConfigInfo(true, false, ResearchDomainDefaults.getLicenses());
  }

  @Override
  public Map<String, RepoProperty> getOtherProperties() {
    return new HashMap<>();
  }
}
