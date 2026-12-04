package com.researchspace.service.impl;

import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.model.apps.App.APP_DATAVERSE;
import static com.researchspace.model.apps.App.APP_ZENODO;
import static com.researchspace.repository.spi.SubmissionMetadata.IGSN_INVENTORY_LINKED_ITEMS;
import static com.researchspace.repository.spi.SubmissionMetadata.RAID_METADATA_PROPERTY;
import static com.researchspace.service.dmp.DmpPlatformStatusResolver.platformNameKey;
import static org.apache.commons.text.StringEscapeUtils.escapeHtml4;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.researchspace.archive.ArchiveResult;
import com.researchspace.argos.model.ArgosDMP;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.model.apps.App;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dtos.RaidUpdateResult;
import com.researchspace.model.repository.RepoDepositConfig;
import com.researchspace.model.repository.RepoDepositTag;
import com.researchspace.model.repository.UserDepositorAdapter;
import com.researchspace.repository.spi.ControlledVocabularyTerm;
import com.researchspace.repository.spi.IDepositor;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.IdentifierScheme;
import com.researchspace.repository.spi.LicenseDefs;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.DMPManager;
import com.researchspace.service.DepositFailureReason;
import com.researchspace.service.DepositValidationException;
import com.researchspace.service.IAsyncArchiveDepositor;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserExternalIdResolver;
import com.researchspace.service.UserManager;
import com.researchspace.service.archive.export.ExportEcatDocumentResult;
import com.researchspace.service.archive.export.ExportFileResult;
import com.researchspace.service.dmp.DepositReport;
import com.researchspace.service.dmp.PlanReportResult;
import com.researchspace.service.dmp.ValueOutcome;
import com.researchspace.service.raid.RaIDDoiNotFoundException;
import com.researchspace.service.raid.RaIDServiceClientAdapter;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Setter;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.routines.UrlValidator;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.spring.VelocityEngineUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;

public class AsyncDepositorImpl implements IAsyncArchiveDepositor {

  @Value("${aws.s3.hasS3Access}")
  private boolean hasS3Access;

  /** Comma-separated hosts whose links are DOI links, such as {@code doi.org}. */
  @Value("${deposit.doi.hosts}")
  private String doiHosts;

  void setDoiHosts(String doiHosts) {
    this.doiHosts = doiHosts;
  }

  private @Autowired UserExternalIdResolver extIdResolver;
  private @Autowired UserManager userManager;

  private @Autowired DMPManager dmpManager;

  @Setter(value = AccessLevel.PROTECTED) /* test purposes */
  private @Autowired RaIDServiceClientAdapter raIDServiceClientAdapter;

  private Logger log = LoggerFactory.getLogger(AsyncDepositorImpl.class);
  private static String NOT_ALLOWED_FILENAME_CHARS = "[?*/\\\\]+";
  private static final int MAX_NOTIFIED_MESSAGE_LENGTH = 1000;

  private @Autowired CommunicationManager commMgr;

  void setCommMgr(CommunicationManager commMgr) {
    this.commMgr = commMgr;
  }

  private @Autowired MessageSourceUtils messages;

  void setMessages(MessageSourceUtils messages) {
    this.messages = messages;
  }

  private @Autowired VelocityEngine velocity;

  void setVelocity(VelocityEngine velocity) {
    this.velocity = velocity;
  }

  private @Autowired DMPUpdateHandler dmpUpdateHandler;

  void setDmpUpdateHandler(DMPUpdateHandler dmpUpdateHandler) {
    this.dmpUpdateHandler = dmpUpdateHandler;
  }

  private RepositoryOperationResult doDepositArchive(
      User subject,
      IRepository repository,
      RepoDepositConfig repoDepositCfg,
      RepositoryConfig repoCfg,
      ArchiveResult archiveResult)
      throws IOException {
    RepositoryOperationResult result = null;
    File file = archiveResult.getExportFile();
    try {
      SubmissionMetadata metadata =
          generateArchiveSubmissionMetaData(subject, archiveResult, repoDepositCfg);
      result = repository.submitDeposit(new UserDepositorAdapter(subject), file, metadata, repoCfg);
    } catch (Exception e) {
      result = submitFailed(e);
    }
    return result;
  }

  private RepositoryOperationResult doDepositEcatDocument(
      User subject,
      IRepository repository,
      RepoDepositConfig repoDepositCfg,
      RepositoryConfig repoCfg,
      ExportFileResult exportFileResult)
      throws IOException {
    RepositoryOperationResult result = null;
    try {
      SubmissionMetadata metadata =
          generateSubmissionMetaData(subject, exportFileResult, repoDepositCfg);
      result =
          repository.submitDeposit(
              new UserDepositorAdapter(subject), exportFileResult.getFile(), metadata, repoCfg);
    } catch (Exception e) {
      result = submitFailed(e);
    }
    return result;
  }

  private RepositoryOperationResult submitFailed(Exception e) {
    log.error("Submitting deposit failed", e);
    return new RepositoryOperationResult(
        false,
        messages.getMessage(
            "repository.deposit.submitFailed", new Object[] {DepositFailureReason.of(messages, e)}),
        null,
        null);
  }

  // handles notifications of deposits
  void postDeposit(
      RepositoryOperationResult depositResult,
      App app,
      User subject,
      File archive,
      RepoDepositConfig repoDepositConfig) {
    notifyRepoDepositComplete(depositResult, app, subject, archive);
    updateDMPS(depositResult, app, subject, repoDepositConfig);
  }

  private RaidUpdateResult reportDoiToRaid(
      RepositoryOperationResult result,
      App app,
      User subject,
      RepoDepositConfig repoDepositConfig) {
    boolean updateSucceed = false;
    boolean doiNotFound = false;
    String doiLink = "";
    if (result.isSucceeded()) {
      try { // only supports DATAVERSE and ZENODO
        if (APP_DATAVERSE.equals(repoDepositConfig.getAppName())
            || APP_ZENODO.equals(repoDepositConfig.getAppName())) {
          doiLink = result.getDoiUrl().toString();
        }
        log.info(
            "Updating DOI link: \""
                + doiLink
                + "\" to the RelatedObject section of the RAiD \""
                + repoDepositConfig.getRaidAssociated().getRaid().getRaidIdentifier()
                + "\"");
        updateSucceed =
            raIDServiceClientAdapter.addRaIDRelatedObject(
                subject.getUsername(), repoDepositConfig.getRaidAssociated().getRaid(), doiLink);
      } catch (Exception e) {
        log.error(
            "Impossible to report the RelatedObject link \""
                + doiLink
                + "\" to the RAiD \""
                + repoDepositConfig.getRaidAssociated().getRaid().getRaidIdentifier()
                + "\" relatedObjects because of the following error: "
                + e);
        doiNotFound = e instanceof RaIDDoiNotFoundException;
      } finally {
        if (updateSucceed) {
          log.info(
              "The following DOI link: \""
                  + doiLink
                  + "\" has been successfully reported to the RelatedObject section of the RAiD \""
                  + repoDepositConfig.getRaidAssociated().getRaid().getRaidIdentifier()
                  + "\"");
        } else {
          log.warn(
              "RelatedObject to the RAiD \""
                  + repoDepositConfig.getRaidAssociated().getRaid().getRaidIdentifier()
                  + "\" has not been updated correctly.");
        }
      }
    }
    return new RaidUpdateResult(
        updateSucceed,
        app.getLabel(),
        repoDepositConfig.getRaidAssociated().getRaid().getRaidIdentifier(),
        repoDepositConfig.getRaidAssociated().getRaid().getRaidAgencyUrl(),
        doiLink,
        doiNotFound);
  }

  /**
   * Writes the deposit's link onto each ticked plan, then notifies the user of each plan's outcome.
   * Never throws, so write-back cannot fail the deposit.
   *
   * @param result the result of the deposit to the repository
   * @param app the repository app deposited to
   * @param subject the user who made the deposit
   * @param repoDepositConfig the configuration of the deposit
   */
  void updateDMPS(
      RepositoryOperationResult result,
      App app,
      User subject,
      RepoDepositConfig repoDepositConfig) {
    if (!result.isSucceeded() || !repoDepositConfig.hasDMPs()) {
      return;
    }
    DepositReport deposit;
    List<PlanReportResult> planResults;
    try {
      deposit = buildDepositReport(result, app.getLabel(), app.getName());
      planResults = dmpUpdateHandler.report(deposit, subject, repoDepositConfig.getSelectedDMPs());
    } catch (RuntimeException e) {
      log.error("Updating plans after a deposit to {} failed", app.getLabel(), e);
      notifyDmpUpdateFailed(app.getLabel(), repoDepositConfig.getSelectedDMPs().size(), subject);
      return;
    }
    try {
      URL repositoryLink =
          deposit.identifier() == null ? null : repositoryLink(result, app.getName());
      int missingPlans =
          Math.max(
              0, new HashSet<>(repoDepositConfig.getSelectedDMPs()).size() - planResults.size());
      notifyDmpUpdateComplete(planResults, missingPlans, deposit, repositoryLink, subject);
    } catch (RuntimeException e) {
      log.error("Notifying the plan updates after a deposit to {} failed", app.getLabel(), e);
    }
  }

  private void notifyDmpUpdateFailed(String repositoryName, int planCount, User subject) {
    try {
      String msg =
          messages.format(
              "email.notification.dmpUpdateCompleteNotification.updateFailed",
              List.of(escapeHtml(repositoryName), planCount));
      commMgr.systemNotify(NotificationType.PROCESS_COMPLETED, msg, subject.getUsername(), true);
    } catch (RuntimeException e) {
      log.error("Notifying that plans could not be updated after a deposit failed", e);
    }
  }

  /** The DOI link if there is one, otherwise the repository link (Dryad's made public). */
  DepositReport buildDepositReport(
      RepositoryOperationResult result, String repositoryName, String appName) {
    URL doiSlot = result.getDoiUrl();
    if (doiSlot != null) {
      return new DepositReport(repositoryName, doiSlot, null, isOnDoiHost(doiSlot));
    }
    return new DepositReport(repositoryName, null, repositoryLink(result, appName), false);
  }

  private boolean isOnDoiHost(URL link) {
    String host = link.getHost();
    return host != null
        && Arrays.stream(doiHosts.split(","))
            .map(configured -> configured.trim().toLowerCase(Locale.ROOT))
            .anyMatch(host.toLowerCase(Locale.ROOT)::equals);
  }

  /** The deposit's repository link, with Dryad's edit link made public. */
  private URL repositoryLink(RepositoryOperationResult result, String appName) {
    URL link = result.getUrl();
    if (link != null && App.APP_DRYAD.equals(appName)) {
      return getDryadPublicUrl(link);
    }
    return link;
  }

  /**
   * Dryad returns an edit link holding a secret edit code; turns it into the dataset's landing page
   * on the link's own host, with the code removed. A landing page link is returned unchanged; any
   * other link gives null, so nothing is sent.
   */
  private URL getDryadPublicUrl(URL repositoryUrl) {
    String path = repositoryUrl.getPath();
    if (!path.contains(DRYAD_EDIT_PATH)) {
      return isDryadLandingPage(repositoryUrl) ? repositoryUrl : null;
    }
    String landing;
    if (path.startsWith(DRYAD_OLD_EDIT_PATH)) {
      landing = landingPath("/stash/dataset/", path.substring(DRYAD_OLD_EDIT_PATH.length()));
    } else if (path.startsWith(DRYAD_EDIT_PATH)) {
      landing = landingPath("/dataset/", path.substring(DRYAD_EDIT_PATH.length()));
    } else {
      return null;
    }
    if (landing == null) {
      return null;
    }
    try {
      return new URL(
          repositoryUrl.getProtocol(), repositoryUrl.getHost(), repositoryUrl.getPort(), landing);
    } catch (MalformedURLException e) {
      // the link holds a secret edit code, so it is not logged
      log.warn("Couldn't make a Dryad landing page from its edit link");
      return null;
    }
  }

  private static boolean isDryadLandingPage(URL url) {
    return (url.getPath().startsWith("/dataset/") || url.getPath().startsWith("/stash/dataset/"))
        && url.getQuery() == null
        && url.getRef() == null
        && url.getUserInfo() == null;
  }

  private static final String DRYAD_OLD_EDIT_PATH = "/stash/edit/";
  private static final String DRYAD_EDIT_PATH = "/edit/";

  // Dryad URL-encodes the DOI into one path segment; what follows it is the edit code
  private static String landingPath(String landingPrefix, String doiAndEditCode) {
    String doi = StringUtils.substringBefore(doiAndEditCode, "/");
    return StringUtils.startsWithAny(doi.toLowerCase(Locale.ROOT), "doi:", "doi%3a")
        ? landingPrefix + doi
        : null;
  }

  private void notifyRepoDepositComplete(
      RepositoryOperationResult result, App app, User subject, File archive) {
    Map<String, Object> config = new HashMap<>();
    config.put("result", result);
    config.put("message", escapedAndShortened(result.getMessage()));
    if (result.getUrl() != null) {
      config.put("url", escapeHtml4(result.getUrl().toString()));
    }
    config.put("app", app);
    config.put("msg", messages);

    String msg =
        VelocityEngineUtils.mergeTemplateIntoString(
            velocity, "repoDepositCompleteNotification.vm", "UTF-8", config);
    commMgr.systemNotify(NotificationType.PROCESS_COMPLETED, msg, subject.getUsername(), true);
    // If S3 is configured it should now be safe to delete the file from the local filestore
    if (hasS3Access && archive != null) {
      try {
        archive.delete();
      } catch (Exception e) {
        log.error("Error Deleting file after S3 Export: {}", archive.getName(), e);
      }
    }
  }

  /** Shortens after escaping, without splitting an escaped character, so the cap holds. */
  static String escapedAndShortened(String message) {
    if (message == null) {
      return null;
    }
    String escaped = escapeHtml4(message);
    if (escaped.length() <= MAX_NOTIFIED_MESSAGE_LENGTH) {
      return escaped;
    }
    String ellipsis = "...";
    StringBuilder shortened = new StringBuilder();
    for (int codePoint : message.codePoints().toArray()) {
      String next = escapeHtml4(Character.toString(codePoint));
      if (shortened.length() + next.length() > MAX_NOTIFIED_MESSAGE_LENGTH - ellipsis.length()) {
        break;
      }
      shortened.append(next);
    }
    return shortened.append(ellipsis).toString();
  }

  private void notifyRaidUpdateComplete(RaidUpdateResult result, User subject) {
    Map<String, Object> config = new HashMap<>();
    config.put("succeed", result.isSucceed());
    config.put("repo", result.getRepoName());
    config.put("identifier", result.getRaidIdentifier());
    config.put("url", result.getRaidUrl());
    config.put("doi", result.getDoi());
    config.put("doiNotFound", result.isDoiNotFound());
    config.put("msg", messages);

    String msg =
        VelocityEngineUtils.mergeTemplateIntoString(
            velocity, "raidUpdateCompleteNotification.vm", "UTF-8", config);
    commMgr.systemNotify(NotificationType.PROCESS_COMPLETED, msg, subject.getUsername(), true);
  }

  private void notifyDmpUpdateComplete(
      List<PlanReportResult> planResults,
      int missingPlans,
      DepositReport deposit,
      URL repositoryLink,
      User subject) {
    if (planResults.isEmpty() && missingPlans == 0) {
      return;
    }
    List<Map<String, String>> plans = new ArrayList<>();
    for (PlanReportResult planResult : planResults) {
      String title = escapeHtml(planResult.planTitle());
      if (planResult.platform() == DMPSource.UNKNOWN) {
        plans.add(
            Map.of(
                "heading",
                title,
                "outcome",
                messages.getMessage(
                    "email.notification.dmpUpdateCompleteNotification.unknownSource")));
        continue;
      }
      String platformName = messages.getMessage(platformNameKey(planResult.platform()));
      plans.add(
          Map.of(
              "heading",
              messages.format(
                  "email.notification.dmpUpdateCompleteNotification.planHeading",
                  List.of(title, platformName)),
              "outcome",
              planOutcomeLines(planResult, platformName, deposit)));
    }
    Map<String, Object> config = new HashMap<>();
    config.put("repo", escapeHtml(deposit.repositoryApp()));
    config.put(
        "doi", deposit.identifier() == null ? null : escapeHtml4(deposit.identifier().toString()));
    config.put("doiLink", deposit.sendsDoiLink());
    config.put("repoLink", repositoryLink == null ? null : escapeHtml4(repositoryLink.toString()));
    config.put("msg", messages);
    config.put("plans", plans);
    config.put("planCount", planResults.size() + missingPlans);
    config.put(
        "missingPlans",
        missingPlans == 0
            ? null
            : messages.format(
                "email.notification.dmpUpdateCompleteNotification.plansNotFound",
                List.of(missingPlans)));
    String msg =
        VelocityEngineUtils.mergeTemplateIntoString(
            velocity, "dmpUpdateCompleteNotification.vm", "UTF-8", config);
    commMgr.systemNotify(NotificationType.PROCESS_COMPLETED, msg, subject.getUsername(), true);
  }

  private String planOutcomeLines(
      PlanReportResult planResult, String platformName, DepositReport deposit) {
    return switch (planResult.status()) {
      case REPORTED ->
          planResult.values().stream()
              .map(this::valueOutcomeLine)
              .collect(Collectors.joining("<br/>"));
      case NOTHING_TO_SEND ->
          messages.format(
              "email.notification.dmpUpdateCompleteNotification.nothingToSend",
              List.of(escapeHtml(deposit.repositoryApp())));
      case NOT_SUPPORTED ->
          messages.format(
              "email.notification.dmpUpdateCompleteNotification.notSupported",
              List.of(platformName));
      case PLATFORM_OFF ->
          messages.format(
              "email.notification.dmpUpdateCompleteNotification.platformOff",
              List.of(platformName));
      case NOT_CONNECTED ->
          messages.format(
              "email.notification.dmpUpdateCompleteNotification.notConnected",
              List.of(platformName));
      case UNKNOWN_SOURCE ->
          messages.getMessage("email.notification.dmpUpdateCompleteNotification.unknownSource");
    };
  }

  private String valueOutcomeLine(ValueOutcome outcome) {
    if (outcome.value() == null) {
      return messages.format(
          "email.notification.dmpUpdateCompleteNotification.failedNoValue",
          List.of(escapeHtml(outcome.error())));
    }
    String value = escapeHtml(outcome.value());
    return outcome.written()
        ? messages.format(
            "email.notification.dmpUpdateCompleteNotification.valueWritten", List.of(value))
        : messages.format(
            "email.notification.dmpUpdateCompleteNotification.valueFailed",
            List.of(value, escapeHtml(outcome.error())));
  }

  private static String escapeHtml(String text) {
    return escapeHtml4(StringUtils.defaultString(text));
  }

  @Override
  public Future<RepositoryOperationResult> depositDocument(
      App app,
      User subject,
      IRepository repository,
      RepoDepositConfig repoDepositConfig,
      RepositoryConfig repoCfg,
      Future<ExportEcatDocumentResult> documentFuture)
      throws InterruptedException, ExecutionException {

    RepositoryOperationResult repoDepositResult;
    ExportEcatDocumentResult exportResult = documentFuture.get();
    EcatDocumentFile document = exportResult.getEcatDocumentFile();
    try {
      if (document != null) {
        File fileInFileStore = new File(new URI(document.getFileProperty().getAbsolutePathUri()));

        // A symbolic link is created, so that the file name in Dataverse matches export name and
        // not UUID of the export.
        Path tempDir = Files.createTempDirectory(null);
        Path symbolicLinkPath =
            Paths.get(
                tempDir.toString(), document.getName().replaceAll(NOT_ALLOWED_FILENAME_CHARS, ""));
        Files.createSymbolicLink(symbolicLinkPath, fileInFileStore.toPath());
        repoDepositResult =
            doDepositEcatDocument(
                subject,
                repository,
                repoDepositConfig,
                repoCfg,
                new ExportFileResult(
                    symbolicLinkPath.toFile(), exportResult.getIgsnInventoryLinkedItems()));
        Files.delete(symbolicLinkPath);
        Files.delete(tempDir);
      } else {
        repoDepositResult =
            new RepositoryOperationResult(
                false, messages.getMessage("apps.deposit.errors.noFile"), null, null);
      }
    } catch (IOException | URISyntaxException e) {
      repoDepositResult = submitFailed(e);
    }
    postDeposit(repoDepositResult, app, subject, null, repoDepositConfig);
    return CompletableFuture.completedFuture(repoDepositResult);
  }

  @Override
  public Future<RepositoryOperationResult> depositArchive(
      App app,
      User subject,
      IRepository repository,
      RepoDepositConfig repoDepositConfig,
      RepositoryConfig repoCfg,
      Future<ArchiveResult> archive)
      throws InterruptedException, ExecutionException {
    RepositoryOperationResult result;
    ArchiveResult archiveResult = archive.get();
    try {
      result = doDepositArchive(subject, repository, repoDepositConfig, repoCfg, archiveResult);
    } catch (Exception e) {
      result = submitFailed(e);
    }
    postDeposit(result, app, subject, archiveResult.getExportFile(), repoDepositConfig);
    return CompletableFuture.completedFuture(result);
  }

  @Override
  public Future<RaidUpdateResult> reportDoiToRaid(
      App app,
      Future<RepositoryOperationResult> futureDepositResult,
      User user,
      RepoDepositConfig repoDepositConfig)
      throws InterruptedException, ExecutionException {

    RepositoryOperationResult depositResult = futureDepositResult.get();
    if (repoDepositConfig.isExportToRaid() // only supported by DATAVERSE and ZENODO
        && (APP_DATAVERSE.equals(app.getName()) || APP_ZENODO.equals(app.getName()))) {
      RaidUpdateResult raidUpdateResult =
          reportDoiToRaid(depositResult, app, user, repoDepositConfig);
      notifyRaidUpdateComplete(raidUpdateResult, user);
      return CompletableFuture.completedFuture(raidUpdateResult);
    }
    return null;
  }

  @Autowired
  @Qualifier("compositeFileStore")
  private FileStore fileStore;

  /**
   * Sets the ticked plan's identifier on a Zenodo deposit's metadata, read from the plan's stored
   * file by the plan's own platform, whatever is switched on. Only Zenodo reads it, so other
   * repositories skip the lookup and several ticked plans are refused on Zenodo. A plan without a
   * readable identifier sets nothing.
   */
  private SubmissionMetadata setPlanIdentifierOnSubmissionMetadata(
      User subject, SubmissionMetadata metadata, RepoDepositConfig archiveConfig) {
    if (!archiveConfig.hasDMPs() || !APP_ZENODO.equals(archiveConfig.getAppName())) {
      return metadata;
    }
    List<Long> dmpUserIds = archiveConfig.getSelectedDMPs();
    List<DMPUser> selected =
        dmpManager.findDMPsForUser(subject).stream()
            .filter(dmpUser -> dmpUserIds.contains(dmpUser.getId()))
            .collect(Collectors.toList());
    if (selected.isEmpty()) {
      log.warn(
          "None of the {} plans ticked by {} was found among their plans, so no plan identifier"
              + " is set",
          dmpUserIds.size(),
          subject.getUsername());
      return metadata;
    }
    if (selected.size() > 1) {
      throw new DepositValidationException(
          messages.getMessage("apps.dmp.errors.zenodoSinglePlanOnly"));
    }
    readPlanIdentifier(selected.get(0))
        .ifPresent(identifier -> metadata.setDmpDoi(Optional.of(identifier)));
    return metadata;
  }

  private Optional<String> readPlanIdentifier(DMPUser plan) {
    DMPSource source = plan.getSource();
    if (source != DMPSource.DMP_TOOL
        && source != DMPSource.DMP_ONLINE
        && source != DMPSource.ARGOS) {
      return Optional.empty();
    }
    Optional<String> identifier;
    try {
      File file = fileStore.findFile(plan.getDmpDownloadFile().getFileProperty());
      ObjectMapper objectMapper = new ObjectMapper();
      identifier =
          source == DMPSource.ARGOS
              ? objectMapper.readValue(file, ArgosDMP.class).getDoi()
              : extractUrlFromDmpFile(objectMapper.readValue(file, JsonNode.class));
    } catch (IOException | RuntimeException e) {
      // parser messages can quote the file, so only the exception type is logged
      log.warn(
          "Couldn't read the identifier of plan {}: {}",
          plan.getId(),
          e.getClass().getSimpleName());
      return Optional.empty();
    }
    if (identifier.isEmpty()) {
      log.warn("Plan {} has no identifier to attach to the deposit", plan.getId());
    }
    return identifier;
  }

  // DMPonline saves the plan's dmp object, DMPTool its API response holding the plan
  private static Optional<String> extractUrlFromDmpFile(JsonNode dmpFile) {
    JsonNode dmp = dmpFile.has("dmp_id") ? dmpFile : firstPlanItem(dmpFile.path("items"));
    // DMPonline stores its API address; the browser-facing plan page drops the API segment
    String url =
        dmp.path("dmp_id")
            .path("identifier")
            .asText()
            .replace("/api/v1", "")
            .replace("/api/v2", "");
    return new UrlValidator().isValid(url) ? Optional.of(url) : Optional.empty();
  }

  private static JsonNode firstPlanItem(JsonNode items) {
    for (JsonNode item : items) {
      if (item.has("dmp")) {
        return item.path("dmp");
      }
    }
    return MissingNode.getInstance();
  }

  private SubmissionMetadata generateSubmissionMetaData(
      User subject, ExportFileResult exportFileResult, RepoDepositConfig archiveConfig)
      throws IOException {
    return generateArchiveSubmissionMetaData(
        subject, exportFileResult.getIgsnInventoryLinkedItems(), archiveConfig);
  }

  private SubmissionMetadata generateArchiveSubmissionMetaData(
      User subject, ArchiveResult archiveResult, RepoDepositConfig archiveConfig)
      throws IOException {
    return generateArchiveSubmissionMetaData(
        subject, archiveResult.getIgsnInventoryLinkedItems(), archiveConfig);
  }

  private SubmissionMetadata generateArchiveSubmissionMetaData(
      User subject, Set<String> igsnInventoryLinkedItems, RepoDepositConfig archiveConfig)
      throws IOException {
    SubmissionMetadata metadata = new SubmissionMetadata();
    addOrcidIdsForAuthorsIfAvailable(archiveConfig);
    List<IDepositor> authors = new ArrayList<>(archiveConfig.getMeta().getAuthors());
    metadata.setAuthors(authors);
    List<IDepositor> contacts = new ArrayList<>(archiveConfig.getMeta().getContacts());
    metadata.setContacts(contacts);
    metadata.setDescription(archiveConfig.getMeta().getDescription());
    metadata.setSubjects(getSubjects(archiveConfig));
    if (LicenseDefs.NO_LICENSE_URL.equals(archiveConfig.getMeta().getLicenseUrl())) {
      log.info("No license chosen.");
    } else {
      metadata.setLicenseName(Optional.of(archiveConfig.getMeta().getLicenseName()));
      try {
        metadata.setLicense(Optional.of(new URL(archiveConfig.getMeta().getLicenseUrl())));
      } catch (MalformedURLException e) {
        throw new DepositValidationException(
            messages.getMessage(
                "apps.dmp.errors.invalidLicenseUrl",
                new Object[] {archiveConfig.getMeta().getLicenseUrl()}));
      }
    }
    metadata.setTitle(archiveConfig.getMeta().getTitle());
    metadata.setPublish(archiveConfig.getMeta().isPublish());
    for (Map.Entry<String, String> entry :
        archiveConfig.getMeta().getOtherProperties().entrySet()) {
      metadata.addProperty(entry.getKey(), entry.getValue());
    }

    List<ControlledVocabularyTerm> terms = new ArrayList<>();
    for (RepoDepositTag tag : archiveConfig.getMeta().getTags()) {
      terms.add(
          ControlledVocabularyTerm.builder()
              .value(tag.getValue())
              .vocabulary(tag.getVocabulary())
              .uri(tag.getUri())
              .build());
    }
    metadata.setTerms(terms);
    if (archiveConfig.getRaidAssociated() != null) {
      metadata
          .getOtherProperties()
          .put(
              RAID_METADATA_PROPERTY,
              archiveConfig.getRaidAssociated().getRaid().getRaidIdentifier());
    }
    if (igsnInventoryLinkedItems != null && !igsnInventoryLinkedItems.isEmpty()) {
      metadata
          .getOtherProperties()
          .put(IGSN_INVENTORY_LINKED_ITEMS, String.join(",", igsnInventoryLinkedItems));
    }

    return setPlanIdentifierOnSubmissionMetadata(subject, metadata, archiveConfig);
  }

  private List<String> getSubjects(RepoDepositConfig archiveConfig) {
    String subject = archiveConfig.getMeta().getSubject();
    return toList(subject);
  }

  private void addOrcidIdsForAuthorsIfAvailable(RepoDepositConfig archiveConfig) {
    archiveConfig
        .getMeta()
        .getAuthors()
        .forEach(
            author ->
                userManager
                    .getUserByEmail(author.getEmail())
                    .forEach(
                        user ->
                            extIdResolver
                                .getExternalIdForUser(user, IdentifierScheme.ORCID)
                                .ifPresent(extId -> author.getExternalIds().add(extId))));
  }
}
