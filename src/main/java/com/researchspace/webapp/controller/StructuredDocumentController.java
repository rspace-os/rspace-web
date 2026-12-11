package com.researchspace.webapp.controller;

import static com.researchspace.model.record.StructuredDocument.MAX_TAG_LENGTH;
import static com.researchspace.model.utils.Utils.convertToLongOrNull;
import static com.researchspace.service.impl.DocumentTagManagerImpl.RSPACTAGS_FORSL__;
import static com.researchspace.service.impl.DocumentTagManagerImpl.allGroupsAllowBioOntologies;
import static com.researchspace.service.impl.DocumentTagManagerImpl.anyGroupEnforcesOntologies;
import static com.researchspace.session.SessionAttributeUtils.BATCH_WORDIMPORT_PROGRESS;
import static org.apache.commons.io.FilenameUtils.getExtension;
import static org.apache.commons.lang3.StringUtils.isBlank;

import com.researchspace.core.util.progress.ProgressMonitor;
import com.researchspace.core.util.progress.ProgressMonitorImpl;
import com.researchspace.document.importer.ExternalFileImporter;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.EcatComment;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.EditStatus;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.Signature;
import com.researchspace.model.SignatureInfo;
import com.researchspace.model.User;
import com.researchspace.model.Witness;
import com.researchspace.model.audit.AuditedRecord;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.DuplicateAuditEvent;
import com.researchspace.model.audittrail.GenericEvent;
import com.researchspace.model.audittrail.RenameAuditEvent;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.dto.UserPublicInfo;
import com.researchspace.model.dtos.WorkspaceListingConfig;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Breadcrumb;
import com.researchspace.model.record.EditInfo;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.CompositeRecordOperationResult;
import com.researchspace.model.views.FolderRecordPair;
import com.researchspace.model.views.MessagedServiceOperationResult;
import com.researchspace.model.views.RecordCopyResult;
import com.researchspace.model.views.SigningResult;
import com.researchspace.service.AuditManager;
import com.researchspace.service.DocumentAlreadyEditedException;
import com.researchspace.service.DocumentHTMLPreviewHandler;
import com.researchspace.service.DocumentTagManager;
import com.researchspace.service.EcatCommentManager;
import com.researchspace.service.FieldManager;
import com.researchspace.service.IntegrationsHandler;
import com.researchspace.service.MediaManager;
import com.researchspace.service.ReauthenticationResult;
import com.researchspace.service.RecordDeletionManager;
import com.researchspace.service.RecordSigningManager;
import com.researchspace.service.SharingHandler;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.impl.DocumentTagManagerImpl;
import com.researchspace.service.impl.RecordEditorTracker;
import com.researchspace.session.SessionAttributeUtils;
import com.researchspace.session.UserSessionTracker;
import com.researchspace.webapp.filter.SessionProblem;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;

/** Main controller for loading, displaying and handling edits for StructuredDocuments */
@Controller
@BrowserCacheAdvice(cacheTime = BrowserCacheAdvice.NEVER)
// RSDEV-1329: this editor controller must never be dual-mapped under the anon /public/** prefix.
// The one endpoint the published view needs (comment viewing) is served by
// PublicStructuredDocumentCommentsController. Other controllers still dual-map under /public/**
// (Gallery, FileDownload, Image, Journal, RSChem, SVGMath, Thumbnail, UserProfile); narrowing
// those is tracked separately.
@RequestMapping("/workspace/editor/structuredDocument")
public class StructuredDocumentController extends BaseController {

  /** View name and redirect URLs */
  public static final String STRUCTURED_DOCUMENT_EDITOR_VIEW_NAME =
      "workspace/editor/structuredDocument";

  public static final String STRUCTURED_DOCUMENT_EDITOR_URL =
      "/" + STRUCTURED_DOCUMENT_EDITOR_VIEW_NAME;

  public static final String STRUCTURED_DOCUMENT_MS_TEAMS_SIMPLE_VIEW_NAME =
      "connect/msteams/msTeamsSimpleDocView";
  public static final String STRUCTURED_DOCUMENT_AUDIT_VIEW_URL =
      "/workspace/editor/structuredDocument/audit/view";

  private @Autowired RichTextUpdater updater;
  private @Autowired RecordDeletionManager deletionManager;
  private @Autowired RecordSigningManager signingManager;
  private @Autowired RecordEditorTracker tracker;
  private @Autowired DocumentHTMLPreviewHandler htmlGenerator;
  private @Autowired SystemPropertyPermissionManager systemPropertyMgr;
  private @Autowired @Setter(value = AccessLevel.PROTECTED) SharingHandler recordShareHandler;

  @Autowired private SystemPropertyPermissionManager systemPropertyPermissionManager;
  @Autowired private DocumentTagManager documentTagManager;

  public void setdocumentTagManager(DocumentTagManager documentTagManager) {
    this.documentTagManager = documentTagManager;
  }

  private @Autowired MediaManager mediaManager;

  public void setMediaManager(MediaManager mediaManager) {
    this.mediaManager = mediaManager;
  }

  private @Autowired AuditManager auditMgr;

  public void setAuditManager(AuditManager auditMgr) {
    this.auditMgr = auditMgr;
  }

  private @Autowired FieldManager fieldManager;

  void setFieldManager(FieldManager fieldManager) {
    this.fieldManager = fieldManager;
  }

  private @Autowired EcatCommentManager commentManager;

  void setCommentManager(EcatCommentManager commentManager) {
    this.commentManager = commentManager;
  }

  private ExternalFileImporter externalWordFileImporter;

  @Autowired
  @Qualifier("externalWordFileImporter")
  void setExternalWordFileImporter(ExternalFileImporter externalFileImporter) {
    this.externalWordFileImporter = externalFileImporter;
  }

  private @Autowired WorkspaceHandler workspaceHandler;

  @PostMapping("/ajax/createFromWord/{parentId}")
  @ResponseBody
  public AjaxReturnObject<List<RecordInformation>> createSDFromWordFile(
      @PathVariable("parentId") Long parentFolderId,
      @RequestParam(value = "wordXfile", required = false) List<MultipartFile> wordFiles,
      @RequestParam(value = "recordToReplaceId", required = false) Long recordToReplaceId,
      @RequestParam(value = "grandParentId", required = false) String grandParentFolderId,
      HttpSession session)
      throws IOException {
    Long grandParentId = convertToLongOrNull(grandParentFolderId);
    User user = userManager.getAuthenticatedUserInSession();

    ErrorList el = new ErrorList();
    if (wordFiles == null || !isFileUploaded(wordFiles)) {
      el.addErrorMsg(getText("workspace.word.import.noFilesError"));
      return new AjaxReturnObject<List<RecordInformation>>(null, el);
    }

    if (recordToReplaceId != null) {
      if (!recordManager.exists(recordToReplaceId)) {
        el.addErrorMsg(getText("workspace.word.import.notAuthorized"));
        return new AjaxReturnObject<List<RecordInformation>>(null, el);
      }
      Record target = recordManager.get(recordToReplaceId);
      if (target == null || !permissionUtils.isPermitted(target, PermissionType.WRITE, user)) {
        el.addErrorMsg(getText("workspace.word.import.notAuthorized"));
        return new AjaxReturnObject<List<RecordInformation>>(null, el);
      }
      if (!target.isStructuredDocument() || !target.asStrucDoc().isBasicDocument()) {
        el.addErrorMsg(getText("workspace.word.import.basicDocumentRequired"));
        return new AjaxReturnObject<List<RecordInformation>>(null, el);
      }
      if (target.isSigned()
          || target.isDeleted()
          || target.isDeletedForUser(user)
          || target.isDeletedForUser(target.getOwner())
          || !target.isEditable()) {
        el.addErrorMsg(getText("workspace.word.import.targetNotEditable"));
        return new AjaxReturnObject<List<RecordInformation>>(null, el);
      }
      if (wordFiles.size() > 1) {
        el.addErrorMsg(getText("workspace.word.import.oneFileRequired"));
        return new AjaxReturnObject<List<RecordInformation>>(null, el);
      }
    }

    Folder originalParentFolder = folderManager.getFolder(parentFolderId, user);
    assertAuthorisation(user, originalParentFolder, PermissionType.READ);
    List<RecordInformation> rc = new ArrayList<>();
    ProgressMonitor progress =
        new ProgressMonitorImpl(
            wordFiles.size() * 10, getText("workspace.word.import.progressStarted"));
    session.setAttribute(BATCH_WORDIMPORT_PROGRESS, progress);
    for (MultipartFile mf : wordFiles) {
      try (InputStream input = mf.getInputStream()) {
        BaseRecord createdOrUpdated = null;
        Optional<ExternalFileImporter> importer = getFileImporterForMultipartFile(mf);
        if (!importer.isPresent()) {
          log.warn("No importer for file type '{}' ", getExtension(mf.getOriginalFilename()));
          String error =
              getText(
                  "workspace.word.import.noImporterForFileType",
                  new Object[] {getExtension(mf.getOriginalFilename())});
          el.addErrorMsg(error);
          log.warn(error);
          continue;
        }
        createdOrUpdated =
            recordToReplaceId == null
                ? importer
                    .get()
                    .create(input, user, originalParentFolder, null, mf.getOriginalFilename())
                : importer.get().replace(input, user, recordToReplaceId, mf.getOriginalFilename());
        if (createdOrUpdated != null) {
          rc.add(createdOrUpdated.toRecordInfo());
          if (recordToReplaceId == null
              && recordManager.isSharedFolderOrSharedNotebookWithoutCreatePermission(
                  user, originalParentFolder)) {
            recordShareHandler.shareIntoSharedFolderOrNotebook(
                user, originalParentFolder, createdOrUpdated.getId(), grandParentId);
          }
          publisher.publishEvent(
              createGenericEvent(
                  user,
                  createdOrUpdated,
                  recordToReplaceId == null ? AuditAction.CREATE : AuditAction.WRITE));
        } else {
          String error =
              getText(
                  "workspace.word.import.createFailed", new Object[] {mf.getOriginalFilename()});
          el.addErrorMsg(error);
          log.error(error);
        }
      } catch (Exception e) {
        String error =
            getText(
                "workspace.word.import.createFailedWithReason",
                new Object[] {mf.getOriginalFilename(), e.getMessage()});
        el.addErrorMsg(error);
        log.error(error, e);
      }
      progress.worked(10);
      progress.setDescription(
          getText(
              "workspace.word.import.progressDescription",
              new Object[] {mf.getOriginalFilename(), (int) progress.getPercentComplete()}));
    }
    progress.done();
    return new AjaxReturnObject<List<RecordInformation>>(rc, el);
  }

  private Optional<ExternalFileImporter> getFileImporterForMultipartFile(MultipartFile mf) {
    if (isDoc(FilenameUtils.getExtension(mf.getOriginalFilename()))) {
      return Optional.of(externalWordFileImporter);
    }
    return Optional.empty();
  }

  private boolean isDoc(String extension) {
    return "doc".equalsIgnoreCase(extension)
        || "rtf".equalsIgnoreCase(extension)
        || "txt".equalsIgnoreCase(extension)
        || "docx".equalsIgnoreCase(extension)
        || "odt".equalsIgnoreCase(extension);
  }

  /**
   * Creates a new StructuredDocument from client request.
   *
   * @param parentRecordId The parent record to hold the new record. Currently this works just with
   *     folders.
   * @param formid Form ID from which to create a {@link StructuredDocument}.
   * @return A {@link ModelAndView} to the record editor
   * @throws RecordAccessDeniedException
   */
  @PostMapping("/create/{recordid}")
  public String createSD(
      @PathVariable("recordid") Long parentRecordId,
      @RequestParam(value = "template") long formid,
      @RequestParam(value = "grandParentId", required = false) String grandParentFolderId,
      Principal principal)
      throws RecordAccessDeniedException {
    Long grandParentId = convertToLongOrNull(grandParentFolderId);
    User user = getUserByUsername(principal.getName());
    StructuredDocument newRecord = null;
    List<RecordGroupSharing> sharedWithGroup = null;
    try {
      newRecord = recordManager.createNewStructuredDocument(parentRecordId, formid, user);
      if (newRecord == null) {
        throw new RecordAccessDeniedException(getResourceNotFoundMessage("Form", formid));
      }
      Folder originalParentFolder = folderManager.getFolder(parentRecordId, user);
      if (recordManager.isSharedFolderOrSharedNotebookWithoutCreatePermission(
          user, originalParentFolder)) {
        sharedWithGroup =
            recordShareHandler.shareIntoSharedFolderOrNotebook(
                user, originalParentFolder, newRecord.getId(), grandParentId);
      }
    } catch (AuthorizationException ae) {
      throw new RecordAccessDeniedException(getResourceNotFoundMessage("Record", parentRecordId));
    }
    publisher.publishEvent(createGenericEvent(user, newRecord, AuditAction.CREATE));
    return redirectToDocumentEditorInEditMode(newRecord, sharedWithGroup);
  }

  @PostMapping("/createEntry/{notebookid}")
  public String createEntryAndRedirect(
      @PathVariable("notebookid") Long notebookId, Principal principal)
      throws RecordAccessDeniedException {
    StructuredDocument newEntry = createNamedEntry(notebookId, null, principal);
    return redirectToDocumentEditorInEditMode(newEntry);
  }

  @PostMapping("/ajax/createEntry")
  @ResponseBody
  public Long createEntry(
      @RequestParam(value = "notebookId") Long notebookId,
      @RequestParam(value = "entryName", required = false) String entryName,
      Principal principal)
      throws RecordAccessDeniedException {
    StructuredDocument newEntry = createNamedEntry(notebookId, entryName, principal);
    return newEntry.getId();
  }

  private StructuredDocument createNamedEntry(
      Long notebookId, String entryName, Principal principal) throws RecordAccessDeniedException {
    User user = userManager.getUserByUsername(principal.getName());
    Notebook notebook = folderManager.getNotebook(notebookId);
    if (StringUtils.isBlank(entryName)) {
      entryName = messages.getMessage("document.create.defaultName");
    }
    StructuredDocument newEntry = workspaceHandler.createEntry(notebook, entryName, user);
    publisher.publishEvent(createGenericEvent(user, newEntry, AuditAction.CREATE));
    return newEntry;
  }

  /**
   * Creates a new StructuredDocument from template.
   *
   * @param parentRecordId The parent record to hold the new record. Currently this works just with
   *     folders.
   * @param templateid Template ID from which to create the record.
   * @return A {@link ModelAndView} to the record editor
   * @throws RecordAccessDeniedException
   */
  @PostMapping("/createFromTemplate/{recordid}")
  public String createSDFromTemplate(
      @PathVariable("recordid") Long parentRecordId,
      @RequestParam(value = "template") long templateid,
      @RequestParam(value = "newname", required = false) String newname,
      @RequestParam(value = "grandParentId", required = false) String grandParentFolderId,
      Principal principal)
      throws RecordAccessDeniedException {
    Long grandParentId = convertToLongOrNull(grandParentFolderId);
    User user = getUserByUsername(principal.getName());
    Long targetFolderId = parentRecordId;
    StructuredDocument rc = null;
    Folder originalParentFolder = null;
    List<RecordGroupSharing> sharedWithGroup = null;
    try {
      if (targetFolderId != null && targetFolderId != -1) {
        originalParentFolder = folderManager.getFolder(parentRecordId, user);
      }
      if ((targetFolderId == null || targetFolderId == -1)
          || (originalParentFolder != null && originalParentFolder.isSharedFolder())) {
        targetFolderId = folderManager.getRootFolderForUser(user).getId();
      }

      if (StringUtils.isBlank(newname) || newname.contains("/")) {
        newname = messages.getMessage("document.create.defaultName");
      }

      RecordCopyResult fromTemplate =
          recordManager.createFromTemplate(templateid, newname, user, targetFolderId);
      rc = (StructuredDocument) fromTemplate.getUniqueCopy();

      if (rc == null) {
        throw new RecordAccessDeniedException(getResourceNotFoundMessage("Template", templateid));

      } else if (originalParentFolder != null && originalParentFolder.isSharedFolder()) {
        sharedWithGroup =
            recordShareHandler.shareIntoSharedFolderOrNotebook(
                user, originalParentFolder, rc.getId(), grandParentId);
      }

    } catch (AuthorizationException ae) {
      throw new RecordAccessDeniedException(getResourceNotFoundMessage("Record", null));
    }
    publisher.publishEvent(createGenericEvent(user, rc, AuditAction.CREATE));
    return redirectToDocumentEditorInEditMode(rc, sharedWithGroup);
  }

  private String redirectToDocumentEditorInEditMode(StructuredDocument newRecord) {
    return redirectToDocumentEditorInEditMode(newRecord, null);
  }

  private String redirectToDocumentEditorInEditMode(
      StructuredDocument newRecord, List<RecordGroupSharing> sharedWithGroup) {
    String redirectUrl = "redirect:" + STRUCTURED_DOCUMENT_EDITOR_URL + "/" + newRecord.getId();
    if (newRecord.isNotebookEntry()) {
      redirectUrl += "?fromNotebook=" + newRecord.getParentNotebook().getId();
    } else {
      redirectUrl += "?editMode=true";
    }
    if (!(sharedWithGroup == null || sharedWithGroup.isEmpty())) {
      redirectUrl +=
          "&sharedWithGroup="
              + URLEncoder.encode(
                  sharedWithGroup.get(0).getSharee().getDisplayName(), StandardCharsets.UTF_8);
    }
    return redirectUrl;
  }

  /**
   * Method called to rename a record using a new name.
   *
   * @param recordId
   * @param newname
   * @param principal
   * @return AjaxReturnObject<String>
   */
  @PostMapping("/ajax/rename")
  @ResponseBody
  public AjaxReturnObject<String> rename(
      @RequestParam("recordId") long recordId,
      @RequestParam("newName") String newname,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal) {

    requireOriginalEditor(expectedUsername, principal);
    String validationError = validateNewRecordName(newname);
    if (validationError != null) {
      return new AjaxReturnObject<String>(null, ErrorList.of(validationError));
    }

    User subject = getUserByUsername(principal.getName());
    boolean recordRenamed = false;
    BaseRecord record = baseRecordManager.get(recordId, subject);
    String oldName = record.getName();
    try {
      recordRenamed = recordManager.renameRecord(newname, recordId, subject);
    } catch (AuthorizationException ae) {
      return new AjaxReturnObject<String>(
          null,
          getErrorListFromMessageCode(
              "errors.authorization.failure.polite", getText("label.renameRecordAction")));
    }
    if (recordRenamed) {
      // the audit event snapshots the audited object's current name, so it must carry the new one
      record.setName(newname);
      auditService.notify(new RenameAuditEvent(subject, record, oldName, newname));
    } else {
      return new AjaxReturnObject<String>(
          null, getErrorListFromMessageCode("document.rename.errors.notEditable"));
    }
    return new AjaxReturnObject<String>("Success", null);
  }

  /**
   * @param newName name to validate
   * @return error message, or null if no error
   */
  public String validateNewRecordName(String newName) {
    String message = null;
    if (StringUtils.isBlank(newName)) {
      message = getText("errors.required", getText("label.name"));
    } else if (newName.contains("/")) {
      message = getText("errors.invalidChars", new Object[] {"/", getText("label.nameLowercase")});
    }
    return message;
  }

  /**
   * Method called on the Media Gallery to set the description to different elements (Images,
   * Videos, Audios, Documents, Templates).
   *
   * @param recordId
   * @param desc
   * @param principal
   * @return AjaxReturnObject<String>
   */
  @ResponseBody
  @PostMapping("/ajax/description")
  public AjaxReturnObject<Boolean> setDocumentDescription(
      @RequestParam("recordId") long recordId,
      @RequestParam("description") String desc,
      Principal principal) {

    if (StringUtils.length(desc) > EditInfo.DESCRIPTION_LENGTH) {
      throw new IllegalArgumentException(
          getText(
              "errors.maxLength",
              new Object[] {getText("label.description"), EditInfo.DESCRIPTION_LENGTH}));
    }
    User u = getUserByUsername(principal.getName());
    BaseRecord recordOrFolder = baseRecordManager.get(recordId, u);

    if (!permissionUtils.isPermitted(recordOrFolder, PermissionType.WRITE, u)) {
      throw new AuthorizationException(
          getText(
              "errors.authorization.failure.polite",
              new String[] {getText("label.editDescriptionAction")}));
    }
    recordOrFolder.setDescription(desc);
    baseRecordManager.save(recordOrFolder, u);
    return new AjaxReturnObject<>(true, null);
  }

  @GetMapping("/ajax/preview/{recordId}")
  public @ResponseBody String openDocumentPreview(@PathVariable("recordId") long recordId)
      throws RecordAccessDeniedException {
    User user = userManager.getAuthenticatedUserInSession();
    return htmlGenerator.generateHtmlPreview(recordId, user).getHtmlContent();
  }

  /**
   * Opens document for viewing or editing
   *
   * @param recordId
   * @param editMode boolean variable to check if the basic document should be open in edit mode.
   * @param model
   * @param principal
   * @return
   * @throws RecordAccessDeniedException
   */
  @GetMapping("/{recordId}")
  public ModelAndView openDocument(
      @PathVariable("recordId") long recordId,
      @RequestParam(value = "settingsKey", required = false) String settingsKey,
      @RequestParam(value = "editMode", required = false, defaultValue = "false") boolean editMode,
      @RequestParam(value = "msTeamsDocView", required = false, defaultValue = "false")
          boolean msTeamsDocView,
      @RequestParam(value = "fromNotebook", required = false) Long fromNotebook,
      Model model,
      HttpSession session,
      Principal principal)
      throws RecordAccessDeniedException {

    User user = userManager.getUserByUsername(principal.getName(), true);
    DocumentEditContext docEditContext = getDocEditContext(recordId, user);
    StructuredDocument structuredDocument = docEditContext.getStructuredDocument();
    EditStatus res = docEditContext.getEditStatus();
    // Opening Basic Documents in "Edit Mode" when editMode flag is true or coming
    // from notebook view
    if (structuredDocument.isBasicDocument()
        && (editMode || fromNotebook != null)
        && (EditStatus.VIEW_MODE.equals(res))) {
      res = recordManager.requestRecordEdit(recordId, user, docEditContext.getUserTracker());
    }

    prepareDocumentForView(model, structuredDocument);
    addBreadcrumbsToView(structuredDocument, user, model, settingsKey, session);

    SignatureInfo signatureInfo = null;
    boolean canWitness = false;
    if (structuredDocument.isSigned()) {
      signatureInfo = signingManager.getSignatureForRecord(recordId).toSignatureInfo();
      canWitness = signingManager.canWitness(recordId, user);
    }

    model.addAttribute("structuredDocument", structuredDocument);
    if (structuredDocument.getDocTag() != null) {
      structuredDocument.setDocTag(
          structuredDocument.getDocTag().replaceAll(RSPACTAGS_FORSL__, "/"));
    }
    if (structuredDocument.getTagMetaData() != null) {
      structuredDocument.setTagMetaData(
          structuredDocument.getTagMetaData().replaceAll(RSPACTAGS_FORSL__, "/"));
    }
    model.addAttribute(
        "publish_allowed",
        systemPropertyPermissionManager.isPropertyAllowed(user, "public_sharing"));
    model.addAttribute("editStatus", res);
    if (EditStatus.CANNOT_EDIT_OTHER_EDITING.equals(res)) {
      model.addAttribute("editor", tracker.getEditingUserForRecord(recordId));
    }
    model.addAttribute("id", recordId);
    model.addAttribute("isPublished", structuredDocument.isPublished());
    model.addAttribute("template", structuredDocument.getForm().getName());
    model.addAttribute("signatureInfo", signatureInfo);
    model.addAttribute("canWitness", canWitness);
    model.addAttribute("fromNotebook", fromNotebook);
    model.addAttribute("user", user);
    if (isValidSettingsKey(settingsKey)) {
      model.addAttribute("settingsKey", settingsKey);
    }
    model.addAttribute("extMessaging", getExternalMessagingIntegrationInfos(user));
    // structuredDocument.jsp gates the Share action on this being non-empty in non-cloud
    // deployments, so the React share dialog is unreachable without it
    model.addAttribute("groups", groupManager.listGroupsForUser());
    model.addAttribute(
        "clientUISettingsPref", getUserPreferenceValue(user, Preference.UI_CLIENT_SETTINGS));
    auditService.notify(new GenericEvent(user, structuredDocument, AuditAction.READ));

    boolean inventoryEnabled = systemPropertyMgr.isPropertyAllowed(user, "inventory.available");
    IntegrationInfo galaxyInfo =
        integrationsHandler.getIntegration(user, IntegrationsHandler.GALAXY_APP_NAME);
    boolean galaxyEnabled =
        galaxyInfo != null && galaxyInfo.isEnabled() && galaxyInfo.isAvailable();
    model.addAttribute("dmpEnabled", isDMPEnabled(user));
    model.addAttribute("galaxyEnabled", galaxyEnabled);
    model.addAttribute("inventoryAvailable", inventoryEnabled);
    model.addAttribute("enforce_ontologies", anyGroupEnforcesOntologies(user));
    model.addAttribute("allow_bioOntologies", allGroupsAllowBioOntologies(user));

    String view =
        msTeamsDocView
            ? STRUCTURED_DOCUMENT_MS_TEAMS_SIMPLE_VIEW_NAME
            : STRUCTURED_DOCUMENT_EDITOR_VIEW_NAME;
    return new ModelAndView(view, model.asMap());
  }

  @Getter
  @AllArgsConstructor
  static class DocumentEditContext {

    private EditStatus editStatus;
    private UserSessionTracker userTracker;
    private StructuredDocument structuredDocument;
  }

  private DocumentEditContext getDocEditContext(long recordId, User user)
      throws RecordAccessDeniedException {
    UserSessionTracker users = getCurrentActiveUsers();
    EditStatus res = recordManager.requestRecordView(recordId, user);
    assertViewPermission(recordId, res);
    // now we can load full record, after access check
    StructuredDocument structuredDocument =
        recordManager.getRecordWithFields(recordId, user).asStrucDoc();
    return new DocumentEditContext(res, users, structuredDocument);
  }

  private void assertViewPermission(long recordId, EditStatus res)
      throws RecordAccessDeniedException {
    if (EditStatus.ACCESS_DENIED.equals(res)) {
      throw new RecordAccessDeniedException(getResourceNotFoundMessage("Record", recordId));
    }
  }

  private void addBreadcrumbsToView(
      StructuredDocument document,
      User user,
      Model model,
      String settingsKey,
      HttpSession session) {

    // if we have a settings key, then we use it to show better breadcrumbs
    WorkspaceListingConfig cfg = null;
    Folder parent = null;
    if (isValidSettingsKey(settingsKey)
        && (cfg = (WorkspaceListingConfig) session.getAttribute(settingsKey)) != null) {
      Long parentId = cfg.getParentFolderId();
      parent = folderManager.getFolder(parentId, user);
    }
    Folder rootRecord = folderManager.getRootFolderForUser(user);
    createBreadcrumb(model, document, rootRecord, parent);
  }

  private void prepareDocumentForView(Model model, StructuredDocument doc) {
    Record tempRecord = doc == null ? null : doc.getTempRecord();
    boolean hasAutosave = tempRecord != null;
    model.addAttribute("hasAutosave", hasAutosave);
    model.addAttribute(
        "modificationDate",
        hasAutosave ? tempRecord.getModificationDate() : doc.getModificationDate());
  }

  private Breadcrumb createBreadcrumb(
      Model model, StructuredDocument document, Folder rootRecord, Folder via) {
    Breadcrumb breadcrumb = breadcrumbGenerator.generateBreadcrumbToHome(document, rootRecord, via);
    if (breadcrumb.isContainLinks()) {
      model.addAttribute("bcrumb", breadcrumb);
      model.addAttribute("parentId", breadcrumb.getParentFolderId());
    }
    return breadcrumb;
  }

  /**
   * @param recordId
   * @param expectedUsername the optional username of the original editor
   * @param principal
   * @return EditStatus
   */
  @PostMapping("ajax/requestEdit")
  @ResponseBody
  public EditStatus requestEdit(
      @RequestParam("recordId") long recordId,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal) {
    requireOriginalEditor(expectedUsername, principal);
    UserSessionTracker activeUsers = getCurrentActiveUsers();
    User user = getUserByUsername(principal.getName());
    return recordManager.requestRecordEdit(recordId, user, activeUsers);
  }

  private void requireOriginalEditor(String expectedUsername, Principal principal) {
    // Usernames are unique ignoring case, and LDAP principals keep the directory's casing.
    if (expectedUsername != null && !expectedUsername.equalsIgnoreCase(principal.getName())) {
      throw new EditorAccountChangedException();
    }
  }

  private static class EditorAccountChangedException extends RuntimeException {}

  @ExceptionHandler(EditorAccountChangedException.class)
  ResponseEntity<String> editorAccountChanged() {
    return SessionProblem.EDITOR_ACCOUNT_CHANGED.toResponseEntity();
  }

  private static class EditLockMissingException extends RuntimeException {}

  @ExceptionHandler(EditLockMissingException.class)
  ResponseEntity<String> editLockMissing() {
    return SessionProblem.EDIT_LOCK_MISSING.toResponseEntity();
  }

  /**
   * Returns copied content of temporary fields. The fields are disconnected.
   *
   * @param recordId
   * @return List<Field>
   */
  @GetMapping("/getAutoSavedFields")
  @ResponseBody
  public List<Field> getAutoSavedFields(
      @RequestParam("recordId") long recordId, Principal principal) {
    // RSDEV-1329: fail closed rather than dereferencing a null principal into a 500 with a
    // non-localized message. Unreachable while this controller is mapped only under the
    // authenticated /workspace/** prefix, so this guards the mapping changing, not today's
    // filter chain. Same shape as PublicStructuredDocumentCommentsController.
    if (principal == null) {
      throw new AuthorizationException(
          getText(
              "errors.authorization.failure.readDraftFields",
              new Object[] {RecordGroupSharing.ANONYMOUS_USER, recordId}));
    }
    User user = getUserByUsername(principal.getName());
    List<Field> fieldList = fieldManager.getAutoSavedFieldsByRecordId(recordId, user);
    List<Field> tempFieldList = Field.getNewListOfTempFields(fieldList, false);
    for (Field field : tempFieldList) {
      disconnectField(field);
    }
    return tempFieldList;
  }

  private void disconnectField(Field field) {
    field.setStructuredDocument(null);
    if (field.getTempField() != null) {
      disconnectField(field.getTempField());
    }
  }

  /**
   * Determines if someone other than the subject is editing the record.
   *
   * @param recordId The record ID
   * @param principal
   * @return AjaxReturnObject<PublicUserInfo>. The payload of the return object may be <code>null
   * </code> if either:
   *     <ol>
   *       <li>Noone is currently editing, or
   *       <li>The subject is the current editor.
   *     </ol>
   */
  @IgnoreInLoggingInterceptor(ignoreAll = true)
  @GetMapping("/ajax/otherUserEditingRecord")
  @ResponseBody
  public AjaxReturnObject<UserPublicInfo> getOtherUserEditingRecord(
      @RequestParam("recordId") long recordId, Principal principal) {
    String currEditor = tracker.getEditingUserForRecord(recordId);
    if (currEditor != null && !currEditor.equals(principal.getName())) {
      User rc = userManager.getUserByUsername(currEditor);
      return new AjaxReturnObject<UserPublicInfo>(rc.toPublicInfo(), null);
    }
    return new AjaxReturnObject<UserPublicInfo>(null, null);
  }

  /**
   * Get a list of updated fiels.
   *
   * @param docId
   * @param modificationDate
   * @param principal
   * @return {@link AjaxReturnObject} containing fields.
   */
  @ResponseBody
  @GetMapping("/ajax/getUpdatedFields")
  public AjaxReturnObject<List<Field>> getUpdatedFields(
      @RequestParam("recordId") long docId,
      @RequestParam("modificationDate") long modificationDate,
      Principal principal) {

    User user = getUserByUsername(principal.getName());
    Long modDateStructuredDocument = recordManager.getModificationDate(docId, user);
    List<Field> result = new ArrayList<Field>();
    if (modDateStructuredDocument > modificationDate) {

      List<Field> fields = fieldManager.getFieldsByRecordId(docId, user);
      for (Field field : fields) {
        field.setStructuredDocument(null);
        field.setTempField(null);
        result.add(field);
      }
    }
    return new AjaxReturnObject<List<Field>>(result, null);
  }

  /**
   * @param recordId
   * @param expectedUsername the optional username of the original editor
   * @return true
   */
  @ResponseBody
  @PostMapping("/ajax/unlockrecord")
  public AjaxReturnObject<Boolean> unlockRecord(
      @RequestParam("id") long recordId,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal) {
    requireOriginalEditor(expectedUsername, principal);
    recordManager.unlockRecord(recordId, principal.getName());
    return new AjaxReturnObject<Boolean>(true, null);
  }

  /**
   * Returns an Ajax Page object. This method is used by "Save and Clone" button in structured
   * document page.
   *
   * @param structuredDocumentId
   * @param principal
   * @return AjaxReturnObject<String> url of the copy the document.
   * @throws DocumentAlreadyEditedException
   */
  @ResponseBody
  @PostMapping("ajax/saveCopyStructuredDocument")
  public AjaxReturnObject<String> saveCopyStructuredDocument(
      @RequestParam("structuredDocumentId") long structuredDocumentId,
      @RequestParam("recordName") String recordName,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal)
      throws DocumentAlreadyEditedException {

    requireOriginalEditor(expectedUsername, principal);
    String uname = principal.getName();
    User user = getUserByUsername(uname);
    String newName = recordName + "-copy";

    BaseRecord oldRecord = baseRecordManager.get(structuredDocumentId, user);
    FolderRecordPair folderRecordPair =
        recordManager.saveStructuredDocument(structuredDocumentId, uname, true, null);
    auditService.notify(new GenericEvent(user, folderRecordPair.getRecord(), AuditAction.WRITE));
    RecordCopyResult copyResult = recordManager.copy(structuredDocumentId, newName, user, null);
    Record copy = (Record) copyResult.getUniqueCopy();
    auditService.notify(
        new DuplicateAuditEvent(
            user, copyResult.getOriginalToCopy(), oldRecord, oldRecord.getName(), newName));
    String urlToReturn = getDocumentEditorUrlForRecord(copy);
    return new AjaxReturnObject<String>(urlToReturn, null);
  }

  private String getDocumentEditorUrlForRecord(Record record) {
    String url = null;
    if (record != null) {
      url = STRUCTURED_DOCUMENT_EDITOR_URL + "/" + record.getId();
      if (record.isNotebookEntry()) {
        url += "?fromNotebook=" + ((StructuredDocument) record).getParentNotebook().getId();
      }
    }
    return url;
  }

  /**
   * Returns an Ajax Page object. This method is used by "Save and New" button in structured
   * document.
   *
   * @param structuredDocumentId
   * @param principal
   * @return AjaxReturnObject<String> url
   * @throws DocumentAlreadyEditedException
   */
  @ResponseBody
  @PostMapping("ajax/saveNewStructuredDocument")
  public AjaxReturnObject<String> saveNewStructuredDocument(
      @RequestParam("structuredDocumentId") long structuredDocumentId,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal)
      throws DocumentAlreadyEditedException {

    requireOriginalEditor(expectedUsername, principal);
    String uname = principal.getName();
    User user = getUserByUsername(uname);
    FolderRecordPair folderRecordPair =
        recordManager.saveStructuredDocument(structuredDocumentId, uname, true, null);
    StructuredDocument sd = (StructuredDocument) folderRecordPair.getRecord();

    publisher.publishEvent(createGenericEvent(user, sd, AuditAction.WRITE));
    Record newInstanceRecord =
        recordManager.createNewStructuredDocument(
            sd.getParent().getId(), sd.getForm().getId(), user);
    publisher.publishEvent(createGenericEvent(user, newInstanceRecord, AuditAction.CREATE));
    if (newInstanceRecord == null) {
      ErrorList el = ErrorList.of(getText("document.create.errors.failed"));
      return new AjaxReturnObject<String>(null, el);
    }
    String urlToReturn = getDocumentEditorUrlForRecord(newInstanceRecord);
    return new AjaxReturnObject<String>(urlToReturn, null);
  }

  /**
   * Cancels autosave edits by deleting temporary fields and data and releasing the edit lock.
   *
   * @param structuredDocumentId
   * @param expectedUsername the optional username of the original editor
   * @param principal
   * @return AjaxReturnObject<String> url
   * @throws DocumentAlreadyEditedException
   */
  @ResponseBody
  @PostMapping("ajax/cancelAutosavedEdits")
  public AjaxReturnObject<String> cancelAutosavedEdits(
      @RequestParam("structuredDocumentId") long structuredDocumentId,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal)
      throws DocumentAlreadyEditedException {
    requireOriginalEditor(expectedUsername, principal);
    recordManager.cancelStructuredDocumentAutosavedEdits(structuredDocumentId, principal.getName());
    String urlToReturn = "/workspace/editor/structuredDocument/" + structuredDocumentId;
    return new AjaxReturnObject<String>(urlToReturn, null);
  }

  /**
   * Returns an Ajax Page object with the document's parent's ID to load the folder.
   *
   * @param structuredDocumentId
   * @return AjaxReturnObject<String> url
   * @throws DocumentAlreadyEditedException
   */
  @ResponseBody
  @PostMapping("ajax/saveStructuredDocument")
  public AjaxReturnObject<String> saveStructuredDocument(
      @RequestParam("structuredDocumentId") long structuredDocumentId,
      @RequestParam(value = "settingsKey", required = false) String settingsKey,
      @RequestParam("unlock") boolean unlock,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal,
      HttpSession session)
      throws DocumentAlreadyEditedException {

    requireOriginalEditor(expectedUsername, principal);
    User subject = userManager.getAuthenticatedUserInSession();
    ErrorList warningsList = new ErrorList();
    FolderRecordPair fldRecPair =
        recordManager.saveStructuredDocument(
            structuredDocumentId, principal.getName(), unlock, warningsList);
    publisher.publishEvent(createGenericEvent(subject, fldRecPair.getRecord(), AuditAction.WRITE));

    Folder parent = fldRecPair.getParent();
    String urlToReturn = "";
    if (parent.isNotebook()) {
      urlToReturn =
          NotebookEditorController.getNotebookViewUrl(
              parent.getId(), fldRecPair.getRecord().getId(), settingsKey);
    } else if (parent.isFolder()) {
      WorkspaceListingConfig cfg = null;
      if (isValidSettingsKey(settingsKey)
          && (cfg = (WorkspaceListingConfig) session.getAttribute(settingsKey)) != null) {
        Long parentId = cfg.getParentFolderId();
        parent = folderManager.getFolder(parentId, subject);
      }
      urlToReturn = "/workspace/" + parent.getId();
      if (isValidSettingsKey(settingsKey)) {
        urlToReturn = urlToReturn + "?settingsKey=" + settingsKey;
      }
    }

    if (parent.hasType(RecordType.TEMPLATE)) {
      urlToReturn = "/workspace";
    }
    return new AjaxReturnObject<String>(urlToReturn, warningsList);
  }

  /**
   * Returns an Ajax Page object with the document's parent's ID to load the folder.
   *
   * @param recordId
   * @return AjaxReturnObject<String> url
   * @throws DocumentAlreadyEditedException
   * @throws RecordAccessDeniedException
   */
  @ResponseBody
  @PostMapping("/ajax/deleteStructuredDocument/{recordid}")
  public AjaxReturnObject<String> deleteStructuredDocument(
      @PathVariable("recordid") Long recordId, Principal principal)
      throws DocumentAlreadyEditedException {

    User subject = userManager.getUserByUsername(principal.getName());
    Folder parent = recordManager.getParentFolderOfRecordOwner(recordId, subject);

    // subject is not owner; only owner can delete from here.
    if (parent == null) {
      throw new IllegalStateException(getText("document.delete.errors.ownerRequired"));
    }
    Long parentid = parent.getId();

    UserSessionTracker users = getCurrentActiveUsers();
    EditStatus es = recordManager.requestRecordEdit(recordId, subject, users);
    if (!EditStatus.ACCESS_DENIED.equals(es) && !EditStatus.CANNOT_EDIT_OTHER_EDITING.equals(es)) {
      try {
        CompositeRecordOperationResult<BaseRecord> result =
            deletionManager.deleteRecord(parentid, recordId, subject);
        if (result != null) {
          auditService.notify(new GenericEvent(subject, result, AuditAction.DELETE));
        } else {
          log.warn("Delete document returned null, not auditing");
        }
      } finally {
        recordManager.unlockRecord(recordId, subject.getUsername());
      }
    } else {
      log.warn("Couldn't delete document .. edit status is {}" + es);
      if (EditStatus.ACCESS_DENIED.equals(es)) {
        return new AjaxReturnObject<String>(
            null,
            getErrorListFromMessageCode(
                "errors.authorization.failure.polite",
                new Object[] {getText("label.deleteDocumentAction")}));
      }
      String editor = tracker.getEditingUserForRecord(recordId);
      return new AjaxReturnObject<String>(
          null,
          getErrorListFromMessageCode(
              "document.delete.errors.editedByOtherUser", new Object[] {recordId, editor}));
    }
    String urlToReturn = "/workspace/" + parentid;
    return new AjaxReturnObject<String>(urlToReturn, null);
  }

  /**
   * Saves data into a temporary field, or returns an error list if data can't be validated,
   *
   * @param data
   * @param fieldId
   * @param principal
   * @return AjaxReturnObject<Boolean> true or error list
   */
  @ResponseBody
  @PostMapping("ajax/autosaveField")
  public AjaxReturnObject<Boolean> autosaveField(
      @RequestParam("dataValue") String data,
      @RequestParam("fieldId") long fieldId,
      @RequestParam(value = "expectedUsername", required = false) String expectedUsername,
      Principal principal) {

    requireOriginalEditor(expectedUsername, principal);
    User user = getUserByUsername(principal.getName());

    Field field = fieldManager.get(fieldId, user).get();
    ErrorList el = messages.resolve(field.getFieldForm().validate(data));
    if (el.hasErrorMessages()) {
      return new AjaxReturnObject<Boolean>(null, el);
    }
    // The browser editor must hold the lock: another session may be editing this shared draft.
    if (expectedUsername != null
        && !tracker.isEditingInSession(
            field.getStructuredDocument().getId(),
            user.getUsername(),
            SessionAttributeUtils.getSessionId())) {
      throw new EditLockMissingException();
    }
    // we have to pass field ID here, and not pass existing field into a new
    // transaction
    recordManager.saveTemporaryDocument(field.getId(), user, data);
    log.info("Field {}  was autosaved", fieldId);
    log.debug(" with data {}", data);
    return new AjaxReturnObject<Boolean>(Boolean.TRUE, null);
  }

  /**
   * Called to add a comment to another comment.
   *
   * @param fieldId
   * @param commentId
   * @param comment
   * @return AjaxReturnObject<Boolean> true or error msg if comment too long
   */
  @PostMapping("/addComment")
  @ResponseBody
  public AjaxReturnObject<Boolean> addComment(
      @RequestParam("fieldId") String fieldId,
      @RequestParam("commentId") String commentId,
      @RequestParam("comment") String comment) {

    ErrorList el = validateComment(comment);
    if (el != null) {
      return new AjaxReturnObject<Boolean>(null, el);
    }
    User user = userManager.getAuthenticatedUserInSession();
    mediaManager.addEcatComment(fieldId, commentId, comment, user);
    return new AjaxReturnObject<Boolean>(true, null);
  }

  /**
   * Called to add a new comment
   *
   * @param fieldId
   * @param comment max length 1000 chars
   * @return AjaxReturnObject<Long>
   */
  @PostMapping("/insertComment")
  @ResponseBody
  public AjaxReturnObject<Long> insertComment(
      @RequestParam("fieldId") String fieldId, @RequestParam("comment") String comment) {

    ErrorList el = validateComment(comment);
    if (el != null) {
      return new AjaxReturnObject<Long>(null, el);
    }
    User user = userManager.getAuthenticatedUserInSession();
    EcatComment ecatComment = mediaManager.insertEcatComment(fieldId, comment, user);
    return new AjaxReturnObject<Long>(ecatComment.getComId(), null);
  }

  private ErrorList validateComment(String comment) {
    if (StringUtils.isEmpty(comment)) {
      return getErrorListFromMessageCode("errors.emptyString.polite", getText("label.yourComment"));
    } else if (!EcatComment.validateLength(comment)) {
      return getErrorListFromMessageCode(
          "errors.maxLength", getText("label.comment"), EcatComment.MAX_COMMENT_LENGTH);
    }
    return null;
  }

  /**
   * Called to get a list of commentItems from a comment
   *
   * @param principal
   * @param commentId
   * @param revision revision number if we're looking at an old revision.
   * @return List<EcatCommentItem>
   */
  @GetMapping("/getComments")
  @ResponseBody
  public List<EcatCommentItem> getComments(
      @RequestParam("commentId") Long commentId,
      @RequestParam(value = "revision", required = false) Integer revision,
      Principal principal) {

    User subject = getUserByUsername(principal.getName());
    List<EcatCommentItem> commentsItems = null;

    if (revision == null) {
      commentsItems = commentManager.getCommentItems(commentId);
    } else {
      commentsItems = auditMgr.getCommentItemsForCommentAtDocumentRevision(commentId, revision);
    }

    assertCommentReadPermission(subject, commentsItems);
    // probably to prevent endless cycles in json conversion //
    for (EcatCommentItem item : commentsItems) {
      item.setEcatComment(null);
    }
    return commentsItems;
  }

  private void assertCommentReadPermission(User subject, List<EcatCommentItem> commentsItems) {
    // we just need to check read permission of parent comment once
    // can read comment if can read parent record
    if (!commentsItems.isEmpty()) {
      EcatComment comm = commentsItems.get(0).getEcatComment();
      assertAccessToRecord(
          recordAdapter.getAsBaseRecord(comm).get().getId(), PermissionType.READ, subject);
    }
  }

  /**
   * Views a specific version of a document for read-only display.
   *
   * @param recordId
   * @param revision
   * @param settingsKey (optional)
   * @param model
   * @param principal
   * @param session
   * @return
   */
  @GetMapping(
      value = "/audit/view",
      params = {"recordId", "revision"})
  public ModelAndView getDocumentRevision(
      @RequestParam("recordId") long recordId,
      @RequestParam("revision") Integer revision,
      @RequestParam(value = "settingsKey", required = false) String settingsKey,
      Model model,
      Principal principal,
      HttpSession session) {

    User user = getUserByUsername(principal.getName());
    Record record = assertAccessToRecord(recordId, PermissionType.READ, user);
    if (!record.isStructuredDocument()) {
      throw new IllegalStateException(getText("document.audit.errors.notStructuredDocument"));
    }

    StructuredDocument currentDoc = (StructuredDocument) record;
    // Envers retains every revision's content regardless of the document's current deletion state,
    // so resolve the requested revision the same way whether or not it is deleted. The deleted
    // case must NOT use restoredDeletedForView here: that returns the live deletion-point row and
    // ignores `revision`, so a deleted document would render the same content for every requested
    // version (e.g. a link pinned to v3 would show the version it had at deletion, not v3).
    AuditedRecord auditedRecord = auditMgr.getDocumentRevisionOrVersion(currentDoc, revision, null);
    StructuredDocument auditedDoc = auditedRecord.getRecordAsDocument();
    // PRT-385 Set temp record to null here to prevent errors when accessing temp records that dont
    // exist.
    if (auditedDoc.getTempRecord() != null) {
      auditedDoc.setTempRecord(null);
    }
    updater.updateLinksWithRevisions(auditedDoc, revision);
    prepareDocumentForView(model, auditedDoc);
    if (!currentDoc.isDeleted()) {
      addBreadcrumbsToView(currentDoc, user, model, settingsKey, session);
    }

    SignatureInfo signatureInfo = null;
    if (auditedDoc.isSigned()) {
      signatureInfo = signingManager.getSignatureForRecord(recordId).toSignatureInfo();
    }

    model.addAttribute("structuredDocument", auditedDoc);
    model.addAttribute("editStatus", EditStatus.CAN_NEVER_EDIT);
    model.addAttribute("signatureInfo", signatureInfo);
    model.addAttribute("id", auditedDoc.getId());
    model.addAttribute("docRevision", revision);
    model.addAttribute("isDeleted", currentDoc.isDeleted());
    model.addAttribute("user", user);
    if (isValidSettingsKey(settingsKey)) {
      model.addAttribute("settingsKey", settingsKey);
    }
    model.addAttribute(
        "clientUISettingsPref", getUserPreferenceValue(user, Preference.UI_CLIENT_SETTINGS));
    model.addAttribute("enforce_ontologies", anyGroupEnforcesOntologies(user));
    model.addAttribute("allow_bioOntologies", allGroupsAllowBioOntologies(user));

    return new ModelAndView(STRUCTURED_DOCUMENT_EDITOR_VIEW_NAME);
  }

  /**
   * Views a specific version of a document for read-only display.
   *
   * <p>Retrieves requested document by versioned globalId, then redirects to original /audit/view
   * endpoint that uses record id and revision number as parameters.
   *
   * @param oidString required, document global id with version number
   * @return
   */
  @GetMapping(
      value = "/audit/view",
      params = {"globalId"})
  public String getDocumentVersion(
      @RequestParam("globalId") String oidString, Principal principal) {

    if (!GlobalIdentifier.isValid(oidString)) {
      throw new IllegalArgumentException(
          getText("document.audit.errors.invalidGlobalId", new Object[] {oidString}));
    }
    GlobalIdentifier oid = new GlobalIdentifier(oidString);
    if (!oid.hasVersionId()) {
      throw new IllegalArgumentException(
          getText("document.audit.errors.missingVersion", new Object[] {oidString}));
    }

    User user = getUserByUsername(principal.getName());
    Long recordId = oid.getDbId();
    Long userVersion = oid.getVersionId();

    Record record = assertAccessToRecord(recordId, PermissionType.READ, user);
    if (!record.isStructuredDocument()) {
      throw new IllegalArgumentException(getText("document.audit.errors.notStructuredDocument"));
    }

    // Resolve the audit revision for the requested version. Envers retains the full version
    // history of soft-deleted documents (a soft delete is a MOD, not an Envers DEL), so the
    // version->revision lookup works whether or not the target is currently deleted. The deleted
    // case must NOT use restoredDeletedForView here: its AuditedRecord carries a null revision,
    // which produced a "...&revision=null" redirect that failed to bind to the Integer 'revision'
    // param on the /audit/view endpoint.
    Number revision = auditMgr.getRevisionNumberForDocumentVersion(record.getId(), userVersion);

    return "redirect:"
        + STRUCTURED_DOCUMENT_AUDIT_VIEW_URL
        + "?recordId="
        + recordId
        + "&revision="
        + revision;
  }

  private Record assertAccessToRecord(long recordId, PermissionType permType, User user) {
    Record record = null; // handle unauthorized access in a consistent way
    boolean throwException = false;
    try {
      record = recordManager.get(recordId);
      if (record == null || !permissionUtils.isPermitted(record, permType, user)) {
        throwException = true;
      }
    } catch (Exception e) {
      log.warn("Attempted access to non-existent document by " + user.getUsername());
      throwException = true;
    }
    if (throwException) {
      throw new AuthorizationException(getResourceNotFoundMessage("Record", null));
    }
    return record;
  }

  /**
   * Changed tag string and modify the modification date of the record.
   *
   * @param recordId
   * @param tagtext
   * @return AjaxReturnObject<Boolean>
   */
  @ResponseBody
  @PostMapping("/tagRecord")
  public AjaxReturnObject<Boolean> tagRecord(
      @RequestParam Long recordId, @RequestParam String tagtext, Principal principal) {
    tagtext = tagtext.trim();
    String joinedTagValues =
        String.join(",", DocumentTagManagerImpl.getAllTagValuesFromAllTagsPlusMeta(tagtext));
    ErrorList errorList =
        inputValidator.validateAndGetErrorList(new RSpaceTag(joinedTagValues), new TagValidator());
    if (errorList != null) {
      return new AjaxReturnObject<>(null, errorList);
    }
    User user = getUserByUsername(principal.getName());
    MessagedServiceOperationResult<BaseRecord> result =
        documentTagManager.saveTag(recordId, tagtext, user);
    return result.isSucceeded()
        ? new AjaxReturnObject<>(true, null)
        : new AjaxReturnObject<>(null, ErrorList.of(result.getMessage()));
  }

  @GetMapping("userTags")
  @ResponseBody // used to autocomplete when searching for an existing tag
  public AjaxReturnObject<Set<String>> getTags(
      @RequestParam(value = "tagFilter", required = false, defaultValue = "") String tagFilter) {

    if (!isBlank(tagFilter)) {
      Validate.isTrue(
          tagFilter.length() <= MAX_TAG_LENGTH,
          getText("errors.maxLength", new Object[] {getText("label.tagFilter"), MAX_TAG_LENGTH}));
    }
    User user = userManager.getAuthenticatedUserInSession();
    return new AjaxReturnObject<>(
        documentTagManager.getTagsPlusMetaForViewableELNDocuments(user, tagFilter), null);
  }

  @GetMapping("/userTagsAndOntologies")
  @ResponseBody // used to autocomplete when creating a new tag
  public AjaxReturnObject<Set<String>> getTagsAndOntologies(
      @RequestParam(value = "tagFilter", required = false, defaultValue = "") String tagFilter,
      @RequestParam(value = "pos", defaultValue = "0") String pos) {

    if (!isBlank(tagFilter)) {
      Validate.isTrue(
          tagFilter.length() <= MAX_TAG_LENGTH,
          getText("errors.maxLength", new Object[] {getText("label.tagFilter"), MAX_TAG_LENGTH}));
    }
    User user =
        userManager.getUserByUsername(
            userManager.getAuthenticatedUserInSession().getUsername(), true);
    return new AjaxReturnObject<>(
        documentTagManager.getTagsPlusOntologiesForViewableDocuments(
            user, tagFilter, Integer.parseInt(pos)),
        null);
  }

  /**
   * Creates a template from a document
   *
   * @param recordId the id of the record from which we're making a template
   * @param templateName
   * @param principal
   * @return success/failure message
   * @throws DocumentAlreadyEditedException
   * @throws AuthorizationException if user does not have copy permission on the record
   */
  @PostMapping("/saveTemplate")
  @ResponseBody
  public String saveTemplate(
      @RequestParam(value = "fieldCompositeIds[]") String fieldCompositeIds[],
      @RequestParam("recordId") Long recordId,
      @RequestParam("templateName") String templateName,
      Principal principal)
      throws DocumentAlreadyEditedException {

    User user = getUserByUsername(principal.getName());
    if (fieldCompositeIds.length < 1) {
      return getText("template.creation.errors.noFields");
    }
    List<Long> fieldIds = new ArrayList<Long>();
    for (int i = 0; i < fieldCompositeIds.length; i++) {
      String stx = fieldCompositeIds[i];
      String[] parts = stx.split("_");
      fieldIds.add(Long.parseLong(parts[1]));
    }
    StructuredDocument template =
        recordManager.createTemplateFromDocument(recordId, fieldIds, user, templateName);
    if (template == null) {
      return getText("template.creation.errors.failed");
    }
    publisher.publishEvent(createGenericEvent(user, template, AuditAction.CREATE));

    return getText("template.creation.success.confirmation");
  }

  @ResponseBody
  @GetMapping("/getPotentialWitnesses")
  public AjaxReturnObject<UserPublicInfo[]> getPotentialWitnesses(
      @RequestParam("recordId") Long recordId, Principal principal) {
    User user = getUserByUsername(principal.getName());
    Record record = recordManager.get(recordId);
    UserPublicInfo[] witnesses = signingManager.getPotentialWitnesses(record, user);
    return new AjaxReturnObject<UserPublicInfo[]>(witnesses, null);
  }

  @IgnoreInLoggingInterceptor(ignoreRequestParams = {"password"})
  @PostMapping("/ajax/proceedSigning")
  @ResponseBody
  public AjaxReturnObject<SignatureInfo> proceedSigning(
      @RequestParam("recordId") Long recordId,
      @RequestParam("statement") String statement,
      @RequestParam("witnesses[]") String witnesses[],
      @RequestParam("password") String password,
      Principal principal) {

    User signer = getUserByUsername(principal.getName());
    User signerOrOperateAsSysadmin = userManager.getOriginalUserForOperateAs(signer);
    Record record = recordManager.get(recordId);

    String errorMsg;
    if (!record.getOwner().equals(signerOrOperateAsSysadmin)) {
      errorMsg = "errors.authorization.signing";
    } else {
      errorMsg = passwordErrorCode(signingManager.isReauthenticated(signer, password));
    }
    if (errorMsg == null && signingManager.isSigned(recordId)) {
      errorMsg = "errors.authorization.document.signed";
    }
    if (errorMsg != null) {
      return new AjaxReturnObject<SignatureInfo>(null, getErrorListFromMessageCode(errorMsg));
    }

    /* Sign document and Send request to witnesses */
    SigningResult result = signingManager.signRecord(recordId, signer, witnesses, statement);
    Optional<Signature> sig = result.getSignature();
    if (!sig.isPresent()) {
      return new AjaxReturnObject<SignatureInfo>(
          null, ErrorList.of(getText("errors.signing.failed")));
    }
    return new AjaxReturnObject<SignatureInfo>(sig.get().toSignatureInfo(), null);
  }

  /** The message code for a refused password, or null when the password was right. */
  private static String passwordErrorCode(ReauthenticationResult result) {
    return switch (result) {
      case OK -> null;
      case WRONG -> "errors.password.invalid";
      case BUSY -> "errors.reauthentication.busy";
    };
  }

  @GetMapping(value = "/ajax/currentContentHash/{docId}")
  @ResponseBody
  public String getCurrentContentHash(@PathVariable("docId") Long docId, Principal principal) {
    User user = getUserByUsername(principal.getName());
    Record record = assertAccessToRecord(docId, PermissionType.READ, user);
    StructuredDocument doc = recordManager.getRecordWithFields(record.getId(), user).asStrucDoc();
    String currentHash = doc.getRecordContentHashForSigning().toHex();
    return currentHash;
  }

  @IgnoreInLoggingInterceptor(ignoreRequestParams = {"password"})
  @PostMapping("/ajax/proceedWitnessing")
  @ResponseBody
  public AjaxReturnObject<SignatureInfo> proceedWitnessing(
      @RequestParam("recordId") Long recordId,
      @RequestParam("option") Boolean option,
      @RequestParam(value = "declineMsg", required = false) String declineOption,
      @RequestParam("password") String password,
      Principal principal) {

    User witnessUser = getUserByUsername(principal.getName());

    /* 2 Check Username and Password */
    String passwordError =
        passwordErrorCode(signingManager.isReauthenticated(witnessUser, password));
    if (passwordError != null) {
      return new AjaxReturnObject<SignatureInfo>(null, getErrorListFromMessageCode(passwordError));
    }

    /* 3 Update witness */
    Witness witness = signingManager.updateWitness(recordId, witnessUser, option, declineOption);
    Record witnessed = witness.getSignature().getRecordSigned();
    auditService.notify(new GenericEvent(witnessUser, witnessed, AuditAction.WITNESSED));

    SignatureInfo info = witness.getSignature().toSignatureInfo();
    return new AjaxReturnObject<SignatureInfo>(info, null);
  }

  /**
   * Returns copy of passed content adjusted for the target field. Also duplicates RSpace field
   * elements like annotations or chemicals on database level, so the returned copy point to the new
   * copied elements, not to original ones (RSPAC-1957).
   */
  @ResponseBody
  @PostMapping(value = "/copyContentIntoField", produces = MediaType.TEXT_PLAIN_VALUE)
  public String copyContentIntoField(
      @RequestParam("content") String content,
      @RequestParam("fieldId") Long fieldId,
      Principal principal) {
    User user = userManager.getUserByUsername(principal.getName());
    String copiedContent = recordManager.copyRSpaceContentIntoField(content, fieldId, user);
    return copiedContent;
  }
}
