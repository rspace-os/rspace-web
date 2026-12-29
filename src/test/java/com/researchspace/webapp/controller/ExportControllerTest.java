package com.researchspace.webapp.controller;

import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.session.SessionAttributeUtils.LATEST_IMPORT_REPORT;
import static com.researchspace.testutils.SystemPropertyTestFactory.createAnyAppWithConfigElements;
import static org.apache.commons.lang3.RandomStringUtils.randomAlphabetic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.archive.ArchivalImportConfig;
import com.researchspace.archive.ArchiveResult;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.core.util.ResponseUtil;
import com.researchspace.core.util.SecureStringUtils;
import com.researchspace.core.util.UnsupportedFileExtensionException;
import com.researchspace.core.util.progress.ProgressMonitor;
import com.researchspace.export.pdf.ExportToFileConfig;
import com.researchspace.model.Group;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.apps.App;
import com.researchspace.model.apps.UserAppConfig;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.dtos.ExportSelection.ExportType;
import com.researchspace.model.dtos.NfsExportConfig;
import com.researchspace.model.dtos.RaidGroupAssociationDTO;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO.ArchiveDialogConfig;
import com.researchspace.model.dtos.export.ExportDialogConfigDTO;
import com.researchspace.model.permissions.IGroupPermissionUtils;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.repository.PlanReference;
import com.researchspace.model.repository.RepoDepositConfig;
import com.researchspace.model.repository.RepositoryTestFactory;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.DiskSpaceChecker;
import com.researchspace.service.GroupManager;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RepositoryDepositHandler;
import com.researchspace.service.UserAppConfigManager;
import com.researchspace.service.UserManager;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.IExportUtils;
import com.researchspace.service.archive.ImportArchiveReport;
import com.researchspace.service.archive.ImportArchiveReportSummary;
import com.researchspace.service.archive.ImportStrategy;
import com.researchspace.service.archive.PostArchiveCompletion;
import com.researchspace.service.dmp.PlanReferenceResolver;
import com.researchspace.service.impl.OntologyDocManager;
import com.researchspace.testutils.TestFactory;
import com.researchspace.webapp.controller.ExportController.ServerPath;
import com.researchspace.webapp.integrations.raid.RaIDReferenceDTO;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.validation.BindingResult;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.springframework.web.util.WebUtils;

@ExtendWith(MockitoExtension.class)
public class ExportControllerTest {

  private static final String WORD = "WORD";

  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());

  private final String submissionSuccess =
      messages.getMessage("importExport.pdfArchiving.submission.success");

  private final String wordMultiDocFailure =
      exportFailureMsg(messages.getMessage("workspace:export.format.chooser.wordErrors.multiple"));

  private final String tooManyFailure =
      exportFailureMsg(
          messages.getMessage(
              "errors.valueCount.tooMany", new Object[] {ExportController.maxIdsToProcess}));

  private String exportFailureMsg(String detail) {
    return messages.getMessage(
        "workspace.export.failureMessage",
        new Object[] {messages.getMessage("common:actions.export"), detail});
  }

  @TempDir public File folder;

  @Mock private UserManager mockUserMgr;
  @Mock private ImportStrategy importStrategyMock;
  @Mock private Principal principal;
  @Mock private ExportImport exImportMgr;
  @Mock private IExportUtils pdfUtils;

  @Mock private IPropertyHolder properties;
  @Mock private UserAppConfigManager appCfgMgr;
  @Mock private BindingResult errors;
  @Mock private BindingResult bindingResult;
  @Mock private RepositoryDepositHandler depositHandler;
  @Mock private GroupManager groupManager;
  @Mock private DiskSpaceChecker diskSpaceChecker;
  @Mock private OntologyDocManager ontologyDocManager;
  @Mock IGroupPermissionUtils grpPermUtils;
  @Mock IPermissionUtils permissionUtils;
  @Mock private PlanReferenceResolver planReferenceResolver;

  @InjectMocks private ExportController exportController;

  private HttpSession session;
  private MockHttpServletRequest request;
  private MockHttpServletResponse response;

  private User user;
  private MultipartFile oKfile;
  private RedirectAttributes redirectAttributesMap;
  private byte[] any_bytes;

  @BeforeEach
  public void setUp() throws Exception {
    session = new MockHttpSession();
    request = new MockHttpServletRequest();
    response = new MockHttpServletResponse();
    exportController.setMessageSource(messages);
    exportController.setResponseUtil(new ResponseUtil());

    user = TestFactory.createAnyUser("user1a");
  }

  private static ExportSelection createExportSelection(Long[] ids, String[] names, String[] types) {
    ExportSelection exportSelection = new ExportSelection();
    exportSelection.setType(ExportSelection.ExportType.SELECTION);
    exportSelection.setExportIds(ids);
    exportSelection.setExportNames(names);
    exportSelection.setExportTypes(types);
    return exportSelection;
  }

  private static RepoDepositConfig createRepoDepositConfig(boolean depositToRepository) {
    RepoDepositConfig repositoryConfig = new RepoDepositConfig();
    repositoryConfig.setMeta(RepositoryTestFactory.createAValidRepoDepositMeta());
    repositoryConfig.setAppName(App.APP_DATAVERSE);
    repositoryConfig.setDepositToRepository(depositToRepository);
    repositoryConfig.setRepoCfg(1L);
    return repositoryConfig;
  }

  private static ArchiveDialogConfig createArchiveDialogConfig(String archiveType) {
    ArchiveDialogConfig archiveDialogConfig = new ArchiveDialogConfig();
    archiveDialogConfig.setArchiveType(archiveType);
    archiveDialogConfig.setDescription("sample description");
    archiveDialogConfig.setMaxLinkLevel(3);
    archiveDialogConfig.setAllVersions(false);
    return archiveDialogConfig;
  }

  private static NfsExportConfig createNfsDialogConfig() {
    return new NfsExportConfig();
  }

  public static ExportArchiveDialogConfigDTO createExportArchiveConfig(
      Long[] ids, String[] names, String[] types, boolean depositToRepository) {
    ExportArchiveDialogConfigDTO exportArchiveConfig = new ExportArchiveDialogConfigDTO();
    exportArchiveConfig.setExportSelection(createExportSelection(ids, names, types));
    exportArchiveConfig.setExportConfig(createArchiveDialogConfig("html"));
    exportArchiveConfig.setNfsConfig(createNfsDialogConfig());
    exportArchiveConfig.setRepositoryConfig(createRepoDepositConfig(depositToRepository));
    return exportArchiveConfig;
  }

  public static ExportDialogConfigDTO createExportConfig(
      Long[] ids, String[] names, String[] types, ExportToFileConfig exportToFileConfig) {
    ExportDialogConfigDTO exportConfig = new ExportDialogConfigDTO();
    exportConfig.setExportSelection(createExportSelection(ids, names, types));
    exportConfig.setExportConfig(exportToFileConfig);
    exportConfig.setRepositoryConfig(createRepoDepositConfig(false));
    return exportConfig;
  }

  public static ExportDialogConfigDTO createExportConfigForUser(String username) {
    ExportSelection exportSelection = new ExportSelection();
    exportSelection.setType(ExportSelection.ExportType.USER);
    exportSelection.setUsername(username);

    ExportDialogConfigDTO exportConfig = new ExportDialogConfigDTO();
    exportConfig.setExportSelection(exportSelection);
    exportConfig.setExportConfig(new ExportToFileConfig());
    exportConfig.setRepositoryConfig(createRepoDepositConfig(false));

    return exportConfig;
  }

  public static ExportArchiveDialogConfigDTO createExportArchiveConfigForUser(String username) {
    ExportSelection exportSelection = new ExportSelection();
    exportSelection.setType(ExportSelection.ExportType.USER);
    exportSelection.setUsername(username);

    ExportArchiveDialogConfigDTO exportConfig = new ExportArchiveDialogConfigDTO();
    exportConfig.setExportSelection(exportSelection);
    exportConfig.setExportConfig(createArchiveDialogConfig("html"));
    exportConfig.setNfsConfig(createNfsDialogConfig());
    exportConfig.setRepositoryConfig(createRepoDepositConfig(false));

    return exportConfig;
  }

  public static ExportArchiveDialogConfigDTO
      createExportRaidAndElnArchiveConfigSelectionForProjectGroup(
          Long groupId,
          String rspaceProjectName,
          String username,
          Long id,
          String name,
          String type) {
    return createExportRaidAndElnArchiveConfigSelectionForProjectGroup(
        groupId,
        rspaceProjectName,
        username,
        new Long[] {id},
        new String[] {name},
        new String[] {type});
  }

  public static ExportArchiveDialogConfigDTO
      createExportRaidAndElnArchiveConfigSelectionForProjectGroup(
          Long groupId,
          String rspaceProjectName,
          String username,
          Long[] ids,
          String[] names,
          String[] types) {
    ExportSelection exportSelection = new ExportSelection();
    exportSelection.setType(ExportType.SELECTION);
    exportSelection.setUsername(username);
    exportSelection.setExportIds(ids);
    exportSelection.setExportNames(names);
    exportSelection.setExportTypes(types);

    ExportArchiveDialogConfigDTO exportConfig = new ExportArchiveDialogConfigDTO();
    exportConfig.setExportSelection(exportSelection);
    exportConfig.setExportConfig(createArchiveDialogConfig("eln"));
    exportConfig.setNfsConfig(createNfsDialogConfig());
    exportConfig.setRaidAssociated(
        new RaidGroupAssociationDTO(
            groupId,
            rspaceProjectName,
            new RaIDReferenceDTO("DEMO", "https://raid.org/10.12345/FGH896")));
    exportConfig.setProjectGroupId(groupId);
    RepoDepositConfig depositConfig = createRepoDepositConfig(false);
    depositConfig.setExportToRaid(false);

    exportConfig.setRepositoryConfig(depositConfig);
    return exportConfig;
  }

  private static ExportDialogConfigDTO createExportConfigForGroup() {
    ExportSelection exportSelection = new ExportSelection();
    exportSelection.setType(ExportSelection.ExportType.GROUP);
    exportSelection.setGroupId(1L);

    ExportDialogConfigDTO exportConfig = new ExportDialogConfigDTO();
    exportConfig.setExportSelection(exportSelection);
    exportConfig.setExportConfig(new ExportToFileConfig());
    exportConfig.setRepositoryConfig(createRepoDepositConfig(false));

    return exportConfig;
  }

  private void setUpImportSuccessFile() throws Exception {
    setUpImportSuccessFile(new ImportArchiveReport());
  }

  private void setUpImportSuccessFile(ImportArchiveReport report) throws Exception {
    any_bytes = new byte[] {0, 1, 2};
    oKfile = createOKMultipartFile(any_bytes);
    redirectAttributesMap = new RedirectAttributesModelMap();
    when(principal.getName()).thenReturn("user1a");
    when(exImportMgr.importArchive(
            Mockito.eq(oKfile),
            Mockito.eq("user1a"),
            Mockito.any(ArchivalImportConfig.class),
            Mockito.any(ProgressMonitor.class),
            Mockito.any(ImportStrategy.class)))
        .thenReturn(report);
  }

  @Test
  public void testSuccessImportDoesFormUpdateUponontologyDocuments() throws Exception {
    setUpImportSuccessFile();
    // first test a successful import has no error messages and redirects to correct page
    assertEquals(
        "redirect:/import/archiveImportReport",
        exportController.importArchive(oKfile, session, redirectAttributesMap, principal),
        "Success redirect not sent");
    verify(ontologyDocManager).updateImportedOntologiesWithCorrectForm("user1a");
    assertInstanceOf(ImportArchiveReportSummary.class, session.getAttribute(LATEST_IMPORT_REPORT));
  }

  @Test
  public void summaryFailureStillShowsReport() throws Exception {
    ImportArchiveReport report = Mockito.spy(new ImportArchiveReport());
    doThrow(new IllegalStateException("lazy load failed")).when(report).toSummary();
    setUpImportSuccessFile(report);

    assertEquals(
        "redirect:/import/archiveImportReport",
        exportController.importArchive(oKfile, session, redirectAttributesMap, principal));
    ImportArchiveReportSummary stored =
        assertInstanceOf(
            ImportArchiveReportSummary.class, session.getAttribute(LATEST_IMPORT_REPORT));
    assertTrue(stored.getRecordInfo().isEmpty());
  }

  @Test
  public void legacyReportConvertedOnRead() {
    ImportArchiveReport legacy = new ImportArchiveReport();
    legacy.getErrorList().addErrorMsg("legacy error");
    session.setAttribute(LATEST_IMPORT_REPORT, legacy);

    ImportArchiveReportSummary returned = exportController.getLatestImportReport(session);

    assertEquals(List.of("legacy error"), returned.getErrorList().getErrorMessages());
    assertSame(returned, session.getAttribute(LATEST_IMPORT_REPORT));
  }

  @Test
  public void importDuringLegacyConversionWins() throws Exception {
    LockRecordingSession lockSession = new LockRecordingSession();
    ImportArchiveReport legacy = Mockito.spy(new ImportArchiveReport());
    lockSession.setAttribute(LATEST_IMPORT_REPORT, legacy);
    lockSession.writesHoldingMutex.clear();
    ImportArchiveReport newer = new ImportArchiveReport();
    newer.getInfoList().addErrorMsg("newer import");
    setUpImportSuccessFile(newer);
    // another tab's import completes while this read is converting the legacy report
    doAnswer(
            invocation -> {
              exportController.importArchive(oKfile, lockSession, redirectAttributesMap, principal);
              return invocation.callRealMethod();
            })
        .when(legacy)
        .toSummary();

    exportController.getLatestImportReport(lockSession);

    ImportArchiveReportSummary stored =
        assertInstanceOf(
            ImportArchiveReportSummary.class, lockSession.getAttribute(LATEST_IMPORT_REPORT));
    assertEquals(List.of("newer import"), stored.getInfoList().getErrorMessages());
    assertEquals(List.of(true), lockSession.writesHoldingMutex);
  }

  /** Records, for each write of the import report, whether the writer held the session mutex. */
  private static final class LockRecordingSession extends MockHttpSession {
    private final List<Boolean> writesHoldingMutex = new ArrayList<>();

    @Override
    public void setAttribute(String name, Object value) {
      if (LATEST_IMPORT_REPORT.equals(name)) {
        writesHoldingMutex.add(Thread.holdsLock(WebUtils.getSessionMutex(this)));
      }
      super.setAttribute(name, value);
    }
  }

  @Test
  public void testErrorHandlingOfImport() throws Exception {
    setUpImportSuccessFile();
    // first test a successful import has no error messages and redirects to correct page
    assertEquals(
        "redirect:/import/archiveImportReport",
        exportController.importArchive(oKfile, session, redirectAttributesMap, principal),
        "Success redirect not sent");
    assertThat(redirectAttributesMap.getFlashAttributes().keySet())
        .doesNotContain(ExportController.IMPORT_FORM_ERROR_ATTR_NAME);
    // now test error scenarios: empty file rejected
    MultipartFile EMPTYfile =
        new MockMultipartFile("archive.zip", "archive.zip", "zip", new byte[] {});
    exportController.importArchive(EMPTYfile, session, redirectAttributesMap, principal);
    assertThat(redirectAttributesMap.getFlashAttributes().keySet())
        .contains(ExportController.IMPORT_FORM_ERROR_ATTR_NAME);
    redirectAttributesMap.getFlashAttributes().clear();
    // non-zip file rejected
    MultipartFile NON_ZIPfile = new MockMultipartFile("image.png", "image.png", "png", any_bytes);
    exportController.importArchive(NON_ZIPfile, session, redirectAttributesMap, principal);
    assertThat(redirectAttributesMap.getFlashAttributes().keySet())
        .contains(ExportController.IMPORT_FORM_ERROR_ATTR_NAME);
    redirectAttributesMap.getFlashAttributes().clear();
  }

  private MultipartFile createOKMultipartFile(byte[] ANY_BYTES) {
    return new MockMultipartFile("archive.zip", "archive.zip", "zip", ANY_BYTES);
  }

  @Test
  public void handleArchiveException() throws Exception {
    byte[] ANY_BYTES = new byte[] {0, 1, 2};
    MultipartFile OKfile = createOKMultipartFile(ANY_BYTES);
    RedirectAttributes ra = new RedirectAttributesModelMap();
    // handle exception in import code
    when(principal.getName()).thenReturn("user1a");
    when(exImportMgr.importArchive(
            Mockito.eq(OKfile),
            Mockito.eq("user1a"),
            Mockito.any(ArchivalImportConfig.class),
            Mockito.any(ProgressMonitor.class),
            Mockito.any(ImportStrategy.class)))
        .thenThrow(new RuntimeException());
    exportController.importArchive(OKfile, session, ra, principal);
    assertThat(ra.getFlashAttributes().keySet())
        .contains(ExportController.IMPORT_FORM_ERROR_ATTR_NAME);
    ra.getFlashAttributes().clear();
  }

  @Test
  public void handleRejectedUploadFilenameShowsLocalizedBadFormatMessage() throws Exception {
    byte[] ANY_BYTES = new byte[] {0, 1, 2};
    MultipartFile OKfile = createOKMultipartFile(ANY_BYTES);
    RedirectAttributes ra = new RedirectAttributesModelMap();
    when(principal.getName()).thenReturn("user1a");
    when(exImportMgr.importArchive(
            Mockito.eq(OKfile),
            Mockito.eq("user1a"),
            Mockito.any(ArchivalImportConfig.class),
            Mockito.any(ProgressMonitor.class),
            Mockito.any(ImportStrategy.class)))
        .thenThrow(
            new UnsupportedFileExtensionException("Unsupported file extension for upload: <none>"));
    exportController.importArchive(OKfile, session, ra, principal);
    assertEquals(
        messages.getMessage("importExport.import.badFormat.unsupportedFileType"),
        ra.getFlashAttributes().get(ExportController.IMPORT_FORM_ERROR_ATTR_NAME));
    ra.getFlashAttributes().clear();
  }

  @Test
  public void handleUnrelatedIllegalArgumentExceptionShowsGenericFailureMessage() throws Exception {
    byte[] ANY_BYTES = new byte[] {0, 1, 2};
    MultipartFile OKfile = createOKMultipartFile(ANY_BYTES);
    RedirectAttributes ra = new RedirectAttributesModelMap();
    when(principal.getName()).thenReturn("user1a");
    when(exImportMgr.importArchive(
            Mockito.eq(OKfile),
            Mockito.eq("user1a"),
            Mockito.any(ArchivalImportConfig.class),
            Mockito.any(ProgressMonitor.class),
            Mockito.any(ImportStrategy.class)))
        .thenThrow(new IllegalArgumentException("some pipeline validation failure"));
    exportController.importArchive(OKfile, session, ra, principal);
    assertEquals(
        "There was an error importing the archive: some pipeline validation failure",
        ra.getFlashAttributes().get(ExportController.IMPORT_FORM_ERROR_ATTR_NAME));
    ra.getFlashAttributes().clear();
  }

  @Test
  public void exportArchiveSelectionValidation() throws Exception {
    stubArchiveProcessCanStart();
    Long[] tooMany = ids(ExportController.maxIdsToProcess + 1);
    String[] tooManyTypes = types(ExportController.maxIdsToProcess + 1);
    String[] tooManyNames = names(ExportController.maxIdsToProcess + 1);
    ExportArchiveDialogConfigDTO tooManyConfig =
        createExportArchiveConfig(tooMany, tooManyNames, tooManyTypes, false);

    when(diskSpaceChecker.canStartArchiveProcess()).thenReturn(false);

    ResponseEntity<String> msgTooMany =
        exportController.exportArchive(tooManyConfig, errors, request, principal);
    assertEquals(HttpStatus.BAD_REQUEST, msgTooMany.getStatusCode());
    assertEquals(tooManyFailure, msgTooMany.getBody());

    ExportArchiveDialogConfigDTO okConfig =
        createExportArchiveConfig(ids(1), types(1), names(1), false);
    ResponseEntity<String> msgDiskSpace =
        exportController.exportArchive(okConfig, errors, request, principal);
    assertEquals(HttpStatus.BAD_REQUEST, msgDiskSpace.getStatusCode());
    assertEquals(messages.getMessage("workspace.export.noDiskSpace"), msgDiskSpace.getBody());
  }

  @Test
  public void exportSelectionValidation() {
    Long[] tooMany = ids(ExportController.maxIdsToProcess + 1);
    String[] tooManyTypes = types(ExportController.maxIdsToProcess + 1);
    String[] tooManyNames = names(ExportController.maxIdsToProcess + 1);
    ResponseEntity<String> msg =
        exportController.export(
            createExportConfig(tooMany, tooManyNames, tooManyTypes, new ExportToFileConfig()),
            errors,
            principal);
    assertEquals(HttpStatus.BAD_REQUEST, msg.getStatusCode());
    assertEquals(tooManyFailure, msg.getBody());
  }

  @Test
  public void exportSelectionThrowsUOEIfMultiWordExport() {
    Long[] multi = ids(2);
    String[] multiTypes = types(2);
    String[] multiNames = names(2);
    ExportToFileConfig cfg = new ExportToFileConfig();
    cfg.setExportFormat(WORD);
    ResponseEntity<String> msg =
        exportController.export(
            createExportConfig(multi, multiNames, multiTypes, cfg), errors, principal);
    assertEquals(HttpStatus.BAD_REQUEST, msg.getStatusCode());
    assertEquals(wordMultiDocFailure, msg.getBody());
  }

  private String[] names(int size) {
    String[] tooManyNames = new String[size];
    Arrays.fill(tooManyNames, "name");
    return tooManyNames;
  }

  private String[] types(int size) {
    String[] tooManyTypes = new String[size];
    Arrays.fill(tooManyTypes, RecordType.NORMAL.name());
    return tooManyTypes;
  }

  private Long[] ids(int size) {
    Long[] tooMany = new Long[size];
    Arrays.fill(tooMany, 1L);
    return tooMany;
  }

  @Test
  public void testExportPdfSelection() throws Exception {
    final Long[] exportIds = new Long[1];
    exportIds[0] = 1L;
    final String[] exportNames = {"Untitled Document"};
    final String[] exportTypes = {"NORMAL"};
    final ExportToFileConfig defaultCfg = new ExportToFileConfig();
    defaultCfg.setExportName("xxx");

    Mockito.when(principal.getName()).thenReturn("user1a");
    Mockito.when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);

    ResponseEntity<String> rst =
        exportController.export(
            createExportConfig(exportIds, exportNames, exportTypes, defaultCfg), errors, principal);
    Mockito.verify(mockUserMgr, Mockito.never())
        .setPreference(Preference.UI_PDF_PAGE_SIZE, defaultCfg.getPageSize(), user.getUsername());
    assertEquals(HttpStatus.OK, rst.getStatusCode());
    assertEquals(submissionSuccess, rst.getBody());

    // setting size default
    defaultCfg.setSetPageSizeAsDefault(true);
    rst =
        exportController.export(
            createExportConfig(exportIds, exportNames, exportTypes, defaultCfg), errors, principal);
    Mockito.verify(mockUserMgr, Mockito.times(1))
        .setPreference(Preference.UI_PDF_PAGE_SIZE, defaultCfg.getPageSize(), user.getUsername());
    assertEquals(HttpStatus.OK, rst.getStatusCode());
    assertEquals(submissionSuccess, rst.getBody());
  }

  @Test
  public void testExportPdfAllUserRecords() throws Exception {
    Mockito.when(principal.getName()).thenReturn("user1a");
    Mockito.when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    Mockito.when(bindingResult.hasErrors()).thenReturn(false);

    ExportDialogConfigDTO exportConfig = createExportConfigForUser(principal.getName());

    ResponseEntity<String> rst = exportController.export(exportConfig, bindingResult, principal);

    Mockito.verify(exImportMgr, Mockito.times(1))
        .asyncExportAllUserRecordsToPdf(user, exportConfig.getExportConfig(), user);
    Mockito.verify(bindingResult, Mockito.times(1)).hasErrors();

    assertTrue(rst != null);
    assertEquals(HttpStatus.OK, rst.getStatusCode());
    assertEquals(submissionSuccess, rst.getBody());

    // word unsupported
    exportConfig.getExportConfig().setExportFormat(WORD);
    rst = exportController.export(exportConfig, bindingResult, principal);
    assertEquals(HttpStatus.BAD_REQUEST, rst.getStatusCode());
    assertEquals(wordMultiDocFailure, rst.getBody());
  }

  @Test
  public void testExportPdfOfOtherUsersRecordsRequiresAdminRole() throws Exception {
    final User other = TestFactory.createAnyUser("other_user");
    final User exporter = TestFactory.createAnyUser("exporter");

    when(principal.getName()).thenReturn("exporter");
    when(mockUserMgr.getUserByUsername("exporter")).thenReturn(exporter);
    when(mockUserMgr.getUserByUsername("other_user")).thenReturn(other);
    when(bindingResult.hasErrors()).thenReturn(false);
    Mockito.doThrow(new AuthorizationException("auth_error"))
        .when(exImportMgr)
        .assertExporterCanExportUsersWork(other, exporter);
    ExportDialogConfigDTO exportConfig = createExportConfigForUser(other.getUsername());

    // check that regular user can't export another's records
    ResponseEntity<String> rst = exportController.export(exportConfig, bindingResult, principal);
    Mockito.verify(exImportMgr, never())
        .asyncExportAllUserRecordsToPdf(other, exportConfig.getExportConfig(), user);
    assertEquals(HttpStatus.BAD_REQUEST, rst.getStatusCode());
    assertEquals(exportFailureMsg("auth_error"), rst.getBody());
  }

  @Test
  public void testExportPdfOfGroupsRecords() throws Exception {
    final ExportDialogConfigDTO exportConfig = createExportConfigForGroup();
    final Group group = new Group();
    group.addMember(user, RoleInGroup.RS_LAB_ADMIN);
    group.setLabAdminViewAll(user, true);

    when(principal.getName()).thenReturn("user1a");
    when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    when(groupManager.getGroup(1L)).thenReturn(group);
    when(grpPermUtils.userCanExportGroup(user, group)).thenReturn(true);

    exportController.export(exportConfig, bindingResult, principal);
    verify(exImportMgr, times(1)).asyncExportGroupToPdf(exportConfig.getExportConfig(), user, 1L);

    exportConfig.getExportConfig().setExportFormat(WORD);
    ResponseEntity<String> rst = exportController.export(exportConfig, bindingResult, principal);
    assertEquals(HttpStatus.BAD_REQUEST, rst.getStatusCode());
    assertEquals(wordMultiDocFailure, rst.getBody());
  }

  @Test
  public void serverPathValidation() throws Exception {

    Validator validator = getValidator();
    ServerPath path = new ServerPath();
    path.setServerFilePath("");
    Set<ConstraintViolation<Object>> violations = validator.validate(path);
    assertThat(violations.size()).isGreaterThan(0);
    path.setServerFilePath("/fff'gggg");
    violations = validator.validate(path);
    assertThat(violations.size()).isGreaterThan(0);

    for (String withControlChar : toList("/a\u0000b/c.zip", "/a/b\nc.zip")) {
      path.setServerFilePath(withControlChar);
      assertThat(validator.validate(path)).isNotEmpty();
    }

    path.setServerFilePath("/fffgggg.png"); // not a zip
    violations = validator.validate(path);
    assertThat(violations.size()).isGreaterThan(0);

    String TOO_LONG_PATH = randomAlphabetic(252);
    path.setServerFilePath("/" + TOO_LONG_PATH + ".zip");
    violations = validator.validate(path);
    assertThat(violations.size()).isGreaterThan(0);
    String Max_PATH = randomAlphabetic(251) + ".zip"; // max path component on linux + 4 for .zip
    for (String validPath : toList("/abc.zip", "/a/b/c.zip", "/" + Max_PATH)) {
      path.setServerFilePath(validPath);
      violations = validator.validate(path);
      assertThat(violations).as("Path " + validPath + " should be valid").isEmpty();
    }
  }

  private Validator getValidator() {
    ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
    Validator validator = factory.getValidator();
    return validator;
  }

  @Test
  public void serverImportRefusedWhenDisabled() {
    when(properties.isImportArchiveFromServerEnabled()).thenReturn(false);
    assertThrows(AuthorizationException.class, () -> importFromServer("/a/b/c.zip"));
    verifyNoInteractions(exImportMgr);
  }

  @Test
  public void serverImportRefusedWithoutUsableFolder() {
    when(properties.isImportArchiveFromServerEnabled()).thenReturn(true);
    String notConfigured =
        messages.getMessage("importExport.import.errors.serverImportNotConfigured");
    for (String folderSetting : toList("", new File(folder, "missing").getAbsolutePath())) {
      when(properties.getImportArchiveFromServerFolder()).thenReturn(folderSetting);
      assertEquals("redirect:/import/archiveImport", importFromServer("/a/b/c.zip"));
      assertEquals(notConfigured, flashedImportError());
    }
    verifyNoInteractions(exImportMgr);
  }

  @Test
  public void serverImportRefusesFileOutsideFolder() throws Exception {
    setUpServerImportFolder();
    Path outside = Files.createFile(folder.toPath().resolve("outside.zip"));
    // a missing file gets the same answer as an existing one, so the endpoint cannot be used to
    // learn which files exist on the server
    Path missingOutside = folder.toPath().resolve("missing.zip");

    for (Path path : toList(outside, missingOutside)) {
      importFromServer(path.toString());
      assertEquals(outsideFolderMsg(path.toString()), flashedImportError());
    }
    verifyNoInteractions(exImportMgr);
  }

  @Test
  public void serverImportRefusesMissingOrUnreadableFileInsideFolder() throws Exception {
    Path importFolder = setUpServerImportFolder();
    File unreadable = Files.createFile(importFolder.resolve("unreadable.zip")).toFile();
    unreadable.setReadable(false);
    assumeFalse(unreadable.canRead(), "running as a user that can read any file");

    for (Path path : toList(importFolder.resolve("missing.zip"), unreadable.toPath())) {
      importFromServer(path.toString());
      assertEquals(
          messages.getMessage(
              "importExport.import.errors.serverFileUnreadable", new Object[] {path.toString()}),
          flashedImportError());
    }
    verifyNoInteractions(exImportMgr);
  }

  @Test
  public void serverImportRefusesLinkInsideFolderToFileOutsideIt() throws Exception {
    Path importFolder = setUpServerImportFolder();
    Path outside = Files.createFile(folder.toPath().resolve("outside.zip"));
    Path link = Files.createSymbolicLink(importFolder.resolve("link.zip"), outside);

    importFromServer(link.toString());
    assertEquals(outsideFolderMsg(link.toString()), flashedImportError());
    verifyNoInteractions(exImportMgr);
  }

  @Test
  public void serverImportImportsResolvedFileInsideFolder() throws Exception {
    // a configured folder reached through a link, so the typed and resolved paths differ on
    // every platform
    Path realFolder = Files.createDirectory(folder.toPath().resolve("real"));
    Path importFolder = setUpServerImportFolderLinkedTo(realFolder);
    Path archive = Files.createFile(realFolder.resolve("archive.zip"));
    when(principal.getName()).thenReturn("user1a");
    when(exImportMgr.importArchive(
            eq(archive.toRealPath().toFile()),
            eq("user1a"),
            any(ArchivalImportConfig.class),
            any(ProgressMonitor.class),
            any(ImportStrategy.class)))
        .thenReturn(new ImportArchiveReport());

    assertEquals(
        "redirect:/import/archiveImportReport",
        importFromServer(importFolder.resolve("archive.zip").toString()));
  }

  @Test
  public void serverImportRefusesPathThatOnlyReachesFolderAfterResolvingLinks() throws Exception {
    Path realFolder = Files.createDirectory(folder.toPath().resolve("real"));
    setUpServerImportFolderLinkedTo(realFolder);
    Path archive = Files.createFile(realFolder.resolve("archive.zip"));

    importFromServer(archive.toString());
    assertEquals(outsideFolderMsg(archive.toString()), flashedImportError());
    verifyNoInteractions(exImportMgr);
  }

  private Path setUpServerImportFolder() throws Exception {
    return configureServerImportFolder(Files.createDirectory(folder.toPath().resolve("imports")));
  }

  private Path setUpServerImportFolderLinkedTo(Path realFolder) throws Exception {
    return configureServerImportFolder(
        Files.createSymbolicLink(folder.toPath().resolve("imports"), realFolder));
  }

  private Path configureServerImportFolder(Path importFolder) {
    when(properties.isImportArchiveFromServerEnabled()).thenReturn(true);
    when(properties.getImportArchiveFromServerFolder()).thenReturn(importFolder.toString());
    return importFolder;
  }

  private String importFromServer(String path) {
    ServerPath serverPath = new ServerPath();
    serverPath.setServerFilePath(path);
    redirectAttributesMap = new RedirectAttributesModelMap();
    return exportController.importArchive(
        serverPath, errors, session, redirectAttributesMap, principal);
  }

  private Object flashedImportError() {
    return redirectAttributesMap
        .getFlashAttributes()
        .get(ExportController.IMPORT_FORM_ERROR_ATTR_NAME);
  }

  private String outsideFolderMsg(String path) {
    return messages.getMessage(
        "importExport.import.errors.serverFileOutsideImportFolder", new Object[] {path});
  }

  @Test
  public void displayPdfArgumentValidation() throws Exception {
    assertThrows(
        IllegalArgumentException.class,
        () -> exportController.displayPdf("", "any", principal, response));

    assertThrows(
        IllegalArgumentException.class,
        () -> exportController.displayPdf("../../passwordfile.txt", "any", principal, response));

    when(principal.getName()).thenReturn("user1a");
    when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    exportController.displayPdf("OkPDF.txt", "any", principal, response);
    verify(pdfUtils, times(1)).display("OkPDF.txt", user, response);
  }

  @Test
  public void depositArchiveValidateTooManyIds() throws Exception {
    // any or all of these causes too many exception if exceeds limit
    Long[] ids = ids(ExportController.maxIdsToProcess + 1);
    String[] types = types(ExportController.maxIdsToProcess);
    String[] names = names(ExportController.maxIdsToProcess);
    when(errors.hasErrors()).thenReturn(false);

    ResponseEntity<String> msg =
        exportController.exportArchive(
            createExportArchiveConfig(ids, names, types, true), errors, request, principal);
    assertEquals(HttpStatus.BAD_REQUEST, msg.getStatusCode());
    assertEquals(tooManyFailure, msg.getBody());

    ids = ids(ExportController.maxIdsToProcess);
    types = types(ExportController.maxIdsToProcess + 1);
    msg =
        exportController.exportArchive(
            createExportArchiveConfig(ids, names, types, true), errors, request, principal);
    assertEquals(HttpStatus.BAD_REQUEST, msg.getStatusCode());
    assertEquals(tooManyFailure, msg.getBody());

    setupArchiveNotMadeExpectation();
  }

  private void setupArchiveNotMadeExpectation() {
    verify(exImportMgr, never())
        .asyncExportSelectionToArchive(
            Mockito.any(ExportSelection.class),
            Mockito.any(ArchiveExportConfig.class),
            Mockito.any(User.class),
            Mockito.any(URI.class),
            Mockito.any(PostArchiveCompletion.class));
  }

  private UserAppConfig setupMockAppCfg(Long appSetId, String appName) {
    UserAppConfig appCfg = createAnyAppWithConfigElements(user, appName);
    when(appCfgMgr.findByAppConfigElementSetId(appSetId))
        .thenReturn(Optional.of(appCfg.getAppConfigElementSets().iterator().next()));
    return appCfg;
  }

  @Test
  public void depositArchiveHappyCase() throws Exception {
    stubArchiveProcessCanStart();
    Long[] ids = ids(5);
    String[] types = types(5);
    String[] names = names(5);
    final Long appSetId = 1L;

    final ArchiveResult res = new ArchiveResult();
    res.setExportFile(new File("path"));

    // wrong app
    UserAppConfig slackCfg = setupMockAppCfg(appSetId, App.APP_SLACK);
    when(appCfgMgr.getByAppName(App.APP_DATAVERSE, user)).thenReturn(slackCfg);
    when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    when(principal.getName()).thenReturn("user1a");
    when(properties.getServerUrl()).thenReturn("http://www.rspace.com");

    ResponseEntity<String> msg =
        exportController.exportArchive(
            createExportArchiveConfig(ids, names, types, true), errors, request, principal);
    Mockito.verify(depositHandler, never()).sendArchiveToRepository(any(), any(), any(), any());
    assertEquals(HttpStatus.BAD_REQUEST, msg.getStatusCode());
    assertEquals(
        exportFailureMsg(
            messages.getMessage(
                "workspace.export.invalidRepositoryApp",
                new Object[] {slackCfg.getApp().getName()})),
        msg.getBody());

    UserAppConfig uac = setupMockAppCfg(appSetId, App.APP_DATAVERSE);
    when(appCfgMgr.getByAppName(uac.getApp().getName(), user)).thenReturn(uac);
    msg =
        exportController.exportArchive(
            createExportArchiveConfig(ids, names, types, true), errors, request, principal);
    Mockito.verify(depositHandler, times(1)).sendArchiveToRepository(any(), any(), any(), any());
    assertEquals(HttpStatus.OK, msg.getStatusCode());
    assertEquals(submissionSuccess, msg.getBody());
  }

  @Test
  public void depositToAnotherUsersRepositoryConfigIsRejected() throws Exception {
    stubArchiveProcessCanStart();
    final Long appSetId = 1L;
    UserAppConfig othersCfg = setupMockAppCfg(appSetId, App.APP_DATAVERSE);
    when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    when(principal.getName()).thenReturn("user1a");
    when(properties.getServerUrl()).thenReturn("http://www.rspace.com");
    doThrow(new AuthorizationException())
        .when(permissionUtils)
        .assertIsPermitted(eq(othersCfg), eq(PermissionType.READ), eq(user), anyString());

    ResponseEntity<String> msg =
        exportController.exportArchive(
            createExportArchiveConfig(ids(5), names(5), types(5), true),
            errors,
            request,
            principal);

    assertEquals(HttpStatus.BAD_REQUEST, msg.getStatusCode());
    verify(depositHandler, never()).sendArchiveToRepository(any(), any(), any(), any());
  }

  @Test
  public void archiveExportHandsTheResolvedPlansToTheArchiveAndDepositSettings() throws Exception {
    stubArchiveProcessCanStart();
    givenExporterCanDepositToDataverse();
    when(properties.getServerUrl()).thenReturn("http://www.rspace.com");
    ExportArchiveDialogConfigDTO config =
        createExportArchiveConfig(ids(1), names(1), types(1), true);
    config.getRepositoryConfig().setSelectedDMPs(List.of(7L));
    List<PlanReference> plans = List.of(planReference());
    when(planReferenceResolver.resolve(user, List.of(7L))).thenReturn(plans);

    ResponseEntity<String> msg = exportController.exportArchive(config, errors, request, principal);

    assertEquals(HttpStatus.OK, msg.getStatusCode());
    ArgumentCaptor<RepoDepositConfig> deposit = ArgumentCaptor.forClass(RepoDepositConfig.class);
    verify(depositHandler).sendArchiveToRepository(deposit.capture(), any(), any(), any());
    assertEquals(plans, deposit.getValue().getLinkedPlans());
    ArgumentCaptor<ArchiveExportConfig> archive =
        ArgumentCaptor.forClass(ArchiveExportConfig.class);
    verify(exImportMgr)
        .asyncExportSelectionToArchive(any(), archive.capture(), eq(user), any(), any());
    assertEquals(plans, archive.getValue().getLinkedPlans());
  }

  @Test
  public void documentDepositHandsTheResolvedPlansToTheDepositSettings() throws Exception {
    givenExporterCanDepositToDataverse();
    ExportDialogConfigDTO config =
        createExportConfig(ids(1), names(1), types(1), new ExportToFileConfig());
    config.getRepositoryConfig().setDepositToRepository(true);
    config.getRepositoryConfig().setSelectedDMPs(List.of(7L));
    List<PlanReference> plans = List.of(planReference());
    when(planReferenceResolver.resolve(user, List.of(7L))).thenReturn(plans);

    ResponseEntity<String> msg = exportController.export(config, errors, principal);

    assertEquals(HttpStatus.OK, msg.getStatusCode());
    ArgumentCaptor<RepoDepositConfig> deposit = ArgumentCaptor.forClass(RepoDepositConfig.class);
    verify(depositHandler).sendDocumentToRepository(deposit.capture(), any(), any(), any());
    assertEquals(plans, deposit.getValue().getLinkedPlans());
  }

  @Test
  public void archiveExportWithEmptyOrMissingRepositorySettingsDoesNotResolvePlans()
      throws Exception {
    stubArchiveProcessCanStart();
    when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    when(principal.getName()).thenReturn("user1a");
    when(properties.getServerUrl()).thenReturn("http://www.rspace.com");
    ExportArchiveDialogConfigDTO empty =
        createExportArchiveConfig(ids(1), names(1), types(1), false);
    empty.setRepositoryConfig(new RepoDepositConfig());
    ExportArchiveDialogConfigDTO missing =
        createExportArchiveConfig(ids(1), names(1), types(1), false);
    missing.setRepositoryConfig(null);

    exportController.exportArchive(empty, errors, request, principal);
    exportController.exportArchive(missing, errors, request, principal);

    verify(exImportMgr, times(2))
        .asyncExportSelectionToArchive(any(), any(), eq(user), any(), any());
    Mockito.verifyNoInteractions(planReferenceResolver);
  }

  private void givenExporterCanDepositToDataverse() {
    UserAppConfig uac = setupMockAppCfg(1L, App.APP_DATAVERSE);
    when(appCfgMgr.getByAppName(App.APP_DATAVERSE, user)).thenReturn(uac);
    when(mockUserMgr.getUserByUsername("user1a")).thenReturn(user);
    when(principal.getName()).thenReturn("user1a");
  }

  private PlanReference planReference() {
    return new PlanReference(
        "Soil plan", DMPSource.DMP_TOOL, "DMPTool", "https://doi.org/10.48321/D1X");
  }

  @Test
  public void checkStringMatchesPDFAndZipRegex() {
    for (int i = 0; i < 1000; i++) {
      String random = SecureStringUtils.getURLSafeSecureRandomString(10);
      String zip = random + ".zip";
      Matcher m = ExportImport.EXPORTED_ARCHIVE_NAME_PATTERN.matcher(zip);
      assertTrue(m.matches(), zip + " doesn't match");
      zip = random + ".eln";
      Matcher m2 = ExportImport.EXPORTED_ARCHIVE_NAME_PATTERN.matcher(zip);
      assertTrue(m2.matches(), zip + " doesn't match");
      zip = random + ".csv";
      Matcher m3 = ExportImport.EXPORTED_ARCHIVE_NAME_PATTERN.matcher(zip);
      assertTrue(m3.matches(), zip + " doesn't match");
      String pdf = "export_" + random + ".pdf";
      Matcher m4 = ExportController.VALID_PDF_FILE_CHARS.matcher(pdf);
      assertTrue(m4.matches(), pdf + " doesn't match");
    }
  }

  private void stubArchiveProcessCanStart() {
    when(diskSpaceChecker.canStartArchiveProcess()).thenReturn(true);
  }
}
