package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.dao.FieldDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.linkedelements.FieldParserImpl;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.ChemSearchedItem;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.FileProperty;
import com.researchspace.model.FileStoreRoot;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.ChemElementDataDto;
import com.researchspace.model.dtos.chemistry.ChemicalDataDTO;
import com.researchspace.model.dtos.chemistry.ChemicalImageDTO;
import com.researchspace.model.dtos.chemistry.ChemicalSearchResultsDTO;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.PreparedChemData.Kind;
import com.researchspace.service.chemistry.ChemistryProvider;
import com.researchspace.service.chemistry.DeferredChemistryIndexWrites;
import com.researchspace.service.chemistry.NewChemImageTracker;
import com.researchspace.service.chemistry.NewChemImageTracker.NewImage;
import com.researchspace.service.impl.RSChemElementManagerImpl;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
public class RSChemElementMgrTest {

  @Mock FieldDao fieldDao;
  @Mock FieldManager mockFieldMgr;
  @Mock IPermissionUtils mockPermissionUtils;
  @Mock RSChemElementDao chemDao;
  @Mock EcatChemistryFileManager ecatChemistryFileManager;
  @Mock BaseRecordAdaptable recordAdapter;
  @Mock ChemistryProvider chemistryProvider;
  @Mock FileStore filestore;
  User user;
  String exampleContent;
  RSChemElementManagerImpl chemElementManager;

  @BeforeEach
  public void setUp() throws Exception {
    user = TestFactory.createAnyUser("any");
    exampleContent = RSpaceTestUtils.getExampleFieldContent();
    chemElementManager = new RSChemElementManagerImpl(chemDao);
    chemElementManager.setChemistryFileManager(ecatChemistryFileManager);
    chemElementManager.setFieldManager(mockFieldMgr);
    chemElementManager.setPermissionUtils(mockPermissionUtils);
    chemElementManager.setFieldParser(new FieldParserImpl());
    chemElementManager.setRsChemElementDao(chemDao);
    chemElementManager.setRecordAdapter(recordAdapter);
    chemElementManager.setChemistryProvider(chemistryProvider);
    chemElementManager.setFileStore(filestore);
    setUpApiChemistry();
  }

  @Test
  public void savingKetcherPreviewDoesNotIndexStructureAgain() throws Exception {
    StructuredDocument document = TestFactory.createAnySD();
    Field field = document.getFields().get(0);
    field.setId(10L);
    String png =
        "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aZ1sAAAAASUVORK5CYII=";
    ReflectionTestUtils.setField(chemElementManager, "fieldDao", fieldDao);
    ReflectionTestUtils.setField(chemElementManager, "permUtils", mockPermissionUtils);
    when(fieldDao.get(10L)).thenReturn(field);
    when(mockPermissionUtils.isPermitted(document, PermissionType.WRITE, user)).thenReturn(true);
    when(chemistryProvider.graphicFormat()).thenReturn(ChemElementsFormat.MOL);
    when(chemistryProvider.convert("CC", "smiles", "smiles")).thenReturn("CC");
    when(chemDao.save(any(RSChemElement.class)))
        .thenAnswer(
            invocation -> {
              RSChemElement element = invocation.getArgument(0);
              element.setId(1L);
              return element;
            });
    when(chemistryProvider.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    RSChemElement saved =
        chemElementManager.saveChemElement(
            ChemicalDataDTO.builder()
                .fieldId(10L)
                .chemElements("CC")
                .chemElementsFormat("smiles")
                .imageBase64(png)
                .build(),
            user);
    when(chemDao.get(1L)).thenReturn(saved);
    when(recordAdapter.getAsBaseRecord(saved)).thenReturn(Optional.of(document));
    when(mockPermissionUtils.isPermitted(document, PermissionType.READ, user)).thenReturn(true);
    FileProperty image = new FileProperty();
    when(filestore.createAndSaveFileProperty(any(), any(), anyString(), any())).thenReturn(image);

    RSChemElement withPreview =
        chemElementManager.saveChemImage(
            ChemicalImageDTO.builder().chemId(1L).imageBase64(png).build(), user);

    assertSame(image, withPreview.getImageFileProperty());
    verify(chemistryProvider, times(1)).save(saved);
    verify(chemDao, times(3)).save(saved);
  }

  @Test
  public void testByIdChecksPermissions() throws Exception {
    final Long fieldID = 10L;
    final RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();

    final Optional<Field> expectedField = setUpField(fieldID, sd);
    final Optional<BaseRecord> sdopt = Optional.of(sd);
    when(recordAdapter.getAsBaseRecord(chemElement)).thenReturn(sdopt);
    when(chemDao.get(1L)).thenReturn(chemElement);
    when(mockPermissionUtils.isPermitted(sd, PermissionType.READ, user)).thenReturn(true);
    assertEquals(chemElement, chemElementManager.get(1L, user));
  }

  @Test
  public void testGetChemSearchedItemsHappyCase() throws Exception {
    final Long fieldID = 10L;
    RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();

    final Optional<Field> expectedField = setUpField(fieldID, sd);
    when(mockPermissionUtils.isPermitted(sd, PermissionType.READ, user)).thenReturn(true);
    when(mockFieldMgr.get(fieldID, user)).thenReturn(expectedField);
    // happy case
    assertEquals(1, getNumberSearchHits(chemElement));
  }

  @Test
  public void testGetChemSearchedItemsWithSearchCutoffAndIdsPagination() throws Exception {
    // mock 4 chem elements, each with separate doc to which user has access to
    final Long fieldID1 = 11L;
    final Long chemId1 = 1L;
    RSChemElement chemElement1 = TestFactory.createChemElement(fieldID1, chemId1);
    final StructuredDocument sd1 = TestFactory.createAnySD();
    when(mockPermissionUtils.isPermitted(sd1, PermissionType.READ, user)).thenReturn(true);
    when(mockFieldMgr.get(fieldID1, user)).thenReturn(setUpField(fieldID1, sd1, chemId1));

    final Long fieldID2 = 12L;
    final Long chemId2 = 2L;
    RSChemElement chemElement2 = TestFactory.createChemElement(fieldID2, chemId2);
    final StructuredDocument sd2 = TestFactory.createAnySD();
    when(mockPermissionUtils.isPermitted(sd2, PermissionType.READ, user)).thenReturn(true);
    when(mockFieldMgr.get(fieldID2, user)).thenReturn(setUpField(fieldID2, sd2, chemId2));

    final Long fieldID3 = 13L;
    final Long chemId3 = 3L;
    RSChemElement chemElement3 = TestFactory.createChemElement(fieldID3, chemId3);
    final StructuredDocument sd3 = TestFactory.createAnySD();
    when(mockPermissionUtils.isPermitted(sd3, PermissionType.READ, user)).thenReturn(true);
    when(mockFieldMgr.get(fieldID3, user)).thenReturn(setUpField(fieldID3, sd3, chemId3));

    final Long fieldID4 = 14L;
    final Long chemId4 = 4L;
    RSChemElement chemElement4 = TestFactory.createChemElement(fieldID4, chemId4);
    final StructuredDocument sd4 = TestFactory.createAnySD();
    when(mockPermissionUtils.isPermitted(sd4, PermissionType.READ, user)).thenReturn(true);
    when(mockFieldMgr.get(fieldID4, user)).thenReturn(setUpField(fieldID4, sd4, chemId4));

    final List<Long> results =
        List.of(
            chemElement1.getId(), chemElement2.getId(), chemElement3.getId(), chemElement4.getId());
    ChemicalSearchResultsDTO res =
        ChemicalSearchResultsDTO.builder().chemicalHits(results).totalHits(4).build();
    when(chemistryProvider.search(anyString(), anyString())).thenReturn(res);

    // no cutoff, db query page size set to 3 - chemDao should be queried twice
    chemElementManager.setChemSearchChemIdsPageSize(3);
    when(chemDao.getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(0, 3)))
        .thenReturn(List.of(chemElement1, chemElement2, chemElement3));
    when(chemDao.getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(3, 4)))
        .thenReturn(List.of(chemElement4));
    List<ChemSearchedItem> searchHits = chemElementManager.search("", "", 10, user);
    assertThat(searchHits).hasSize(4);

    // cutoff at 3 - manager will only return 3 elems
    searchHits = chemElementManager.search("", "", 3, user);
    assertThat(searchHits).hasSize(3);

    /* reduce db query pagination to 1, with cutoff at 2 - the chemDao should only be called twice,
    i.e. paginated db queries should stop as soon as searchResultLimit is reached */
    when(chemDao.getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(0, 1)))
        .thenReturn(List.of(chemElement1));
    when(chemDao.getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(1, 2)))
        .thenReturn(List.of(chemElement2));
    chemElementManager.setChemSearchChemIdsPageSize(1);
    searchHits = chemElementManager.search("", "", 2, user);
    assertThat(searchHits).hasSize(2);
    // verify no further calls after cutoff
    verify(chemDao, times(1))
        .getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(0, 1));
    verify(chemDao, times(1))
        .getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(1, 2));
    verify(chemDao, never())
        .getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits().subList(2, 3));
  }

  @Test
  public void testGetChemSearchedItemsNoPermission() throws Exception {
    final Long fieldID = 10L;
    RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();
    final Optional<Field> expectedField = setUpField(fieldID, sd);
    // no set permissions false, should be empty
    when(mockPermissionUtils.isPermitted(sd, PermissionType.READ, user)).thenReturn(false);
    when(mockFieldMgr.get(fieldID, user)).thenReturn(expectedField);
    assertEquals(0, getNumberSearchHits(chemElement));
  }

  private Optional<Field> setUpField(Long fieldID, StructuredDocument sd) {
    return setUpField(fieldID, sd, 1L);
  }

  private Optional<Field> setUpField(Long fieldID, StructuredDocument sd, Long chemId) {
    final Field expectedField = sd.getFields().get(0);
    expectedField.setFieldData(
        exampleContent.replace("1\" class=\"chem\"", chemId + "\" class=\"chem\""));
    expectedField.setId(fieldID);
    return Optional.of(expectedField);
  }

  @Test
  public void testGetChemSearchedItemsNoLinkInText() throws Exception {
    final Long fieldID = 10L;
    RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();

    final Optional<Field> expectedField = setUpField(fieldID, sd);
    when(mockFieldMgr.get(fieldID, user)).thenReturn(expectedField);

    expectedField.get().setFieldData("no element in text");
    assertEquals(0, getNumberSearchHits(chemElement));
  }

  @Test
  public void testGetChemSearchedItemRecordDeleted() throws Exception {
    final Long fieldID = 10L;
    RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();
    when(mockPermissionUtils.isPermitted(sd, PermissionType.READ, user)).thenReturn(true);

    final Optional<Field> expectedField = setUpField(fieldID, sd);
    when(mockFieldMgr.get(fieldID, user)).thenReturn(expectedField);

    // sanity check, the doc should be found fine
    assertEquals(1, getNumberSearchHits(chemElement));

    // confirm deleted doc is not found
    sd.setRecordDeleted(true);
    assertEquals(0, getNumberSearchHits(chemElement));
  }

  @Test
  public void testGetChemSearchedGalleryItem() throws Exception {
    RSChemElement chemElement = TestFactory.createChemElement(null, 1L);
    EcatChemistryFile chemFile = createMockChemFile();
    chemElement.setEcatChemFileId(chemFile.getId());

    when(ecatChemistryFileManager.get(chemFile.getId())).thenReturn(chemFile);
    when(mockPermissionUtils.isPermitted(chemFile, PermissionType.READ, user)).thenReturn(true);

    // sanity check, the gallery item should be found fine
    assertEquals(1, getNumberSearchHits(chemElement));

    // confirm deleted doc is not found
    chemFile.setRecordDeleted(true);
    assertEquals(0, getNumberSearchHits(chemElement));
  }

  @Test
  public void testGetChemSearchedNoFieldID() throws Exception {
    final Long fieldID = null;
    RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();
    assertEquals(0, getNumberSearchHits(chemElement));
    verify(mockFieldMgr, Mockito.never()).get(fieldID, user);
  }

  @Test
  public void testGetChemSearchedNoField() throws Exception {
    final Long fieldID = 1L;
    RSChemElement chemElement = TestFactory.createChemElement(fieldID, 1L);
    final StructuredDocument sd = TestFactory.createAnySD();
    when(mockFieldMgr.get(fieldID, user)).thenReturn(Optional.ofNullable(null));
    assertEquals(0, getNumberSearchHits(chemElement));
  }

  @Test
  public void whenSmilesConversionSucceeds_thenSmilesIsSetInRSChemElement() throws IOException {
    EcatChemistryFile chemFile = createMockChemFile();
    String expectedDefaultFormat = "defaultFormatString";
    String expectedSmiles = "C1=CC=CC=C1";
    ChemElementsFormat defaultFormat = ChemElementsFormat.MOL;

    ArgumentCaptor<RSChemElement> chemElementCaptor = ArgumentCaptor.forClass(RSChemElement.class);

    when(chemistryProvider.defaultFormat()).thenReturn(defaultFormat);
    when(chemistryProvider.convert(
            chemFile.getChemString(), chemFile.getExtension(), defaultFormat.getLabel()))
        .thenReturn(expectedDefaultFormat);
    when(chemistryProvider.convert(chemFile.getChemString(), chemFile.getExtension(), "smiles"))
        .thenReturn(expectedSmiles);
    when(chemistryProvider.exportToImage(any(), any(), any())).thenReturn(new byte[] {1, 2, 3});
    when(chemDao.save(any(RSChemElement.class)))
        .thenAnswer(
            invocation -> {
              RSChemElement element = invocation.getArgument(0);
              element.setId(5L);
              return element;
            });
    when(filestore.createAndSaveFileProperty(any(), any(), anyString(), any()))
        .thenReturn(new FileProperty());

    chemElementManager.generateRsChemElementForNewlyUploadedChemistryFile(chemFile, user);

    verify(chemDao, times(3)).save(chemElementCaptor.capture());
    RSChemElement savedElement = chemElementCaptor.getAllValues().get(0);
    assertEquals(expectedSmiles, savedElement.getSmilesString());
    verify(filestore).createAndSaveFileProperty(eq("chemImages"), any(), eq("chem_5.png"), any());
  }

  @Test
  public void whenSmilesConversionFails_thenChemIsSavedAndSmilesIsNull() throws IOException {
    EcatChemistryFile chemFile = createMockChemFile();
    String expectedDefaultFormat = "defaultFormatString";
    ChemElementsFormat defaultFormat = ChemElementsFormat.MOL;

    ArgumentCaptor<RSChemElement> chemElementCaptor = ArgumentCaptor.forClass(RSChemElement.class);

    when(chemistryProvider.defaultFormat()).thenReturn(defaultFormat);
    when(chemistryProvider.convert(
            chemFile.getChemString(), chemFile.getExtension(), defaultFormat.getLabel()))
        .thenReturn(expectedDefaultFormat);
    when(chemistryProvider.convert(chemFile.getChemString(), chemFile.getExtension(), "smiles"))
        .thenThrow(new RuntimeException("SMILES conversion failed"));
    when(chemistryProvider.exportToImage(any(), any(), any())).thenReturn(new byte[] {1, 2, 3});
    when(chemDao.save(any(RSChemElement.class)))
        .thenAnswer(
            invocation -> {
              RSChemElement element = invocation.getArgument(0);
              element.setId(5L);
              return element;
            });
    when(filestore.createAndSaveFileProperty(any(), any(), anyString(), any()))
        .thenReturn(new FileProperty());

    chemElementManager.generateRsChemElementForNewlyUploadedChemistryFile(chemFile, user);

    verify(chemDao, times(3)).save(chemElementCaptor.capture());
    RSChemElement savedElement = chemElementCaptor.getAllValues().get(0);
    assertNull(savedElement.getSmilesString());
  }

  // ---- API chemistry: load outside the field transaction, persist inside it (RSDEV-1966) ----

  private static final long CHEM_FILE_ID = 1L;
  private static final long FIELD_ID = 10L;
  private static final long GALLERY_ELEMENT_ID = 20L;
  private static final long LINKED_ELEMENT_ID = 30L;

  @Mock RichTextUpdater textUpdater;
  private final Logger managerLogger =
      (Logger) LogManager.getLogger(RSChemElementManagerImpl.class);
  private final StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
  private EcatChemistryFile chemFile;
  private FileProperty galleryImage;
  private FileProperty linkedImage;
  private FileProperty newImage;

  private void setUpApiChemistry() {
    chemFile = createMockChemFile();
    chemFile.setName("file.mol");
    galleryImage = new FileProperty();
    linkedImage = new FileProperty();
    newImage = new FileProperty();
    newImage.setRoot(new FileStoreRoot("file:/filestore/"));
    newImage.setRelPath("chemImages/chem_5.png");
    ReflectionTestUtils.setField(chemElementManager, "fieldDao", fieldDao);
    ReflectionTestUtils.setField(chemElementManager, "permUtils", mockPermissionUtils);
    ReflectionTestUtils.setField(chemElementManager, "fieldMgr", mockFieldMgr);
    ReflectionTestUtils.setField(chemElementManager, "textUpdater", textUpdater);
    capture.start();
    managerLogger.addAppender(capture);
  }

  @AfterEach
  void tearDownApiChemistry() {
    managerLogger.removeAppender(capture);
    capture.stop();
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
    TransactionSynchronizationManager.unbindResourceIfPossible(NewChemImageTracker.class);
    TransactionSynchronizationManager.unbindResourceIfPossible(DeferredChemistryIndexWrites.class);
  }

  private RSChemElement galleryElement() {
    RSChemElement element =
        RSChemElement.builder()
            .ecatChemFileId(CHEM_FILE_ID)
            .chemElements("gallery")
            .chemElementsFormat(ChemElementsFormat.MOL)
            .imageFileProperty(galleryImage)
            .build();
    element.setId(GALLERY_ELEMENT_ID);
    return element;
  }

  private RSChemElement linkedElement(String chemElements) {
    RSChemElement element =
        RSChemElement.builder()
            .ecatChemFileId(CHEM_FILE_ID)
            .parentId(99L)
            .chemElements(chemElements)
            .chemElementsFormat(ChemElementsFormat.MOL)
            .imageFileProperty(linkedImage)
            .dataImage(new byte[] {9})
            .metadata("linked metadata")
            .build();
    element.setId(LINKED_ELEMENT_ID);
    return element;
  }

  private void givenGalleryElement() {
    when(chemDao.getChemElementFromChemistryGalleryFile(CHEM_FILE_ID))
        .thenAnswer(invocation -> galleryElement());
  }

  private void givenLinkedElement(String chemElements) {
    when(chemDao.getChemElementsFromChemFileId(CHEM_FILE_ID))
        .thenAnswer(invocation -> List.of(linkedElement(chemElements)));
  }

  private void givenChemistryFileReadable() {
    when(ecatChemistryFileManager.get(CHEM_FILE_ID, user)).thenReturn(chemFile);
  }

  private Field givenWritableField() {
    StructuredDocument document = TestFactory.createAnySD();
    Field field = document.getFields().get(0);
    field.setId(FIELD_ID);
    when(fieldDao.get(FIELD_ID)).thenReturn(field);
    when(mockPermissionUtils.isPermitted(document, PermissionType.WRITE, user)).thenReturn(true);
    return field;
  }

  private void givenSavesAssignIds() {
    when(chemDao.save(any(RSChemElement.class)))
        .thenAnswer(
            invocation -> {
              RSChemElement element = invocation.getArgument(0);
              if (element.getId() == null) {
                element.setId(5L);
              }
              return element;
            });
    when(chemistryProvider.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  private void givenNewConversionProvider() throws IOException {
    when(chemistryProvider.convertToDefaultFormat("mockChemString", "mol")).thenReturn("converted");
    when(chemistryProvider.exportToImage(eq("mockChemString"), eq("mol"), any()))
        .thenReturn(new byte[] {1, 2, 3});
    when(chemistryProvider.convert("mockChemString", "mol", "smiles")).thenReturn("C");
    when(chemistryProvider.defaultFormat()).thenReturn(ChemElementsFormat.MOL);
    when(filestore.createAndSaveFileProperty(eq("chemImages"), eq(user), eq("chem_5.png"), any()))
        .thenReturn(newImage);
  }

  private void givenNewImageWritten() throws IOException {
    when(filestore.createAndSaveFileProperty(eq("chemImages"), eq(user), eq("chem_5.png"), any()))
        .thenReturn(newImage);
  }

  private static PreparedChemData galleryReuse() {
    return new PreparedChemData(
        Kind.GALLERY_REUSE,
        CHEM_FILE_ID,
        1L,
        GALLERY_ELEMENT_ID,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static PreparedChemData copyLinked() {
    return new PreparedChemData(
        Kind.COPY_LINKED,
        CHEM_FILE_ID,
        1L,
        LINKED_ELEMENT_ID,
        "linked",
        "mol",
        "converted",
        null,
        null,
        null);
  }

  private static PreparedChemData newConversion() {
    return new PreparedChemData(
        Kind.NEW_CONVERSION,
        CHEM_FILE_ID,
        1L,
        null,
        null,
        null,
        "converted",
        new byte[] {1, 2, 3},
        "C",
        ChemElementsFormat.MOL);
  }

  private ChemElementDataDto apiDto() {
    return ChemElementDataDto.builder()
        .chemElementsFormat("mol")
        .ecatChemFileId(CHEM_FILE_ID)
        .fieldId(FIELD_ID)
        .fullWidth(1000)
        .fullHeight(1000)
        .build();
  }

  /** The persisted state that must not differ between the prepared and today's path. */
  private static List<Object> outcome(RSChemElement element, Field field) {
    return List.of(
        String.valueOf(element.getId()),
        String.valueOf(element.getEcatChemFileId()),
        String.valueOf(element.getParentId()),
        String.valueOf(element.getRecord() == field.getStructuredDocument()),
        String.valueOf(element.getChemElements()),
        String.valueOf(element.getChemElementsFormat()),
        String.valueOf(element.getSmilesString()),
        String.valueOf(element.getMetadata()),
        Arrays.toString(element.getDataImage()),
        System.identityHashCode(element.getImageFileProperty()),
        field.getLinkedMediaFiles().size());
  }

  private void verifyNothingWritten() {
    verify(chemDao, never()).save(any());
    verify(chemDao, never()).remove(any());
    verifyNoInteractions(fieldDao, mockFieldMgr, chemistryProvider, filestore);
  }

  @Test
  void loadChemSourceWritesNothingForGalleryReuse() {
    givenChemistryFileReadable();
    givenGalleryElement();

    ChemSource source = chemElementManager.loadChemSource(CHEM_FILE_ID, user);

    assertEquals(Kind.GALLERY_REUSE, source.kind());
    assertEquals(GALLERY_ELEMENT_ID, source.sourceElementId());
    assertEquals(1L, source.chemistryFileVersion());
    verifyNothingWritten();
  }

  @Test
  void loadChemSourceWritesNothingForCopyLinked() {
    givenChemistryFileReadable();
    givenLinkedElement("linked");

    ChemSource source = chemElementManager.loadChemSource(CHEM_FILE_ID, user);

    assertEquals(Kind.COPY_LINKED, source.kind());
    assertEquals(LINKED_ELEMENT_ID, source.sourceElementId());
    assertEquals("linked", source.sourceChemElements());
    assertEquals("mol", source.sourceFormatLabel());
    verifyNothingWritten();
  }

  @Test
  void loadChemSourceWritesNothingForNewConversion() {
    givenChemistryFileReadable();

    ChemSource source = chemElementManager.loadChemSource(CHEM_FILE_ID, user);

    assertEquals(Kind.NEW_CONVERSION, source.kind());
    assertEquals("mockChemString", source.chemString());
    assertEquals("mol", source.extension());
    verifyNothingWritten();
  }

  @Test
  void persistMatchesCreateChemElementForGalleryReuse() throws IOException {
    givenChemistryFileReadable();
    givenGalleryElement();
    givenSavesAssignIds();
    Field todaysField = givenWritableField();
    List<Object> today = outcome(chemElementManager.createChemElement(apiDto(), user), todaysField);
    Field preparedField = givenWritableField();

    RSChemElement persisted =
        chemElementManager.persistPreparedChemElement(galleryReuse(), FIELD_ID, user);

    assertEquals(today, outcome(persisted, preparedField));
    assertSame(galleryImage, persisted.getImageFileProperty());
    verify(mockFieldMgr).save(preparedField, user);
    verifyNoInteractions(filestore);
  }

  @Test
  void persistMatchesCreateChemElementForCopyLinked() throws IOException {
    givenChemistryFileReadable();
    givenLinkedElement("linked");
    givenSavesAssignIds();
    when(chemistryProvider.convertToDefaultFormat("linked", "mol")).thenReturn("converted");
    Field todaysField = givenWritableField();
    List<Object> today = outcome(chemElementManager.createChemElement(apiDto(), user), todaysField);
    Field preparedField = givenWritableField();

    RSChemElement persisted =
        chemElementManager.persistPreparedChemElement(copyLinked(), FIELD_ID, user);

    assertEquals(today, outcome(persisted, preparedField));
    assertSame(linkedImage, persisted.getImageFileProperty());
    // the conversion was prepared: only today's path called the provider
    verify(chemistryProvider, times(1)).convertToDefaultFormat("linked", "mol");
    verifyNoInteractions(filestore);
  }

  @Test
  void persistMatchesCreateChemElementForNewConversion() throws IOException {
    givenChemistryFileReadable();
    givenSavesAssignIds();
    givenNewConversionProvider();
    Field todaysField = givenWritableField();
    List<Object> today = outcome(chemElementManager.createChemElement(apiDto(), user), todaysField);
    Field preparedField = givenWritableField();

    RSChemElement persisted =
        chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user);

    assertEquals(today, outcome(persisted, preparedField));
    assertSame(newImage, persisted.getImageFileProperty());
    // only today's path called the provider for the conversion and image
    verify(chemistryProvider, times(1)).exportToImage(any(), any(), any());
    verify(filestore, times(2)).createAndSaveFileProperty(any(), any(), anyString(), any());
  }

  @Test
  void persistRunsTodaysPathWhenFileVersionChanged() throws IOException {
    givenChemistryFileReadable();
    chemFile.setVersion(2L);
    givenSavesAssignIds();
    givenNewConversionProvider();
    Field field = givenWritableField();

    RSChemElement persisted =
        chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user);

    // today's path converts again inside the transaction
    verify(chemistryProvider).exportToImage(eq("mockChemString"), eq("mol"), any());
    assertSame(newImage, persisted.getImageFileProperty());
    assertEquals(1, field.getLinkedMediaFiles().size());
    assertThat(capture.logContents).contains("Chemistry source of file " + CHEM_FILE_ID);
  }

  @Test
  void persistRunsTodaysPathWhenCopiedSourceChanged() throws IOException {
    givenChemistryFileReadable();
    givenLinkedElement("edited");
    givenSavesAssignIds();
    when(chemistryProvider.convertToDefaultFormat("edited", "mol")).thenReturn("editedConverted");
    when(chemistryProvider.defaultFormat()).thenReturn(ChemElementsFormat.MOL);
    givenWritableField();

    RSChemElement persisted =
        chemElementManager.persistPreparedChemElement(copyLinked(), FIELD_ID, user);

    assertEquals("editedConverted", persisted.getChemElements());
    assertThat(capture.logContents).contains("Chemistry source of file " + CHEM_FILE_ID);
  }

  @Test
  void persistWrapsIOException() throws IOException {
    givenChemistryFileReadable();
    when(chemDao.save(any(RSChemElement.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    givenWritableField();
    IOException storeFailure = new IOException("disk full");
    when(filestore.createAndSaveFileProperty(any(), any(), anyString(), any()))
        .thenThrow(storeFailure);

    UncheckedIOException thrown =
        assertThrows(
            UncheckedIOException.class,
            () -> chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user));

    assertSame(storeFailure, thrown.getCause());
  }

  @Test
  void attachChemImagePngRecordsOnlyWhenTrackerBound() throws IOException {
    givenChemistryFileReadable();
    givenSavesAssignIds();
    givenNewConversionProvider();
    givenWritableField();
    // browser path: nothing bound, nothing recorded
    chemElementManager.createChemElement(apiDto(), user);

    TransactionSynchronizationManager.initSynchronization();
    NewChemImageTracker tracker = NewChemImageTracker.bindToCurrentTransaction();
    givenWritableField();
    chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user);
    givenWritableField();
    // the fallback's new-image branch
    chemFile.setVersion(2L);
    chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user);

    Path png = Path.of("/filestore/chemImages/chem_5.png");
    assertEquals(List.of(new NewImage(png, 5L), new NewImage(png, 5L)), tracker.getNewImages());
  }

  @Test
  void reusedImagesAreNeverRecorded() throws IOException {
    givenChemistryFileReadable();
    givenGalleryElement();
    givenSavesAssignIds();
    TransactionSynchronizationManager.initSynchronization();
    NewChemImageTracker tracker = NewChemImageTracker.bindToCurrentTransaction();
    givenWritableField();
    chemElementManager.persistPreparedChemElement(galleryReuse(), FIELD_ID, user);
    givenWritableField();
    // the fallback's reuse branch
    chemFile.setVersion(2L);
    when(chemistryProvider.defaultFormat()).thenReturn(ChemElementsFormat.MOL);
    chemElementManager.persistPreparedChemElement(galleryReuse(), FIELD_ID, user);

    assertThat(tracker.getNewImages()).isEmpty();
    verifyNoInteractions(filestore);
  }

  @Test
  void anImagePathThatIsNotAUriIsNotRecordedAndDoesNotFailTheSave() throws IOException {
    givenChemistryFileReadable();
    givenSavesAssignIds();
    givenNewImageWritten();
    givenWritableField();
    newImage.setRelPath("chemImages/chem 5.png");
    TransactionSynchronizationManager.initSynchronization();
    NewChemImageTracker tracker = NewChemImageTracker.bindToCurrentTransaction();

    RSChemElement saved =
        chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user);

    assertSame(newImage, saved.getImageFileProperty());
    assertThat(tracker.getNewImages()).isEmpty();
    assertThat(capture.logContents)
        .contains("Could not record chemistry image file:/filestore/chemImages/chem 5.png");
  }

  @Test
  void anApiSaveIndexesTheElementOnlyAfterCommit() throws IOException {
    givenChemistryFileReadable();
    givenSavesAssignIds();
    givenNewImageWritten();
    givenWritableField();
    TransactionSynchronizationManager.initSynchronization();
    DeferredChemistryIndexWrites deferred = DeferredChemistryIndexWrites.bindToCurrentTransaction();

    RSChemElement saved =
        chemElementManager.persistPreparedChemElement(newConversion(), FIELD_ID, user);

    verify(chemistryProvider, never()).save(any());
    deferred.afterCommit();
    verify(chemistryProvider).save(saved);
  }

  private EcatChemistryFile createMockChemFile() {
    EcatChemistryFile file = new EcatChemistryFile();
    file.setId(1L);
    file.setChemString("mockChemString");
    file.setExtension("mol");

    return file;
  }

  private int getNumberSearchHits(final RSChemElement chemElement) {
    final List<Long> results = List.of(chemElement.getId());
    ChemicalSearchResultsDTO res =
        ChemicalSearchResultsDTO.builder().chemicalHits(results).totalHits(1).build();

    when(chemistryProvider.search(anyString(), anyString())).thenReturn(res);
    when(chemDao.getChemElementsForReadOnlyAndClearDBSession(res.getChemicalHits()))
        .thenReturn(List.of(chemElement));
    return chemElementManager.search("ignored", "ignored", 10, user).size();
  }
}
