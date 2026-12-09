package com.researchspace.webapp.controller;

import com.researchspace.core.util.DefaultURLPaginator;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.MediaUtils;
import com.researchspace.core.util.PaginationObject;
import com.researchspace.core.util.PaginationUtil;
import com.researchspace.core.util.ResponseUtil;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.model.*;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.dtos.GalleryFilterCriteria;
import com.researchspace.model.dtos.GalleryVersionHistory;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.preference.Preference;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Breadcrumb;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.RSPath;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.model.record.RecordToFolder;
import com.researchspace.model.views.RecordCopyResult;
import com.researchspace.model.views.RecordTypeFilter;
import com.researchspace.service.DetailedRecordInformationProvider;
import com.researchspace.service.DocumentAlreadyEditedException;
import com.researchspace.service.MediaContentMismatchException;
import com.researchspace.service.MediaManager;
import com.researchspace.service.RSChemElementManager;
import com.researchspace.service.RecordDeletionManager;
import com.researchspace.service.chemistry.ChemistryClientException;
import com.researchspace.service.chemistry.ChemistryConversionRejectedException;
import com.researchspace.service.chemistry.ChemistryProvider;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.Principal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.HtmlUtils;

/** This controller handles all the operations in the gallery. */
@Controller
@RequestMapping({"/gallery", "/public/publicView/gallery"})
public class GalleryController extends BaseController {

  public static final String GALLERY_VIEW = "gallery";

  /** URL to gallery page */
  public static final String GALLERY_URL = "/" + GALLERY_VIEW;

  /** URL to gallery item */
  public static final String GALLERY_ITEM_URL = "/gallery/item";

  private static final int NUMBER_OF_RECORDS_ON_GALERY_PAGE = 20;
  private static final int MAX_FOLDER_NAME_LENGTH = 100;
  private static final int MAX_IDS_TO_PROCESS = 50;

  private @Autowired RecordDeletionManager deletionManager;
  private @Autowired MediaManager mediaManager;
  private @Autowired DetailedRecordInformationProvider infoProvider;
  private @Autowired RSChemElementManager rsChemElementManager;
  private @Autowired ChemistryProvider chemistryProvider;

  /** List Gallery folder by id of Gallery item: */
  @GetMapping("/item/{itemId}")
  public ModelAndView listGalleryFolderByItemId(
      @PathVariable("itemId") Long itemId,
      @RequestParam(name = "term", required = false) String term,
      Model model,
      Principal principal) {
    User user = userManager.getAuthenticatedUserInSession();
    Record galleryItem = recordManager.get(itemId);
    assertAuthorisation(user, galleryItem, PermissionType.READ);
    return listGalleryFolderById(galleryItem.getParent().getId(), term, model, principal);
  }

  /**
   * Gets gallery view for specific folder id. Sets up mediaType in model, so front-end can select
   * correct subgallery.
   */
  @GetMapping("/{folderId}")
  public ModelAndView listGalleryFolderById(
      @PathVariable("folderId") Long folderId,
      @RequestParam(name = "term", required = false) String term,
      Model model,
      Principal principal) {

    User user = getUserByUsername(principal.getName());
    Folder folder;
    try {
      folder = folderManager.getFolder(folderId, user);
    } catch (ObjectRetrievalFailureException | AuthorizationException ex) {
      throw new IllegalArgumentException(getText("gallery.errors.accessDenied"));
    }

    Folder galleryRootFolder = folderManager.getGalleryRootFolderForUser(user);
    RSPath pathToFolder = folder.getShortestPathToParent(galleryRootFolder);

    int numberOfParents = pathToFolder.size();
    if (numberOfParents == 0) {
      throw new IllegalArgumentException(getText("gallery.errors.folderNotInGallery"));
    }

    if (numberOfParents > 1) {
      Folder subgalleryFolder = (Folder) pathToFolder.get(1).get();

      model.addAttribute("currentFolderId", folderId);
      model.addAttribute("mediaType", subgalleryFolder.getName());
      if (!StringUtils.isBlank(term)) {
        model.addAttribute("term", term);
      }
      model.addAttribute("dmpEnabled", isDMPEnabled(user));
      Breadcrumb bcrumb = breadcrumbGenerator.generateBreadcrumb(folder, subgalleryFolder);
      model.addAttribute("galleryBcrumb", bcrumb);
    }

    return new ModelAndView(GALLERY_VIEW);
  }

  /**
   * Gets media gallery folder/file listing.
   *
   * @param mediatype the type of media to load, one of the tab names in the media gallery.
   * @param currentFolderId - the parent folder id, or 0 if we're looking up root media file
   * @param foldersOnly when true returns only folders, otherwise gallery items and folders
   * @param pgCrit pagination number
   * @param filterCriteria additional gallery filter criteria used to filter by name
   * @return AjaxReturnObject of {@link GalleryData} objects for populating media gallery.
   */
  @GetMapping("/getUploadedFiles")
  @ResponseBody
  public AjaxReturnObject<GalleryData> getUploadedFiles(
      @RequestParam("mediatype") String mediatype,
      @RequestParam("currentFolderId") long currentFolderId,
      @RequestParam(value = "foldersOnly", required = false, defaultValue = "false")
          boolean foldersOnly,
      PaginationCriteria<BaseRecord> pgCrit,
      GalleryFilterCriteria filterCriteria) {
    User user = userManager.getAuthenticatedUserInSession();
    // It's a trick to show parent folder on the
    Folder galleryItemParent = recordManager.getGalleryMediaFolderForUser(mediatype, user);

    boolean isOnRoot = isOnGalleryRoot(currentFolderId, galleryItemParent);

    GalleryData galleryData = new GalleryData(isOnRoot);
    if (isOnRoot) {
      galleryData.setItemGrandparentId(galleryItemParent.getId());
    } else {
      galleryItemParent = folderManager.getFolder(currentFolderId, user);
      if (galleryItemParent.getParent() != null) {
        galleryData.setItemGrandparentId(galleryItemParent.getParent().getId());
      } else {
        Set<RecordToFolder> parentsOfSharedFolder = galleryItemParent.getParents();
        for (RecordToFolder r2f : parentsOfSharedFolder) {
          if (r2f.getFolder().getOwner().equals(user)) {
            galleryData.setItemGrandparentId(r2f.getFolder().getId());
          }
        }
      }
    }
    galleryData.setParentId(galleryItemParent.getId());

    int numberOfRecords = getNumberOfRecordsOnGalleryPage(isOnRoot);
    pgCrit.setResultsPerPage(numberOfRecords);

    RecordTypeFilter galleryMove =
        new RecordTypeFilter(
            EnumSet.of(
                RecordType.FOLDER,
                RecordType.ROOT_MEDIA,
                RecordType.SHARED_GROUP_FOLDER_ROOT,
                RecordType.INDIVIDUAL_SHARED_FOLDER_ROOT,
                RecordType.API_INBOX),
            // excluded
            EnumSet.of(
                RecordType.NORMAL_EXAMPLE
                // removed for APiInbox
                // RecordType.SYSTEM
                ));

    RecordTypeFilter recordTypeFilter = foldersOnly ? galleryMove : RecordTypeFilter.GALLERY_FILTER;
    ISearchResults<BaseRecord> records =
        recordManager.getGalleryItems(
            galleryItemParent.getId(), pgCrit, filterCriteria, recordTypeFilter, user);
    if (records == null) {
      return new AjaxReturnObject<>(galleryData, null);
    }

    List<RecordInformation> results = new ArrayList<>();
    for (BaseRecord baseRecord : records.getResults()) {
      RecordInformation recordInfo = baseRecord.toRecordInfo();
      recordInfo =
          recordManager.decorateRecordInfo(
              recordInfo, user, galleryItemParent, isOnRoot, baseRecord, mediatype);
      results.add(recordInfo);
    }

    ISearchResults<RecordInformation> result =
        new SearchResultsImpl<>(
            results, records.getPageNumber(), records.getTotalHits(), numberOfRecords);
    log.debug("Returned data size=" + result.getResults().size());

    List<PaginationObject> linkPages =
        PaginationUtil.generatePagination(
            result.getTotalPages(),
            result.getPageNumber(),
            new DefaultURLPaginator("/filesUploaded/", null));
    result.setLinkPages(linkPages);
    galleryData.setItems(result);
    return new AjaxReturnObject<>(galleryData, null);
  }

  /**
   * This method is used to retrieve a list of image ids from the root image folder. This method is
   * used in the sketcher (Zwibbler) to load the images.
   *
   * @return AjaxReturnObject<List<Long>>
   */
  @ResponseBody
  @GetMapping("/getImageListFromRootImageFolder")
  public AjaxReturnObject<List<Long>> getImageListFromRootImageFolder() {
    User user = userManager.getAuthenticatedUserInSession();
    Folder galleryItemParent =
        recordManager.getGalleryMediaFolderForUser(MediaUtils.IMAGES_MEDIA_FLDER_NAME, user);

    PaginationCriteria<BaseRecord> pg = new PaginationCriteria<>();
    pg.setResultsPerPage(Integer.MAX_VALUE);

    ISearchResults<BaseRecord> records =
        recordManager.getGalleryItems(
            galleryItemParent.getId(), pg, null, RecordTypeFilter.GALLERY_FILTER, user);
    List<Long> results = new ArrayList<>();
    for (BaseRecord baseRecord : records.getResults()) {
      if (baseRecord instanceof EcatImage) {
        RecordInformation recordInfo = baseRecord.toRecordInfo();
        results.add(recordInfo.getId());
      }
    }

    return new AjaxReturnObject<>(results, null);
  }

  private int getNumberOfRecordsOnGalleryPage(boolean isOnRoot) {
    int numberOfRecords = NUMBER_OF_RECORDS_ON_GALERY_PAGE;
    if (!isOnRoot) {
      numberOfRecords--;
    }
    return numberOfRecords;
  }

  /**
   * Method uploads a file on the Media Gallery.
   *
   * <h3>Authorisation notes </h3>
   *
   * This will be saved in the subject's Gallery folder, so does not need explicit access control,
   * unless we're adding this to the Gallery as a side effect of DnDing into a editor, in which case
   * we assert that the subject has write permission on the field's document.
   *
   * @param selectedMediaId (optional) id of EcatMediaFile that this upload updated. if provided,
   *     fieldId should be null, as gallery updates are field-independent.
   * @param fieldId (optional) field to which the new file is uploaded
   */
  @PostMapping("/ajax/uploadFile")
  @ResponseBody
  public AjaxReturnObject<RecordInformation> uploadFile(
      @RequestParam("xfile") MultipartFile xfile, // file size limit handled in spring config
      @RequestParam(value = "selectedMediaId", required = false) Long selectedMediaId,
      @RequestParam(value = "targetFolderId", required = false) Long targetFolderId,
      @RequestParam(value = "fieldId", required = false) Long fieldId)
      throws IOException {

    if (selectedMediaId != null && fieldId != null) {
      throw new IllegalArgumentException(
          getText("gallery.errors.selectedMediaIdAndFieldIdBothProvided"));
    }

    User subject = userManager.getAuthenticatedUserInSession();
    InputStream inputStream = xfile.getInputStream();
    String originalFileName = xfile.getOriginalFilename();
    return saveMediaFile(
        inputStream, originalFileName, selectedMediaId, fieldId, targetFolderId, subject);
  }

  private AjaxReturnObject<RecordInformation> saveMediaFile(
      InputStream inputStream,
      String originalFileName,
      Long mediaFileId,
      Long fieldId,
      Long targetFolderId,
      User subject)
      throws IOException {
    if (fieldId != null
        && MediaUtils.CHEMISTRY_MEDIA_FLDER_NAME.equals(
            MediaUtils.extractFileTypeFromPath(originalFileName))
        && isChemistryEnabled(subject)) {
      try {
        inputStream = checkChemistryFileConverts(inputStream, originalFileName);
      } catch (ChemistryConversionRejectedException e) {
        String fileName = HtmlUtils.htmlEscape(originalFileName);
        return new ChemistryRejectedUpload(
            ErrorList.of(
                getText(
                    "gallery.errors.chemistryNotConvertible",
                    new Object[] {fileName, messages.getExceptionMessage(e)})));
      }
    }
    try {
      Folder targetFolder = null;
      if (targetFolderId != null) {
        Optional<Folder> optFolder = folderManager.getFolderSafe(targetFolderId, subject);
        if (optFolder.isPresent()) {
          targetFolder = optFolder.get();
        }
      }
      EcatMediaFile media =
          mediaManager.saveMediaFile(
              inputStream,
              mediaFileId,
              originalFileName,
              originalFileName,
              fieldId,
              targetFolder,
              "",
              subject);
      if (media.isChemistryFile() && fieldId == null && mediaFileId == null) {
        rsChemElementManager.generateRsChemElementForNewlyUploadedChemistryFile(
            (EcatChemistryFile) media, subject);
      }
      if (media instanceof EcatImage ecatImage) {
        media = mediaManager.getImageWithOriginalImage(ecatImage.getId(), subject);
      }
      return new AjaxReturnObject<>(media.toRecordInfo(), null);

    } catch (IllegalStateException e) {
      ErrorList errorList =
          ErrorList.of(getText("gallery.errors.saveFailed", new Object[] {e.getMessage()}));
      return new AjaxReturnObject<>(null, errorList);
    } catch (MediaContentMismatchException e) {
      return new AjaxReturnObject<>(null, ErrorList.of(messages.getExceptionMessage(e)));
    }
  }

  private boolean isChemistryEnabled(User subject) {
    IntegrationInfo info = integrationsHandler.getIntegration(subject, Preference.CHEMISTRY.name());
    return info.isAvailable() && info.isEnabled();
  }

  /**
   * Converts a chemistry file uploaded into a field the way inserting it as a structure will,
   * before anything is saved, so a file the chemistry service can't convert is never added. A
   * chemistry service that is down, doesn't answer within the conversion timeout or fails otherwise
   * doesn't block the upload.
   *
   * @return the file content, to save
   * @throws ChemistryConversionRejectedException if the chemistry service can't convert the file
   */
  private InputStream checkChemistryFileConverts(InputStream inputStream, String fileName)
      throws IOException {
    byte[] content;
    try (inputStream) {
      content = inputStream.readAllBytes();
    }
    String extension = FilenameUtils.getExtension(fileName);
    try {
      chemistryProvider.convertToDefaultFormatWithTimeout(
          chemistryProvider.toChemString(content, extension), extension);
    } catch (ChemistryConversionRejectedException e) {
      throw e;
    } catch (ChemistryClientException e) {
      log.warn("Couldn't check that chemistry file {} converts: {}", fileName, e.getMessage());
    }
    return new ByteArrayInputStream(content);
  }

  /** Error response for a field upload whose chemistry file the chemistry service can't convert. */
  public static class ChemistryRejectedUpload extends AjaxReturnObject<RecordInformation> {
    ChemistryRejectedUpload(ErrorList errors) {
      super(errors);
    }

    public boolean isChemistryRejected() {
      return true;
    }
  }

  /**
   * Called when annotating image or sketching, and loads the Gallery images into RHS of sketcher
   * bar.
   *
   * @param id the image ID
   * @throws AuthorizationException if not resource access not authorized
   */
  @GetMapping("/getViewerImage/{id}")
  public ResponseEntity<byte[]> getViewerImage(@PathVariable("id") String id) throws IOException {

    User user = userManager.getAuthenticatedUserInSession();
    long imageId = Long.parseLong(id);
    EcatImage ecatImage = recordManager.getEcatImage(imageId, true);
    assertAuthorisation(user, ecatImage, PermissionType.READ);

    try (InputStream is = getWorkingOrOriginalImgInputStream(ecatImage)) {
      final HttpHeaders headers = new HttpHeaders();
      ResponseHeaders.setContentTypeAndPreventSniffing(
          headers, ResponseHeaders.getContentTypeForImageExtension(ecatImage.getExtension()));
      setCacheTimeInBrowser(ResponseUtil.YEAR, ecatImage.getModificationDateAsDate(), headers);
      log.info("Loading viewer picture " + id);
      byte[] data = IOUtils.toByteArray(is);
      return new ResponseEntity<>(data, headers, HttpStatus.CREATED);
    }
  }

  // tries in order:
  // WorkingImageFP, Working ImageBlob, OriginalImage
  private InputStream getWorkingOrOriginalImgInputStream(EcatImage ecatImage) {
    InputStream is;
    if (ecatImage.getWorkingImageFP() != null) {
      is = getFPInputStream(ecatImage.getWorkingImageFP());
    } else if (ecatImage.getWorkingImage() != null) {
      is = new ByteArrayInputStream(ecatImage.getWorkingImage().getData());
    } else { // return the original image
      is = getFPInputStream(ecatImage.getFileProperty());
    }
    return is;
  }

  private InputStream getThumbnailImgInputStream(EcatImage ecatImage) {
    InputStream is = null;
    if (ecatImage.getThumbnailImageFP() != null) {
      is = getFPInputStream(ecatImage.getThumbnailImageFP());
    } else if (ecatImage.getImageThumbnailed() != null) {
      is = new ByteArrayInputStream(ecatImage.getImageThumbnailed().getData());
    }
    return is;
  }

  private InputStream getFPInputStream(FileProperty imgSrcFP) {
    InputStream is = null;
    Optional<FileInputStream> fis = fileStore.retrieve(imgSrcFP);
    if (fis.isPresent()) {
      is = fis.get();
    } else {
      log.error("Could not retrieve file {}", imgSrcFP.getId());
    }
    return is;
  }

  /**
   * Creates a new folder in the Gallery
   *
   * @throws AuthorizationException if no create permission in folder identified by folderId
   */
  @PostMapping("/ajax/createFolder")
  @ResponseBody
  public AjaxReturnObject<Boolean> createFolder(
      @RequestParam("parentId") Long parentId,
      @RequestParam("folderName") String folderName,
      @RequestParam(value = "isMedia", defaultValue = "false", required = false) boolean isMedia) {

    folderName = validateFolderName(folderName);
    User user = userManager.getAuthenticatedUserInSession();
    Folder newRecord = folderManager.createNewFolder(parentId, folderName, user);
    newRecord.setName(folderName);
    folderManager.save(newRecord, user);
    return new AjaxReturnObject<>(true, null);
  }

  private String validateFolderName(String folderName) {
    if (folderName.length() > MAX_FOLDER_NAME_LENGTH) {
      folderName = folderName.substring(0, MAX_FOLDER_NAME_LENGTH);
    }
    return folderName;
  }

  /**
   * This gets called from a move in the media gallery using the file tree navigator
   *
   * @return bool
   */
  @PostMapping("/ajax/moveGalleriesElements")
  @ResponseBody
  public AjaxReturnObject<Boolean> moveGalleriesElements(
      @RequestParam("filesId[]") Long[] filesId,
      @RequestParam("mediaType") String mediatype,
      @RequestParam("target") Long targetFolderId) {

    if (filesId.length > MAX_IDS_TO_PROCESS) {
      return generateTooManyItemsFailureMsg();
    }
    User user = userManager.getAuthenticatedUserInSession();

    Folder galleryItemParent = recordManager.getGalleryMediaFolderForUser(mediatype, user);

    if (isOnGalleryRoot(targetFolderId, galleryItemParent)) {
      targetFolderId = galleryItemParent.getId();
    }
    Folder target = folderManager.getFolder(targetFolderId, user);

    for (Long id : filesId) {
      if (!target.getId().equals(id)) {
        doMove(user, target, id);
      }
    }
    return new AjaxReturnObject<>(true, null);
  }

  private static boolean isOnGalleryRoot(long currentFolderId, Folder galleryItemParent) {
    // As per convention UI/Backend if the currentFolder 0 then is root folder
    return galleryItemParent.getId().equals(currentFolderId) || (currentFolderId == 0L);
  }

  private AjaxReturnObject<Boolean> generateTooManyItemsFailureMsg() {
    return new AjaxReturnObject<>(
        null,
        ErrorList.of(getText("errors.valueCount.tooMany", new Object[] {MAX_IDS_TO_PROCESS})));
  }

  private void doMove(User user, Folder target, Long id) {
    boolean isRecord = isRecord(id);
    if (isRecord) {
      recordManager.move(id, target.getId(), null, user);
    } else {
      long parentFolderId = folderManager.getFolder(id, user).getParent().getId();
      folderManager.move(id, target.getId(), parentFolderId, user);
    }
  }

  @PostMapping("/ajax/deleteElementFromGallery")
  @ResponseBody
  public AjaxReturnObject<Boolean> deleteElementFromGallery(
      @RequestParam("idsToDelete[]") Long[] idsToDelete)
      throws IllegalAddChildOperation, DocumentAlreadyEditedException {

    if (idsToDelete.length > MAX_IDS_TO_PROCESS) {
      return generateTooManyItemsFailureMsg();
    }
    User user = userManager.getAuthenticatedUserInSession();
    for (Long id : idsToDelete) {
      boolean isRecord = isRecord(id);
      if (isRecord) {
        deletionManager.deleteRecord(null, id, user);
      } else {
        deletionManager.deleteFolder(null, id, user);
      }
    }
    return new AjaxReturnObject<>(true, null);
  }

  /**
   * Gets a thumbnail image of an image in the Image section of the Gallery
   *
   * @param imageId the ecatimage id
   * @param unused this is the modification date of the file to get a thumbnail for, its important
   *     this is set to get the latest image for files which have been updated with a new version
   * @return the byte array of the image
   * @throws AuthorizationException if not resource access not authorized
   */
  @GetMapping("/getThumbnail/{id}/{unused}")
  public ResponseEntity<byte[]> getThumbnail(
      @PathVariable("id") long imageId, @PathVariable("unused") Long unused) throws IOException {
    User user = userManager.getAuthenticatedUserInSession();
    EcatImage ecatImage = recordManager.getEcatImage(imageId, true);
    assertAuthorisation(user, ecatImage, PermissionType.READ);

    try (InputStream is = getThumbnailImgInputStream(ecatImage)) {
      log.debug("Loading Thumbnail picture {}", imageId);
      byte[] data = IOUtils.toByteArray(is);
      return getResponseEntityWithImageBytes(ecatImage.getCreationDate(), data);
    }
  }

  /**
   * Gets a thumbnail image of a chemical file in the Chemistry section of the Gallery
   *
   * @param ecatChemFileId the id of the chemistry file
   * @param unused this is the modification date of the file to get a thumbnail for, its important
   *     this is set to get the latest image for files which have been updated with a new version
   * @return the byte array of the image representing the chemical
   */
  @GetMapping("/getChemThumbnail/{id}/{unused}")
  public ResponseEntity<byte[]> getChemThumbnail(
      @PathVariable("id") long ecatChemFileId, @PathVariable("unused") Long unused) {
    User user = userManager.getAuthenticatedUserInSession();
    List<RSChemElement> chemElements =
        rsChemElementManager.getRSChemElementsLinkedToFile(ecatChemFileId, user);
    if (!chemElements.isEmpty()) {
      RSChemElement chemElement = chemElements.get(0);
      log.debug("Loading Chemical Image from Chem Element: {}", chemElement.getId());
      byte[] data = chemElement.getDataImage();
      return getResponseEntityWithImageBytes(chemElement.getCreationDate(), data);

    } else {
      return null;
    }
  }

  private ResponseEntity<byte[]> getResponseEntityWithImageBytes(Date creationDate, byte[] data) {
    final HttpHeaders headers = new HttpHeaders();
    ResponseHeaders.setContentTypeAndPreventSniffing(headers, MediaType.IMAGE_JPEG);
    setCacheTimeInBrowser(ResponseUtil.YEAR, creationDate, headers);
    return new ResponseEntity<>(data, headers, HttpStatus.OK);
  }

  /**
   * Copies one or more records from Gallery, all with the same parent.
   *
   * @param idToCopy A Long [] of record ids of records to copy
   * @param newnames A String of new names for the records
   * @return A
   * @throws AuthorizationException if not resource access not authorized with 'Copy' permission
   */
  @PostMapping("/ajax/copyGalleries")
  @ResponseBody
  public AjaxReturnObject<Boolean> copyGalleries(
      @RequestParam("idToCopy[]") Long[] idToCopy,
      @RequestParam("newName[]") String[] newnames,
      Principal principal) {

    // throttle the number of items to copy in 1 go.
    if (idToCopy.length > MAX_IDS_TO_PROCESS) {
      return generateTooManyItemsFailureMsg();
    }
    User user = getUserByUsername(principal.getName());

    for (int i = 0; i < idToCopy.length; i++) {

      Long id = idToCopy[i];
      String newName = newnames[i];
      boolean isRecord = isRecord(id);

      if (isRecord) {
        Record original = recordManager.get(id);
        RecordCopyResult result = recordManager.copy(id, newName, user, null);
        Record copy = (Record) result.getCopy(original);
        log.debug(copy.getSharingACL().getString());
        // needs an addtional save here to persist the copied ACL RSPAC-1270
        recordManager.save(copy, user);

      } else {
        folderManager.copy(id, user, newName);
      }
    }
    return new AjaxReturnObject<>(true, null);
  }

  @GetMapping("/ajax/getLinkedDocuments/{mediaId}")
  @ResponseBody
  public AjaxReturnObject<List<RecordInformation>> getDocumentsLinkedToAttachment(
      @PathVariable("mediaId") Long mediaId, Principal principal) {
    // RSDEV-1329: the published view logs the anonymous guest in before serving, so requests on
    // the /public prefix normally DO carry a subject and it is the manager's guest check that
    // refuses them; the null case here is the rarer session-less request.
    // Resolved from the Principal rather than userManager.getAuthenticatedUserInSession(), which
    // calls SecurityUtils.getSubject().getSession() and so CREATES a session. This endpoint is
    // also mapped under the anon /public/** prefix, where that would let an unauthenticated
    // caller force unbounded session allocation before the refusal fires.
    User user = principal == null ? null : getUserByUsername(principal.getName());
    return new AjaxReturnObject<>(mediaManager.getIdsOfLinkedDocuments(mediaId, user), null);
  }

  /**
   * Lists every audit revision of a Gallery item, for the version-history dialog.
   *
   * <p>This is deliberately restricted to logged-in users. The class-level mapping also answers on
   * {@code /public/publicView/gallery}, which Shiro treats as {@code anon}, and viewing a published
   * document logs a real session in as the anonymous guest. That account genuinely holds read
   * permission on media linked from the published document, so the permission check below would
   * pass for it. An edit history is not part of what publishing a document shares: it would
   * disclose every past filename and description, plus the full name of every user who edited the
   * item. So the guest is refused outright rather than left to the permission check.
   *
   * @param mediaFileId the id of a Gallery item
   * @return every revision of the item; callers group these by version for display
   * @throws AuthorizationException if there is no logged-in user, if the caller is the anonymous
   *     guest, or if the item is not readable by the current user
   */
  @GetMapping("/ajax/versionHistory/{mediaFileId}")
  @ResponseBody
  public AjaxReturnObject<GalleryVersionHistory> getVersionHistory(
      @PathVariable("mediaFileId") Long mediaFileId) {

    User user = userManager.getAuthenticatedUserInSession();
    if (user == null || user.isAnonymousGuestAccount()) {
      // reaches the user through the error view, so the wording lives in the bundle
      throw new AuthorizationException(
          getText("errors.authorization.versionHistory.loginRequired"));
    }
    // throws AuthorizationException unless the item exists and is readable by this user
    EcatMediaFile mediaFile = baseRecordManager.retrieveMediaFile(user, mediaFileId);

    /*
     * Sorted here rather than in the query: the Envers query behind getRevisionsForEntity adds no
     * addOrder, so its order is incidental, but this response documents "newest revision id last"
     * and callers group on that. Sorting locally keeps that contract without changing a DAO method
     * other endpoints share.
     */
    List<AuditedEntity<EcatMediaFile>> revisions =
        new ArrayList<>(auditManager.getRevisionsForEntity(EcatMediaFile.class, mediaFile.getId()));
    revisions.sort(Comparator.comparing(revision -> revision.getRevision().longValue()));

    /*
     * A Gallery item edited many times by the same user resolves that user's full name once.
     * computeIfAbsent is deliberately not used: getFullNameByUsername returns null for a user who
     * no longer exists, and computeIfAbsent does not store a null, so the memo would keep asking
     * for exactly the username it was added to resolve once.
     */
    Map<String, String> fullNameByUsername = new HashMap<>();
    List<GalleryVersionHistory.Revision> apiRevisions = new ArrayList<>();
    for (AuditedEntity<EcatMediaFile> revision : revisions) {
      EcatMediaFile audited = revision.getEntity();
      String modifiedBy = audited.getModifiedBy();
      apiRevisions.add(
          new GalleryVersionHistory.Revision(
              revision.getRevision().longValue(),
              revision.getRevisionTypeString(),
              new GalleryVersionHistory.Item(
                  audited.getVersion(),
                  toIsoInstant(audited.getModificationDateAsDate()),
                  modifiedBy == null ? null : fullNameOf(modifiedBy, fullNameByUsername),
                  audited.getSize(),
                  audited.getName(),
                  audited.getDescription())));
    }
    return new AjaxReturnObject<>(
        new GalleryVersionHistory(apiRevisions, apiRevisions.size()), null);
  }

  /** Resolves a username's full name at most once per request, caching a null result too. */
  private String fullNameOf(String username, Map<String, String> memo) {
    if (!memo.containsKey(username)) {
      memo.put(username, userManager.getFullNameByUsername(username));
    }
    return memo.get(username);
  }

  private String toIsoInstant(Date date) {
    return date == null ? null : DateTimeFormatter.ISO_INSTANT.format(date.toInstant());
  }

  /**
   * Gets record information for a list of IDs (and revision numbers) of EcatMediaFiles
   *
   * @return a map with keys in "$id-$revision" format
   */
  @ResponseBody
  @GetMapping("/getMediaFileSummaryInfo")
  public AjaxReturnObject<Map<String, RecordInformation>> getMediaFileSummaryInfo(
      @RequestParam(value = "id[]") Long[] ids,
      @RequestParam(value = "revision[]") Long[] revisions) {

    User user = userManager.getAuthenticatedUserInSession();

    if (revisions.length != ids.length) {
      /* Spring MVC considers incoming 1-element array with empty value to be empty array,
       * so let's assume that's what happened if revisions array is empty */
      if (revisions.length == 0 && ids.length == 1) {
        revisions = new Long[] {null};
      } else {
        throw new IllegalArgumentException(getText("gallery.errors.revisionsIdsMismatch"));
      }
    }

    Map<String, RecordInformation> info = infoProvider.getRecordInformation(ids, revisions, user);
    ErrorList el = new ErrorList();
    info.entrySet().stream()
        .filter(e -> e.getValue() == null)
        .map(e -> String.format("Could not retrieve information for id-revision [%s]", e.getKey()))
        .forEach(el::addErrorMsg);
    return new AjaxReturnObject<>(info, el);
  }
}
