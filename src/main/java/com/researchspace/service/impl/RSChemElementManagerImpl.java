package com.researchspace.service.impl;

import com.researchspace.core.util.imageutils.ImageUtils;
import com.researchspace.dao.FieldDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.linkedelements.FieldParser;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.ChemSearchedItem;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.FileProperty;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.dtos.chemistry.ChemElementDataDto;
import com.researchspace.model.dtos.chemistry.ChemicalDataDTO;
import com.researchspace.model.dtos.chemistry.ChemicalExportFormat;
import com.researchspace.model.dtos.chemistry.ChemicalExportType;
import com.researchspace.model.dtos.chemistry.ChemicalImageDTO;
import com.researchspace.model.dtos.chemistry.ChemicalSearchResultsDTO;
import com.researchspace.model.dtos.chemistry.ElementalAnalysisDTO;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.AuditManager;
import com.researchspace.service.ChemSource;
import com.researchspace.service.EcatChemistryFileManager;
import com.researchspace.service.FieldManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.PreparedChemData;
import com.researchspace.service.PreparedChemData.Kind;
import com.researchspace.service.PreparedChemData.RepeatCopy;
import com.researchspace.service.RSChemElementManager;
import com.researchspace.service.chemistry.ChemistryProvider;
import com.researchspace.service.chemistry.DeferredChemistryIndexWrites;
import com.researchspace.service.chemistry.NewChemImageTracker;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.Setter;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("rsChemElementManager")
@Transactional
public class RSChemElementManagerImpl extends GenericManagerImpl<RSChemElement, Long>
    implements RSChemElementManager {

  protected @Autowired AuditManager auditManager;
  private @Autowired RSChemElementDao rsChemElementDao;
  private @Autowired EcatChemistryFileManager chemistryFileManager;
  private @Autowired BaseRecordAdaptable recordAdapter;
  private @Autowired FieldManager fieldManager;
  private @Autowired IPermissionUtils permissionUtils;
  private @Autowired FieldParser fieldParser;
  private @Autowired FieldManager fieldMgr;
  private @Autowired FieldDao fieldDao;
  private @Autowired RichTextUpdater textUpdater;
  private @Autowired MessageSourceUtils messages;
  private @Autowired IPermissionUtils permUtils;
  private @Autowired @Qualifier("compositeFileStore") FileStore fileStore;
  private @Autowired ChemistryProvider chemistryProvider;

  private static final String SAVE_CHEM_STRUCTURE_FAILURE =
      "errors.authorization.failure.saveChemicalStructure";
  private static final int API_CHEM_IMAGE_SIZE = 1000;

  public RSChemElementManagerImpl(@Autowired RSChemElementDao dao) {
    super(dao);
  }

  public void setFileStore(FileStore fileStore) {
    this.fileStore = fileStore;
  }

  @Override
  public RSChemElement get(long id, User user) {
    RSChemElement chem = rsChemElementDao.get(id);
    Optional<BaseRecord> br = recordAdapter.getAsBaseRecord(chem);
    if (br.isEmpty() || !permissionUtils.isPermitted(br.get(), PermissionType.READ, user)) {
      throw new AuthorizationException(
          "Unauthorised attempt by user ["
              + user.getUsername()
              + "] to access chem element with id ["
              + id
              + "]");
    }
    return chem;
  }

  @Override
  public RSChemElement getRevision(long id, Long revisionId, User user) {
    RSChemElement latestChem = get(id, user); // checks permission
    if (revisionId == null) {
      return latestChem;
    }

    RSChemElement revisionChem = null;
    AuditedEntity<RSChemElement> audited =
        auditManager.getObjectForRevision(RSChemElement.class, id, revisionId);
    if (audited != null) {
      revisionChem = audited.getEntity();
      if (revisionChem.getImageFileProperty() != null) {
        revisionChem.getImageFileProperty().getFileName(); // init lazy-loaded relation
      }
    }
    return revisionChem;
  }

  @Override
  public RSChemElement save(RSChemElement rsChemElement, User user) {
    RSChemElement savedToDB = rsChemElementDao.save(rsChemElement);
    Optional<DeferredChemistryIndexWrites> deferred = DeferredChemistryIndexWrites.current();
    if (deferred.isPresent()) {
      // an API field save: index after the commit, so a rollback leaves no index entry.
      // Both providers return the element unchanged, so there is nothing to save back.
      deferred.get().add(savedToDB, chemistryProvider);
      return savedToDB;
    }
    RSChemElement chemistrySaved = chemistryProvider.save(savedToDB);
    return rsChemElementDao.save(chemistrySaved);
  }

  @Override
  public void delete(long id, User user) throws Exception {
    rsChemElementDao.remove(id);
  }

  @Value("${chemistry.search.chemIdsDbQuery.pageSize:1000}")
  @Setter
  private Integer chemSearchChemIdsPageSize = 1000;

  @Override
  public List<ChemSearchedItem> search(
      String chemQuery, String searchType, int searchResultLimit, User subject) {

    ChemicalSearchResultsDTO chemServiceResults = chemistryProvider.search(chemQuery, searchType);
    List<Long> chemServiceResultIds = chemServiceResults.getChemicalHits();
    int chemServiceTotalHits = chemServiceResultIds.size();
    log.info("Chemical service search reported " + chemServiceTotalHits + " hits");

    List<ChemSearchedItem> foundResults = new ArrayList<>();
    int chemIdsProcessedPages = 0;

    for (int fromIndex = 0, toIndex, currentResultsLimit = searchResultLimit;
        (fromIndex < chemServiceTotalHits) && (currentResultsLimit > 0);
        chemIdsProcessedPages++) {

      toIndex = fromIndex + chemSearchChemIdsPageSize;
      if (toIndex > chemServiceTotalHits) {
        toIndex = chemServiceTotalHits;
      }
      List<Long> idsPageToProcess = chemServiceResultIds.subList(fromIndex, toIndex);
      List<RSChemElement> possibleResults =
          rsChemElementDao.getChemElementsForReadOnlyAndClearDBSession(idsPageToProcess);
      foundResults.addAll(
          getFilteredChemSearchedItems(possibleResults, currentResultsLimit, subject));

      currentResultsLimit = searchResultLimit - foundResults.size();
      fromIndex += chemSearchChemIdsPageSize;
    }

    if (chemIdsProcessedPages > 10) {
      log.warn(
          "Processed "
              + chemIdsProcessedPages
              + " pages of chemIds before results were "
              + "collected, consider increasing chemIdsPageSize property for better performance");
    }

    return foundResults;
  }

  /**
   * Given a list of RSChemElement raw search hits, filters by permission, deletion and presence of
   * link in text field to ensure that returned hits are relevant.
   *
   * @param chemElementsList
   * @param searchResultLimit optional, size of results at which we stop searching further
   * @param user
   * @return
   */
  private List<ChemSearchedItem> getFilteredChemSearchedItems(
      List<RSChemElement> chemElementsList, Integer searchResultLimit, User user) {

    if (searchResultLimit <= 0) {
      return List.of();
    }
    List<ChemSearchedItem> searchResult = new ArrayList<>();
    for (RSChemElement rsChemElement : chemElementsList) {
      addGalleryFileToSearchResults(user, searchResult, rsChemElement);

      Long fieldId = rsChemElement.getParentId();
      // fieldId will be null for snippets and gallery files not inserted into a doc yet
      if (fieldId != null) {
        Field field = getField(user, rsChemElement, fieldId);
        if (field != null) {
          StructuredDocument structuredDocument = field.getStructuredDocument();
          boolean isPermitted =
              structuredDocument != null
                  && isNotDeletedForUser(structuredDocument, user)
                  && permissionUtils.isPermitted(
                      (BaseRecord) structuredDocument, PermissionType.READ, user);

          if (isPermitted) {
            if (fieldParser.hasChemElement(rsChemElement.getId(), field.getFieldData())) {
              addStructuredDocumentToSearchResults(
                  user, searchResult, rsChemElement, structuredDocument);
            }
          }
        }
      }

      if (searchResultLimit != null && (searchResult.size() >= searchResultLimit)) {
        break;
      }
    }

    return searchResult;
  }

  private Field getField(User user, RSChemElement rsChemElement, Long fieldId) {
    Optional<Field> field;
    try {
      field = fieldManager.get(fieldId, user);
    } catch (DataAccessException ex) {
      log.warn(
          "Could not find this field with id [{}] for chemElement [{}],  maybe is a snippet or"
              + " gallery file?",
          fieldId,
          rsChemElement.getId());
      return null;
    }
    // sanity check
    if (field.isEmpty() || field.get().getFieldData() == null) {
      return null;
    }
    return field.get();
  }

  private void addGalleryFileToSearchResults(
      User user, List<ChemSearchedItem> lstChemSearchedItems, RSChemElement rsChemElement) {
    if (rsChemElement.getEcatChemFileId() != null) {
      EcatChemistryFile chemistryFile = chemistryFileManager.get(rsChemElement.getEcatChemFileId());
      if (chemistryFile != null && isNotDeletedForUser(chemistryFile, user)) {
        if (permissionUtils.isPermitted(chemistryFile, PermissionType.READ, user)) {
          ChemSearchedItem chemSearchedItem = new ChemSearchedItem();
          chemSearchedItem.setChemId(rsChemElement.getId());
          chemSearchedItem.setRecordId(chemistryFile.getId());
          chemSearchedItem.setRecordName(chemistryFile.getName());
          chemSearchedItem.setRecord(chemistryFile);
          if (!containsEcatChemFileId(lstChemSearchedItems, chemistryFile.getId())) {
            lstChemSearchedItems.add(chemSearchedItem);
          }
        }
      }
    }
  }

  /**
   * Helper method to check whether a list of {@link ChemSearchedItem} already contains an {@link
   * ChemSearchedItem} with the given {@link EcatChemistryFile} id, this is to prevent duplication
   * of the same gallery file appearing in search results.
   *
   * @param chemSearchedItems The list opf ChemSearchedItem to check
   * @param ecatChemFileId the EcatChemistryFile id to to check with
   * @return true if the list contains an ChemSearchedItem with the EcatChemistryFileId or false
   *     otherwise
   */
  public boolean containsEcatChemFileId(
      final List<ChemSearchedItem> chemSearchedItems, final Long ecatChemFileId) {
    return chemSearchedItems.stream().anyMatch(o -> o.getRecordId().equals(ecatChemFileId));
  }

  private void addStructuredDocumentToSearchResults(
      User user,
      List<ChemSearchedItem> lstChemSearchedItems,
      RSChemElement rsChemElement,
      StructuredDocument structuredDocument) {

    ChemSearchedItem chemSearchedItem = new ChemSearchedItem();
    chemSearchedItem.setChemId(rsChemElement.getId());
    chemSearchedItem.setRecordId(structuredDocument.getId());
    chemSearchedItem.setRecordName(structuredDocument.getName());
    chemSearchedItem.setRecord(structuredDocument);
    if (!lstChemSearchedItems.contains(chemSearchedItem)) {
      lstChemSearchedItems.add(chemSearchedItem);
    }
  }

  public boolean isNotDeletedForUser(BaseRecord baseRecord, User user) {
    return !baseRecord.isDeleted() && !baseRecord.isDeletedForUser(user);
  }

  @Override
  public Optional<ElementalAnalysisDTO> getInfo(String chem) {
    return chemistryProvider.getProperties(chem);
  }

  @Override
  public RSChemElement saveChemElement(ChemicalDataDTO chemical, User subject) throws IOException {

    // image not generated on front-end therefore generate here
    if (chemical.getImageBase64() == null || chemical.getImageBase64().isEmpty()) {
      ChemicalExportFormat outputFormat =
          ChemicalExportFormat.builder()
              .exportType(ChemicalExportType.PNG)
              .width(500)
              .height(500)
              .build();
      byte[] imageBytes =
          chemistryProvider.exportToImage(
              chemical.getChemElements(), chemical.getChemElementsFormat(), outputFormat);
      String base64Image = ImageUtils.getBase64DataImageFromImageBytes(imageBytes, "png");
      chemical.setImageBase64(base64Image);
    }

    Field field =
        getFieldAndAssertAuthorised(
            chemical.getFieldId(), subject, "errors.authorization.failure.saveChemicalStructure");
    byte[] decodedBytes = ImageUtils.getImageBytesFromBase64DataImage(chemical.getImageBase64());

    RSChemElement rsChemElement = null;
    if (chemical.getRsChemElementId() != null) {
      rsChemElement = get(chemical.getRsChemElementId(), subject);
    } else if (chemical.getEcatChemFileId() != null) {
      rsChemElement =
          rsChemElementDao.getChemElementFromChemistryGalleryFile(chemical.getEcatChemFileId());
    }

    if (rsChemElement != null) {
      rsChemElement.setDataImage(decodedBytes);
      rsChemElement.setChemElements(chemical.getChemElements());
      rsChemElement.setChemElementsFormat(chemistryProvider.graphicFormat());
      rsChemElement.setMetadata(chemical.getMetadata());
      // need to save field, if we need to remove a previous revision id
      boolean revisionRemoved =
          textUpdater.removeRevisionsFromChemWithId(field, rsChemElement.getId() + "");
      if (revisionRemoved) {
        fieldDao.save(field);
      }
    } else {
      rsChemElement =
          RSChemElement.builder()
              .dataImage(decodedBytes)
              .chemElements(chemical.getChemElements())
              .chemElementsFormat(chemistryProvider.graphicFormat())
              .smilesString(
                  getSmilesString(chemical.getChemElements(), chemical.getChemElementsFormat()))
              .parentId(field.getId())
              .record(field.getStructuredDocument())
              .metadata(chemical.getMetadata())
              .build();
    }
    // Set Chemistry file related params if chem file id isn't null
    if (chemical.getEcatChemFileId() != null) {
      rsChemElement.setEcatChemFileId(chemical.getEcatChemFileId());
      rsChemElement.setParentId(field.getId());
      rsChemElement.setRecord(field.getStructuredDocument());
      EcatChemistryFile chemistryFile =
          chemistryFileManager.get(chemical.getEcatChemFileId(), subject);
      field.addMediaFileLink(chemistryFile);
      fieldMgr.save(field, subject);
    }

    return save(rsChemElement, subject);
  }

  @Override
  public RSChemElement saveChemImage(ChemicalImageDTO chemicalImageDTO, User user)
      throws IOException {
    Long chemElemId = chemicalImageDTO.getChemId();
    RSChemElement rsChemElement = get(chemElemId, user);
    byte[] decodedBytes =
        ImageUtils.getImageBytesFromBase64DataImage(chemicalImageDTO.getImageBase64());
    try (InputStream imageStream = new ByteArrayInputStream(decodedBytes)) {
      attachChemImagePng(rsChemElement, imageStream, user);
    }
    return rsChemElementDao.save(rsChemElement);
  }

  @Override
  public RSChemElement saveChemImagePng(RSChemElement rsChemElement, InputStream imageIS, User user)
      throws IOException {
    attachChemImagePng(rsChemElement, imageIS, user);
    return save(rsChemElement, user);
  }

  private void attachChemImagePng(RSChemElement rsChemElement, InputStream imageIS, User user)
      throws IOException {
    String fileName = "chem_" + rsChemElement.getId() + ".png";
    FileProperty fp = fileStore.createAndSaveFileProperty("chemImages", user, fileName, imageIS);
    // the one write site of a new chemistry PNG: an API field save deletes it on rollback
    NewChemImageTracker.current().ifPresent(tracker -> recordNewImage(tracker, fp, rsChemElement));
    rsChemElement.setImageFileProperty(fp);
  }

  /** Cleanup bookkeeping only: it must not fail the image write it follows. */
  private void recordNewImage(
      NewChemImageTracker tracker, FileProperty fp, RSChemElement rsChemElement) {
    try {
      tracker.recordNewImage(
          Paths.get(URI.create(fp.getAbsolutePathUri().replace('\\', '/'))), rsChemElement.getId());
    } catch (RuntimeException e) {
      log.warn(
          "Could not record chemistry image {} of chem element {} for deletion on rollback",
          fp.getAbsolutePathUri(),
          rsChemElement.getId(),
          e);
    }
  }

  @Override
  public RSChemElement saveChemImageSvg(RSChemElement rsChemElement, InputStream imageIS, User user)
      throws IOException {
    String fileName = "chem_" + rsChemElement.getId() + ".svg";
    FileProperty fp = fileStore.createAndSaveFileProperty("chemImages", user, fileName, imageIS);
    rsChemElement.setImageFileProperty(fp);
    return save(rsChemElement, user);
  }

  @Override
  public RSChemElement createChemElement(ChemElementDataDto chemElementDataDto, User subject)
      throws IOException {
    EcatChemistryFile chemistryFile =
        chemistryFileManager.get(chemElementDataDto.getEcatChemFileId(), subject);
    chemElementDataDto.setFileName(chemistryFile.getFileName());
    Field field =
        getFieldAndAssertAuthorised(
            chemElementDataDto.getFieldId(), subject, SAVE_CHEM_STRUCTURE_FAILURE);

    // Query for RSChemElements generated by upload to gallery i.e their field ids are null or
    // previously created elements with
    // the same ecatChemFileId
    RSChemElement result = getRsChemElement(chemElementDataDto.getEcatChemFileId(), subject);

    if (result != null) {
      result = attachReusedChemElement(result, field, chemElementDataDto.getMetadata(), subject);
    } else {
      result = generateNewRsChemElement(chemElementDataDto, subject, chemistryFile, field);
    }
    addChemistryFileToFieldAttachments(field, chemistryFile, subject);
    return result;
  }

  private RSChemElement attachReusedChemElement(
      RSChemElement element, Field field, String metadata, User subject) {
    element.setParentId(field.getId());
    element.setRecord(field.getStructuredDocument());
    element.setMetadata(metadata);
    RSChemElement result = save(element, subject);
    // need to save field, if we need to remove a previous revision id
    boolean revisionRemoved = textUpdater.removeRevisionsFromChemWithId(field, result.getId() + "");
    if (revisionRemoved) {
      fieldDao.save(field);
    }
    return result;
  }

  private void addChemistryFileToFieldAttachments(
      Field field, EcatChemistryFile chemistryFile, User subject) {
    if (field.addMediaFileLink(chemistryFile).isPresent()) {
      fieldMgr.save(field, subject);
    }
  }

  /** Today's lookup outcome for a chemistry file, without any chemistry-service call. */
  private record ChemLookup(Kind kind, RSChemElement source) {}

  private ChemLookup lookUpExistingChemElement(long ecatChemFileId, User user) {
    // Check for basic chem element created on gallery upload, which will have a null fieldId
    RSChemElement galleryElement =
        rsChemElementDao.getChemElementFromChemistryGalleryFile(ecatChemFileId);
    if (galleryElement != null) {
      return new ChemLookup(Kind.GALLERY_REUSE, galleryElement);
    }
    List<RSChemElement> linkedElements = getRSChemElementsLinkedToFile(ecatChemFileId, user);
    if (!linkedElements.isEmpty()) {
      return new ChemLookup(Kind.COPY_LINKED, linkedElements.get(0));
    }
    return new ChemLookup(Kind.NEW_CONVERSION, null);
  }

  /**
   * Helper method to retrieve previously created chem elements to reduce the need to call the
   * chemistry web service to generate a new chemical image
   *
   * @param ecatChemFileId the id of the chemistry file
   * @param user the currently logged in user
   * @return the retrieved chem element or null if none could be found.
   */
  private RSChemElement getRsChemElement(Long ecatChemFileId, User user) {
    ChemLookup lookup = lookUpExistingChemElement(ecatChemFileId, user);
    return switch (lookup.kind()) {
      case GALLERY_REUSE -> lookup.source();
      case COPY_LINKED ->
          // create a new rschemelement from a previously saved one with the same ecatChemFileId
          copyChemElement(
              lookup.source(),
              ecatChemFileId,
              chemistryProvider.convertToDefaultFormat(
                  lookup.source().getChemElements(),
                  lookup.source().getChemElementsFormat().getLabel()));
      case NEW_CONVERSION -> null;
    };
  }

  private static RSChemElement copyChemElement(
      RSChemElement toCopy, Long ecatChemFileId, String convertedChem) {
    return RSChemElement.builder()
        .ecatChemFileId(ecatChemFileId)
        .dataImage(toCopy.getDataImage())
        .imageFileProperty(toCopy.getImageFileProperty())
        .chemElements(convertedChem)
        .chemElementsFormat(toCopy.getChemElementsFormat())
        .metadata(toCopy.getMetadata())
        .build();
  }

  private RSChemElement generateNewRsChemElement(
      ChemElementDataDto chemElementDataDto,
      User subject,
      EcatChemistryFile chemistryFile,
      Field field)
      throws IOException {
    String convertedChem =
        chemistryProvider.convertToDefaultFormat(
            chemistryFile.getChemString(), chemistryFile.getExtension());
    byte[] image =
        chemistryProvider.exportToImage(
            chemistryFile.getChemString(),
            chemistryFile.getExtension(),
            ChemicalExportFormat.builder()
                .height(chemElementDataDto.getFullHeight())
                .width(chemElementDataDto.getFullWidth())
                .build());
    return saveNewChemElement(
        field,
        chemistryFile,
        convertedChem,
        chemistryProvider.defaultFormat(),
        image,
        getSmilesString(chemistryFile.getChemString(), chemistryFile.getExtension()),
        chemElementDataDto.getMetadata(),
        subject);
  }

  private RSChemElement saveNewChemElement(
      Field field,
      EcatChemistryFile chemistryFile,
      String convertedChem,
      ChemElementsFormat format,
      byte[] image,
      String smiles,
      String metadata,
      User subject)
      throws IOException {
    RSChemElement newChemElement =
        RSChemElement.builder()
            .parentId(field.getId())
            .dataImage(image)
            .ecatChemFileId(chemistryFile.getId())
            .chemElements(convertedChem)
            .chemElementsFormat(format)
            .smilesString(smiles)
            .record(field.getStructuredDocument())
            .metadata(metadata)
            .build();
    // Save chem element here so the id isn't null when saving chem image
    newChemElement = rsChemElementDao.save(newChemElement);
    return saveChemImagePng(newChemElement, new ByteArrayInputStream(image), subject);
  }

  @Override
  public RSChemElement generateRsChemElementFromChemistryFile(
      EcatChemistryFile chemistryFile, long fieldId, User user) throws IOException {
    ChemElementDataDto dto =
        ChemElementDataDto.builder()
            .chemString(
                chemistryProvider.convertToDefaultFormat(
                    chemistryFile.getChemString(), chemistryFile.getFileName()))
            .chemElementsFormat(chemistryProvider.defaultFormat().getLabel())
            .ecatChemFileId(chemistryFile.getId())
            .fileName(chemistryFile.getName())
            .fieldId(fieldId)
            .fullWidth(API_CHEM_IMAGE_SIZE)
            .fullHeight(API_CHEM_IMAGE_SIZE)
            .build();
    return createChemElement(dto, user);
  }

  @Override
  public ChemSource loadChemSource(long chemistryFileId, User user) {
    EcatChemistryFile chemistryFile = chemistryFileManager.get(chemistryFileId, user);
    long version = chemistryFile.getVersion();
    ChemLookup lookup = lookUpExistingChemElement(chemistryFileId, user);
    RSChemElement source = lookup.source();
    return switch (lookup.kind()) {
      case GALLERY_REUSE ->
          new ChemSource(
              lookup.kind(),
              chemistryFileId,
              version,
              source.getId(),
              source.getChemElements(),
              formatLabel(source),
              null,
              null);
      case COPY_LINKED ->
          new ChemSource(
              lookup.kind(),
              chemistryFileId,
              version,
              source.getId(),
              source.getChemElements(),
              source.getChemElementsFormat().getLabel(),
              null,
              null);
      case NEW_CONVERSION ->
          new ChemSource(
              lookup.kind(),
              chemistryFileId,
              version,
              null,
              null,
              null,
              chemistryFile.getChemString(),
              chemistryFile.getExtension());
    };
  }

  @Override
  public RSChemElement persistPreparedChemElement(PreparedChemData data, long fieldId, User user) {
    long chemistryFileId = data.chemistryFileId();
    EcatChemistryFile chemistryFile = chemistryFileManager.get(chemistryFileId, user);
    ChemLookup current = lookUpExistingChemElement(chemistryFileId, user);
    Optional<NewChemImageTracker> tracker = NewChemImageTracker.current();
    RSChemElement result;
    try {
      if (isPreparedSourceUnchanged(data, chemistryFile, current)) {
        Field field = getFieldAndAssertAuthorised(fieldId, user, SAVE_CHEM_STRUCTURE_FAILURE);
        result =
            switch (data.kind()) {
              case GALLERY_REUSE -> attachReusedChemElement(current.source(), field, null, user);
              case COPY_LINKED ->
                  attachReusedChemElement(
                      copyChemElement(current.source(), chemistryFileId, data.convertedChem()),
                      field,
                      null,
                      user);
              case NEW_CONVERSION ->
                  saveNewChemElement(
                      field,
                      chemistryFile,
                      data.convertedChem(),
                      data.format(),
                      data.image(),
                      data.smiles(),
                      null,
                      user);
            };
        addChemistryFileToFieldAttachments(field, chemistryFile, user);
      } else if (isRepeatOfEarlierField(data, chemistryFile, current, tracker)) {
        Field field = getFieldAndAssertAuthorised(fieldId, user, SAVE_CHEM_STRUCTURE_FAILURE);
        result =
            attachReusedChemElement(
                copyChemElement(
                    current.source(), chemistryFileId, data.repeatCopy().convertedChem()),
                field,
                null,
                user);
        addChemistryFileToFieldAttachments(field, chemistryFile, user);
      } else {
        logPreparedSourceChanged(data, current, tracker);
        result = createChemElement(apiChemElementDto(chemistryFile, fieldId), user);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(
          "Could not store the chemistry element for chemistry file " + chemistryFileId, e);
    }
    tracker.ifPresent(t -> t.recordPersistedChemistryFile(chemistryFileId));
    return result;
  }

  private static boolean isPreparedSourceUnchanged(
      PreparedChemData data, EcatChemistryFile chemistryFile, ChemLookup current) {
    if (current.kind() != data.kind()
        || chemistryFile.getVersion() != data.chemistryFileVersion()) {
      return false;
    }
    return switch (data.kind()) {
      case GALLERY_REUSE -> Objects.equals(current.source().getId(), data.sourceElementId());
      case COPY_LINKED ->
          Objects.equals(current.source().getId(), data.sourceElementId())
              && Objects.equals(current.source().getChemElements(), data.sourceChemElements())
              && Objects.equals(
                  current.source().getChemElementsFormat().getLabel(), data.sourceFormatLabel());
      case NEW_CONVERSION -> true;
    };
  }

  /**
   * Whether an earlier field of this save persisted the element for this file that {@code data}'s
   * repeat copy was prepared from, so the copy needs no conversion here.
   */
  private static boolean isRepeatOfEarlierField(
      PreparedChemData data,
      EcatChemistryFile chemistryFile,
      ChemLookup current,
      Optional<NewChemImageTracker> tracker) {
    RepeatCopy copy = data.repeatCopy();
    return copy != null
        && current.kind() == Kind.COPY_LINKED
        && chemistryFile.getVersion() == data.chemistryFileVersion()
        && tracker.map(t -> t.hasPersistedChemistryFile(data.chemistryFileId())).orElse(false)
        && Objects.equals(current.source().getChemElements(), copy.sourceChemElements())
        && Objects.equals(formatLabel(current.source()), copy.sourceFormatLabel());
  }

  private static String formatLabel(RSChemElement element) {
    return element.getChemElementsFormat() == null
        ? null
        : element.getChemElementsFormat().getLabel();
  }

  private void logPreparedSourceChanged(
      PreparedChemData data, ChemLookup current, Optional<NewChemImageTracker> tracker) {
    String message =
        "Chemistry source of file {} changed since API preparation ({} -> {});"
            + " creating the chem element in the save transaction";
    if (tracker.map(t -> t.hasPersistedChemistryFile(data.chemistryFileId())).orElse(false)) {
      // an earlier field of the same save persisted an element for this file
      log.debug(message, data.chemistryFileId(), data.kind(), current.kind());
    } else {
      log.warn(message, data.chemistryFileId(), data.kind(), current.kind());
    }
  }

  /** The DTO {@link #generateRsChemElementFromChemistryFile} builds, less its unread chemString. */
  private ChemElementDataDto apiChemElementDto(EcatChemistryFile chemistryFile, long fieldId) {
    return ChemElementDataDto.builder()
        .chemElementsFormat(chemistryProvider.defaultFormat().getLabel())
        .ecatChemFileId(chemistryFile.getId())
        .fileName(chemistryFile.getName())
        .fieldId(fieldId)
        .fullWidth(API_CHEM_IMAGE_SIZE)
        .fullHeight(API_CHEM_IMAGE_SIZE)
        .build();
  }

  @Override
  public void updateAssociatedChemElements(
      EcatChemistryFile newChemistryFile, FileProperty newFileProperty, User user)
      throws IOException {
    newChemistryFile.setChemString(chemistryProvider.convert(fileStore.findFile(newFileProperty)));
    List<RSChemElement> rsChemElements =
        getRSChemElementsLinkedToFile(newChemistryFile.getId(), user);
    for (RSChemElement rsChemElement : rsChemElements) {
      updateChemElement(newChemistryFile, rsChemElement, user);
    }
    updateChemImages(
        newChemistryFile,
        rsChemElements,
        new ChemicalExportFormat(ChemicalExportType.PNG, 1000, 1000, null),
        user);
  }

  @Override
  public List<RSChemElement> updateChemImages(
      EcatChemistryFile chemistryFile,
      List<RSChemElement> rsChemElements,
      ChemicalExportFormat chemicalExportFormat,
      User user)
      throws IOException {
    byte[] newImageBytes = getUpdatedImageBytes(chemistryFile, chemicalExportFormat);
    for (RSChemElement chemElement : rsChemElements) {
      chemElement.setDataImage(newImageBytes);
      saveChemImagePng(chemElement, new ByteArrayInputStream(newImageBytes), user);
      save(chemElement, user);
    }
    return rsChemElements;
  }

  private byte[] getUpdatedImageBytes(
      EcatChemistryFile chemistryFile, ChemicalExportFormat exportFormat) {
    return chemistryProvider.exportToImage(
        chemistryFile.getChemString(), chemistryFile.getExtension(), exportFormat);
  }

  @Override
  public RSChemElement updateChemElement(
      EcatChemistryFile newChemistryFile, RSChemElement toUpdate, User user) throws IOException {
    // Set chemId and reactionId as null so we create a new entry in the chemical structures table
    toUpdate.setChemId(null);
    toUpdate.setReactionId(null);
    toUpdate.setRgroupId(null);
    toUpdate.setChemElements(
        chemistryProvider.convertToDefaultFormat(
            newChemistryFile.getChemString(), newChemistryFile.getExtension()));
    toUpdate.setChemElementsFormat(chemistryProvider.defaultFormat());
    return save(toUpdate, user);
  }

  @Override
  public List<RSChemElement> getRSChemElementsLinkedToFile(Long ecatChemFileId, User user) {
    return rsChemElementDao.getChemElementsFromChemFileId(ecatChemFileId);
  }

  @Override
  public List<RSChemElement> getAllRSChemElementsByField(Long fieldId, User user) {
    return rsChemElementDao.getAllChemElementsFromField(fieldId);
  }

  @Override
  public List<Object[]> getAllIdAndSmilesStringPairs() {
    return rsChemElementDao.getAllIdAndSmilesStringPairs();
  }

  /* smiles is used as an alternative chemical format, but failure to generate smiles shouldn't stop an otherwise
  successful file upload
   */
  private String getSmilesString(String originalChem, String originalFormat) {
    String smiles;
    try {
      smiles = chemistryProvider.convert(originalChem, originalFormat, "smiles");
    } catch (Exception e) {
      log.info("Unable to convert to smiles format from {}", originalFormat);
      smiles = null;
    }
    return smiles;
  }

  @Override
  public void generateRsChemElementForNewlyUploadedChemistryFile(
      EcatChemistryFile chemFile, User subject) throws IOException {

    String chemInDefaultFormat =
        chemistryProvider.convert(
            chemFile.getChemString(),
            chemFile.getExtension(),
            chemistryProvider.defaultFormat().getLabel());

    // Create Basic Chem Element in order for searching of gallery files to work
    RSChemElement rsChemElement =
        RSChemElement.builder()
            .chemElements(chemInDefaultFormat)
            .chemElementsFormat(chemistryProvider.defaultFormat())
            .smilesString(getSmilesString(chemFile.getChemString(), chemFile.getExtension()))
            .ecatChemFileId(chemFile.getId())
            .build();

    ChemicalExportFormat outputFormat =
        ChemicalExportFormat.builder()
            .exportType(ChemicalExportType.PNG)
            .height(1000)
            .width(1000)
            .build();
    byte[] image =
        chemistryProvider.exportToImage(
            chemFile.getChemString(), chemFile.getExtension(), outputFormat);
    rsChemElement.setDataImage(image);
    rsChemElement = rsChemElementDao.save(rsChemElement); // assign id before naming the preview
    saveChemImagePng(
        rsChemElement, new ByteArrayInputStream(rsChemElement.getDataImage()), subject);
  }

  @Override
  public List<String> getSupportedTypes() {
    return chemistryProvider.getSupportedFileTypes();
  }

  @Override
  public List<RSChemElement> getAllChemElementsByFormat(ChemElementsFormat format) {
    return rsChemElementDao.getAllChemicalsWithFormat(format);
  }

  private Field getFieldAndAssertAuthorised(long fieldId, User subject, String failureMessageKey) {
    Field field = fieldDao.get(fieldId);
    if (!permUtils.isPermitted(field.getStructuredDocument(), PermissionType.WRITE, subject)) {
      throw new AuthorizationException(
          messages.getMessage(failureMessageKey, new Object[] {subject.getUsername()}));
    }
    return field;
  }

  /* ====================
   *  for testing
   * ==================== */

  public void setRecordAdapter(BaseRecordAdaptable recordAdapter) {
    this.recordAdapter = recordAdapter;
  }

  public void setRsChemElementDao(RSChemElementDao rsChemElementDao) {
    this.rsChemElementDao = rsChemElementDao;
  }

  public void setChemistryFileManager(EcatChemistryFileManager chemFileManager) {
    this.chemistryFileManager = chemFileManager;
  }

  public void setFieldManager(FieldManager fieldManager) {
    this.fieldManager = fieldManager;
  }

  public void setPermissionUtils(IPermissionUtils permissionUtils) {
    this.permissionUtils = permissionUtils;
  }

  public void setFieldParser(FieldParser fieldParser) {
    this.fieldParser = fieldParser;
  }

  public void setChemistryProvider(ChemistryProvider chemistryProvider) {
    this.chemistryProvider = chemistryProvider;
  }
}
