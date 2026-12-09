package com.researchspace.dataverse.rspaceadapter;

import static com.researchspace.core.util.ZipUtils.createZip;
import static org.apache.commons.io.FileUtils.copyFileToDirectory;
import static org.apache.commons.io.FileUtils.deleteQuietly;
import static org.apache.commons.io.FilenameUtils.getBaseName;
import static org.apache.commons.io.FilenameUtils.getExtension;

import com.researchspace.dataverse.api.v1.DataverseAPI;
import com.researchspace.dataverse.api.v1.DataverseConfig;
import com.researchspace.dataverse.entities.Dataset;
import com.researchspace.dataverse.entities.DataverseGet;
import com.researchspace.dataverse.entities.Identifier;
import com.researchspace.dataverse.entities.facade.DatasetAuthor;
import com.researchspace.dataverse.entities.facade.DatasetContact;
import com.researchspace.dataverse.entities.facade.DatasetDescription;
import com.researchspace.dataverse.entities.facade.DatasetFacade;
import com.researchspace.dataverse.entities.facade.DatasetFacade.DatasetFacadeBuilder;
import com.researchspace.dataverse.entities.facade.DatasetKeyword;
import com.researchspace.dataverse.entities.facade.License;
import com.researchspace.dataverse.http.DataverseAPIImpl;
import com.researchspace.dataverse.http.FileUploadMetadata;
import com.researchspace.repository.spi.ControlledVocabularyTerm;
import com.researchspace.repository.spi.ExternalId;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryConfigurer;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.DepositFailureReason;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.zipprocessing.ArchiveIterator;
import com.researchspace.zipprocessing.ArchiveIteratorImpl;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClientException;

/**
 * Connector to Dataverse API and implementing the IRepository interface for hooking into the
 * archiving workflow.
 */
@Slf4j
@NoArgsConstructor
public class DataverseRSpaceRepository implements IRepository {

  static final String ARCHIVE_RESOURCE_FOLDER = "/resources/";

  Function<RepositoryConfig, DataverseAPI> clientFactory = DataverseRSpaceRepository::newApi;

  @Autowired private MessageSourceUtils messages;

  private RepositoryConfigurer configurer;

  public void setConfigurer(RepositoryConfigurer configurer) {
    this.configurer = configurer;
  }

  @Override
  public RepositoryConfigurer getConfigurer(RepositoryConfig repoCfg) {
    return configurer;
  }

  public void setMessages(MessageSourceUtils messages) {
    this.messages = messages;
  }

  @Override
  public RepositoryOperationResult submitDeposit(
      IDepositor depositor, File toDeposit, SubmissionMetadata metadata, RepositoryConfig repoCfg) {
    if (metadata.isPublish()) {
      throw new UnsupportedOperationException("Publishing deposit is not supported.");
    }
    log.info("Uploading file {}, size {}", toDeposit.getAbsolutePath(), toDeposit.length());
    DataverseAPI dvAPI = clientFactory.apply(repoCfg);
    DatasetFacade facade = buildDatasetToSubmit(metadata, depositor.getUniqueName());

    URL draftUrl = null;
    try {
      Identifier createdDs =
          dvAPI.getDataverseOperations().createDataset(facade, repoCfg.getRepositoryName());
      Dataset ds = dvAPI.getDatasetOperations().getDataset(createdDs);
      draftUrl = createWebUrl(ds.getPersistentUrl(), repoCfg, ds.getProtocol());
      doUpload(dvAPI, toDeposit, ds);
      return new RepositoryOperationResult(
          true,
          messages.getMessage("repository.deposit.succeeded"),
          draftUrl,
          ds.getPersistentUrl());
    } catch (RestClientException e) {
      log.error("Couldn't perform action {}", e.getMessage());
      return depositFailed(e, draftUrl);
    } catch (IOException e) {
      log.error("Couldn't perform file upload {}", e.getMessage());
      return depositFailed(e, draftUrl);
    }
  }

  private RepositoryOperationResult depositFailed(Exception e, URL draftUrl) {
    return new RepositoryOperationResult(
        false,
        messages.getMessage(
            "repository.deposit.failed",
            new Object[] {"Dataverse", DepositFailureReason.of(messages, e)}),
        draftUrl);
  }

  private URL createWebUrl(URL persistentUrl, RepositoryConfig config, String protocol)
      throws MalformedURLException {
    return URIUtils.persistentIDToWebUrl(config.getServerURL(), persistentUrl, protocol);
  }

  // demo.dataverse.org/dataset.xhtml?persistentId=doi:10.5072/FK2/6RSCWM
  void doUpload(DataverseAPI dvAPI, File toDeposit, Dataset ds) throws IOException {
    FileUploadMetadata metadata = FileUploadMetadata.builder().build();

    String fullPersistentId = ds.getProtocol() + ":" + ds.getDoiId().get();
    Identifier dsIdentifier = new Identifier(ds.getId(), fullPersistentId);

    boolean isZip = "zip".equals(getExtension(toDeposit.getName()));
    File upload = isZip ? generateDoubleZip(toDeposit) : toDeposit;
    try (FileInputStream fis = new FileInputStream(upload)) {
      dvAPI
          .getDatasetOperations()
          .uploadNativeFile(fis, upload.length(), metadata, dsIdentifier, upload.getName());
    } finally {
      if (isZip) {
        deleteQuietly(upload);
      }
    }
  }

  File generateDoubleZip(File toDeposit) throws IOException {
    ArchiveIterator it = new ArchiveIteratorImpl();
    File tempFolder = Files.createTempDirectory("dataverse-deposit").toFile();
    try {
      it.processZip(
          toDeposit,
          file -> {
            try {
              copyFileToDirectory(file, tempFolder);
            } catch (IOException e) {
              throw new UncheckedIOException(e);
            }
          },
          entry -> !entry.getName().contains(ARCHIVE_RESOURCE_FOLDER));
      copyFileToDirectory(toDeposit, tempFolder);
      File tempDoubleZip = Files.createTempFile(getBaseName(toDeposit.getName()), ".zip").toFile();
      try {
        createZip(tempDoubleZip, tempFolder.listFiles());
      } catch (IOException | RuntimeException e) {
        deleteQuietly(tempDoubleZip);
        throw e;
      }
      return tempDoubleZip;
    } catch (UncheckedIOException e) {
      throw e.getCause();
    } finally {
      deleteQuietly(tempFolder);
    }
  }

  DatasetFacade buildDatasetToSubmit(SubmissionMetadata metadata, String depositorName) {
    DatasetFacadeBuilder builder = DatasetFacade.builder();
    for (IDepositor author : metadata.getAuthors()) {
      builder.author(buildAuthor(author));
    }
    for (IDepositor contact : metadata.getContacts()) {
      builder.contact(buildContact(contact));
    }

    var keywords = new ArrayList<DatasetKeyword>();
    for (ControlledVocabularyTerm term : metadata.getTerms()) {
      keywords.add(
          DatasetKeyword.builder()
              .value(term.getValue())
              .vocabulary(term.getVocabulary())
              .vocabularyURI(term.getUri())
              .build());
    }

    // since there seems no way to set a license, this is ignored here.
    DatasetFacade facade =
        builder
            .title(metadata.getTitle())
            .subject(metadata.getSubjects().isEmpty() ? "" : metadata.getSubjects().get(0))
            .description(
                DatasetDescription.builder().description(metadata.getDescription()).build())
            .languages(List.of("English"))
            .keywords(keywords)
            .build();
    Optional<URL> license = metadata.getLicense();
    Optional<String> licenseName = metadata.getLicenseName();
    if (license != null && licenseName != null && license.isPresent() && licenseName.isPresent()) {
      try {
        facade.setLicense(new License(licenseName.get(), license.get().toURI()));
      } catch (URISyntaxException e) {
        log.warn("URISyntaxException when setting license: " + license.get());
      }
    }
    if (metadata.hasOtherProperty("metadataLanguage")) {
      facade.setMetadataLanguage(metadata.getOtherProperties().get("metadataLanguage"));
    }
    facade.setDepositor(depositorName);
    List<String> otherReferences = new ArrayList<>();
    if (metadata.hasOtherProperty(SubmissionMetadata.RAID_METADATA_PROPERTY)) {
      otherReferences.add(
          metadata.getOtherProperties().get(SubmissionMetadata.RAID_METADATA_PROPERTY));
    }
    otherReferences.addAll(metadata.getDmpIdentifiers());
    if (!otherReferences.isEmpty()) {
      facade.setOtherReferences(otherReferences);
    }
    if (metadata.hasOtherProperty(SubmissionMetadata.IGSN_INVENTORY_LINKED_ITEMS)) {
      facade.setRelatedMaterial(
          Arrays.asList(
              metadata
                  .getOtherProperties()
                  .get(SubmissionMetadata.IGSN_INVENTORY_LINKED_ITEMS)
                  .split(",")));
    }

    return facade;
  }

  private DatasetAuthor buildAuthor(IDepositor author) {
    ExternalId extId = getExtId(author);
    return DatasetAuthor.builder()
        .authorName(author.getUniqueName())
        .authorIdentifier((extId != null) ? extId.getIdentifier() : null)
        .authorIdentifierScheme((extId != null) ? extId.getScheme().name() : null)
        .build();
  }

  private ExternalId getExtId(IDepositor author) {
    if (!author.getExternalIds().isEmpty()) {
      return author.getExternalIds().get(0);
    }
    return null;
  }

  private DatasetContact buildContact(IDepositor contact) {
    return DatasetContact.builder()
        .datasetContactEmail(contact.getEmail())
        .datasetContactName(contact.getUniqueName())
        .build();
  }

  private static DataverseAPI newApi(RepositoryConfig repoCfg) {
    DataverseAPI api = new DataverseAPIImpl();
    api.configure(
        new DataverseConfig(
            repoCfg.getServerURL(), repoCfg.getIdentifier(), repoCfg.getRepositoryName()));
    return api;
  }

  @Override
  public RepositoryOperationResult testConnection(RepositoryConfig repoCfg) {
    try {
      DataverseGet dv =
          clientFactory
              .apply(repoCfg)
              .getDataverseOperations()
              .getDataverseById(repoCfg.getRepositoryName());
      if (dv != null) {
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
}
