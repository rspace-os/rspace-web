package com.researchspace.zenodo.rspaceadapter;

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
import com.researchspace.zenodo.client.ZenodoClient;
import com.researchspace.zenodo.client.ZenodoClientImpl;
import com.researchspace.zenodo.model.RelatedIdentifier;
import com.researchspace.zenodo.model.ZenodoDeposition;
import com.researchspace.zenodo.model.ZenodoFile;
import com.researchspace.zenodo.model.ZenodoSubmission;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClientException;

@Getter
@Setter
@Slf4j
public class ZenodoRSpaceRepository implements IRepository, RepositoryConfigurer {

  private ZenodoClient zenodoClient;
  @Autowired private MessageSourceUtils messages;

  @Override
  public void configure(RepositoryConfig repositoryConfig) {
    this.zenodoClient =
        new ZenodoClientImpl(repositoryConfig.getServerURL(), repositoryConfig.getIdentifier());
  }

  @Override
  public RepositoryOperationResult submitDeposit(
      IDepositor iDepositor,
      File file,
      SubmissionMetadata submissionMetadata,
      RepositoryConfig repositoryConfig) {
    ZenodoSubmission submission = createZenodoSubmission(submissionMetadata);

    try {

      ZenodoDeposition deposition = zenodoClient.createDeposition(submission);
      ZenodoFile depositedFile = zenodoClient.depositFile(deposition, file.getName(), file);
      return new RepositoryOperationResult(
          true,
          messages.getMessage("repository.deposit.uploaded", new Object[] {"Zenodo"}),
          deposition.getHtmlUrl(),
          deposition.getDoiUrl());

    } catch (RestClientException | IOException e) {
      log.error("Exception occurred while submitting to Zenodo", e);
      return new RepositoryOperationResult(
          false,
          messages.getMessage(
              "repository.deposit.failed",
              new Object[] {"Zenodo", DepositFailureReason.of(messages, e)}),
          null,
          null);
    }
  }

  private ZenodoSubmission createZenodoSubmission(SubmissionMetadata submissionMetadata) {
    return new ZenodoSubmission(
        submissionMetadata.getTitle(),
        submissionMetadata.getDescription(),
        "other",
        true,
        getRelatedIdentifiers(submissionMetadata),
        getControlledVocabularyTerms(submissionMetadata));
  }

  private List<com.researchspace.zenodo.model.ControlledVocabularyTerm>
      getControlledVocabularyTerms(SubmissionMetadata submissionMetadata) {
    var terms = new ArrayList();
    for (com.researchspace.repository.spi.ControlledVocabularyTerm term :
        submissionMetadata.getTerms()) {
      terms.add(
          new com.researchspace.zenodo.model.ControlledVocabularyTerm(
              term.getValue(), term.getUri(), "url"));
    }
    return terms;
  }

  private List<RelatedIdentifier> getRelatedIdentifiers(SubmissionMetadata submissionMetadata) {
    List<RelatedIdentifier> relatedIdentifiers = new ArrayList<>();
    for (String planLink : submissionMetadata.getDmpIdentifiers()) {
      // Zenodo gets the plan page, not the plan's API address
      String planPage = planLink.replace("/api/v1", "").replace("/api/v2", "");
      relatedIdentifiers.add(
          new RelatedIdentifier(planPage, "isDocumentedBy", "publication-datamanagementplan"));
    }
    // add related RAiD
    if (submissionMetadata.getOtherProperties() != null
        && submissionMetadata
            .getOtherProperties()
            .containsKey(SubmissionMetadata.RAID_METADATA_PROPERTY)) {
      relatedIdentifiers.add(
          new RelatedIdentifier(
              submissionMetadata
                  .getOtherProperties()
                  .get(SubmissionMetadata.RAID_METADATA_PROPERTY),
              "isPartOf",
              "other"));
    }
    return relatedIdentifiers;
  }

  @Override
  public RepositoryOperationResult testConnection() {
    try {
      zenodoClient.getDepositions();
      return new RepositoryOperationResult(
          true, messages.getMessage("repository.connection.ok"), null, null);
    } catch (RestClientException | IOException e) {
      log.error("Couldn't perform test action {}", e.getMessage());
      return new RepositoryOperationResult(
          false,
          messages.getMessage(
              "repository.connection.failedWithReason",
              new Object[] {DepositFailureReason.of(messages, e)}),
          null,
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
