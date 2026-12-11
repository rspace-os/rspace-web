package com.researchspace.webapp.controller;

import static com.researchspace.session.SessionAttributeUtils.RS_IMPORT_XML_ARCHIVE_PROGRESS;

import com.researchspace.archive.ArchivalImportConfig;
import com.researchspace.archive.ArchiveResult;
import com.researchspace.archive.ExportRecordList;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.core.util.ListFormatUtils;
import com.researchspace.core.util.ResponseUtil;
import com.researchspace.core.util.UnsupportedFileExtensionException;
import com.researchspace.core.util.progress.ProgressMonitor;
import com.researchspace.export.pdf.ExportConfigurer;
import com.researchspace.export.pdf.ExportFormat;
import com.researchspace.export.pdf.ExportToFileConfig;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.apps.App;
import com.researchspace.model.apps.AppConfigElementSet;
import com.researchspace.model.comms.Communication;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.dtos.RaidGroupAssociationDTO;
import com.researchspace.model.dtos.export.AbstractExportDialog;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO;
import com.researchspace.model.dtos.export.ExportDialogConfigDTO;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.permissions.IGroupPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.repository.PlanReference;
import com.researchspace.model.repository.RepoDepositConfig;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.DiskSpaceChecker;
import com.researchspace.service.DocumentTagManager;
import com.researchspace.service.RaIDServiceManager;
import com.researchspace.service.RepositoryDepositHandler;
import com.researchspace.service.UserAppConfigManager;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.IExportUtils;
import com.researchspace.service.archive.ImportArchiveReport;
import com.researchspace.service.archive.ImportArchiveReportSummary;
import com.researchspace.service.archive.ImportFailureException;
import com.researchspace.service.archive.ImportStrategy;
import com.researchspace.service.archive.PostArchiveCompletion;
import com.researchspace.service.archive.export.ArchiveExportPlanner;
import com.researchspace.service.archive.export.ExportEcatDocumentResult;
import com.researchspace.service.dmp.PlanReferenceResolver;
import com.researchspace.service.impl.OntologyDocManager;
import com.researchspace.session.SessionAttributeUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.SneakyThrows;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.WebUtils;

/** Handles export and import-related actions. */
@Controller
@RequestMapping("/export")
public class ExportController extends BaseController {

  public static final String SUBMITTED_SUCCESS_MSG = "Submitted";

  public static final String IMPORT_FORM_ERROR_ATTR_NAME = "importFormError";
  public static final String IMPORT_ONTOLOGY_ERROR_ATTR_NAME = "importOntologyError";

  public static final int maxIdsToProcess = 100;

  private @Autowired ExportImport exportManager;
  private @Autowired UserAppConfigManager userAppConfigMgr;
  private @Autowired CommunicationManager commMgr;
  private @Autowired IExportUtils pdfUtils;
  private @Autowired ExportConfigurer configurer;
  @Autowired private ArchiveExportPlanner archiveExportPlanner;

  @Qualifier("standardPostExportCompletionImpl")
  private @Autowired PostArchiveCompletion standardPostExport;

  private @Autowired IGroupPermissionUtils groupPermUtils;
  private @Autowired UserExportHandler userExportHandler;
  private @Autowired DiskSpaceChecker diskSpaceChecker;
  private @Autowired NfsController nfsController;
  private @Autowired @Qualifier("importUsersAndRecords") ImportStrategy importStrategy;
  @Autowired private OntologyDocManager ontologyImportManager;
  @Autowired private RaIDServiceManager raidServiceManager;

  private @Autowired ResponseUtil responseUtil;
  @Lazy @Autowired private DocumentTagManager documentTagManager;

  protected void setResponseUtil(ResponseUtil responseUtil) {
    this.responseUtil = responseUtil;
  }

  private @Autowired RepositoryDepositHandler depositHandler;
  private @Autowired PlanReferenceResolver planReferenceResolver;

  private void validateAppIsRepository(StringBuilder erbf, App app) {
    if (!app.isRepositoryApp()) {
      erbf.append(getText("workspace.export.invalidRepositoryApp", new Object[] {app.getName()}));
    }
  }

  private void validateCfgIfExists(
      Long appConfigSetId, StringBuilder erbf, Optional<AppConfigElementSet> cfg) {
    if (appConfigSetId > 0 && !cfg.isPresent()) {
      erbf.append(
          getText(
              "workspace.export.repositoryConfigurationNotFound", new Object[] {appConfigSetId}));
    }
  }

  // zipname syntax now validated
  @GetMapping("/ajax/downloadArchive/{zipname}")
  @ResponseBody
  public void downloadArchive(@PathVariable("zipname") String zipname, HttpServletResponse response)
      throws IOException {

    doDownload(zipname, response);
  }

  private void doDownload(String zipname, HttpServletResponse response) {
    exportManager.streamArchiveDownload(zipname, response);
  }

  /** These filenames are generated by RSpace, not by user,s so should always match */
  public static final Pattern VALID_PDF_FILE_CHARS = Pattern.compile("^[A-Za-z0-9_\\.\\-]+$");

  /**
   * Method to display PDF (get pdf from filestore) and display the PDF (pdfname).
   *
   * @param pdfname
   * @param displayName
   * @param principal
   * @param res
   * @throws URISyntaxException
   * @throws IOException
   * @throws IllegalArgumentException if <code>pdfname</code> doesn't match valid syntax
   */
  @GetMapping("/pdfs/{pdfname}")
  @ResponseBody
  public void displayPdf(
      @PathVariable("pdfname") String pdfname,
      @RequestParam(required = false, value = "displayName") String displayName,
      Principal principal,
      HttpServletResponse res)
      throws IOException, URISyntaxException {
    if (StringUtils.isEmpty(pdfname)) {
      throw new IllegalArgumentException(
          getText(
              "errors.required",
              new Object[] {new DefaultMessageSourceResolvable("label.pdfName")}));
    }
    // we have to validate this as we might ending up looking up a file path from here
    Matcher m = VALID_PDF_FILE_CHARS.matcher(pdfname);
    if (!m.matches()) {
      throw new IllegalArgumentException(
          getText(
              "errors.invalidStringFormat",
              new Object[] {
                pdfname,
                new DefaultMessageSourceResolvable("label.pdfName"),
                VALID_PDF_FILE_CHARS.toString()
              }));
    }
    User user = getUserByUsername(principal.getName());
    responseUtil.setCacheTimeInBrowser(ResponseUtil.YEAR, null, res);
    if (displayName != null) {
      responseUtil.setContentDisposition(res, displayName);
    }
    pdfUtils.display(pdfname, user, res);
  }

  @PostMapping("/importArchive")
  public String importArchive(
      @RequestParam("zipfile") MultipartFile file,
      HttpSession session,
      RedirectAttributes ra,
      Principal principal) {

    ProgressMonitor progress =
        createProgressMonitor(
            RS_IMPORT_XML_ARCHIVE_PROGRESS,
            100_000,
            getText("importExport.progress.archive"),
            session);
    if (file == null || file.isEmpty()) {
      return returnToDashboardPageWithErrorMsg(
          ra,
          getText("importExport.import.badFormat.unsupportedFileType"),
          IMPORT_FORM_ERROR_ATTR_NAME);
    }
    if (!file.getOriginalFilename().endsWith("zip")
        && !file.getOriginalFilename().endsWith(".eln")) {
      return returnToDashboardPageWithErrorMsg(
          ra,
          getText("importExport.import.badFormat.unsupportedFileType"),
          IMPORT_FORM_ERROR_ATTR_NAME);
    }

    return doImport(
        () -> performMultipartFileImport(principal, progress, file),
        session,
        ra,
        progress,
        principal);
  }

  @PostMapping("/importOntology")
  public String importOntology(
      @RequestParam("csvfile") MultipartFile file,
      @RequestParam("dataColumn") int dataColumn,
      @RequestParam("urlColumn") int urlColumn,
      @RequestParam("ontologyName") String ontologyName,
      @RequestParam("ontologyVersion") String ontologyVersion,
      HttpSession session,
      RedirectAttributes ra) {

    ProgressMonitor progress =
        createProgressMonitor(
            RS_IMPORT_XML_ARCHIVE_PROGRESS,
            100_000,
            getText("importExport.progress.ontology"),
            session);
    if (file == null || file.isEmpty()) {
      return returnToDashboardPageWithErrorMsg(
          ra, getText("importExport.import.errors.csvRequired"), IMPORT_ONTOLOGY_ERROR_ATTR_NAME);
    }
    if (!file.getOriginalFilename().endsWith("csv")) {
      return returnToDashboardPageWithErrorMsg(
          ra, getText("importExport.import.errors.csvRequired"), IMPORT_ONTOLOGY_ERROR_ATTR_NAME);
    }

    return doOntologyImport(
        file, ra, progress, dataColumn, urlColumn, ontologyName, ontologyVersion);
  }

  @SneakyThrows
  private String doOntologyImport(
      MultipartFile multipartfile,
      RedirectAttributes model,
      ProgressMonitor progress,
      int dataColumn,
      int urlColumn,
      String ontologyName,
      String ontologyVersion) {
    try {
      ontologyImportManager.writeImportToOntologyDoc(
          multipartfile.getInputStream(), dataColumn, urlColumn, ontologyName, ontologyVersion);
      progress.setDescription(getText("importExport.progress.completed"));
      return "redirect:/workspace";
    } catch (ImportFailureException e) {
      return returnToDashboardPageWithErrorMsg(
          model, e.getMessage(), IMPORT_ONTOLOGY_ERROR_ATTR_NAME);
    } finally {
      progress.done();
    }
  }

  private String doImport(
      Supplier<ImportArchiveReport> importer,
      HttpSession session,
      RedirectAttributes model,
      ProgressMonitor progress,
      Principal principal) {
    try {
      ImportArchiveReport report = importer.get();
      progress.setDescription(getText("importExport.progress.completed"));
      storeImportSummary(session, summaryFor(report), null);
      return "redirect:/import/archiveImportReport"; // redirect after post
    } catch (UnsupportedFileExtensionException e) {
      // the raw message names the rejected extension and is not localized
      log.warn("Import rejected: {}", e.getMessage());
      return returnToDashboardPageWithErrorMsg(
          model,
          getText("importExport.import.badFormat.unsupportedFileType"),
          IMPORT_FORM_ERROR_ATTR_NAME);
    } catch (Exception e) {
      return returnToDashboardPageWithErrorMsg(
          model,
          getText("importExport.import.errors.details", new Object[] {e.getMessage()}),
          IMPORT_FORM_ERROR_ATTR_NAME);
    } finally {
      ontologyImportManager.updateImportedOntologiesWithCorrectForm(principal.getName());
      progress.done();
    }
  }

  /* Validates incoming server path. Must be a valid file path for a .zip file,
   *  omitting some shell characters.
   */
  @Data
  static class ServerPath {

    @NotNull
    @Size(max = 1024) // in case of 4 byte unicode chars; max path length is 4096 bytes on Linux
    @jakarta.validation.constraints.Pattern(
        regexp = "^(/[^;\\*\\?'\"\\./\\p{Cntrl}]{1,251})+\\.zip")
    String serverFilePath;
  }

  @PostMapping("/importServerArchive") // RSPAC-1684
  public String importArchive(
      @Valid ServerPath serverPath,
      BindingResult errors,
      HttpSession session,
      RedirectAttributes ra,
      Principal principal) {
    if (!properties.isImportArchiveFromServerEnabled()) {
      throw new AuthorizationException(getText("importExport.import.errors.serverImportDisabled"));
    }
    if (errors.hasErrors()) {
      return returnToDashboardPageWithErrorMsg(
          ra,
          getText(
              "importExport.import.errors.invalidServerPath",
              new Object[] {
                serverPath,
                ListFormatUtils.formatList(
                    errors.getAllErrors().stream().map(ObjectError::getDefaultMessage).toList())
              }),
          IMPORT_FORM_ERROR_ATTR_NAME);
    }

    String folderSetting = properties.getImportArchiveFromServerFolder();
    Path importFolder =
        StringUtils.isBlank(folderSetting)
            ? null
            : Paths.get(folderSetting).toAbsolutePath().normalize();
    if (importFolder == null || !Files.isDirectory(importFolder)) {
      log.warn(
          "Server archive import refused: importArchiveFromServer.folder is {}",
          importFolder == null ? "not set" : "not a folder: " + importFolder);
      return returnToDashboardPageWithErrorMsg(
          ra,
          getText("importExport.import.errors.serverImportNotConfigured"),
          IMPORT_FORM_ERROR_ATTR_NAME);
    }
    File file = new File(serverPath.getServerFilePath());
    if (!file.toPath().toAbsolutePath().normalize().startsWith(importFolder)) {
      return serverFileError(
          ra,
          "importExport.import.errors.serverFileOutsideImportFolder",
          serverPath.getServerFilePath());
    }
    if (!file.exists() || !file.canRead()) {
      return serverFileError(
          ra, "importExport.import.errors.serverFileUnreadable", serverPath.getServerFilePath());
    }
    // a symlink inside the folder must not point outside it; import the resolved file so a link
    // checked here cannot be repointed later. This relies on only admins being able to write to
    // the folder, since a local user who can could still swap the file itself.
    Path resolved;
    Path realImportFolder;
    try {
      resolved = file.toPath().toRealPath();
      realImportFolder = importFolder.toRealPath();
    } catch (IOException e) {
      log.warn("Could not resolve server import path {}: {}", file, e.getMessage());
      return serverFileError(
          ra, "importExport.import.errors.serverFileUnreadable", serverPath.getServerFilePath());
    }
    if (!resolved.startsWith(realImportFolder)) {
      return serverFileError(
          ra,
          "importExport.import.errors.serverFileOutsideImportFolder",
          serverPath.getServerFilePath());
    }
    ProgressMonitor progress =
        createProgressMonitor(
            RS_IMPORT_XML_ARCHIVE_PROGRESS,
            100_000,
            getText("importExport.progress.archive"),
            session);
    return doImport(
        () -> performFileImport(principal, progress, resolved.toFile()),
        session,
        ra,
        progress,
        principal);
  }

  private String serverFileError(RedirectAttributes ra, String messageKey, String path) {
    return returnToDashboardPageWithErrorMsg(
        ra, getText(messageKey, new Object[] {path}), IMPORT_FORM_ERROR_ATTR_NAME);
  }

  @SneakyThrows // lets us throw checked exception from a lambda
  private ImportArchiveReport performFileImport(
      Principal principal, ProgressMonitor progress, File file) {
    return exportManager.importArchive(
        file, principal.getName(), new ArchivalImportConfig(), progress, importStrategy::doImport);
  }

  @SneakyThrows
  private ImportArchiveReport performMultipartFileImport(
      Principal principal, ProgressMonitor progress, MultipartFile multipartfile) {
    return exportManager.importArchive(
        multipartfile,
        principal.getName(),
        new ArchivalImportConfig(),
        progress,
        importStrategy::doImport);
  }

  @ResponseBody
  @GetMapping("/ajax/latestImportResults")
  public ImportArchiveReportSummary getLatestImportReport(HttpSession session) {
    Object report = session.getAttribute(SessionAttributeUtils.LATEST_IMPORT_REPORT);
    if (report instanceof ImportArchiveReport legacy) {
      // stored before the session held summaries; convert once to drop the entity graph
      ImportArchiveReportSummary summary = summaryFor(legacy);
      storeImportSummary(session, summary, legacy);
      return summary;
    }
    return (ImportArchiveReportSummary) report;
  }

  /**
   * Stores an import summary in the session. Both writers hold the session mutex, so converting a
   * legacy report cannot overwrite a newer import stored by another tab. When {@code replacing} is
   * set, the summary is stored only if the session still holds that legacy report.
   */
  private void storeImportSummary(
      HttpSession session, ImportArchiveReportSummary summary, ImportArchiveReport replacing) {
    synchronized (WebUtils.getSessionMutex(session)) {
      if (replacing == null
          || session.getAttribute(SessionAttributeUtils.LATEST_IMPORT_REPORT) == replacing) {
        session.setAttribute(SessionAttributeUtils.LATEST_IMPORT_REPORT, summary);
      }
    }
  }

  // the import is committed by now, so a failure here must still show the report page
  private ImportArchiveReportSummary summaryFor(ImportArchiveReport report) {
    try {
      return report.toSummary();
    } catch (RuntimeException e) {
      log.warn("Could not list the imported records in the import report", e);
      return report.toSummaryWithoutRecords();
    }
  }

  private String returnToDashboardPageWithErrorMsg(
      RedirectAttributes ra, String msg, String flashAttr) {
    ra.addFlashAttribute(flashAttr, msg);
    log.warn(msg);
    return "redirect:/import/archiveImport";
  }

  private void handleUnexpectedRollbackException(Exception e) {
    if (e instanceof UnexpectedRollbackException) {
      UnexpectedRollbackException e1 = (UnexpectedRollbackException) e;
      log.warn(e1.getRootCause().getMessage());
      log.warn(e1.getMostSpecificCause().getMessage());
    } else {
      log.error(e.getMessage());
    }
  }

  /**
   * Return whether there is any missing or invalid data in exportSelection.
   *
   * @param exportSelection
   * @param errorBuffer
   * @return
   */
  private boolean checkForExportSelectionErrors(
      ExportSelection exportSelection, StringBuilder errorBuffer) {
    switch (exportSelection.getType()) {
      case SELECTION:
        if (exportSelection.getExportIds() == null) {
          errorBuffer.append(getText("workspace.export.selectionIdsRequired"));
          return true;
        }
        if (exportSelection.getExportNames() == null) {
          errorBuffer.append(getText("workspace.export.selectionNamesRequired"));
          return true;
        }
        if (exportSelection.getExportTypes() == null) {
          errorBuffer.append(getText("workspace.export.selectionTypesRequired"));
          return true;
        }
        if (exportSelection.getExportTypes().length > maxIdsToProcess
            || exportSelection.getExportIds().length > maxIdsToProcess
            || exportSelection.getExportNames().length > maxIdsToProcess) {
          errorBuffer.append(getText("errors.valueCount.tooMany", new Object[] {maxIdsToProcess}));
          return true;
        }
        break;
      case USER:
        if (exportSelection.getUsername() == null || exportSelection.getUsername().isEmpty()) {
          errorBuffer.append(getText("workspace.export.usernameRequired"));
          return true;
        }
        if (exportSelection.getUsername().length() > User.MAX_UNAME_LENGTH) {
          errorBuffer.append(
              getText("workspace.export.usernameTooLong", new Object[] {User.MAX_UNAME_LENGTH}));
          return true;
        }
        break;
      case GROUP:
        if (exportSelection.getGroupId() == null) {
          errorBuffer.append(getText("workspace.export.groupRequired"));
          return true;
        }
        break;
      default:
        return true;
    }
    return false;
  }

  private String getExportFailureMessage(String detail) {
    return getText(
        "workspace.export.failureMessage", new Object[] {getText("common:actions.export"), detail});
  }

  /**
   * Signals export failure via HTTP status rather than relying on the frontend inspecting the
   * (translatable) response body for English keywords.
   */
  private ResponseEntity<String> badRequest(String message) {
    return ResponseEntity.badRequest().body(message);
  }

  /**
   * Exports a selection of documents to PDF or Word and optionally deposits the file in a
   * repository.
   *
   * @param exportConfig
   * @param errors
   * @param principal
   * @return
   */
  @PostMapping("/ajax/export")
  @ResponseBody
  public ResponseEntity<String> export(
      @Valid @RequestBody ExportDialogConfigDTO exportConfig,
      BindingResult errors,
      Principal principal) {

    ExportSelection exportSelection = exportConfig.getExportSelection();
    ExportToFileConfig exportToFileConfig = exportConfig.getExportConfig();
    RepoDepositConfig repositoryConfig = exportConfig.getRepositoryConfig();
    RaidGroupAssociationDTO raidAssociated = exportConfig.getRaidAssociated();

    Group projectGroup = null;
    if (exportConfig.getProjectGroupId() != null) {
      try {
        projectGroup = groupManager.getGroup(exportConfig.getProjectGroupId());
      } catch (ObjectRetrievalFailureException ex) {
        return badRequest(
            getExportFailureMessage(
                getText(
                    "workspace.export.projectGroupNotFound",
                    new Object[] {exportConfig.getProjectGroupId()})));
      }
    }

    // Checks for JSON binding errors, like fields that must not be null
    if (errors.hasErrors()) {
      ErrorList el = new ErrorList();
      inputValidator.populateErrorList(errors, el);
      return badRequest(getExportFailureMessage(ListFormatUtils.formatList(el.getErrorMessages())));
    }

    // Checks for any missing or invalid data in exportSelection
    StringBuilder errorBuffer = new StringBuilder();
    if (checkForExportSelectionErrors(exportSelection, errorBuffer)) {
      return badRequest(getExportFailureMessage(errorBuffer.toString()));
    }

    // RSPAC-900 only single files currently supported
    if (isMultiDocWordExport(exportSelection.getExportIds(), exportToFileConfig)) {
      return badRequest(getExportFailureMessage(getMultiDocExportErrorMsg()));
    }
    User exporter = getUserByUsername(principal.getName());

    if (exportConfig.getProjectGroupId() != null
        && !validateRaidAndDecorate(exporter, projectGroup, exportConfig)) {
      return badRequest(getRaidValidationError(exportConfig));
    }

    updatePageSizePrefs(
        exportToFileConfig.getSetPageSizeAsDefault(), exportToFileConfig, principal);

    try {
      Future<ExportEcatDocumentResult> futureExportDocument = null;
      switch (exportSelection.getType()) {
        case SELECTION:
          futureExportDocument =
              exportManager.asyncExportSelectionToPdf(
                  exportSelection.getExportIds(),
                  exportSelection.getExportNames(),
                  exportSelection.getExportTypes(),
                  exportToFileConfig,
                  exporter);
          break;
        case USER:
          if (isWordExport(exportToFileConfig)) {
            return badRequest(getExportFailureMessage(getMultiDocExportErrorMsg()));
          }

          User userToExport = userManager.getUserByUsername(exportSelection.getUsername());

          if (!userToExport.getUsername().equals(exporter.getUsername())) {
            exportManager.assertExporterCanExportUsersWork(userToExport, exporter);
          }

          futureExportDocument =
              exportManager.asyncExportAllUserRecordsToPdf(
                  userToExport, exportToFileConfig, exporter);
          break;
        case GROUP:
          if (isWordExport(exportToFileConfig)) {
            return badRequest(getExportFailureMessage(getMultiDocExportErrorMsg()));
          }

          if (groupPermUtils.userCanExportGroup(
              exporter, groupManager.getGroup(exportSelection.getGroupId()))) {
            futureExportDocument =
                exportManager.asyncExportGroupToPdf(
                    exportToFileConfig, exporter, exportSelection.getGroupId());
          } else {
            return badRequest(
                getExportFailureMessage(getText("workspace.export.groupPermissionDenied")));
          }
          break;
      }

      // Depositing to a repository if needed
      if (repositoryConfig.isDepositToRepository()) {
        RepoDepositPreDepositValidation va =
            validatePreDeposit(errorBuffer, repositoryConfig, exporter);
        if (!StringUtils.isBlank(va.getErrorMsg())) {
          return badRequest(va.getErrorMsg());
        }
        if (repositoryConfig.isExportToRaid()) {
          repositoryConfig.setRaidAssociated(raidAssociated);
        }
        repositoryConfig.setLinkedPlans(resolveTickedPlans(exporter, repositoryConfig));
        depositHandler.sendDocumentToRepository(
            repositoryConfig, va.getOptionalAppConfig(), va.getApp(), futureExportDocument);
      }
    } catch (Exception e) {
      handleUnexpectedRollbackException(e);
      return badRequest(getExportFailureMessage(e.getMessage()));
    }
    return ResponseEntity.ok(getText("importExport.pdfArchiving.submission.success"));
  }

  private List<PlanReference> resolveTickedPlans(
      User exporter, RepoDepositConfig repositoryConfig) {
    if (repositoryConfig == null || !repositoryConfig.hasDMPs()) {
      return List.of();
    }
    return planReferenceResolver.resolve(exporter, repositoryConfig.getSelectedDMPs());
  }

  @Data
  private static class RepoDepositPreDepositValidation {

    private String errorMsg;
    private App app;
    Optional<AppConfigElementSet> optionalAppConfig;

    RepoDepositPreDepositValidation(String errMsg) {
      this.errorMsg = errMsg;
    }

    RepoDepositPreDepositValidation() {}
  }

  private RepoDepositPreDepositValidation validatePreDeposit(
      StringBuilder errorBuffer, RepoDepositConfig repositoryConfig, User exporter) {
    Optional<AppConfigElementSet> optionalAppConfig =
        userAppConfigMgr.findByAppConfigElementSetId(repositoryConfig.getRepoCfg());
    validateCfgIfExists(repositoryConfig.getRepoCfg(), errorBuffer, optionalAppConfig);
    if (errorBuffer.length() > 0) {
      return new RepoDepositPreDepositValidation(getExportFailureMessage(errorBuffer.toString()));
    }
    optionalAppConfig.ifPresent(
        cfg ->
            permissionUtils.assertIsPermitted(
                cfg.getUserAppConfig(), PermissionType.READ, exporter, " use AppConfig "));

    App app = userAppConfigMgr.getByAppName(repositoryConfig.getAppName(), exporter).getApp();
    validateAppIsRepository(errorBuffer, app);
    if (errorBuffer.length() > 0) {
      return new RepoDepositPreDepositValidation(getExportFailureMessage(errorBuffer.toString()));
    }
    RepoDepositPreDepositValidation rc = new RepoDepositPreDepositValidation();
    rc.setApp(app);
    rc.setOptionalAppConfig(optionalAppConfig);
    return rc;
  }

  @PostMapping("/ajax/exportRecordTagsArchive")
  @ResponseBody
  public AjaxReturnObject<Set<String>> getExportArchiveRecordTags(
      @Valid @RequestBody ExportArchiveDialogConfigDTO exportDialogConfig, Principal principal) {
    ExportSelection exportSelection = exportDialogConfig.getExportSelection();
    ArchiveExportConfig exportCfg = exportDialogConfig.toArchiveExportConfig();
    User exporter = getUserByUsername(principal.getName());
    exportCfg.setExporter(exporter);
    ExportRecordList exportRecordList =
        exportManager.getExportRecordList(exportSelection, exportCfg);
    List<Long> ids =
        exportRecordList.getRecordsToExport().stream()
            .map(r -> r.getDbId())
            .collect(Collectors.toList());
    ids.addAll(
        exportRecordList.getFolderTree().stream()
            .map(af -> af.getId())
            .collect(Collectors.toList()));
    Set<String> allTags =
        new TreeSet<>(documentTagManager.getTagMetaDataForRecordIds(ids, exporter));
    return new AjaxReturnObject<>(allTags, null);
  }

  @PostMapping("/ajax/exportRecordTagsPdfsAndDocs")
  @ResponseBody
  public AjaxReturnObject<Set<String>> getExportDocsAndPdfsRecordTags(
      @Valid @RequestBody ExportDialogConfigDTO exportDialogConfig, Principal principal) {
    ExportSelection exportSelection = exportDialogConfig.getExportSelection();
    User exporter = getUserByUsername(principal.getName());
    List<Long> exportIDS;
    if (exportSelection.getType() == ExportSelection.ExportType.USER) {
      exportIDS =
          exportManager.getExportIDsForTagRetrievalForPDFExportFromRoot(
              exporter, exportDialogConfig.getExportConfig());
    } else {
      exportIDS =
          exportManager.getExportIDsForTagRetrievalForPDFExportFromFilesAndFolders(
              Arrays.asList(exportSelection.getExportIds()),
              exportDialogConfig.getExportConfig(),
              exporter);
    }
    Set<String> allTags =
        new TreeSet<>(documentTagManager.getTagMetaDataForRecordIds(exportIDS, exporter));
    return new AjaxReturnObject<>(allTags, null);
  }

  /**
   * Exports selected files / all user files to either XML or HTML archive and optionally deposits
   * in a repository.
   *
   * @param exportDialogConfig
   * @param errors
   * @param principal
   * @return 200 with a submission-confirmation message on success, or 400 with an error message
   * @throws IOException, URISyntaxException
   */
  @PostMapping("/ajax/exportArchive")
  @ResponseBody
  public ResponseEntity<String> exportArchive(
      @Valid @RequestBody ExportArchiveDialogConfigDTO exportDialogConfig,
      BindingResult errors,
      HttpServletRequest request,
      Principal principal)
      throws IOException, URISyntaxException {

    ExportSelection exportSelection = exportDialogConfig.getExportSelection();

    // check if the project group (for Raid) exists when it is filled
    Group projectGroup = null;
    if (exportDialogConfig.getProjectGroupId() != null) {
      try {
        projectGroup = groupManager.getGroup(exportDialogConfig.getProjectGroupId());
      } catch (ObjectRetrievalFailureException ex) {
        return badRequest(
            getExportFailureMessage(
                getText(
                    "workspace.export.projectGroupNotFound",
                    new Object[] {exportDialogConfig.getProjectGroupId()})));
      }
    }

    // Checks for JSON binding errors, like fields that must not be null
    if (errors.hasErrors()) {
      ErrorList el = new ErrorList();
      inputValidator.populateErrorList(errors, el);
      return badRequest(getExportFailureMessage(ListFormatUtils.formatList(el.getErrorMessages())));
    }

    // Checks for any missing or invalid data in exportSelection
    StringBuilder errorBuffer = new StringBuilder();
    if (checkForExportSelectionErrors(exportSelection, errorBuffer)) {
      return badRequest(getExportFailureMessage(errorBuffer.toString()));
    }

    // Check enough disk space for an archive
    if (!diskSpaceChecker.canStartArchiveProcess()) {
      return badRequest(getText("workspace.export.noDiskSpace"));
    }
    User exporter = getUserByUsername(principal.getName());
    if (exportDialogConfig.getProjectGroupId() != null
        && !validateRaidAndDecorate(exporter, projectGroup, exportDialogConfig)) {
      return badRequest(getRaidValidationError(exportDialogConfig));
    }

    try {
      URI baseUri = new URI(properties.getServerUrl());

      ArchiveExportConfig exportCfg = exportDialogConfig.toArchiveExportConfig();
      RepoDepositConfig repositoryConfig = exportDialogConfig.getRepositoryConfig();
      List<PlanReference> linkedPlans = resolveTickedPlans(exporter, repositoryConfig);
      exportCfg.setLinkedPlans(linkedPlans);

      if (exportCfg.isIncludeNfsLinks()) {
        exportCfg.setAvailableNfsClients(nfsController.retrieveNfsClientsMapFromSession(request));
      }

      Future<ArchiveResult> futureArchive = null;
      switch (exportSelection.getType()) {
        case SELECTION:
          futureArchive =
              exportManager.asyncExportSelectionToArchive(
                  exportSelection, exportCfg, exporter, baseUri, standardPostExport);
          break;
        case USER:
          futureArchive =
              userExportHandler.doUserArchive(exportSelection, exportCfg, exporter, baseUri);
          break;
        case GROUP:
          Long groupId = exportSelection.getGroupId();
          if (groupPermUtils.userCanExportGroup(exporter, groupManager.getGroup(groupId))) {
            futureArchive =
                exportManager.asyncExportGroupToArchive(
                    exportCfg, exporter, groupId, baseUri, standardPostExport);
          } else {
            return badRequest(
                getExportFailureMessage(getText("workspace.export.groupPermissionDenied")));
          }
          break;
      }

      // Depositing to a repository if needed
      if (repositoryConfig.isDepositToRepository()) {
        RepoDepositPreDepositValidation va =
            validatePreDeposit(errorBuffer, repositoryConfig, exporter);
        if (!StringUtils.isBlank(va.getErrorMsg())) {
          return badRequest(va.getErrorMsg());
        }
        if (repositoryConfig.isExportToRaid()) {
          repositoryConfig.setRaidAssociated(exportDialogConfig.getRaidAssociated());
        }
        repositoryConfig.setLinkedPlans(linkedPlans);
        depositHandler.sendArchiveToRepository(
            repositoryConfig, va.getOptionalAppConfig(), va.getApp(), futureArchive);
      }
    } catch (Exception e) {
      handleUnexpectedRollbackException(e);
      return badRequest(getExportFailureMessage(e.getMessage()));
    }

    return ResponseEntity.ok(getText("importExport.pdfArchiving.submission.success"));
  }

  private String getRaidValidationError(AbstractExportDialog exportDialog) {
    return getExportFailureMessage(
        getText(
            "workspace.export.raidAssociationMissing",
            new Object[] {exportDialog.getProjectGroupId()}));
  }

  private boolean validateRaidAndDecorate(
      User user, Group projectGroup, AbstractExportDialog exportDialog) {
    boolean isAllRecordsPartOfTheSameProject = true;

    if (projectGroup.getRaid() == null) {
      return !exportDialog.getRepositoryConfig().isExportToRaid();
    } else { // raid is associated so you can start the process to decorate
      // check if ALL files are on the same project
      for (int i = 0;
          i < exportDialog.getExportSelection().getExportIds().length
              && isAllRecordsPartOfTheSameProject;
          i++) {
        isAllRecordsPartOfTheSameProject =
            groupManager.isRecordPartOfGroup(
                user, exportDialog.getExportSelection().getExportIds()[i], projectGroup.getId());
      }
      if (isAllRecordsPartOfTheSameProject) { // if so then decorate
        exportDialog.setRaidAssociated(new RaidGroupAssociationDTO(projectGroup.getRaid()));
      } else {
        log.warn(
            "The files selected are not part of the projectID \""
                + projectGroup.getId()
                + "\" the the export will not contain any RAiD identifier on manifest and"
                + " ro-crate.json");
      }
      return true;
    }
  }

  private String getMultiDocExportErrorMsg() {
    return getText("workspace:export.format.chooser.wordErrors.multiple");
  }

  private boolean isMultiDocWordExport(Long[] exportIds, ExportToFileConfig exportCfg) {
    return exportIds != null && isWordExport(exportCfg) && exportIds.length > 1;
  }

  private boolean isWordExport(ExportToFileConfig exportCfg) {
    return ExportFormat.WORD.equals(exportCfg.getExportFormat());
  }

  private void updatePageSizePrefs(
      Boolean setPageSizeAsDefault, ExportToFileConfig config, Principal principal) {
    if (setPageSizeAsDefault != null
        && setPageSizeAsDefault
        && Preference.UI_PDF_PAGE_SIZE.isValid(config.getPageSize())) {
      userManager.setPreference(
          Preference.UI_PDF_PAGE_SIZE, config.getPageSize(), principal.getName());
    }
  }

  @GetMapping("/ajax/defaultPDFConfig")
  @ResponseBody
  public AjaxReturnObject<ExportToFileConfig> getPdfConfig() {
    User subject = userManager.getAuthenticatedUserInSession();
    ExportToFileConfig info = configurer.getExportConfigWithDefaultPageSizeForUser(subject);
    return new AjaxReturnObject<ExportToFileConfig>(info, null);
  }

  @GetMapping("/ajax/getOtherExportDialogs")
  public ModelAndView getOtherExportDialogs() {
    return new ModelAndView("export/export_otherDialogs");
  }

  @GetMapping("/report/{id}")
  public String getExportReport(@PathVariable("id") Long notificationId, Model model) {
    User subject = userManager.getAuthenticatedUserInSession();

    Communication communication = commMgr.getIfOwnerOrTarget(notificationId, subject);
    if (!communication.isNotification()) {
      throw new IllegalArgumentException(getText("export.report.errors.notANotificationId"));
    }
    Notification notification = (Notification) communication;
    if (!NotificationType.ARCHIVE_EXPORT_COMPLETED.equals(notification.getNotificationType())) {
      throw new IllegalArgumentException(getText("export.report.errors.notAnExportNotificationId"));
    }

    model.addAttribute("notification", notification);
    model.addAttribute("notificationData", notification.getNotificationDataObject());
    model.addAttribute("notificationDataJson", notification.getNotificationData());

    return "import/archiveExportReport";
  }

  /*
   * ==============
   *  for testing
   * ==============
   */

  protected void setUserAppConfigMgr(UserAppConfigManager userAppConfigMgr) {
    this.userAppConfigMgr = userAppConfigMgr;
  }

  protected void setDiskSpaceChecker(DiskSpaceChecker diskSpaceChecker) {
    this.diskSpaceChecker = diskSpaceChecker;
  }
}
