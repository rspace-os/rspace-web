package com.researchspace.service;

import static com.researchspace.service.StoichiometryTestMother.createStoichiometry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.stoichiometry.StoichiometryInventoryLinkRequest;
import com.researchspace.dao.StoichiometryDao;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.ChemicalImportSearchResult;
import com.researchspace.model.dtos.chemistry.ChemicalImportSearchType;
import com.researchspace.model.dtos.chemistry.ElementalAnalysisDTO;
import com.researchspace.model.dtos.chemistry.MoleculeInfoDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryMapper;
import com.researchspace.model.dtos.chemistry.StoichiometryMoleculeDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryMoleculeUpdateDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryUpdateDTO;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.record.Record;
import com.researchspace.model.stoichiometry.MoleculeRole;
import com.researchspace.model.stoichiometry.Stoichiometry;
import com.researchspace.model.stoichiometry.StoichiometryInventoryLink;
import com.researchspace.model.stoichiometry.StoichiometryMolecule;
import com.researchspace.service.chemistry.StoichiometryException;
import com.researchspace.service.impl.StoichiometryManagerImpl;
import com.researchspace.testutils.TestFactory;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
public class StoichiometryManagerImplTest {

  @Mock private StoichiometryDao stoichiometryDao;
  @Mock private RSChemElementManager rsChemElementManager;
  @Mock private ChemicalSearcher chemicalSearcher;
  @Mock private StoichiometryInventoryLinkManager stoichiometryInventoryLinkManager;

  @Spy private MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());

  @InjectMocks private StoichiometryManagerImpl stoichiometryManager;

  @Captor private ArgumentCaptor<Stoichiometry> stoichiometryCaptor;

  private User user;
  private Record record;

  @BeforeEach
  public void setUp() throws Exception {
    user = TestFactory.createAnyUser("testUser");
    record = TestFactory.createAnyRecord(user);
  }

  @Test
  public void whenFindByParentReactionId_thenReturnsFromDao() {
    Long parentReactionId = 1L;
    Stoichiometry expectedStoichiometry = createStoichiometry(1L, parentReactionId, record);
    when(stoichiometryDao.findByParentReactionId(parentReactionId))
        .thenReturn(Optional.of((expectedStoichiometry)));

    Optional<Stoichiometry> result = stoichiometryManager.findByParentReactionId(parentReactionId);

    assertEquals(expectedStoichiometry, result.get());
  }

  @Test
  public void whenFindByParentReactionId_withNoResult_thenReturnEmpty() {
    Long parentReactionId = 999L;
    when(stoichiometryDao.findByParentReactionId(parentReactionId)).thenReturn(Optional.empty());

    Optional<Stoichiometry> result = stoichiometryManager.findByParentReactionId(parentReactionId);

    assertThat(result).isNotPresent();
  }

  @Test
  public void whenCreateFromAnalysis_thenReturnStoichiometryWithMolecules()
      throws IOException, ChemicalImportException {
    stubSave();
    Long parentReactionId = 1L;
    RSChemElement parentReaction = createRSChemElement(parentReactionId);
    ElementalAnalysisDTO analysisDTO = createElementalAnalysisDTO();
    String name = "Ethanol";
    String smiles = "CCO";
    String formula = "C2H6O";

    List<ChemicalImportSearchResult> searchResults = new ArrayList<>();
    ChemicalImportSearchResult searchResult =
        ChemicalImportSearchResult.builder().name(name).smiles(smiles).formula(formula).build();
    searchResults.add(searchResult);

    when(chemicalSearcher.searchChemicals(any(ChemicalImportSearchType.class), anyString()))
        .thenReturn(searchResults);
    stoichiometryManager.createFromAnalysis(analysisDTO, parentReaction, record, user);

    verify(stoichiometryDao, times(2)).save(any(Stoichiometry.class));
    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();

    Stoichiometry finalSave = savedStoichiometries.get(1);
    assertEquals(parentReaction, finalSave.getParentReaction());
    assertThat(finalSave.getMolecules()).hasSize(1);
    StoichiometryMolecule molecule = finalSave.getMolecules().get(0);
    assertEquals(name, molecule.getName());
    assertEquals(smiles, molecule.getSmiles());
    assertEquals(formula, molecule.getFormula());
  }

  @Test
  public void
      whenCreateFromAnalysisWithChemicalSearcherException_thenReturnStoichiometryWithNullName()
          throws IOException, ChemicalImportException {
    stubSave();
    Long parentReactionId = 1L;
    RSChemElement parentReaction = createRSChemElement(parentReactionId);
    ElementalAnalysisDTO analysisDTO = createElementalAnalysisDTO();

    when(chemicalSearcher.searchChemicals(any(ChemicalImportSearchType.class), anyString()))
        .thenThrow(
            new ChemicalImportException("Error searching chemicals", HttpStatus.BAD_REQUEST));

    Stoichiometry result =
        stoichiometryManager.createFromAnalysis(analysisDTO, parentReaction, record, user);

    verify(stoichiometryDao, times(2)).save(any(Stoichiometry.class));
    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();

    Stoichiometry finalSave = savedStoichiometries.get(1);
    assertEquals(parentReaction, finalSave.getParentReaction());
    assertThat(finalSave.getMolecules()).hasSize(1);
    StoichiometryMolecule molecule = finalSave.getMolecules().get(0);
    assertNull(molecule.getName());

    assertEquals(finalSave, result);
  }

  @Test
  public void whenCreateFromAnalysis_withNoPubChemMatch_thenMoleculeHasNoName()
      throws IOException, ChemicalImportException {
    stubSave();
    when(chemicalSearcher.searchChemicals(any(ChemicalImportSearchType.class), anyString()))
        .thenReturn(List.of());

    Stoichiometry result =
        stoichiometryManager.createFromAnalysis(
            createElementalAnalysisDTO(), createRSChemElement(1L), record, user);

    assertThat(result.getMolecules()).hasSize(1);
    StoichiometryMolecule molecule = result.getMolecules().get(0);
    assertNull(molecule.getName());
    assertEquals("CCO", molecule.getSmiles());
  }

  @Test
  public void whenCreateFromAnalysis_withReactants_thenFirstReactantSetAsLimitingReagent()
      throws IOException, ChemicalImportException {
    stubSave();
    Long parentReactionId = 1L;
    RSChemElement parentReaction = createRSChemElement(parentReactionId);

    // Create analysis with multiple reactants
    MoleculeInfoDTO reactant1 =
        MoleculeInfoDTO.builder()
            .role(MoleculeRole.REACTANT)
            .formula("C2H6O")
            .name("Ethanol")
            .smiles("CCO")
            .mass(46.07)
            .build();

    MoleculeInfoDTO reactant2 =
        MoleculeInfoDTO.builder()
            .role(MoleculeRole.REACTANT)
            .formula("O2")
            .name("Oxygen")
            .smiles("O=O")
            .mass(32.00)
            .build();

    MoleculeInfoDTO product =
        MoleculeInfoDTO.builder()
            .role(MoleculeRole.PRODUCT)
            .formula("CH3COOH")
            .name("Acetic Acid")
            .smiles("CC(=O)O")
            .mass(60.05)
            .build();

    List<MoleculeInfoDTO> molecules = List.of(reactant1, reactant2, product);
    ElementalAnalysisDTO analysisDTO =
        ElementalAnalysisDTO.builder()
            .moleculeInfo(molecules)
            .formula("CH3COOH + H2O")
            .isReaction(true)
            .build();

    List<ChemicalImportSearchResult> searchResults = new ArrayList<>();
    searchResults.add(
        ChemicalImportSearchResult.builder()
            .name("Ethanol")
            .smiles("CCO")
            .formula("C2H6O")
            .build());
    searchResults.add(
        ChemicalImportSearchResult.builder().name("Oxygen").smiles("O=O").formula("O2").build());
    searchResults.add(
        ChemicalImportSearchResult.builder()
            .name("Acetic Acid")
            .smiles("CC(=O)O")
            .formula("CH3COOH")
            .build());

    when(chemicalSearcher.searchChemicals(any(ChemicalImportSearchType.class), anyString()))
        .thenReturn(searchResults);

    stoichiometryManager.createFromAnalysis(analysisDTO, parentReaction, record, user);

    verify(stoichiometryDao, times(2)).save(any(Stoichiometry.class));
    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();

    Stoichiometry finalSave = savedStoichiometries.get(1);
    assertThat(finalSave.getMolecules()).hasSize(3);

    // First reactant should be limiting reagent
    StoichiometryMolecule firstReactant = finalSave.getMolecules().get(0);
    assertTrue(firstReactant.getLimitingReagent());

    // Other molecules should not be limiting reagent
    StoichiometryMolecule secondReactant = finalSave.getMolecules().get(1);
    assertFalse(secondReactant.getLimitingReagent());

    StoichiometryMolecule productMolecule = finalSave.getMolecules().get(2);
    assertFalse(productMolecule.getLimitingReagent());
  }

  @Test
  public void whenCreateFromAnalysis_withOnlyProducts_thenNoLimitingReagentSet()
      throws IOException, ChemicalImportException {
    stubSave();
    Long parentReactionId = 1L;
    RSChemElement parentReaction = createRSChemElement(parentReactionId);

    // Analysis only has product
    MoleculeInfoDTO product =
        MoleculeInfoDTO.builder()
            .role(MoleculeRole.PRODUCT)
            .formula("CH3COOH")
            .name("Acetic Acid")
            .smiles("CC(=O)O")
            .mass(60.05)
            .build();

    List<MoleculeInfoDTO> molecules = List.of(product);
    ElementalAnalysisDTO analysisDTO =
        ElementalAnalysisDTO.builder()
            .moleculeInfo(molecules)
            .formula("CH3COOH")
            .isReaction(true)
            .build();

    List<ChemicalImportSearchResult> searchResults = new ArrayList<>();
    searchResults.add(
        ChemicalImportSearchResult.builder()
            .name("Acetic Acid")
            .smiles("CC(=O)O")
            .formula("CH3COOH")
            .build());

    when(chemicalSearcher.searchChemicals(any(ChemicalImportSearchType.class), anyString()))
        .thenReturn(searchResults);

    stoichiometryManager.createFromAnalysis(analysisDTO, parentReaction, record, user);

    verify(stoichiometryDao, times(2)).save(any(Stoichiometry.class));
    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();

    Stoichiometry saved = savedStoichiometries.get(1);
    assertThat(saved.getMolecules()).hasSize(1);

    // Product should not be limiting reagent
    StoichiometryMolecule productMolecule = saved.getMolecules().get(0);
    assertFalse(productMolecule.getLimitingReagent());
  }

  @Test
  public void whenUpdateWithNonExistentStoichiometry_thenThrowException() {
    Long stoichiometryId = 1L;
    StoichiometryUpdateDTO stoichiometryUpdateDTO = createStoichiometryUpdateDTO(stoichiometryId);

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(null);

    Exception exception =
        assertThrows(
            StoichiometryException.class,
            () -> stoichiometryManager.update(stoichiometryUpdateDTO, user));

    assertThat(exception.getMessage())
        .contains(String.format("Stoichiometry not found with ID: %s", stoichiometryId));
  }

  @Test
  public void whenUpdateWithNonExistentMoleculeId_thenThrowException() {
    Long stoichiometryId = 1L;
    Long nonExistentMoleculeId = 999L;
    Stoichiometry existingStoichiometry = createStoichiometry(stoichiometryId, 1L, record);

    StoichiometryUpdateDTO stoichiometryUpdateDTO = new StoichiometryUpdateDTO();
    stoichiometryUpdateDTO.setId(stoichiometryId);
    StoichiometryMoleculeUpdateDTO moleculeUpdateDTO = new StoichiometryMoleculeUpdateDTO();
    moleculeUpdateDTO.setId(nonExistentMoleculeId);
    moleculeUpdateDTO.setCoefficient(2.0);
    moleculeUpdateDTO.setMass(92.14);
    stoichiometryUpdateDTO.setMolecules(Collections.singletonList(moleculeUpdateDTO));

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);

    Exception exception =
        assertThrows(
            StoichiometryException.class,
            () -> stoichiometryManager.update(stoichiometryUpdateDTO, user));

    assertThat(exception.getMessage())
        .contains(
            String.format(
                "Molecule ID %s not found in existing stoichiometry molecules.",
                nonExistentMoleculeId));
  }

  @Test
  public void whenUpdateMoleculeWithValidData_thenUpdatesSuccessfully() {
    stubSave();
    Long stoichiometryId = 1L;
    Stoichiometry existingStoichiometry = createStoichiometryWith2Molecules(stoichiometryId, 1L);
    Long existingMoleculeId = existingStoichiometry.getMolecules().get(0).getId();

    StoichiometryUpdateDTO stoichiometryUpdateDTO = new StoichiometryUpdateDTO();
    stoichiometryUpdateDTO.setId(stoichiometryId);

    StoichiometryMoleculeUpdateDTO moleculeUpdateDTO = new StoichiometryMoleculeUpdateDTO();
    moleculeUpdateDTO.setId(existingMoleculeId);
    moleculeUpdateDTO.setCoefficient(2.5);
    moleculeUpdateDTO.setMass(100.0);
    moleculeUpdateDTO.setRole(MoleculeRole.PRODUCT);
    moleculeUpdateDTO.setNotes("Updated notes");
    stoichiometryUpdateDTO.setMolecules(Collections.singletonList(moleculeUpdateDTO));

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);

    Stoichiometry result = stoichiometryManager.update(stoichiometryUpdateDTO, user);

    verify(stoichiometryDao, times(1)).save(any(Stoichiometry.class));

    Stoichiometry savedStoichiometry = stoichiometryCaptor.getValue();
    assertThat(savedStoichiometry.getMolecules()).hasSize(1);
    StoichiometryMolecule updatedMolecule = savedStoichiometry.getMolecules().get(0);
    assertThat(updatedMolecule.getCoefficient()).isCloseTo(2.5, within(0.001));
    assertThat(updatedMolecule.getMass()).isCloseTo(100.0, within(0.001));
    assertEquals(MoleculeRole.PRODUCT, updatedMolecule.getRole());
    assertEquals("Updated notes", updatedMolecule.getNotes());

    assertEquals(savedStoichiometry, result);
  }

  @Test
  public void whenUpdate_withNewMolecules_thenAddsThemCorrectly() throws Exception {
    stubSave();
    Long stoichiometryId = 1L;
    Stoichiometry existingStoichiometry = createStoichiometry(stoichiometryId, 1L, record);
    Long existingMoleculeId = existingStoichiometry.getMolecules().get(0).getId();
    RSChemElement newMolecule = createRSChemElement(99L);

    StoichiometryUpdateDTO stoichiometryUpdateDTO = new StoichiometryUpdateDTO();
    stoichiometryUpdateDTO.setId(stoichiometryId);

    List<StoichiometryMoleculeUpdateDTO> updates = new ArrayList<>();

    // Keep existing molecule
    StoichiometryMoleculeUpdateDTO existingMoleculeUpdate = new StoichiometryMoleculeUpdateDTO();
    existingMoleculeUpdate.setId(existingMoleculeId);
    updates.add(existingMoleculeUpdate);

    // Add new molecule
    StoichiometryMoleculeUpdateDTO newMoleculeUpdateDTO = new StoichiometryMoleculeUpdateDTO();
    newMoleculeUpdateDTO.setId(null);
    newMoleculeUpdateDTO.setSmiles("C6H6");
    newMoleculeUpdateDTO.setName("Benzene");
    newMoleculeUpdateDTO.setFormula("C6H6");
    newMoleculeUpdateDTO.setRole(MoleculeRole.REACTANT);
    newMoleculeUpdateDTO.setCoefficient(1.0);
    newMoleculeUpdateDTO.setMolecularWeight(78.11);
    updates.add(newMoleculeUpdateDTO);

    stoichiometryUpdateDTO.setMolecules(updates);

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);
    when(rsChemElementManager.save(any(RSChemElement.class), any(User.class)))
        .thenReturn(newMolecule);

    Stoichiometry result = stoichiometryManager.update(stoichiometryUpdateDTO, user);

    verify(stoichiometryDao, times(2)).save(any(Stoichiometry.class));

    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();
    Stoichiometry lastSavedStoichiometry =
        savedStoichiometries.get(savedStoichiometries.size() - 1);
    assertThat(lastSavedStoichiometry.getMolecules()).hasSize(2);

    StoichiometryMolecule addedMolecule =
        result.getMolecules().stream()
            .filter(m -> "Benzene".equals(m.getName()))
            .findFirst()
            .orElse(null);
    assertEquals("C6H6", addedMolecule.getSmiles());
    assertEquals(MoleculeRole.REACTANT, addedMolecule.getRole());
  }

  @Test
  public void whenUpdate_withMultipleOperations_thenHandlesAllCorrectly() throws Exception {
    stubSave();
    Long stoichiometryId = 1L;
    Stoichiometry existingStoichiometry = createStoichiometryWith2Molecules(stoichiometryId, 1L);
    Long existingMoleculeId = existingStoichiometry.getMolecules().get(0).getId();
    RSChemElement newMolecule = createRSChemElement(99L);

    StoichiometryUpdateDTO stoichiometryUpdateDTO = new StoichiometryUpdateDTO();
    stoichiometryUpdateDTO.setId(stoichiometryId);

    List<StoichiometryMoleculeUpdateDTO> updates = new ArrayList<>();

    // Update existing molecule
    StoichiometryMoleculeUpdateDTO existingMoleculeUpdate = new StoichiometryMoleculeUpdateDTO();
    existingMoleculeUpdate.setId(existingMoleculeId);
    existingMoleculeUpdate.setCoefficient(3.0);
    existingMoleculeUpdate.setMass(150.0);
    updates.add(existingMoleculeUpdate);

    // Add new molecule
    StoichiometryMoleculeUpdateDTO newMoleculeUpdate = new StoichiometryMoleculeUpdateDTO();
    newMoleculeUpdate.setId(null);
    newMoleculeUpdate.setSmiles("CH4");
    newMoleculeUpdate.setName("Methane");
    newMoleculeUpdate.setRole(MoleculeRole.AGENT);
    updates.add(newMoleculeUpdate);

    stoichiometryUpdateDTO.setMolecules(updates);

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);
    when(rsChemElementManager.save(any(RSChemElement.class), any(User.class)))
        .thenReturn(newMolecule);

    Stoichiometry result = stoichiometryManager.update(stoichiometryUpdateDTO, user);

    verify(stoichiometryDao, times(2)).save(any(Stoichiometry.class));

    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();
    Stoichiometry lastSavedStoichiometry =
        savedStoichiometries.get(savedStoichiometries.size() - 1);
    assertThat(lastSavedStoichiometry.getMolecules()).hasSize(2);

    StoichiometryMolecule updatedMolecule =
        result.getMolecules().stream()
            .filter(m -> existingMoleculeId.equals(m.getId()))
            .findFirst()
            .orElse(null);
    assertThat(updatedMolecule.getCoefficient()).isCloseTo(3.0, within(0.001));
    assertThat(updatedMolecule.getMass()).isCloseTo(150.0, within(0.001));

    StoichiometryMolecule newMol =
        result.getMolecules().stream()
            .filter(m -> "Methane".equals(m.getName()))
            .findFirst()
            .orElse(null);
    assertEquals(MoleculeRole.AGENT, newMol.getRole());
  }

  @Test
  public void whenCopyForReaction_withValidSource_thenCreatesCopyWithNewParent() throws Exception {
    stubSave();
    Long sourceParentReactionId = 1L;
    Long targetParentReactionId = 2L;
    Stoichiometry sourceStoichiometry =
        createStoichiometryWith2Molecules(1L, sourceParentReactionId);
    RSChemElement targetParentReaction = createRSChemElement(targetParentReactionId);
    RSChemElement newMolecule = createRSChemElement(99L);

    when(stoichiometryDao.findByParentReactionId(sourceParentReactionId))
        .thenReturn(Optional.of(sourceStoichiometry));

    when(rsChemElementManager.save(any(RSChemElement.class), any(User.class)))
        .thenReturn(newMolecule);

    stoichiometryManager.copy(sourceParentReactionId, targetParentReaction, user);

    verify(stoichiometryDao, times(4)).save(stoichiometryCaptor.capture());
    List<Stoichiometry> savedStoichiometries = stoichiometryCaptor.getAllValues();

    Stoichiometry finalSave = savedStoichiometries.get(savedStoichiometries.size() - 1);
    assertEquals(targetParentReaction, finalSave.getParentReaction());
    assertThat(finalSave.getMolecules()).hasSize(3);
  }

  @Test
  public void whenCopy_withInventoryLinks_thenLinksAreCreatedForNewMolecules() throws Exception {
    stubSave();
    Long sourceParentReactionId = 11L;
    RSChemElement targetParentReaction = createRSChemElement(22L);

    // Build source stoichiometry with two molecules, mol1 has inventory link
    Stoichiometry source =
        Stoichiometry.builder()
            .id(5L)
            .parentReaction(createRSChemElement(sourceParentReactionId))
            .molecules(new ArrayList<>())
            .build();
    StoichiometryMolecule mol1 =
        StoichiometryMolecule.builder()
            .id(1L)
            .stoichiometry(source)
            .rsChemElement(createRSChemElement(101L))
            .smiles("C")
            .build();
    StoichiometryMolecule mol2 =
        StoichiometryMolecule.builder()
            .id(2L)
            .stoichiometry(source)
            .rsChemElement(createRSChemElement(102L))
            .smiles("CC")
            .build();

    StoichiometryInventoryLink link1 = new StoichiometryInventoryLink();
    Sample sample = new Sample();
    sample.setId(10L);
    link1.setSample(sample);
    link1.setStoichiometryMolecule(mol1);

    mol1.setInventoryLink(link1);

    source.getMolecules().add(mol1);
    source.getMolecules().add(mol2);

    when(stoichiometryDao.findByParentReactionId(sourceParentReactionId))
        .thenReturn(Optional.of(source));

    when(rsChemElementManager.save(any(RSChemElement.class), any(User.class)))
        .thenReturn(createRSChemElement(999L));

    stoichiometryManager.copy(sourceParentReactionId, targetParentReaction, user);

    // Verify link created for mol1 copy
    ArgumentCaptor<StoichiometryInventoryLinkRequest> linkReqCaptor =
        ArgumentCaptor.forClass(StoichiometryInventoryLinkRequest.class);
    verify(stoichiometryInventoryLinkManager, times(1))
        .createLink(anyLong(), linkReqCaptor.capture(), any(User.class));

    StoichiometryInventoryLinkRequest newLink = linkReqCaptor.getValue();
    assertEquals("SA" + sample.getId(), newLink.getInventoryItemGlobalId());
  }

  @Test
  public void whenCopy_withNonExistentSource_thenThrowsException() {
    Long sourceParentReactionId = 999L;
    RSChemElement targetParentReaction = createRSChemElement(2L);

    when(stoichiometryDao.findByParentReactionId(sourceParentReactionId))
        .thenReturn(Optional.empty());

    Exception exception =
        assertThrows(
            StoichiometryException.class,
            () -> stoichiometryManager.copy(sourceParentReactionId, targetParentReaction, user));

    assertThat(exception.getMessage())
        .contains("No stoichiometry found for reaction id " + sourceParentReactionId);
  }

  @Test
  public void whenCopy_withIOException_thenThrowsStoichiometryException() throws Exception {
    stubSave();
    Long sourceParentReactionId = 1L;
    Long targetParentReactionId = 2L;
    Stoichiometry sourceStoichiometry =
        createStoichiometryWith2Molecules(1L, sourceParentReactionId);
    RSChemElement targetParentReaction = createRSChemElement(targetParentReactionId);

    when(stoichiometryDao.findByParentReactionId(sourceParentReactionId))
        .thenReturn(Optional.of(sourceStoichiometry));

    when(rsChemElementManager.save(any(RSChemElement.class), any(User.class)))
        .thenThrow(new IOException("Failed to save molecule"));

    Exception exception =
        assertThrows(
            StoichiometryException.class,
            () -> stoichiometryManager.copy(sourceParentReactionId, targetParentReaction, user));

    assertEquals(
        messages.getMessage("errors.stoichiometry.copyMoleculeFailed"), exception.getMessage());
  }

  @Test
  public void whenFromAnalysisDTO_thenReturnStoichiometryDTOWithMolecules() {
    ElementalAnalysisDTO analysisDTO = createElementalAnalysisDTO();

    StoichiometryDTO result = StoichiometryMapper.fromAnalysisDTO(analysisDTO);

    assertNotNull(result);
    assertThat(result.getMolecules()).hasSize(1);

    StoichiometryMoleculeDTO molecule = result.getMolecules().get(0);
    assertEquals(MoleculeRole.REACTANT, molecule.getRole());
    assertThat(molecule.getMolecularWeight()).isCloseTo(46.07, within(0.001));
  }

  private Stoichiometry createStoichiometryWith2Molecules(Long id, Long parentReactionId) {
    Stoichiometry stoichiometry = createStoichiometry(id, parentReactionId, record);

    StoichiometryMolecule reactant =
        StoichiometryMolecule.builder()
            .id(3L)
            .stoichiometry(stoichiometry)
            .rsChemElement(createRSChemElement(4L))
            .role(MoleculeRole.REACTANT)
            .formula("C2H6O")
            .name("Ethanol")
            .smiles("CCO")
            .molecularWeight(46.07)
            .build();
    stoichiometry.addMolecule(reactant);

    StoichiometryMolecule product =
        StoichiometryMolecule.builder()
            .id(5L)
            .stoichiometry(stoichiometry)
            .rsChemElement(createRSChemElement(6L))
            .role(MoleculeRole.PRODUCT)
            .formula("C2H4O")
            .name("Acetaldehyde")
            .smiles("CC=O")
            .molecularWeight(44.05)
            .build();
    stoichiometry.addMolecule(product);

    return stoichiometry;
  }

  private RSChemElement createRSChemElement(Long id) {
    return RSChemElement.builder().id(id).chemElements("CCO").build();
  }

  private ElementalAnalysisDTO createElementalAnalysisDTO() {
    MoleculeInfoDTO molecule =
        MoleculeInfoDTO.builder()
            .role(MoleculeRole.REACTANT)
            .formula("C2H6O")
            .name("Ethanol")
            .smiles("CCO")
            .mass(46.07)
            .build();

    return ElementalAnalysisDTO.builder()
        .moleculeInfo(Collections.singletonList(molecule))
        .formula("C2H6O")
        .isReaction(false)
        .build();
  }

  private StoichiometryUpdateDTO createStoichiometryUpdateDTO(Long id) {
    StoichiometryMoleculeUpdateDTO molecule =
        StoichiometryMoleculeUpdateDTO.builder()
            .id(2L)
            .coefficient(1.0)
            .mass(46.07)
            .actualAmount(100.0)
            .actualYield(95.0)
            .limitingReagent(true)
            .notes("Test notes")
            .build();

    return StoichiometryUpdateDTO.builder()
        .id(id)
        .molecules(Collections.singletonList(molecule))
        .build();
  }

  @Test
  public void whenUpdateWithInventoryLink_thenCreatesLink() {
    stubSave();
    Long stoichiometryId = 1L;
    Stoichiometry existingStoichiometry = createStoichiometry(stoichiometryId, 1L, record);
    StoichiometryMolecule mol = existingStoichiometry.getMolecules().get(0);
    Long moleculeId = mol.getId();

    StoichiometryUpdateDTO updateDTO = new StoichiometryUpdateDTO();
    updateDTO.setId(stoichiometryId);

    StoichiometryInventoryLinkRequest linkReq = new StoichiometryInventoryLinkRequest();
    linkReq.setInventoryItemGlobalId("SA100");

    StoichiometryMoleculeUpdateDTO molUpdate = new StoichiometryMoleculeUpdateDTO();
    molUpdate.setId(moleculeId);
    molUpdate.setInventoryLink(linkReq);
    updateDTO.setMolecules(List.of(molUpdate));

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);
    when(stoichiometryInventoryLinkManager.createLink(eq(moleculeId), eq(linkReq), eq(user)))
        .thenReturn(new StoichiometryInventoryLink());

    stoichiometryManager.update(updateDTO, user);

    verify(stoichiometryInventoryLinkManager).createLink(moleculeId, linkReq, user);
  }

  @Test
  public void whenUpdateWithNullInventoryLink_thenRemovesLink() {
    stubSave();
    Long stoichiometryId = 1L;
    Stoichiometry existingStoichiometry = createStoichiometry(stoichiometryId, 1L, record);
    StoichiometryMolecule mol = existingStoichiometry.getMolecules().get(0);
    mol.setInventoryLink(new StoichiometryInventoryLink());

    StoichiometryUpdateDTO updateDTO = new StoichiometryUpdateDTO();
    updateDTO.setId(stoichiometryId);

    StoichiometryMoleculeUpdateDTO molUpdate = new StoichiometryMoleculeUpdateDTO();
    molUpdate.setId(mol.getId());
    molUpdate.setInventoryLink(null);
    updateDTO.setMolecules(List.of(molUpdate));

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);

    stoichiometryManager.update(updateDTO, user);

    assertNull(mol.getInventoryLink());
  }

  @Test
  public void whenCreateReactionlessFromArchive_thenStoichiometryHasNoParentReactionAndMolecules()
      throws Exception {
    stubSave();
    StoichiometryDTO archived = new StoichiometryDTO();
    StoichiometryMoleculeDTO mol1 =
        StoichiometryMoleculeDTO.builder()
            .role(MoleculeRole.REACTANT)
            .formula("C2H6O")
            .name("Ethanol")
            .smiles("CCO")
            .molecularWeight(46.07)
            .coefficient(1.0)
            .mass(46.07)
            .limitingReagent(true)
            .build();
    StoichiometryMoleculeDTO mol2 =
        StoichiometryMoleculeDTO.builder()
            .role(MoleculeRole.PRODUCT)
            .formula("C2H4O")
            .name("Acetaldehyde")
            .smiles("CC=O")
            .molecularWeight(44.05)
            .coefficient(1.0)
            .build();
    archived.setMolecules(List.of(mol1, mol2));

    when(rsChemElementManager.save(any(RSChemElement.class), any(User.class)))
        .thenAnswer(invocation -> invocation.getArgument(0, RSChemElement.class));

    Stoichiometry result =
        stoichiometryManager.createReactionlessFromArchive(archived, record, user);

    assertNull(
        result.getParentReaction(),
        "Imported reaction-less stoichiometry must not link to a parent reaction");
    assertEquals(record, result.getRecord());
    assertThat(result.getMolecules()).hasSize(2);

    StoichiometryMolecule firstMol = result.getMolecules().get(0);
    assertEquals(MoleculeRole.REACTANT, firstMol.getRole());
    assertEquals("CCO", firstMol.getSmiles());
    assertEquals("Ethanol", firstMol.getName());
    assertEquals("C2H6O", firstMol.getFormula());
    assertThat(firstMol.getMolecularWeight()).isCloseTo(46.07, within(0.001));
    assertTrue(firstMol.getLimitingReagent());
    assertNotNull(
        firstMol.getRsChemElement(),
        "rs_chem_id is NOT NULL in the DB; reaction-less import must create an RSChemElement"
            + " per molecule");

    StoichiometryMolecule secondMol = result.getMolecules().get(1);
    assertEquals(MoleculeRole.PRODUCT, secondMol.getRole());
    assertNotNull(secondMol.getRsChemElement());

    // One RSChemElement saved per molecule
    verify(rsChemElementManager, times(2)).save(any(RSChemElement.class), any(User.class));
  }

  @Test
  public void whenCreateReactionlessFromArchive_withNoMolecules_thenCreatesEmptyStoichiometry()
      throws Exception {
    stubSave();
    StoichiometryDTO archived = new StoichiometryDTO();
    archived.setMolecules(null);

    Stoichiometry result =
        stoichiometryManager.createReactionlessFromArchive(archived, record, user);

    assertNull(result.getParentReaction());
    assertEquals(record, result.getRecord());
    assertTrue(
        result.getMolecules() == null || result.getMolecules().isEmpty(),
        "Empty molecule list should produce an empty molecules collection");
    verify(rsChemElementManager, never()).save(any(RSChemElement.class), any(User.class));
  }

  @Test
  public void whenUpdateWithDifferentInventoryLinkTarget_thenThrowsException() {
    Long stoichiometryId = 1L;
    Stoichiometry existingStoichiometry = createStoichiometry(stoichiometryId, 1L, record);
    StoichiometryMolecule mol = existingStoichiometry.getMolecules().get(0);

    StoichiometryInventoryLink existingLink = new StoichiometryInventoryLink();
    Sample sample = new Sample();
    sample.setId(100L);
    existingLink.setSample(sample);
    mol.setInventoryLink(existingLink);

    StoichiometryUpdateDTO updateDTO = new StoichiometryUpdateDTO();
    updateDTO.setId(stoichiometryId);

    StoichiometryInventoryLinkRequest linkReq = new StoichiometryInventoryLinkRequest();
    String updatedId = "SA200";
    linkReq.setInventoryItemGlobalId(updatedId);

    StoichiometryMoleculeUpdateDTO molUpdate = new StoichiometryMoleculeUpdateDTO();
    molUpdate.setId(mol.getId());
    molUpdate.setInventoryLink(linkReq);
    updateDTO.setMolecules(List.of(molUpdate));

    when(stoichiometryDao.get(stoichiometryId)).thenReturn(existingStoichiometry);

    assertThrows(StoichiometryException.class, () -> stoichiometryManager.update(updateDTO, user));
  }

  private void stubSave() {
    when(stoichiometryDao.save(stoichiometryCaptor.capture()))
        .thenAnswer(
            invocation -> {
              Stoichiometry s = invocation.getArgument(0, Stoichiometry.class);
              if (s.getMolecules() != null) {
                long idCounter = 100L;
                for (StoichiometryMolecule m : s.getMolecules()) {
                  if (m.getId() == null) {
                    m.setId(idCounter++);
                  }
                }
              }
              return s;
            });
  }
}
