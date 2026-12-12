package com.researchspace.service.impl;

import com.google.common.io.Files;
import com.researchspace.archive.ArchivalFileNotExistException;
import com.researchspace.archive.ArchivalImportConfig;
import com.researchspace.archive.ArchivalMeta;
import com.researchspace.archive.ArchiveManifest;
import com.researchspace.archive.ArchiveResult;
import com.researchspace.archive.ExportRecordList;
import com.researchspace.archive.ExportScope;
import com.researchspace.archive.ImmutableExportRecordList;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.archive.model.IArchiveExportConfig;
import com.researchspace.core.util.ResponseUtil;
import com.researchspace.core.util.SafeTempFiles;
import com.researchspace.core.util.progress.ProgressMonitor;
import com.researchspace.export.pdf.ExportToFileConfig;
import com.researchspace.model.ArchivalCheckSum;
import com.researchspace.model.Group;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.events.ImportCompleted;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.Folder;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.repository.spi.ExternalId;
import com.researchspace.repository.spi.IdentifierScheme;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.FolderManager;
import com.researchspace.service.GroupManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RSMetaDataManager;
import com.researchspace.service.UserExternalIdResolver;
import com.researchspace.service.UserManager;
import com.researchspace.service.archive.ArchiveExportServiceManager;
import com.researchspace.service.archive.ArchiveImporterManager;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.ImportArchiveReport;
import com.researchspace.service.archive.ImportStrategy;
import com.researchspace.service.archive.PdfWordExportManager;
import com.researchspace.service.archive.PostArchiveCompletion;
import com.researchspace.service.archive.StoichiometryImportRevisionFixupManager;
import com.researchspace.service.archive.export.ArchiveExportPlanner;
import com.researchspace.service.archive.export.ArchiveRemover;
import com.researchspace.service.archive.export.ExportEcatDocumentResult;
import com.researchspace.service.archive.export.ExportFailureException;
import com.researchspace.service.archive.export.ExportFileResult;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.Setter;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Top-level service interface for all export, archive and import activities. This is <b>NOT</b>
 * transactional - calls to individual services are currently run in separate transactions, so
 * methods in this class may not be atomic.
 */
public class ExportImportImpl extends AbstractExporter implements ExportImport {

  private static final String SOURCE_URL = "Source URL";
  private static final int BUFFER_SIZE = 16384;

  private Logger log = LoggerFactory.getLogger(ExportImportImpl.class);

  // from rs.properties
  @Value("${rsversion}")
  private String rsversion;

  private @Autowired IPermissionUtils permissions;
  private @Autowired CommunicationManager commMgr;
  private @Autowired RSMetaDataManager metaDataMgr;
  private @Autowired FolderManager folderManager;
  private @Autowired @Lazy GroupManager grpMgr;
  private @Autowired Collection<ArchiveExportServiceManager> archiverServiceManagers;
  private @Autowired ArchiveImporterManager archiveImporter;
  private @Autowired PdfWordExportManager pdfWordExportManager;
  private @Autowired UserExternalIdResolver extIdResolver;

  @Setter(AccessLevel.PACKAGE)
  private @Autowired MessageSourceUtils messageSource;

  private @Autowired IPropertyHolder properties;

  @Setter(AccessLevel.PACKAGE)
  private @Autowired ResponseUtil responseUtil;

  private @Autowired UserManager userManager;
  private @Autowired ArchiveRemover archiveRemover;
  private @Autowired ApplicationEventPublisher publisher;
  private @Autowired ArchiveExportPlanner archivePlanner;
  private @Autowired StoichiometryImportRevisionFixupManager stoichiometryRevisionFixupManager;
  private @Autowired PlatformTransactionManager transactionManager;

  public Future<ExportEcatDocumentResult> asyncExportAllUserRecordsToPdf(
      User toExport, ExportToFileConfig config, User exporter) throws IOException {
    Folder rootRecord = folderManager.getRootFolderForUser(toExport);
    config.setExportScope(ExportScope.USER);
    if (rootRecord == null) {
      throw new IllegalStateException(
          messageSource.getMessage(
              "export.errors.userAccountNotInitialised", new Object[] {toExport.getFullName()}));
    }
    Long[] exportIds = new Long[] {rootRecord.getId()};
    String[] exportTypes = new String[] {RecordType.FOLDER.name()};
    String[] exportNames = new String[] {rootRecord.getName()};
    try {
      ExportEcatDocumentResult pdfExport =
          pdfWordExportManager.doExport(
              toExport, exportIds, exportNames, exportTypes, config, exporter);
      return CompletableFuture.completedFuture(pdfExport);
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(config.getExportName(), exporter, e);
      throw e;
    }
  }

  private void logAndNotifyUserAboutExportFailure(String exportName, User exporter, Exception e) {
    log.error("Unable to export.", e);
    postArchiveExportFailure(exportName, exporter, messageSource.getExceptionChainMessage(e));
  }

  @Override
  public Future<ExportEcatDocumentResult> asyncExportSelectionToPdf(
      Long[] exportIds,
      String[] exportNames,
      String[] exportTypes,
      ExportToFileConfig config,
      User exporter)
      throws IOException {

    try {
      ExportEcatDocumentResult pdfExport =
          pdfWordExportManager.doExport(
              exporter, exportIds, exportNames, exportTypes, config, exporter);
      return CompletableFuture.completedFuture(pdfExport);
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(config.getExportName(), exporter, e);
      throw e;
    }
  }

  @Override
  public Future<ExportFileResult> asyncExportSelectionToPdfForSigning(
      Long[] exportIds,
      String[] exportNames,
      String[] exportTypes,
      ExportToFileConfig config,
      User exporter)
      throws IOException {

    try {
      ExportFileResult pdfExport =
          pdfWordExportManager.doExportForSigning(
              exporter, exportIds, exportNames, exportTypes, config, exporter);
      return CompletableFuture.completedFuture(pdfExport);
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(config.getExportName(), exporter, e);
      throw e;
    }
  }

  @Override
  public ExportEcatDocumentResult syncExportSelectionToPdf(
      Long[] exportIds,
      String[] exportNames,
      String[] exportTypes,
      ExportToFileConfig config,
      User exporter)
      throws IOException {
    return pdfWordExportManager.doExport(
        exporter, exportIds, exportNames, exportTypes, config, exporter);
  }

  private void postArchiveExportFailure(String exportName, User u, String detailMsg) {
    String escapedDetail = StringEscapeUtils.escapeHtml4(detailMsg);
    String msg =
        StringUtils.isBlank(exportName)
            ? messageSource.getMessage(
                "workspace.export.unnamedFailureMessage", new String[] {escapedDetail})
            : messageSource.getMessage(
                "workspace.export.failureMessage",
                new String[] {StringEscapeUtils.escapeHtml4(exportName), escapedDetail});
    // commit on its own: an API export's batch step rolls back its transaction when it fails
    TransactionTemplate notificationTx = new TransactionTemplate(transactionManager);
    notificationTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    notificationTx.executeWithoutResult(
        status ->
            commMgr.systemNotify(NotificationType.PROCESS_COMPLETED, msg, u.getUsername(), true));
  }

  /** Runs asynchronously */
  @Override
  public Future<ArchiveResult> asyncExportSelectionToArchive(
      ExportSelection exportSelection,
      ArchiveExportConfig expCfg,
      User exporter,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter) {
    try {
      preArchiveSelection(expCfg, exporter);
      Supplier<ExportRecordList> exportListSupplier =
          () -> archivePlanner.createExportRecordList(expCfg, exportSelection);
      ArchiveResult result =
          doArchiveSelection(expCfg, exporter, baseURL, postArchiveCompleter, exportListSupplier);
      return CompletableFuture.completedFuture(result);
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(expCfg.getDescription(), exporter, e);
      throw e;
    }
  }

  @Override
  public ExportRecordList getExportRecordList(
      ExportSelection exportSelection, ArchiveExportConfig expCfg) {
    return archivePlanner.createExportRecordList(expCfg, exportSelection);
  }

  @Override
  public List<Long> getExportIDsForTagRetrievalForPDFExportFromRoot(
      User exporter, ExportToFileConfig exportConfig) {
    Folder rootRecord = folderManager.getRootFolderForUser(exporter);
    return getExportIDsForTagRetrievalForPDFExportFromFilesAndFolders(
        List.of(rootRecord.getId()), exportConfig, exporter);
  }

  @Override
  public List<Long> getExportIDsForTagRetrievalForPDFExportFromFilesAndFolders(
      List<Long> ids, ExportToFileConfig exportConfig, User exporter) {
    return pdfWordExportManager.getExportIDsForTagRetrievalFromFilesAndFolders(
        ids, exportConfig, exporter);
  }

  @Override
  public ArchiveResult syncExportSelectionToArchive(
      ArchiveExportConfig expCfg,
      User user,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter,
      Supplier<ExportRecordList> planner) {
    preArchiveSelection(expCfg, user);
    return doArchiveSelection(expCfg, user, baseURL, postArchiveCompleter, planner);
  }

  private void preArchiveSelection(ArchiveExportConfig expCfg, User user) {
    try {
      createTopLevelExportFolder(expCfg);
    } catch (IOException ie) {
      throw new ExportFailureException(
          messageSource.getMessage("export.errors.archiveFolderCreationFailed"), ie);
    }
    expCfg.setExporter(user);
  }

  private ArchiveResult doArchiveSelection(
      ArchiveExportConfig expCfg,
      User user,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter,
      Supplier<ExportRecordList> planner) {
    try {
      ArchiveResult result = doArchive(expCfg, baseURL, planner);
      postArchiveCompletionOperations(postArchiveCompleter, expCfg, user, result);
      return result;
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(expCfg.getDescription(), expCfg.getExporter(), e);
      throw e;
    }
  }

  private void postArchiveCompletionOperations(
      PostArchiveCompletion postArchiveCompleter,
      IArchiveExportConfig expCfg,
      User user,
      ArchiveResult result) {
    try {
      postArchiveCompleter.postArchiveCompletionOperations(expCfg, user, result);
    } catch (Exception e) {
      log.warn("Error during Post Archive Completion Operations: {}", e.getMessage());
      postArchiveExportFailure(expCfg.getDescription(), expCfg.getExporter(), e.getMessage());
    }
  }

  private void getAppDBVersion(ArchiveManifest props) {
    props.addItem(ArchiveManifest.DB_VERSIONKEY, metaDataMgr.getDatabaseVersion().toString());
    props.addItem(ArchiveManifest.RSPACE_APPLICATION_VERSION, rsversion);
  }

  @Override
  public ImportArchiveReport importArchive(
      MultipartFile file,
      String importer,
      ArchivalImportConfig iconfig,
      ProgressMonitor monitor,
      ImportStrategy importStrategy)
      throws Exception {
    String tempDir = Files.createTempDir().getAbsolutePath();
    File oufolder = new File(tempDir);
    File zipFile = multipartToFile(file, oufolder);
    ImportArchiveReport report =
        doImport(zipFile, importer, iconfig, monitor, tempDir, importStrategy);
    publisher.publishEvent(new ImportCompleted(report, importer));
    return report;
  }

  @Override
  public ImportArchiveReport importArchive(
      File zipFile,
      String importer,
      ArchivalImportConfig iconfig,
      ProgressMonitor monitor,
      ImportStrategy importStrategy)
      throws Exception {
    String tempDir = Files.createTempDir().getAbsolutePath();
    ImportArchiveReport report =
        doImport(zipFile, importer, iconfig, monitor, tempDir, importStrategy);
    publisher.publishEvent(new ImportCompleted(report, importer));
    return report;
  }

  private ImportArchiveReport doImport(
      File zipFile,
      String importer,
      ArchivalImportConfig iconfig,
      ProgressMonitor monitor,
      String tempDir,
      ImportStrategy importStrategy) {
    iconfig.setZipPath(tempDir);
    iconfig.setUnzipPath(tempDir);
    log.info("Unzipping archive into {}", tempDir);
    iconfig.setUser(importer);

    ImportArchiveReport report =
        archiveImporter.importArchive(zipFile, iconfig, monitor, importStrategy);
    try {
      User user = userManager.getUserByUsername(importer);
      stoichiometryRevisionFixupManager.fixupStoichiometryRevisions(report, user);
    } catch (Exception e) {
      log.warn(
          "Stoichiometry revision fixup failed after archive import completed for user {}",
          importer,
          e);
    }
    return report;
  }

  private File multipartToFile(MultipartFile multipart, File ouFolder)
      throws IllegalStateException, IOException {
    File tmpFile =
        SafeTempFiles.randomFileIn(ouFolder, multipart.getOriginalFilename(), "zip", "eln");
    multipart.transferTo(tmpFile);
    return tmpFile;
  }

  @Override
  public Future<ArchiveResult> asyncExportUserWorkToArchive(
      ArchiveExportConfig expCfg,
      User toExport,
      URI baseURL,
      User exporter,
      PostArchiveCompletion postArchiveCompleter)
      throws Exception {
    expCfg.setExporter(exporter);
    expCfg.setProgressMonitor(ProgressMonitor.NULL_MONITOR);
    try {
      createTopLevelExportFolder(expCfg);
      ExportSelection userSelection =
          ExportSelection.createUserExportSelection(toExport.getUsername());
      Supplier<ExportRecordList> rcdList =
          () -> archivePlanner.createExportRecordList(expCfg, userSelection);
      ArchiveResult result =
          doSynchUserArchive(expCfg, baseURL, postArchiveCompleter, userSelection, rcdList);
      return CompletableFuture.completedFuture(result);
    } catch (Exception e) {
      String exportName = "user-" + toExport.getUsername();
      logAndNotifyUserAboutExportFailure(exportName, exporter, e);
      throw e;
    }
  }

  @Override
  public ArchiveResult syncExportUserWorkToArchive(
      ArchiveExportConfig expCfg,
      User toExport,
      URI baseURL,
      User exporter,
      PostArchiveCompletion postArchiveCompleter,
      Supplier<ExportRecordList> exportIdSupplier)
      throws Exception {

    createTopLevelExportFolder(expCfg);
    ExportSelection userSelection =
        ExportSelection.createUserExportSelection(toExport.getUsername());
    expCfg.setExporter(exporter);

    return doSynchUserArchive(
        expCfg, baseURL, postArchiveCompleter, userSelection, exportIdSupplier);
  }

  private ArchiveResult doSynchUserArchive(
      IArchiveExportConfig expCfg,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter,
      ExportSelection userSelection,
      Supplier<ExportRecordList> rcdList)
      throws Exception {
    try {
      ArchiveResult result = doArchive(expCfg, baseURL, rcdList);
      postArchiveCompletionOperations(postArchiveCompleter, expCfg, expCfg.getExporter(), result);
      return result;
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(expCfg.getDescription(), expCfg.getExporter(), e);
      throw e;
    }
  }

  private ArchiveResult doArchive(
      final IArchiveExportConfig expCfg,
      URI baseURL,
      Supplier<ExportRecordList> exportListSupplier) {

    ArchiveManifest manif = initializeArchiveManifest(expCfg);
    ImmutableExportRecordList rcdList = exportListSupplier.get();
    configureArchiveMetadata(expCfg, baseURL, manif);
    try {
      ArchiveExportServiceManager mgr = getManager(expCfg);
      return mgr.exportArchive(manif, rcdList, expCfg);
    } catch (Exception ex) {
      throw new ExportFailureException(ex);
    }
  }

  private void configureArchiveMetadata(
      IArchiveExportConfig expCfg, URI baseURL, ArchiveManifest manif) {
    ArchivalMeta am = expCfg.getArchivalMeta();
    am.setSource(baseURL.toString());
    manif.addItem(SOURCE_URL, baseURL.toString());
  }

  private ArchiveExportServiceManager getArchiveManager() {
    return archiverServiceManagers.iterator().next();
  }

  private ArchiveExportServiceManager getManager(IArchiveExportConfig expCfg) {
    for (ArchiveExportServiceManager mgr : archiverServiceManagers) {
      if (mgr.isArchiveType(expCfg.getArchiveType())) {
        return mgr;
      }
    }
    return null;
  }

  private ArchiveManifest initializeArchiveManifest(IArchiveExportConfig exportConfig) {
    User userExporter = exportConfig.getExporter();
    ArchiveManifest manifest = new ArchiveManifest();
    manifest.addItem(ArchiveManifest.SOURCE, ArchiveManifest.RSPACE_SOURCE);
    manifest.addItem("Exported by", userExporter.getFullName());
    // RSPAC-1023
    Optional<ExternalId> extId =
        extIdResolver.getExternalIdForUser(userExporter, IdentifierScheme.ORCID);
    if (extId.isPresent()) {
      manifest.addItem("OrcidID", extId.get().getIdentifier());
    }
    if (exportConfig.hasRaidAssociation()) {
      manifest.addItem(
          "ProjectID", exportConfig.getRaidGroupAssociated().getRaid().getRaidIdentifier());
    }
    manifest.addLinkedPlans(exportConfig.getLinkedPlans());
    getAppDBVersion(manifest);
    return manifest;
  }

  @Override
  public Future<ExportEcatDocumentResult> asyncExportGroupToPdf(
      ExportToFileConfig expCfg, User exporter, Long groupId) throws IOException {

    expCfg.setExportScope(ExportScope.GROUP);
    Group grp = grpMgr.getGroup(groupId);

    archivePlanner.checkGroupExportPermissions(exporter, grp);
    List<Long> ids = new ArrayList<>();
    List<String> types = new ArrayList<>();
    List<String> names = new ArrayList<>();
    archivePlanner.getGroupMembersRootFolderIds(grp, exporter, ids, types, names);

    try {
      ExportEcatDocumentResult ecatdoc =
          pdfWordExportManager.doExport(
              exporter,
              ids.toArray(new Long[0]),
              names.toArray(new String[0]),
              types.toArray(new String[0]),
              expCfg,
              exporter);
      return CompletableFuture.completedFuture(ecatdoc);
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(expCfg.getExportName(), exporter, e);
      throw e;
    }
  }

  @Override
  public Future<ArchiveResult> asyncExportGroupToArchive(
      ArchiveExportConfig expCfg,
      User exporter,
      Long groupId,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter)
      throws Exception {
    try {
      createTopLevelExportFolder(expCfg);
    } catch (Exception e) {
      logAndNotifyUserAboutExportFailure(expCfg.getDescription(), exporter, e);
      throw e;
    }
    ExportSelection exportSelection = configureGroupExportCfg(expCfg, exporter, groupId);
    ArchiveResult result =
        doGroupArchive(
            expCfg,
            exporter,
            baseURL,
            postArchiveCompleter,
            () -> archivePlanner.createExportRecordList(expCfg, exportSelection));
    return CompletableFuture.completedFuture(result);
  }

  @Override
  public ArchiveResult syncExportGroupToArchive(
      ArchiveExportConfig expCfg,
      User exporter,
      Long groupId,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter,
      Supplier<ExportRecordList> exportIdSupplier)
      throws Exception {

    createTopLevelExportFolder(expCfg);
    configureGroupExportCfg(expCfg, exporter, groupId);
    return doGroupArchive(expCfg, exporter, baseURL, postArchiveCompleter, exportIdSupplier);
  }

  private ArchiveResult doGroupArchive(
      ArchiveExportConfig expCfg,
      User exporter,
      URI baseURL,
      PostArchiveCompletion postArchiveCompleter,
      Supplier<ExportRecordList> exportIdSupplier) {

    try {
      ArchiveResult result = doArchive(expCfg, baseURL, exportIdSupplier);
      postArchiveCompletionOperations(postArchiveCompleter, expCfg, exporter, result);
      return result;

    } catch (ExportFailureException e) {
      logAndNotifyUserAboutExportFailure(expCfg.getDescription(), expCfg.getExporter(), e);
      throw e;
    }
  }

  private ExportSelection configureGroupExportCfg(
      ArchiveExportConfig expCfg, User exporter, Long groupId) {
    ExportSelection exportSelection = ExportSelection.createGroupExportSelection(groupId);
    Group grp = grpMgr.getGroup(exportSelection.getGroupId());
    expCfg.setUserOrGroupId(grp.getOid());
    expCfg.setExporter(exporter);
    return exportSelection;
  }

  private void createTopLevelExportFolder(ArchiveExportConfig expCfg) throws IOException {
    if (expCfg.getTopLevelExportFolder() == null) {
      File createdDir = exportUtils.createFolder(properties.getExportFolderLocation());
      expCfg.setTopLevelExportFolder(createdDir);
    }
  }

  @Override
  public void removeOldArchives() {
    archiveRemover.removeOldArchives(getArchiveManager());
  }

  @Override
  public List<ArchivalCheckSum> getCurrentArchiveMeta() {
    return getArchiveManager().getCurrentArchiveMetadatas();
  }

  @Override
  public void streamArchiveDownload(String zipname, HttpServletResponse response) {
    String fnm = zipname;
    if (!EXPORTED_ARCHIVE_NAME_PATTERN.matcher(fnm).matches()) {
      throw new IllegalArgumentException(
          messageSource.getMessage(
              "errors.invalidStringFormat",
              new String[] {zipname, "zipname", EXPORTED_ARCHIVE_NAME_PATTERN.toString()}));
    }
    if ((fnm.indexOf("zip") <= 0) && (fnm.indexOf(".csv") <= 0) && (fnm.indexOf(".eln") <= 0)) {
      fnm += ".zip"; // sometimes zip out.
    }
    File folder = new File(properties.getExportFolderLocation());
    File file = new File(folder, fnm);

    try (FileInputStream in = new FileInputStream(file)) {
      log.info("Streaming export file {} of size {}", file.getAbsolutePath(), file.length());
      response.setContentType(MediaType.APPLICATION_OCTET_STREAM.toString());
      // RSPAC-1
      response.setHeader("Content-Length", String.valueOf(file.length()));
      responseUtil.setContentDisposition(response, file.getName());

      OutputStream outStream = response.getOutputStream();
      byte[] buffer = new byte[BUFFER_SIZE];
      int bytesRead = -1;

      while ((bytesRead = in.read(buffer)) != -1) {
        outStream.write(buffer, 0, bytesRead);
      }
    } catch (FileNotFoundException e) {
      log.warn("Export download failure: {}", e.getMessage());
      String msg = messageSource.getMessage("importExport.download.errors.missingFile");
      throw new ArchivalFileNotExistException(msg);
    } catch (Exception e) {
      log.warn("Export download failure: {}", e.getMessage());
      String msg = messageSource.getMessage("importExport.download.errors.failed");
      throw new ExportFailureException(msg, e);
    }
  }

  @Override
  public void assertExporterCanExportUsersWork(User userToExport, User exporter) {
    // shortcut if is sysadmin
    if (exporter.hasRole(Role.SYSTEM_ROLE)) {
      return;
    }
    if (exporter.hasRole(Role.ADMIN_ROLE)
        && userManager.isUserInAdminsCommunity(exporter, userToExport.getUsername())) {
      return;
    }
    try {
      // Get root record throws AuthorizationException, in case, exporter is not authorized to
      // access it
      Folder userToExportRootFolder = folderManager.getRootRecordForUser(exporter, userToExport);

      // Let's check READ permission explicitly
      if (!permissions.isPermitted(userToExportRootFolder, PermissionType.READ, exporter)) {
        throw new AuthorizationException();
      }
    } catch (AuthorizationException e) {
      String msg =
          messageSource.getMessage(
              "errors.authorization.failure.exportRecordsOfUser",
              new Object[] {exporter.getUsername(), userToExport.getUsername()});
      throw new AuthorizationException(msg);
    }
  }
}
