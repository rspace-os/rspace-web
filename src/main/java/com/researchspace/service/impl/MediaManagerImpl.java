package com.researchspace.service.impl;

import static com.researchspace.core.util.MediaUtils.AUDIO_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.CHEMISTRY_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.IMAGES_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.VIDEO_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.extractFileTypeFromPath;
import static com.researchspace.core.util.MediaUtils.getExtension;
import static com.researchspace.model.record.Folder.targetFolderIsCorrectTypeForMedia;
import static org.apache.commons.lang3.StringUtils.isBlank;

import com.axiope.search.IFileIndexer;
import com.researchspace.core.util.IoUtils;
import com.researchspace.core.util.MediaUtils;
import com.researchspace.core.util.imageutils.ImageUtils;
import com.researchspace.dao.EcatImageDao;
import com.researchspace.dao.FieldDao;
import com.researchspace.dao.RSMathDao;
import com.researchspace.dao.RecordDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.EcatAudio;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatComment;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatImageAnnotation;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.EcatVideo;
import com.researchspace.model.FileProperty;
import com.researchspace.model.ImageBlob;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.RSMath;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.model.record.DeltaType;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.ImportOverride;
import com.researchspace.model.record.LinkedFieldsToMediaRecordInitPolicy;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.RecordInformation;
import com.researchspace.service.EcatCommentManager;
import com.researchspace.service.EcatImageAnnotationManager;
import com.researchspace.service.FieldManager;
import com.researchspace.service.FolderManager;
import com.researchspace.service.IMediaFactory;
import com.researchspace.service.ImageProcessor;
import com.researchspace.service.MediaFileContentValidator;
import com.researchspace.service.MediaFileLockHandler;
import com.researchspace.service.MediaManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RSChemElementManager;
import com.researchspace.service.RecordManager;
import com.researchspace.service.ThumbnailManager;
import com.researchspace.service.chemistry.ChemistryProvider;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Service("mediaManager")
public class MediaManagerImpl implements MediaManager {

  Logger log = LoggerFactory.getLogger(MediaManagerImpl.class);

  private @Autowired RecordManager recordManager;
  private @Autowired FolderManager folderManager;
  private @Autowired EcatCommentManager commentManager;
  private @Autowired RSChemElementManager rsChemElementManager;
  private @Autowired EcatImageAnnotationManager ecatImageAnnotationManager;
  private @Autowired ChemistryProvider chemistryProvider;
  private @Autowired ThumbnailManager thumbnailMgr;
  private @Autowired ImageProcessor imageProcessor;
  private @Autowired IFileIndexer fileIndexer;

  private @Autowired IPermissionUtils permUtils;
  private @Autowired BaseRecordAdaptable recordAdapter;
  private @Autowired IMediaFactory mediaFactory;
  private @Autowired FieldManager fieldMgr;

  private @Autowired EcatImageDao ecatImageDao;
  private @Autowired FieldDao fieldDao;
  private @Autowired RSMathDao mathDao;
  private @Autowired RecordDao recordDao;

  private @Autowired BaseRecordAdaptable baseRecordAdapter;
  private @Autowired MessageSourceUtils messages;

  private final MediaFileLockHandler lockHandler = new MediaFileLockHandler();

  private @Autowired @Qualifier("compositeFileStore") FileStore fileStore;

  public void setFileStore(FileStore fileStore) {
    this.fileStore = fileStore;
  }

  @Override
  public EcatImage saveNewImage(
      String originalFileName, InputStream inputStream, User user, Folder targetFolder)
      throws IOException {
    return saveNewImage(originalFileName, inputStream, user, targetFolder, null);
  }

  @Override
  public EcatImage saveNewImage(
      String originalFileName,
      InputStream inputStream,
      User user,
      Folder targetFolder,
      ImportOverride override)
      throws IOException {
    return (EcatImage)
        saveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            targetFolder,
            null,
            user,
            override);
  }

  @Override
  public EcatImage saveEditedImage(EcatImage sourceImage, String uiBase64Image, User user)
      throws IOException {

    String newExtension = ImageUtils.getExtensionFromBase64DataImage(uiBase64Image);
    String newName =
        FilenameUtils.removeExtension(sourceImage.getName()) + "_edited." + newExtension;

    byte[] decodedBytes = ImageUtils.getImageBytesFromBase64DataImage(uiBase64Image);
    ByteArrayInputStream bais = new ByteArrayInputStream(decodedBytes);

    EcatImage newImage = saveNewImage(newName, bais, user, sourceImage.getParent());

    // set reference to originally uploaded image version
    if (sourceImage.getOriginalImage() != null) {
      newImage.setOriginalImage(sourceImage.getOriginalImage());
      newImage.setOriginalImageVersion(sourceImage.getOriginalImageVersion());
    } else {
      newImage.setOriginalImage(sourceImage);
      newImage.setOriginalImageVersion(sourceImage.getVersion());
    }
    recordDao.save(newImage);

    return newImage;
  }

  @Override
  public EcatImage saveOriginalImageLink(EcatImage image, Long originalImageId, User user) {
    if (originalImageId == null) {
      return image;
    }

    EcatImage originalImage = recordManager.getEcatImage(originalImageId, false);
    assertMediaFilePermission(user, originalImage, PermissionType.READ);

    image.setOriginalImage(originalImage);
    image.setOriginalImageVersion(originalImage.getVersion());
    return (EcatImage) recordDao.save(image);
  }

  @Override
  public EcatVideo saveNewVideo(
      String originalFileName,
      InputStream inputStream,
      User user,
      Folder targetFolder,
      ImportOverride override)
      throws IOException {
    return (EcatVideo)
        saveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            targetFolder,
            null,
            user,
            override);
  }

  @Override
  public EcatAudio saveNewAudio(
      String originalFileName,
      InputStream inputStream,
      User user,
      Folder targetFolder,
      ImportOverride override)
      throws IOException {
    return (EcatAudio)
        saveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            targetFolder,
            null,
            user,
            override);
  }

  @Override
  public EcatDocumentFile saveNewDMP(
      String originalFileName, InputStream inputStream, User user, ImportOverride override)
      throws IOException {
    return (EcatDocumentFile)
        doSaveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            null,
            null,
            user,
            override,
            MediaUtils.DMP_MEDIA_FLDER_NAME);
  }

  @Override
  public EcatDocumentFile saveNewDMPWithDescription(
      String originalFileName,
      InputStream inputStream,
      User user,
      ImportOverride override,
      String description)
      throws IOException {
    return (EcatDocumentFile)
        doSaveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            null,
            description,
            user,
            override,
            MediaUtils.DMP_MEDIA_FLDER_NAME);
  }

  @Override
  public EcatChemistryFile saveNewChemFile(
      String originalFileName,
      InputStream inputStream,
      User user,
      Folder targetFolder,
      ImportOverride override)
      throws IOException {
    return (EcatChemistryFile)
        saveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            targetFolder,
            null,
            user,
            override);
  }

  @Override
  public EcatDocumentFile saveNewDocument(
      String originalFileName,
      InputStream inputStream,
      User user,
      Folder targetFolder,
      ImportOverride override)
      throws IOException {
    return (EcatDocumentFile)
        saveMediaFile(
            inputStream,
            null,
            originalFileName,
            originalFileName,
            null,
            targetFolder,
            null,
            user,
            override);
  }

  @Override
  public EcatMediaFile saveMediaFile(
      InputStream inputStream,
      Long mediaFileId,
      String displayName,
      String originalFileName,
      Long fieldId,
      Folder targetFolder,
      String caption,
      User user,
      ImportOverride override)
      throws IOException {

    return doSaveMediaFile(
        inputStream,
        mediaFileId,
        displayName,
        originalFileName,
        fieldId,
        targetFolder,
        caption,
        user,
        override,
        null);
  }

  private EcatMediaFile doSaveMediaFile(
      InputStream inputStream,
      Long mediaFileId,
      String displayName,
      String originalFileName,
      Long fieldId,
      Folder targetFolder,
      String caption,
      User user,
      ImportOverride override,
      String mediaFolderType)
      throws IOException {
    // are we making new revision of file
    if (mediaFileId != null) {
      return updateMediaFile(mediaFileId, inputStream, originalFileName, user, null);
    }

    try (InputStream ownedInputStream = new BufferedInputStream(inputStream)) {
      String resolvedMediaFolderType =
          mediaFolderType != null ? mediaFolderType : extractFileTypeFromPath(originalFileName);
      return saveNewMediaFile(
          ownedInputStream,
          displayName,
          originalFileName,
          fieldId,
          targetFolder,
          caption,
          user,
          override,
          resolvedMediaFolderType);
    }
  }

  private EcatMediaFile saveNewMediaFile(
      InputStream inputStream,
      String displayName,
      String originalFileName,
      Long fieldId,
      Folder targetFolder,
      String caption,
      User user,
      ImportOverride override,
      String mediaFolderType)
      throws IOException {
    inputStream =
        MediaFileContentValidator.verifyContentMatchesExtension(inputStream, originalFileName);

    log.info("Saving new media file {} into {} ", originalFileName, mediaFolderType);
    // if target folder is wrong type, we'll just put in top level folder, like we do if it;s not
    // specified
    if (targetFolder != null) {
      if (!targetFolder.hasAncestorMatchingPredicate(
          targetFolderIsCorrectTypeForMedia(mediaFolderType), true)) {
        targetFolder = recordManager.getGalleryMediaFolderForUser(mediaFolderType, user);
      }

    } else {
      targetFolder = recordManager.getGalleryMediaFolderForUser(mediaFolderType, user);
    }
    assertCanAddToFolder(targetFolder, user);

    String extension = getExtension(originalFileName);
    EcatMediaFile media = null;
    if (mediaFolderType.equals(IMAGES_MEDIA_FLDER_NAME)) {
      media =
          withStagedCopy(
              inputStream,
              extension,
              tempFile -> {
                FileProperty fp;
                try (FileInputStream tempFileStream = new FileInputStream(tempFile)) {
                  fp =
                      fileStore.createAndSaveFileProperty(
                          mediaFolderType, user, originalFileName, tempFileStream);
                }
                EcatImage image =
                    mediaFactory.generateEcatImage(
                        user, fp, tempFile, extension, originalFileName, override);
                imageProcessor.transformImageBlobToFileProperty(originalFileName, user, image);
                return image;
              });
    } else {
      FileProperty fp =
          fileStore.createAndSaveFileProperty(mediaFolderType, user, originalFileName, inputStream);
      if (mediaFolderType.equals(VIDEO_MEDIA_FLDER_NAME)) {
        media = mediaFactory.generateEcatVideo(user, fp, extension, originalFileName, override);
      } else if (mediaFolderType.equals(AUDIO_MEDIA_FLDER_NAME)) {
        media = mediaFactory.generateEcatAudio(user, fp, extension, originalFileName, override);
      } else if (mediaFolderType.equals(CHEMISTRY_MEDIA_FLDER_NAME)) {
        media =
            mediaFactory.generateEcatChemistryFile(user, fp, extension, originalFileName, override);
      } else {
        // this will also include DMPs, which are always added to the top-level folder.
        media =
            mediaFactory.generateEcatDocument(
                user, fp, extension, mediaFolderType, originalFileName, override);
      }
    }
    if (media == null) {
      throw new IllegalStateException(
          messages.getMessage(
              "gallery.errors.saveFailedFile",
              new Object[] {originalFileName.split(Pattern.quote("."))[0]}));
    }

    folderManager.addChild(targetFolder.getId(), media, user);

    if (media.isEcatDocument() && !media.getFileProperty().isExternal()) {
      indexFile(media);
    }
    // if uploading into a field, we can associate uploaded file with field here
    if (fieldId != null) {
      // this will check permissions
      fieldMgr.addMediaFileLink(media.getId(), user, fieldId, false);
    }
    media.setName(displayName);
    if (!isBlank(caption)) {
      media.setDescription(caption);
    }
    recordDao.save(media); // ensure name/description are set
    return media;
  }

  @Override
  public EcatMediaFile saveMediaFile(
      InputStream inputStream,
      Long mediaFileId,
      String displayName,
      String originalFileName,
      Long fieldId,
      Folder targetFolder,
      String caption,
      User user)
      throws IOException {
    return saveMediaFile(
        inputStream,
        mediaFileId,
        displayName,
        originalFileName,
        fieldId,
        targetFolder,
        caption,
        user,
        null);
  }

  @Override
  public EcatMediaFile updateMediaFile(
      Long mediaFileId, InputStream inputStream, String updatedFileName, User user, String lockId)
      throws IOException {

    try (InputStream ownedInputStream = new BufferedInputStream(inputStream)) {
      return updateMediaFileWithOwnedStream(
          mediaFileId, ownedInputStream, updatedFileName, user, lockId);
    }
  }

  private EcatMediaFile updateMediaFileWithOwnedStream(
      Long mediaFileId, InputStream inputStream, String updatedFileName, User user, String lockId)
      throws IOException {

    BaseRecord recToUpdate =
        recordManager.getRecordWithLazyLoadedProperties(
            mediaFileId, user, new LinkedFieldsToMediaRecordInitPolicy(), true);

    if (!recToUpdate.isMediaRecord()) {
      throw new IllegalArgumentException(
          messages.getMessage("gallery.errors.notAMediaRecord", new Object[] {mediaFileId}));
    }

    String currentLock = lockHandler.getLock(recToUpdate.getGlobalIdentifier());
    if (!StringUtils.isBlank(currentLock) && !currentLock.equals(lockId)) {
      throw new IllegalStateException(messages.getMessage("gallery.errors.fileLocked"));
    }

    EcatMediaFile media = (EcatMediaFile) recToUpdate;
    assertMediaFilePermission(user, media, PermissionType.WRITE);

    String oldExtension = media.getExtension();
    String newExtension = getExtension(updatedFileName);
    if (!isNewFileExtensionAllowed(oldExtension, newExtension)) {
      throw new IllegalArgumentException(
          messages.getMessage(
              "gallery.errors.extensionChangeNotAllowed",
              new Object[] {oldExtension, newExtension}));
    }
    inputStream =
        MediaFileContentValidator.verifyContentMatchesExtension(inputStream, updatedFileName);

    log.debug("Updating existing media file {}", mediaFileId);
    String fileType = extractFileTypeFromPath(updatedFileName);

    FileProperty newFileProperty;
    if (media.isImage()) {
      // delete pre-exitsting thumbnails before we start generating new ones
      thumbnailMgr.deleteImageThumbnails((EcatImage) media, user);
      newFileProperty =
          withStagedCopy(
              inputStream,
              media.getExtension(),
              tempFile -> {
                FileProperty fp;
                try (FileInputStream tempFileStream = new FileInputStream(tempFile)) {
                  fp =
                      fileStore.createAndSaveFileProperty(
                          fileType, user, updatedFileName, tempFileStream);
                }
                EcatImage mediaAsImage = (EcatImage) media;
                mediaFactory.updateEcatImageWithUploadedFileDetails(
                    mediaAsImage, tempFile, fp, media.getExtension());
                imageProcessor.transformImageBlobToFileProperty(
                    mediaAsImage.getFileName(), user, mediaAsImage);
                return fp;
              });
    } else {
      newFileProperty =
          fileStore.createAndSaveFileProperty(fileType, user, updatedFileName, inputStream);
    }

    // reset doc-type attachment thumbnail to force re-generation on next request
    if (media.isEcatDocument()) {
      ((EcatDocumentFile) media).setThumbNail(null);
    }

    // Update the RSChemElements associated with this chemistry file
    if (media.isChemistryFile()) {
      rsChemElementManager.updateAssociatedChemElements(
          (EcatChemistryFile) media, newFileProperty, user);
    }

    media.setName(updatedFileName);
    media.setFileProperty(newFileProperty);
    media.setSize(Long.parseLong(newFileProperty.getFileSize()));
    media.setFileName(newFileProperty.getFileName());
    media.setModificationDate(new Date());
    media.setModifiedBy(user.getUsername());
    media.setExtension(newExtension);
    media.setVersion(media.getVersion() + 1);
    recordDao.save(media);

    if (media.isEcatDocument()) {
      indexFile(media);
    }
    updateRevisionOfLinkedDocuments(media, user);

    return media;
  }

  interface StagedFileAction<T> {
    T apply(File staged) throws IOException;
  }

  private static final List<String> STAGING_EXTENSIONS =
      List.of("tif", "tiff", "jpeg", "jpg", "gif", "png", "bmp");

  /**
   * Copies {@code in} into a new file in the secure temp directory, runs {@code action} on it and
   * then deletes the file, also when the action fails.
   */
  <T> T withStagedCopy(InputStream in, String extension, StagedFileAction<T> action)
      throws IOException {
    File staged =
        File.createTempFile(
            "rspaceUpload",
            stagingSuffix(extension),
            IoUtils.createOrGetSecureTempDirectory().toFile());
    try {
      try (FileOutputStream fos = new FileOutputStream(staged)) {
        IOUtils.copy(in, fos);
      }
      return action.apply(staged);
    } finally {
      try {
        Files.deleteIfExists(staged.toPath());
      } catch (IOException e) {
        log.warn("Could not delete staging file {}", staged, e);
      }
    }
  }

  /** Keeps user-supplied names out of the staging path: only a known image extension is used. */
  static String stagingSuffix(String extension) {
    for (String known : STAGING_EXTENSIONS) {
      if (known.equalsIgnoreCase(extension)) {
        return "." + known;
      }
    }
    return ".tmp";
  }

  private boolean isNewFileExtensionAllowed(String oldExtension, String newExtension) {
    String oldExtensionLC = StringUtils.lowerCase(oldExtension);
    String newExtensionLC = StringUtils.lowerCase(newExtension);
    if (oldExtensionLC.equals(newExtensionLC)) {
      return true;
    }
    if ("doc".equals(oldExtensionLC) && "docx".equals(newExtensionLC)
        || "csv".equals(oldExtensionLC) && "xlsx".equals(newExtensionLC)
        || "xls".equals(oldExtensionLC) && "xlsx".equals(newExtensionLC)
        || "pps".equals(oldExtensionLC) && "pptx".equals(newExtensionLC)
        || "ppt".equals(oldExtensionLC) && "pptx".equals(newExtensionLC)) {
      return true; // RSPAC-1828
    }
    return false;
  }

  private void updateRevisionOfLinkedDocuments(EcatMediaFile media, User user) {
    // force update of connected documents
    Set<BaseRecord> connectedRecords = baseRecordAdapter.getAsBaseRecord(media, true);
    for (BaseRecord br : connectedRecords) {
      if (br.isStructuredDocument() && !br.isSigned()) {
        recordManager.forceVersionUpdate(
            br.getId(),
            DeltaType.ATTACHMENT_CHG,
            DeltaType.ATTACHMENT_CHG + "-" + media.getId(),
            user);
      }
    }
  }

  private void assertCanAddToFolder(Folder parent, User user) {
    if (!permUtils.isPermitted(parent, PermissionType.WRITE, user)) {
      throw new AuthorizationException(
          messages.getMessage(
              "errors.authorization.failure.addToFolder", new Object[] {user.getUsername()}));
    }
  }

  private void indexFile(EcatMediaFile ecatDocFile) {
    try {
      URI uri = new URI(ecatDocFile.getFileUri());
      File iFile = new File(uri);
      if (fileIndexer.accept(iFile)) {
        fileIndexer.indexFile(iFile);
      }
    } catch (URISyntaxException | IOException e) {
      log.error("Exception on indexing ecatDocFile " + ecatDocFile.getId(), e);
    }
  }

  private Field getFieldAndAssertAuthorised(long fieldId, User subject, String failureMessageKey) {
    Field field = fieldDao.get(fieldId);
    if (!permUtils.isPermitted(field.getStructuredDocument(), PermissionType.WRITE, subject)) {
      throw new AuthorizationException(
          messages.getMessage(failureMessageKey, new Object[] {subject.getUsername()}));
    }
    return field;
  }

  @Override
  public RSMath saveMath(String svg, long fieldId, String latex, Long mathId, User subject) {
    Field field =
        getFieldAndAssertAuthorised(
            fieldId, subject, "errors.authorization.failure.saveMathEquation");
    RSMath math = null;
    byte[] svgBytes = svg.getBytes(StandardCharsets.UTF_8);
    ImageBlob svgByteBlob = new ImageBlob(svgBytes);
    if (mathId != null) {
      math = mathDao.get(mathId);
      Optional<BaseRecord> mathRecord = recordAdapter.getAsBaseRecord(math);
      if (mathRecord.isEmpty()
          || !permUtils.isPermitted(mathRecord.get(), PermissionType.WRITE, subject)) {
        throw new AuthorizationException(
            messages.getMessage(
                "errors.authorization.failure.saveMathEquation",
                new Object[] {subject.getUsername()}));
      }
      math.setLatex(latex);
      math.setMathSvg(svgByteBlob);
    } else {
      math = new RSMath(svgBytes, latex, field);
      math.setRecord(field.getStructuredDocument());
    }
    return mathDao.save(math);
  }

  @Override
  public RSChemElement importChemElement(
      InputStream dataImageIS,
      String chem,
      ChemElementsFormat format,
      long fieldId,
      Record record,
      Long ecatChemFieldId)
      throws IOException {
    byte[] data = IOUtils.toByteArray(dataImageIS);
    RSChemElement rsChemElement =
        RSChemElement.builder()
            .dataImage(data)
            .chemElements(chem)
            .chemElementsFormat(format)
            .parentId(fieldId)
            .record(record)
            .ecatChemFileId(ecatChemFieldId)
            .build();
    return rsChemElementManager.save(rsChemElement, null);
  }

  @Override
  public RSMath importMathElement(
      InputStream inputStream, String latex, long fieldId, Record record) throws IOException {
    byte[] data = IOUtils.toByteArray(inputStream);
    RSMath rsMathElement = new RSMath(data, latex, fieldDao.load(fieldId));
    rsMathElement.setRecord(record);
    mathDao.save(rsMathElement);
    inputStream.close();
    return rsMathElement;
  }

  @Override
  public EcatComment insertEcatComment(String fieldId, String comment, User user) {
    Field field = fieldDao.get(Long.valueOf(fieldId));
    EcatComment ecatComment = new EcatComment(field.getId(), field.getStructuredDocument(), user);
    assertEditPermissionOnComment(user, ecatComment);
    commentManager.addComment(ecatComment);
    EcatCommentItem item = new EcatCommentItem(ecatComment, comment, user);
    commentManager.addCommentItem(ecatComment, item);
    return ecatComment;
  }

  private void assertEditPermissionOnComment(User user, EcatComment ecatComment) {
    if (!permUtils.isPermitted(ecatComment.getRecord(), PermissionType.WRITE, user)) {
      throw new AuthorizationException(
          messages.getMessage(
              "errors.authorization.failure.insertComment", new Object[] {user.getUsername()}));
    }
  }

  @Override
  public EcatComment addEcatComment(String fieldId, String commentId, String comment, User user) {
    EcatComment ecatComment =
        commentManager.getEcatComment(Long.parseLong(commentId), Long.parseLong(fieldId), user);
    assertEditPermissionOnComment(user, ecatComment);
    EcatCommentItem item = new EcatCommentItem(ecatComment, comment, user);
    commentManager.addCommentItem(ecatComment, item);
    return ecatComment;
  }

  @Override
  public EcatImageAnnotation saveSketch(
      String annotations,
      String imageBase64,
      String sketchId,
      long fieldId,
      Record record,
      User subject)
      throws IOException {
    EcatImageAnnotation ecatImageAnnotation = null;
    if (!sketchId.isEmpty()) {
      ecatImageAnnotation = ecatImageAnnotationManager.get(Long.parseLong(sketchId), subject);
    }
    BaseRecord target =
        ecatImageAnnotation == null
            ? record
            : recordManager.get(ecatImageAnnotation.getRecord().getId());
    assertCanEditAnnotation(target, subject, "errors.authorization.failure.saveSketch");

    Base64 dec = new Base64();
    byte[] decodedBytes = dec.decode(imageBase64.split(",")[1]);

    BufferedImage bufferedImage = getImageFromBytes(decodedBytes);

    if (ecatImageAnnotation != null) {
      // we modify an already existing annotation
      ecatImageAnnotation.setData(decodedBytes);
      ecatImageAnnotation.setAnnotations(annotations);
    } else {
      ecatImageAnnotation = new EcatImageAnnotation(fieldId, record, decodedBytes, annotations);
    }
    if (bufferedImage != null) {
      ecatImageAnnotation.setHeight(bufferedImage.getHeight());
      ecatImageAnnotation.setWidth(bufferedImage.getWidth());
    }
    ecatImageAnnotationManager.save(ecatImageAnnotation, subject);
    return ecatImageAnnotation;
  }

  /**
   * Sketches and image annotations are edits to the document, so they need WRITE: READ is granted
   * to every user (and the anonymous guest) on a published document.
   */
  private void assertCanEditAnnotation(BaseRecord target, User subject, String messageKey) {
    if (subject == null
        || target == null
        || !permUtils.isPermitted(target, PermissionType.WRITE, subject)) {
      throw new AuthorizationException(
          messages.getMessage(
              messageKey,
              new Object[] {
                subject == null ? RecordGroupSharing.ANONYMOUS_USER : subject.getUsername()
              }));
    }
  }

  private BufferedImage getImageFromBytes(byte[] decodedBytes) throws IOException {
    BufferedImage bufferedImage = null;
    try (ByteArrayInputStream bis = new ByteArrayInputStream(decodedBytes)) {
      bufferedImage = ImageIO.read(bis);
    }
    return bufferedImage;
  }

  @Override
  public EcatImageAnnotation importSketch(
      InputStream inputStream, String annotations, long fieldId, Record record) throws IOException {

    byte[] data = IOUtils.toByteArray(inputStream);
    EcatImageAnnotation ecatImageAnnotation =
        new EcatImageAnnotation(fieldId, record, data, annotations);
    ecatImageAnnotationManager.save(ecatImageAnnotation, null);
    inputStream.close();
    return ecatImageAnnotation;
  }

  @Override
  public EcatImageAnnotation saveImageAnnotation(
      String annotations,
      String imageBase64,
      long parentId,
      Record record,
      long imageId,
      User subject)
      throws IOException {
    EcatImageAnnotation ecatImageAnnotation =
        ecatImageAnnotationManager.getByParentIdAndImageId(parentId, imageId, subject);
    BaseRecord target =
        ecatImageAnnotation == null
            ? record
            : recordAdapter.getAsBaseRecord(ecatImageAnnotation).orElse(null);
    assertCanEditAnnotation(target, subject, "errors.authorization.failure.saveAnnotation");

    Base64 dec = new Base64();
    byte[] decodedBytes = dec.decode(imageBase64.split(",")[1]);

    BufferedImage bufferedImage = getImageFromBytes(decodedBytes);

    boolean updatingExistingAnnotation = false;
    if (ecatImageAnnotation != null) {
      updatingExistingAnnotation = true;
      ecatImageAnnotation.setData(decodedBytes);
      ecatImageAnnotation.setAnnotations(annotations);
    } else {
      ecatImageAnnotation = new EcatImageAnnotation(parentId, record, decodedBytes, annotations);
      ecatImageAnnotation.setImageId(imageId);
    }

    if (bufferedImage != null) {
      ecatImageAnnotation.setHeight(bufferedImage.getHeight());
      ecatImageAnnotation.setWidth(bufferedImage.getWidth());
    }
    ecatImageAnnotationManager.save(ecatImageAnnotation, subject);

    if (updatingExistingAnnotation) {
      // force revision AFTER we've saved the annotation - the document revision will be >
      // than the annotation revision
      //	recordManager.forceVersionUpdate(parentId, DeltaType.IMAGE_ANNOTATION, null);
    }

    return ecatImageAnnotation;
  }

  @Override
  public EcatImageAnnotation importImageAnnotation(
      InputStream inputStream, String annotations, long fieldId, Record record, long imageId)
      throws IOException {

    byte[] data = IOUtils.toByteArray(inputStream);
    EcatImageAnnotation ecatImageAnnotation =
        new EcatImageAnnotation(fieldId, record, data, annotations);
    ecatImageAnnotation.setImageId(imageId);
    ecatImageAnnotationManager.save(ecatImageAnnotation, null);
    inputStream.close();

    return ecatImageAnnotation;
  }

  @Override
  public EcatImage getImage(Long imageId, User user, boolean includeBytes) {
    EcatImage img = ecatImageDao.get(imageId);
    assertMediaFilePermission(user, img, PermissionType.READ);
    if (includeBytes) {
      if (img.getImageThumbnailed() != null) {
        img.getImageThumbnailed().getData();
      }
      if (img.getWorkingImage() != null) {
        img.getWorkingImage().getData();
      }
    }
    return img;
  }

  @Override
  public EcatImage getImageWithOriginalImage(Long imageId, User user) {
    EcatImage img = ecatImageDao.getWithOriginalImage(imageId);
    assertMediaFilePermission(user, img, PermissionType.READ);
    return img;
  }

  private void assertMediaFilePermission(User user, EcatMediaFile media, PermissionType permType) {
    if (!permUtils.isRecordAccessPermitted(user, media, permType)) {
      throw new AuthorizationException(
          messages.getMessage(
              "errors.authorization.failure.accessMediaFile",
              new Object[] {user.getUsername(), media.getId()}));
    }
  }

  @Override
  public List<RecordInformation> getIdsOfLinkedDocuments(Long mediaFileId, User user) {
    // RSDEV-1329: fail closed — null user, the anonymous published-view guest, unknown id and
    // no-READ are indistinguishable.
    // Note: recordDao is a GenericDao<Record, Long> and Folder extends BaseRecord rather than
    // Record, so a folder id does not resolve to an EcatMediaFile and fails closed here —
    // intended on this endpoint, but a trap if this shape is reused where folder ids are
    // legitimate.
    if (user == null || user.isAnonymousGuestAccount()) {
      throw refuseListing(user, mediaFileId);
    }
    EcatMediaFile media =
        recordDao
            .getSafeNull(mediaFileId)
            .filter(EcatMediaFile.class::isInstance)
            .map(EcatMediaFile.class::cast)
            .orElseThrow(() -> refuseListing(user, mediaFileId));
    if (!permUtils.isRecordAccessPermitted(user, media, PermissionType.READ)) {
      throw refuseListing(user, mediaFileId);
    }

    // READ on the media file does not imply READ on every linking document. Unreadable rows are
    // replaced by an owner-only placeholder rather than dropped, matching
    // DetailedRecordInformationProvider.getLinkedByRecords and the contract the frontend relies on
    // (modules/workspace/schema.ts: absent id/oid marks a private row, rendered as
    // "N private docs belonging to <owner>").
    // De-duplicated by document id first: LINKED_DOCS_QUERY has no `distinct`, so a document
    // embedding this file in two fields yields two rows and would be counted as two private
    // documents.
    Map<Long, RecordInformation> distinctByDocId = new LinkedHashMap<>();
    for (RecordInformation info : recordDao.getInfosOfDocumentsLinkedToMediaFile(mediaFileId)) {
      distinctByDocId.putIfAbsent(info.getId(), info);
    }
    Map<Long, Record> byId =
        recordDao.getRecordsById(List.copyOf(distinctByDocId.keySet())).stream()
            .collect(Collectors.toMap(Record::getId, Function.identity(), (a, b) -> a));
    return distinctByDocId.values().stream()
        .map(info -> toReadableOrPlaceholder(info, byId.get(info.getId()), user))
        .flatMap(Optional::stream)
        .toList();
  }

  /**
   * One refusal for every branch of {@link #getIdsOfLinkedDocuments}. The AJAX error view echoes
   * exception messages, so an absent media file, an inaccessible one and a missing subject must all
   * produce the same text: a distinct message would let a caller use the endpoint as an existence
   * oracle. Kept as a single factory so a later edit cannot make one branch diverge (RSDEV-1329).
   */
  private AuthorizationException refuseListing(User user, Long mediaFileId) {
    return new AuthorizationException(
        messages.getMessage(
            "errors.authorization.failure.listLinkedDocuments",
            new Object[] {
              user == null ? RecordGroupSharing.ANONYMOUS_USER : user.getUsername(), mediaFileId
            }));
  }

  private Optional<RecordInformation> toReadableOrPlaceholder(
      RecordInformation info, Record doc, User user) {
    // A linked id that no longer resolves to a Record cannot be shown to be readable, and there is
    // no owner to attribute a private row to, so it is omitted rather than emitted as an
    // unattributable "private doc belonging to <blank>" (RSDEV-1329).
    if (doc == null) {
      return Optional.empty();
    }
    // isPermitted, not isRecordAccessPermitted: the latter ORs in isPermittedViaMediaLinksToRecords
    // which grants READ on a record via anything it links to. That fallback is correct for the
    // media file itself (above) but on a LINKING document it would re-open the leak these
    // placeholders exist to close.
    if (permUtils.isPermitted(doc, PermissionType.READ, user)) {
      info.setOid(new GlobalIdentifier(GlobalIdPrefix.SD, info.getId()));
      return Optional.of(info);
    }
    RecordInformation ownersInfo = new RecordInformation();
    // full name only: the username is a login identifier, and no consumer of the placeholder
    // reads it (RSDEV-1329)
    ownersInfo.setOwnerFullName(doc.getOwner().getFullName());
    return Optional.of(ownersInfo);
  }

  @Override
  public MediaFileLockHandler getLockHandler() {
    return lockHandler;
  }
}
