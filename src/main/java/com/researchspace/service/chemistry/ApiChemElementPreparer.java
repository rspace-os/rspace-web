package com.researchspace.service.chemistry;

import com.researchspace.model.User;
import com.researchspace.model.dtos.chemistry.ChemicalExportFormat;
import com.researchspace.service.ChemSource;
import com.researchspace.service.PreparedChemData;
import com.researchspace.service.PreparedChemData.RepeatCopy;
import com.researchspace.service.RSChemElementManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Makes the chemistry-service calls for an API field's chemistry attachment before the field save
 * transaction starts, so the slow remote calls hold no database transaction or lock. Writes
 * nothing; {@link RSChemElementManager#persistPreparedChemElement} persists the result.
 *
 * <p>Must run outside a transaction. It is deliberately not a {@code *Manager} and not
 * {@code @Transactional}, so no transaction advice applies; only the short {@link
 * RSChemElementManager#loadChemSource} read runs in one. Safe to call from parallel threads.
 */
@Component
@Slf4j
public class ApiChemElementPreparer {

  private static final int IMAGE_SIZE = 1000;

  private @Autowired RSChemElementManager rsChemElementManager;
  private @Autowired ChemistryProvider chemistryProvider;

  /**
   * Loads the chemistry source for a file and makes the chemistry-service calls today's {@code
   * createChemElement} would make for it: none to reuse the gallery element, one conversion to copy
   * a linked element, and conversion, image export and SMILES conversion for a new element.
   *
   * @param chemistryFileId the chemistry file
   * @param user the user, who must be able to read the file
   * @return the prepared values, with no entity
   */
  public PreparedChemData prepare(long chemistryFileId, User user) {
    ChemSource source = rsChemElementManager.loadChemSource(chemistryFileId, user);
    return switch (source.kind()) {
      case GALLERY_REUSE ->
          new PreparedChemData(
              source.kind(),
              chemistryFileId,
              source.chemistryFileVersion(),
              source.sourceElementId(),
              source.sourceChemElements(),
              source.sourceFormatLabel(),
              null,
              null,
              null,
              null);
      case COPY_LINKED ->
          new PreparedChemData(
              source.kind(),
              chemistryFileId,
              source.chemistryFileVersion(),
              source.sourceElementId(),
              source.sourceChemElements(),
              source.sourceFormatLabel(),
              chemistryProvider.convertToDefaultFormat(
                  source.sourceChemElements(), source.sourceFormatLabel()),
              null,
              null,
              null);
      case NEW_CONVERSION ->
          new PreparedChemData(
              source.kind(),
              chemistryFileId,
              source.chemistryFileVersion(),
              null,
              null,
              null,
              chemistryProvider.convertToDefaultFormat(source.chemString(), source.extension()),
              chemistryProvider.exportToImage(
                  source.chemString(),
                  source.extension(),
                  ChemicalExportFormat.builder().height(IMAGE_SIZE).width(IMAGE_SIZE).build()),
              getSmilesString(source.chemString(), source.extension()),
              chemistryProvider.defaultFormat());
    };
  }

  /**
   * Adds the conversion that copying the element {@code data} persists needs, for a file referenced
   * again later in the same write: one conversion for a gallery element or a new element, none for
   * a copied linked element, whose later references copy the same linked source.
   *
   * @param data a preparation of this write
   * @return {@code data}, with its repeat copy if one is needed
   */
  public PreparedChemData withRepeatCopy(PreparedChemData data) {
    String chem;
    String formatLabel;
    switch (data.kind()) {
      case GALLERY_REUSE -> {
        chem = data.sourceChemElements();
        formatLabel = data.sourceFormatLabel();
      }
      case NEW_CONVERSION -> {
        chem = data.convertedChem();
        formatLabel = data.format().getLabel();
      }
      default -> {
        return data;
      }
    }
    return data.withRepeatCopy(
        new RepeatCopy(
            chem, formatLabel, chemistryProvider.convertToDefaultFormat(chem, formatLabel)));
  }

  // same as RSChemElementManagerImpl.getSmilesString: a failed SMILES conversion is not an error
  private String getSmilesString(String chemString, String format) {
    try {
      return chemistryProvider.convert(chemString, format, "smiles");
    } catch (Exception e) {
      log.info("Unable to convert to smiles format from {}", format);
      return null;
    }
  }
}
