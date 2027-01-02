package com.researchspace.service.impl;

import com.researchspace.api.v1.model.stoichiometry.StoichiometryInventoryLinkRequest;
import com.researchspace.dao.StoichiometryDao;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.dtos.chemistry.ChemicalImportSearchResult;
import com.researchspace.model.dtos.chemistry.ChemicalImportSearchType;
import com.researchspace.model.dtos.chemistry.ElementalAnalysisDTO;
import com.researchspace.model.dtos.chemistry.MoleculeInfoDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryMapper;
import com.researchspace.model.dtos.chemistry.StoichiometryMoleculeDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryMoleculeUpdateDTO;
import com.researchspace.model.dtos.chemistry.StoichiometryUpdateDTO;
import com.researchspace.model.record.Record;
import com.researchspace.model.stoichiometry.MoleculeRole;
import com.researchspace.model.stoichiometry.Stoichiometry;
import com.researchspace.model.stoichiometry.StoichiometryMolecule;
import com.researchspace.service.AuditManager;
import com.researchspace.service.ChemicalImportException;
import com.researchspace.service.ChemicalSearcher;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RSChemElementManager;
import com.researchspace.service.StoichiometryInventoryLinkManager;
import com.researchspace.service.StoichiometryManager;
import com.researchspace.service.chemistry.StoichiometryException;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class StoichiometryManagerImpl extends GenericManagerImpl<Stoichiometry, Long>
    implements StoichiometryManager {

  private final StoichiometryDao stoichiometryDao;
  private final RSChemElementManager rsChemElementManager;
  private final ChemicalSearcher chemicalSearcher;
  private final AuditManager auditManager;
  private final StoichiometryInventoryLinkManager stoichiometryInventoryLinkManager;
  private final MessageSourceUtils messages;

  @Autowired
  public StoichiometryManagerImpl(
      StoichiometryDao stoichiometryDao,
      RSChemElementManager rsChemElementManager,
      ChemicalSearcher chemicalSearcher,
      AuditManager auditManager,
      // avoids circular dependency
      @Lazy StoichiometryInventoryLinkManager stoichiometryInventoryLinkManager,
      MessageSourceUtils messages) {
    super(stoichiometryDao);
    this.stoichiometryDao = stoichiometryDao;
    this.rsChemElementManager = rsChemElementManager;
    this.chemicalSearcher = chemicalSearcher;
    this.auditManager = auditManager;
    this.stoichiometryInventoryLinkManager = stoichiometryInventoryLinkManager;
    this.messages = messages;
  }

  @Override
  public Optional<Stoichiometry> findByParentReactionId(Long parentReactionId) {
    return stoichiometryDao.findByParentReactionId(parentReactionId);
  }

  @Override
  public Optional<Stoichiometry> findByRecordId(Long recordId) {
    return stoichiometryDao.findByRecordId(recordId);
  }

  @Override
  public AuditedEntity<Stoichiometry> getRevision(long id, Long revision, User user) {
    if (revision == null) {
      return auditManager.getNewestRevisionForEntity(Stoichiometry.class, id);
    }
    return auditManager.getObjectForRevision(Stoichiometry.class, id, revision);
  }

  @Override
  public Stoichiometry createNewFromDataWithoutInventoryLinks(
      StoichiometryDTO existing, RSChemElement parentReaction, User user) {
    Stoichiometry stoichiometry =
        Stoichiometry.builder()
            .parentReaction(parentReaction)
            .record(parentReaction.getRecord())
            .build();
    stoichiometry = save(stoichiometry);
    if (existing.getMolecules() != null) {
      for (StoichiometryMoleculeDTO moleculeDTO : existing.getMolecules()) {
        RSChemElement molecule = createNewRsChemElement(user, moleculeDTO);
        StoichiometryMolecule copyMolecule = buildMolecule(moleculeDTO, stoichiometry, molecule);
        stoichiometry.addMolecule(copyMolecule);
      }
    }
    return save(stoichiometry);
  }

  @Override
  public Stoichiometry createFromAnalysis(
      ElementalAnalysisDTO analysisDTO, RSChemElement parentReaction, Record record, User user)
      throws IOException {
    Stoichiometry stoichiometry =
        Stoichiometry.builder().parentReaction(parentReaction).record(record).build();

    stoichiometry = save(stoichiometry);

    if (analysisDTO.getMoleculeInfo() != null) {
      for (MoleculeInfoDTO moleculeInfo : analysisDTO.getMoleculeInfo()) {
        RSChemElement molecule =
            RSChemElement.builder().chemElements(moleculeInfo.getSmiles()).build();
        molecule = rsChemElementManager.save(molecule, user);

        String pubChemName = null;
        try {
          pubChemName =
              chemicalSearcher
                  .searchChemicals(ChemicalImportSearchType.SMILES, moleculeInfo.getSmiles())
                  .stream()
                  .findFirst()
                  .map(ChemicalImportSearchResult::getName)
                  .orElse(null);
        } catch (ChemicalImportException e) {
          log.warn(
              "Unable to find chemical name for smiles: {}. {}",
              moleculeInfo.getSmiles(),
              e.getMessage());
        }
        StoichiometryMolecule stoichiometryMolecule =
            StoichiometryMolecule.builder()
                .stoichiometry(stoichiometry)
                .rsChemElement(molecule)
                .role(moleculeInfo.getRole())
                .smiles(moleculeInfo.getSmiles())
                .molecularWeight(moleculeInfo.getMass())
                .name(pubChemName)
                .formula(moleculeInfo.getFormula())
                .limitingReagent(false)
                .build();

        stoichiometry.addMolecule(stoichiometryMolecule);
      }
    }

    // Set first reactant as limiting reagent
    if (stoichiometry.getMolecules() != null && !stoichiometry.getMolecules().isEmpty()) {
      Optional<StoichiometryMolecule> firstReactant =
          stoichiometry.getMolecules().stream()
              .filter(molecule -> molecule.getRole() == MoleculeRole.REACTANT)
              .findFirst();

      firstReactant.ifPresent(
          stoichiometryMolecule -> stoichiometryMolecule.setLimitingReagent(true));
    }

    return save(stoichiometry);
  }

  @Override
  public Stoichiometry createEmpty(Record record, User user) {
    Stoichiometry stoichiometry = Stoichiometry.builder().record(record).build();
    return save(stoichiometry);
  }

  @Override
  public Stoichiometry createReactionlessFromArchive(
      StoichiometryDTO existing, Record record, User user) {
    Stoichiometry stoichiometry = createEmpty(record, user);
    if (existing.getMolecules() != null) {
      for (StoichiometryMoleculeDTO moleculeDTO : existing.getMolecules()) {
        RSChemElement chemElement = createNewRsChemElement(user, moleculeDTO);
        StoichiometryMolecule molecule = buildMolecule(moleculeDTO, stoichiometry, chemElement);
        stoichiometry.addMolecule(molecule);
      }
    }
    return save(stoichiometry);
  }

  @Override
  public Stoichiometry update(StoichiometryUpdateDTO stoichiometryUpdate, User user) {
    Stoichiometry stoichiometry = get(stoichiometryUpdate.getId());
    if (stoichiometry == null) {
      throw new StoichiometryException(
          "Stoichiometry not found with ID: " + stoichiometryUpdate.getId());
    }
    Set<Long> keepIds = processUpdates(stoichiometry, stoichiometryUpdate.getMolecules(), user);

    removeMoleculesNotInKeep(stoichiometry.getMolecules(), keepIds);
    stoichiometry.touchForAudit();
    return save(stoichiometry);
  }

  @Override
  public Stoichiometry copy(
      Long sourceParentReactionId, RSChemElement newParentReaction, User user) {
    Stoichiometry originalStoich =
        findByParentReactionId(sourceParentReactionId)
            .orElseThrow(
                () ->
                    new StoichiometryException(
                        "No stoichiometry found for reaction id " + sourceParentReactionId));
    return copy(originalStoich, newParentReaction, newParentReaction.getRecord(), user);
  }

  @Override
  public Stoichiometry copy(
      Stoichiometry originalStoich, RSChemElement newParentReaction, Record newRecord, User user) {
    Stoichiometry newStoich =
        Stoichiometry.builder().parentReaction(newParentReaction).record(newRecord).build();
    newStoich = save(newStoich);

    if (originalStoich.getMolecules() != null) {
      for (StoichiometryMolecule originalMol : originalStoich.getMolecules()) {
        RSChemElement newMol = createNewRsChemElement(user, originalMol);
        StoichiometryMolecule copy = buildMolecule(originalMol, newStoich, newMol);
        newStoich.addMolecule(copy);
        // Save parent Stoichiometry to ensure the newly created molecule gets an ID, required for
        // copying inventory links and further updates
        newStoich = save(newStoich);
        if (originalMol.getInventoryLink() != null) {
          copyInventoryLink(user, originalMol, copy);
        }
      }
    }
    return newStoich;
  }

  private void copyInventoryLink(
      User user, StoichiometryMolecule sourceMol, StoichiometryMolecule copy) {
    StoichiometryInventoryLinkRequest link =
        StoichiometryInventoryLinkRequest.builder()
            .inventoryItemGlobalId(
                sourceMol.getInventoryLink().getConnectedRecordGlobalIdentifier())
            .build();
    stoichiometryInventoryLinkManager.createLink(copy.getId(), link, user);
  }

  public static StoichiometryMolecule buildMolecule(
      StoichiometryMolecule sourceMol, Stoichiometry target, RSChemElement newMol) {
    return buildMolecule(StoichiometryMapper.moleculeToDTO(sourceMol), target, newMol);
  }

  public static StoichiometryMolecule buildMolecule(
      StoichiometryMoleculeDTO sourceMol, Stoichiometry target, RSChemElement newMol) {
    return StoichiometryMolecule.builder()
        .stoichiometry(target)
        .rsChemElement(newMol)
        .role(sourceMol.getRole())
        .smiles(sourceMol.getSmiles())
        .name(sourceMol.getName())
        .formula(sourceMol.getFormula())
        .molecularWeight(sourceMol.getMolecularWeight())
        .coefficient(sourceMol.getCoefficient())
        .mass(sourceMol.getMass())
        .actualAmount(sourceMol.getActualAmount())
        .actualYield(sourceMol.getActualYield())
        .limitingReagent(sourceMol.getLimitingReagent())
        .notes(sourceMol.getNotes())
        .build();
  }

  private RSChemElement createNewRsChemElement(User user, StoichiometryMoleculeDTO sourceMol) {
    return createNewRsChemElement(user, sourceMol.getSmiles());
  }

  private RSChemElement createNewRsChemElement(User user, StoichiometryMolecule sourceMol) {
    return createNewRsChemElement(user, sourceMol.getSmiles());
  }

  private RSChemElement createNewRsChemElement(User user, String smiles) {
    RSChemElement newMol;
    try {
      newMol =
          rsChemElementManager.save(RSChemElement.builder().chemElements(smiles).build(), user);
    } catch (IOException e) {
      throw new StoichiometryException(
          messages.getMessage("errors.stoichiometry.copyMoleculeFailed"), e);
    }
    return newMol;
  }

  private Set<Long> processUpdates(
      Stoichiometry stoichiometry, List<StoichiometryMoleculeUpdateDTO> updates, User user) {
    Set<Long> keepIds = new HashSet<>();
    if (updates == null || updates.isEmpty()) {
      return keepIds;
    }

    Map<Long, StoichiometryMolecule> idToMol =
        buildExistingMoleculesMap(stoichiometry.getMolecules());

    for (StoichiometryMoleculeUpdateDTO update : updates) {
      if (update.getId() == null) {
        StoichiometryMolecule newMol = addNewMoleculeFromDto(stoichiometry, update, user);
        keepIds.add(newMol.getId());
        continue;
      }

      StoichiometryMolecule existing = idToMol.get(update.getId());
      if (existing == null) {
        throw new StoichiometryException(
            messages.getMessage(
                "errors.stoichiometry.moleculeNotFound", new Object[] {update.getId()}));
      }

      applyFieldUpdates(existing, update, user);
      keepIds.add(existing.getId());
    }

    return keepIds;
  }

  private StoichiometryMolecule addNewMoleculeFromDto(
      Stoichiometry stoichiometry, StoichiometryMoleculeUpdateDTO updateMol, User user) {
    if (updateMol.getSmiles() == null || updateMol.getSmiles().isBlank()) {
      throw new StoichiometryException(messages.getMessage("errors.stoichiometry.smilesRequired"));
    }

    RSChemElement molecule = RSChemElement.builder().chemElements(updateMol.getSmiles()).build();
    try {
      molecule = rsChemElementManager.save(molecule, user);
    } catch (IOException e) {
      throw new StoichiometryException(
          messages.getMessage("errors.stoichiometry.saveMoleculeFailed"), e);
    }

    StoichiometryMolecule newMol =
        StoichiometryMolecule.builder()
            .stoichiometry(stoichiometry)
            .rsChemElement(molecule)
            .role(updateMol.getRole())
            .smiles(updateMol.getSmiles())
            .name(updateMol.getName())
            .coefficient(updateMol.getCoefficient())
            .molecularWeight(updateMol.getMolecularWeight())
            .formula(updateMol.getFormula())
            .limitingReagent(updateMol.getLimitingReagent())
            .mass(updateMol.getMass())
            .actualAmount(updateMol.getActualAmount())
            .actualYield(updateMol.getActualYield())
            .notes(updateMol.getNotes())
            .build();

    stoichiometry.addMolecule(newMol);
    save(stoichiometry); // ensure new molecule gets an ID for linking
    processInventoryLinkUpdate(newMol, updateMol.getInventoryLink(), user);
    return newMol;
  }

  private void applyFieldUpdates(
      StoichiometryMolecule existing, StoichiometryMoleculeUpdateDTO update, User user) {
    existing.setCoefficient(update.getCoefficient());
    existing.setMass(update.getMass());
    existing.setActualAmount(update.getActualAmount());
    existing.setActualYield(update.getActualYield());
    existing.setLimitingReagent(update.getLimitingReagent());
    existing.setNotes(update.getNotes());
    existing.setRole(update.getRole());

    processInventoryLinkUpdate(existing, update.getInventoryLink(), user);
  }

  private void processInventoryLinkUpdate(
      StoichiometryMolecule molecule, StoichiometryInventoryLinkRequest linkRequest, User user) {
    if (linkRequest == null) {
      // remove link
      molecule.setInventoryLink(null);
    } else {
      // create new
      if (molecule.getInventoryLink() == null) {
        molecule.setInventoryLink(
            stoichiometryInventoryLinkManager.createLink(molecule.getId(), linkRequest, user));
      } else if (!molecule
          .getInventoryLink()
          .getConnectedRecordGlobalIdentifier()
          .equals(linkRequest.getInventoryItemGlobalId())) {
        // Throw exception if attempting to update an existing link's target
        throw new StoichiometryException(
            "Directly updating an inventory link target is not supported. To change the target,"
                + " first set the inventoryLink to null to remove the existing link.");
      }
    }
  }

  private void removeMoleculesNotInKeep(
      List<StoichiometryMolecule> existingMolecules, Set<Long> keepIds) {
    if (existingMolecules != null) {
      existingMolecules.removeIf(m -> m.getId() != null && !keepIds.contains(m.getId()));
    }
  }

  private static Map<Long, StoichiometryMolecule> buildExistingMoleculesMap(
      List<StoichiometryMolecule> current) {
    Map<Long, StoichiometryMolecule> byId = new HashMap<>();
    if (current != null) {
      for (StoichiometryMolecule m : current) {
        if (m.getId() != null) {
          byId.put(m.getId(), m);
        }
      }
    }
    return byId;
  }
}
