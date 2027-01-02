package com.researchspace.dcd.rspaceadapter;

import com.researchspace.dcd.client.DigitalCommonsDataClient;
import com.researchspace.dcd.client.DigitalCommonsDataClientImpl;
import com.researchspace.dcd.model.DigitalCommonDataSubmission;
import com.researchspace.dcd.model.DigitalCommonsDataDataset;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.License;
import com.researchspace.repository.spi.LicenseConfigInfo;
import com.researchspace.repository.spi.LicenseDef;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryConfigurer;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.Subject;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.repository.spi.properties.RepoProperty;
import com.researchspace.service.DepositFailureReason;
import com.researchspace.service.MessageSourceUtils;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.Setter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.logging.log4j.util.Strings;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
public class DigitalCommonsDataRepository implements IRepository, RepositoryConfigurer {

  private static final String PLAN_RELATION_TYPE = "related_to";
  private static final String PLAN_SOURCE_TYPE = "dataset";

  Function<RepositoryConfig, DigitalCommonsDataClient> clientFactory =
      cfg -> new DigitalCommonsDataClientImpl(cfg.getServerURL(), cfg.getIdentifier());

  @Setter @Autowired private MessageSourceUtils messages;

  @Override
  public RepositoryOperationResult submitDeposit(
      IDepositor iDepositor,
      File file,
      SubmissionMetadata submissionMetadata,
      RepositoryConfig repositoryConfig) {
    DigitalCommonDataSubmission datasetReequest = createDatasetRequest(submissionMetadata);

    try {
      DigitalCommonsDataClient digitalCommonsDataClient = clientFactory.apply(repositoryConfig);
      DigitalCommonsDataDataset deposition =
          digitalCommonsDataClient.createDataset(datasetReequest);
      digitalCommonsDataClient.depositFile(deposition, file.getName(), file);
      int planLinksNotAdded =
          addPlanLinks(
              digitalCommonsDataClient, deposition.getId(), submissionMetadata.getDmpIdentifiers());
      String message =
          planLinksNotAdded == 0
              ? messages.getMessage(
                  "repository.deposit.uploaded", new Object[] {"Digital Commons Data"})
              : messages.getMessage(
                  "repository.deposit.uploadedPlanLinksNotAdded",
                  new Object[] {"Digital Commons Data", planLinksNotAdded});
      return new RepositoryOperationResult(
          true,
          message,
          new URL(repositoryConfig.getServerURL() + "/drafts/" + deposition.getId()),
          doiLink(deposition));

    } catch (RestClientException | IOException e) {
      log.error("Exception occurred while submitting to DigitalCommonsData", e);
      return new RepositoryOperationResult(
          false,
          messages.getMessage(
              "repository.deposit.failed",
              new Object[] {"Digital Commons Data", DepositFailureReason.of(messages, e)}),
          null);
    }
  }

  private int addPlanLinks(
      DigitalCommonsDataClient digitalCommonsDataClient, String datasetId, List<String> planLinks) {
    int notAdded = 0;
    for (int i = 0; i < planLinks.size(); i++) {
      try {
        digitalCommonsDataClient.addRelatedLink(
            datasetId, planLinks.get(i), PLAN_RELATION_TYPE, PLAN_SOURCE_TYPE);
      } catch (RuntimeException e) {
        log.warn(
            "Plan link {} of {} could not be added to Digital Commons Data dataset {}: {}",
            i + 1,
            planLinks.size(),
            datasetId,
            failureSummary(e));
        notAdded++;
      }
    }
    return notAdded;
  }

  // A refusal's message holds the service's reply, which can repeat the plan link.
  private String failureSummary(RuntimeException e) {
    return e instanceof RestClientResponseException refusal
        ? "HTTP " + refusal.getStatusCode().value()
        : e.toString();
  }

  private URL doiLink(DigitalCommonsDataDataset deposition) throws MalformedURLException {
    if (deposition.getDoi() == null || Strings.isBlank(deposition.getDoi().getId())) {
      return null;
    }
    return new URL("https://doi.org/" + deposition.getDoi().getId());
  }

  private DigitalCommonDataSubmission createDatasetRequest(SubmissionMetadata submissionMetadata) {
    return DigitalCommonDataSubmission.builder()
        .title(submissionMetadata.getTitle())
        .description(submissionMetadata.getDescription())
        .uploadType("Exported from RSpace ELN")
        .build();
  }

  @Override
  public RepositoryOperationResult testConnection(RepositoryConfig repositoryConfig) {
    if (clientFactory.apply(repositoryConfig).testConnection()) {
      return new RepositoryOperationResult(
          true, messages.getMessage("repository.connection.ok"), null);
    }
    return new RepositoryOperationResult(
        false, messages.getMessage("repository.connection.checkSettings"), null);
  }

  @Override
  public RepositoryConfigurer getConfigurer(RepositoryConfig repositoryConfig) {
    return this;
  }

  @Override
  public List<Subject> getSubjects() {
    return Collections.emptyList();
  }

  @SneakyThrows
  @Override
  public LicenseConfigInfo getLicenseConfigInfo() {
    License license = new License();
    license.setLicenseDefinition(
        new LicenseDef(new URL("https://creativecommons.org/publicdomain/zero/1.0/"), "CC-0"));
    return new LicenseConfigInfo(true, false, Collections.singletonList(license));
  }

  @Override
  public Map<String, RepoProperty> getOtherProperties() {
    return new HashMap<>();
  }
}
