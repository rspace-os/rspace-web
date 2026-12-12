package com.researchspace.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.dao.FieldDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.linkedelements.FieldParserImpl;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.ChemSearchedItem;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.FileProperty;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.ChemicalDataDTO;
import com.researchspace.model.dtos.chemistry.ChemicalExportFormat;
import com.researchspace.model.dtos.chemistry.ChemicalExportType;
import com.researchspace.model.dtos.chemistry.ChemicalImageDTO;
import com.researchspace.model.dtos.chemistry.ChemicalSearchResultsDTO;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.chemistry.ChemistryProvider;
import com.researchspace.service.impl.RSChemElementManagerImpl;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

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
  public void updateChemImagesSavesEachElementOnce() throws Exception {
    EcatChemistryFile chemFile = createMockChemFile();
    RSChemElement chemElement = TestFactory.createChemElement(null, 1L);
    byte[] image = {1, 2, 3};
    ChemicalExportFormat format = new ChemicalExportFormat(ChemicalExportType.PNG, 10, 10, null);
    when(chemistryProvider.exportToImage("mockChemString", "mol", format)).thenReturn(image);
    when(chemDao.save(chemElement)).thenReturn(chemElement);
    when(chemistryProvider.save(chemElement)).thenReturn(chemElement);
    FileProperty imageFile = new FileProperty();
    when(filestore.createAndSaveFileProperty(eq("chemImages"), eq(user), eq("chem_1.png"), any()))
        .thenReturn(imageFile);

    chemElementManager.updateChemImages(chemFile, List.of(chemElement), format, user);

    assertSame(image, chemElement.getDataImage());
    assertSame(imageFile, chemElement.getImageFileProperty());
    verify(chemistryProvider, times(1)).save(chemElement);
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
