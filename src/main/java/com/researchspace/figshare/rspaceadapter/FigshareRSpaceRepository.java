package com.researchspace.figshare.rspaceadapter;

import static java.util.Comparator.comparing;
import static org.apache.commons.io.FilenameUtils.getExtension;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.figshare.api.Figshare;
import com.researchspace.figshare.impl.FigshareTemplate;
import com.researchspace.figshare.model.ArticlePost;
import com.researchspace.figshare.model.ArticlePost.ArticlePostBuilder;
import com.researchspace.figshare.model.ArticlePresenter;
import com.researchspace.figshare.model.Author;
import com.researchspace.figshare.model.FigshareCategory;
import com.researchspace.figshare.model.FigshareLicense;
import com.researchspace.figshare.model.FigshareResponse;
import com.researchspace.figshare.model.Location;
import com.researchspace.figshare.model.PrivateArticleLink;
import com.researchspace.figshare.model.RelatedMaterial;
import com.researchspace.repository.spi.DoiHosts;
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
import com.researchspace.service.DepositFailureReason;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.zipprocessing.ArchiveIterator;
import com.researchspace.zipprocessing.ArchiveIteratorImpl;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClientException;

@Slf4j
public class FigshareRSpaceRepository implements IRepository, RepositoryConfigurer {

  private ObjectMapper objectMapper = new ObjectMapper();

  private static final String ARCHIVE_RESOURCE_FOLDER = "/resources/";

  private Figshare figshare;

  private ArchiveIterator archiveIterator;

  @Autowired private MessageSourceUtils messages;

  /** Comma-separated hosts whose links are DOI links, such as {@code doi.org}. */
  @Value("${deposit.doi.hosts}")
  private String doiHosts;

  // each list is replaced whole by a sorted, immutable copy, so concurrent readers never see one
  // half filled or mid-sort
  private volatile List<Subject> subjects = List.of();

  private volatile List<FigshareCategory> categories = List.of();

  private volatile List<License> licenses = List.of();

  private volatile List<FigshareLicense> figshareLicenses = List.of();

  public FigshareRSpaceRepository() {
    this.archiveIterator = new ArchiveIteratorImpl();
    this.objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
  }

  /**
   * Set a configured FigshareTemplate
   *
   * @param figshare
   */
  public void setFigshare(Figshare figshare) {
    this.figshare = figshare;
  }

  public void setMessages(MessageSourceUtils messages) {
    this.messages = messages;
  }

  public void setDoiHosts(String doiHosts) {
    this.doiHosts = doiHosts;
  }

  /**
   * Creates a new FigshareAPI template using access token in {@code}config.getIdentifier(){@config}
   *
   * @param config
   */
  @Override
  public void configure(RepositoryConfig config) {
    this.figshare = new FigshareTemplate(config.getIdentifier());
  }

  @Override
  public RepositoryOperationResult submitDeposit(
      IDepositor depositor, File toDeposit, SubmissionMetadata metadata, RepositoryConfig repoCfg) {
    log.info("Depositing file {} of size {} ", toDeposit.getAbsolutePath(), toDeposit.length());
    ArticlePostBuilder articleBuilder = ArticlePost.builder();
    articleBuilder.title(metadata.getTitle()).description(metadata.getDescription());
    for (IDepositor author : metadata.getAuthors()) {
      String name = author.getUniqueName() == null ? "" : author.getUniqueName().trim();
      if (name.isEmpty()) {
        continue;
      }
      Author figAuthor = toFigshareAuthor(name);
      log.info("Submitting author details: {}", figAuthor);
      articleBuilder.author(figAuthor);
    }
    List<FigshareCategory> subjects = getFigshareCategories();
    FigshareCategory matching = FigshareCategory.SOFTWARE_TESTING;
    if (!metadata.getSubjects().isEmpty()) {
      matching =
          subjects.stream()
              .filter(cat -> cat.getTitle().equals(metadata.getSubjects().get(0)))
              .findFirst()
              .orElse(FigshareCategory.SOFTWARE_TESTING);
    }
    articleBuilder.category(matching.getId());
    // tag required for publishing to work, if needed.
    articleBuilder.tags(Arrays.asList("RSpace"));
    List<FigshareLicense> allLicenses = getFigshareLicenses();
    Optional<FigshareLicense> matchingLicense =
        allLicenses.stream()
            .filter(
                figshareLicense ->
                    metadata.getLicense().isPresent()
                        && figshareLicense.getUrl().equals(metadata.getLicense().get()))
            .findFirst();
    FigshareLicense toSet = matchingLicense.orElse(getDefaultLicense());
    articleBuilder.license(toSet.getValue());
    metadata.getDmpIdentifiers().stream()
        .map(this::planRelatedMaterial)
        .forEach(articleBuilder::relatedMaterial);
    ArticlePost toPost = articleBuilder.build();

    return doPost(toDeposit, toPost, metadata);
  }

  private RelatedMaterial planRelatedMaterial(String planLink) {
    Optional<String> doi = doiOf(planLink);
    return RelatedMaterial.builder()
        .identifier(doi.orElse(planLink))
        .identifierType(doi.isPresent() ? "DOI" : "URL")
        .relation("IsDocumentedBy")
        .build();
  }

  /** The bare DOI of a link on a DOI host: Figshare builds the link itself for type DOI. */
  private Optional<String> doiOf(String link) {
    try {
      URI uri = new URI(link);
      String doi = StringUtils.removeStart(uri.getPath(), "/");
      return DoiHosts.contains(doiHosts, uri.getHost()) && StringUtils.isNotBlank(doi)
          ? Optional.of(doi)
          : Optional.empty();
    } catch (URISyntaxException e) {
      log.warn("Plan link {} is not a valid address, so it is sent to Figshare as a URL", link);
      return Optional.empty();
    }
  }

  /** Figshare needs a last name: the last word is the last name, anything before it the first. */
  private static Author toFigshareAuthor(String name) {
    String trimmed = name.trim();
    int lastSpace = trimmed.lastIndexOf(' ');
    if (lastSpace < 0) {
      return new Author(null, trimmed);
    }
    return new Author(trimmed.substring(0, lastSpace).trim(), trimmed.substring(lastSpace + 1));
  }

  private FigshareLicense getDefaultLicense() {
    try {
      return new FigshareLicense(new URL(Figshare.DEFAULT_LICENSE_URL), "CC BY", 1, true);
    } catch (MalformedURLException e) {
      e.printStackTrace();
      return null;
    }
  }

  RepositoryOperationResult doPost(
      File toDeposit, ArticlePost toPost, SubmissionMetadata metadata) {
    try {
      log.info("Article to post: {}", toPost);
      Location articleId = figshare.createArticle(toPost);
      if (articleId == null) {
        log.warn("Figshare did not return a location for the new article");
        return new RepositoryOperationResult(
            false, messages.getMessage("repository.deposit.figshareArticleNotCreated"), null);
      }
      URL link = getLinkToArticle(articleId);
      uploadExport(toDeposit, articleId);
      String feedbackMsg = messages.getMessage("repository.deposit.succeeded");
      log.info("New article will be at URL {}", link);

      if (metadata.isPublish()) {
        FigshareResponse<Location> published;
        try {
          published = figshare.publishArticle(articleId.getId());
        } catch (RestClientException e) {
          // the item and its files are already on Figshare, so report the deposit with its link
          log.warn("Figshare deposit succeeded but publishing failed: {}", e.getMessage());
          return new RepositoryOperationResult(
              true,
              messages.getMessage(
                  "repository.deposit.publishFailed",
                  new Object[] {DepositFailureReason.of(messages, e)}),
              link);
        }
        if (published.hasError()) {
          feedbackMsg =
              messages.getMessage(
                  "repository.deposit.publishFailed",
                  new Object[] {published.getError().getMessage()});
        } else {
          feedbackMsg = messages.getMessage("repository.deposit.published");
          link = published.getData().getLocation();
        }
      }
      return new RepositoryOperationResult(true, feedbackMsg, link);
    } catch (RestClientException e) {
      log.error("Couldn't perform  Figshare API operation : {}", e.getMessage());
      return depositFailed(e);
    } catch (IOException e) {
      log.error(
          "IO error during zip archive traversal. Figshare upload may not be complete :{}",
          e.getMessage());
      return depositFailed(e);
    }
  }

  private RepositoryOperationResult depositFailed(Exception e) {
    return new RepositoryOperationResult(
        false,
        messages.getMessage(
            "repository.deposit.failed",
            new Object[] {"Figshare", DepositFailureReason.of(messages, e)}),
        null);
  }

  // Some deposits came back with no usable link.
  // We're not sure why Figshare provides a private article link, as well as 2 other
  // additional URLs  to access the article.
  // Here we attempt to get links in order:
  // 1 privateArticleLink (this is what has historically been used; requires Figshare account to be
  // linked to Orcid)
  // 2 privateUrl - a guess that this is more likely to be viewable than public URL if the item
  // hasn't been published
  // 3 public URL
  URL getLinkToArticle(Location articleId) {
    URL link;
    try {
      PrivateArticleLink privateLink = figshare.createPrivateArticleLink(articleId.getId());
      link = privateLink.getWeblink();
    } catch (RestClientException e) { // this can result in 403 unauthorised
      log.warn(
          "Couldn't create private link for article {} - account needs Orcid id? {}",
          articleId.getId(),
          e.getMessage());
      log.info("Attempting to get private URL");
      ArticlePresenter article = figshare.getArticle(articleId.getId());
      link = article.getPrivateURL();
      if (link == null) {
        log.info("Couldn't get a private URL, attempting to get public URL");
        link = article.getPublicURL();
      }
      if (link == null) {
        log.warn(
            "Could not find any HTTP link for the created article, id: {} ", articleId.getId());
      }
    }
    return link;
  }

  private void uploadExport(File toDeposit, Location articleId) throws IOException {
    if ("zip".equals(getExtension(toDeposit.getName()))) {
      log.info("Uploading main zip as single zip archive...");
      figshare.uploadFile(articleId.getId(), toDeposit);
      archiveIterator.processZip(
          toDeposit,
          file -> figshare.uploadFile(articleId.getId(), file),
          entry -> !entry.getName().contains(ARCHIVE_RESOURCE_FOLDER));

    } else {
      figshare.uploadFile(articleId.getId(), toDeposit);
    }
  }

  @Override
  public RepositoryOperationResult testConnection() {
    try {
      if (figshare.test()) {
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
    if (subjects.isEmpty()) {
      setSubjects(getFigshareCategories().stream().map(c -> new Subject(c.getTitle())).toList());
    }
    return subjects;
  }

  @Override
  public LicenseConfigInfo getLicenseConfigInfo() {
    if (licenses.isEmpty()) {
      licenses =
          sortedCopy(
              getFigshareLicenses().stream()
                  .map(
                      license ->
                          new License(
                              new LicenseDef(license.getUrl(), license.getName()),
                              license.isDefaultLicense()))
                  .toList(),
              this::compareLicense);
    }
    return new LicenseConfigInfo(true, false, licenses);
  }

  public List<FigshareCategory> getFigshareCategories() {
    if (categories.isEmpty()) {
      setCategories(figshare.getCategories(false));
    }
    return categories;
  }

  public List<FigshareLicense> getFigshareLicenses() {
    if (figshareLicenses.isEmpty()) {
      setFigshareLicenses(figshare.getLicenses(false));
    }
    return figshareLicenses;
  }

  public int compareLicense(License o1, License o2) {
    return o1.getLicenseDefinition().getName().compareTo(o2.getLicenseDefinition().getName());
  }

  public int compareFigshareLicense(FigshareLicense o1, FigshareLicense o2) {
    return o1.getName().compareTo(o2.getName());
  }

  public void setSubjects(List<Subject> subjects) {
    this.subjects = sortedCopy(subjects, comparing(Subject::getName));
  }

  public void setFigshareLicenses(List<FigshareLicense> licenses) {
    this.figshareLicenses = sortedCopy(licenses, this::compareFigshareLicense);
  }

  public void setCategories(List<FigshareCategory> categories) {
    // Figshare refuses a parent category on an item (it flags them is_selectable: false, which
    // the client's model does not carry), so a category is treated as a parent when another
    // category names it as parent. A custom file listing a selectable parent with its children
    // would lose that parent.
    Set<Long> parentIds =
        categories.stream().map(FigshareCategory::getParentId).collect(Collectors.toSet());
    this.categories =
        sortedCopy(
            categories.stream().filter(c -> !parentIds.contains(c.getId())).toList(),
            comparing(FigshareCategory::getTitle));
  }

  private static <T> List<T> sortedCopy(List<T> items, Comparator<? super T> order) {
    return items.stream().sorted(order).toList();
  }

  public void setStaticFigshareConfig(String licensesJson, String categoriesJson)
      throws JsonProcessingException {
    setCategories(objectMapper.readValue(categoriesJson, new TypeReference<>() {}));
    setFigshareLicenses(objectMapper.readValue(licensesJson, new TypeReference<>() {}));
  }
}
