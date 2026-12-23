package com.researchspace.dao;

import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.RSChemElement;
import java.util.List;
import java.util.Optional;

public interface RSChemElementDao extends GenericDao<RSChemElement, Long> {

  List<RSChemElement> getAllChemElementsFromField(Long fieldId);

  List<RSChemElement> getChemElementsForReadOnlyAndClearDBSession(List<Long> chemIds);

  /**
   * Get the List of {@link RSChemElement} that matches the given EcatChemistryFile Id
   *
   * @param ecatChemFileId the ecat chemistry file id to match
   * @return the list of matching {@link RSChemElement}
   */
  List<RSChemElement> getChemElementsFromChemFileId(Long ecatChemFileId);

  /**
   * Gets an the RSChemElement of a chemistry file which hasnt been inserted into a document yet,
   * i.e has a null field id
   *
   * @param ecatChemFileId the id of the chemistry file
   * @return the RSChemElement with the chem file id and a null feild id
   */
  RSChemElement getChemElementFromChemistryGalleryFile(Long ecatChemFileId);

  /**
   * Get the list of id-smilesString pairs for all chemical items saved on database.
   *
   * @return list of 2-element arrays, each holding id of a chem element, and its smilesString
   */
  List<Object[]> getAllIdAndSmilesStringPairs();

  /**
   * Gets the element whose image represents a chemistry file: the Gallery element (no parent) if
   * there is one, else the linked element with the lowest id.
   *
   * @param ecatChemFileId the id of the chemistry file
   * @return the element, or empty if no element is linked to the file
   */
  Optional<RSChemElement> getImageElementForChemFile(Long ecatChemFileId);

  /**
   * Gets the next ids of elements in the given format, in ascending order.
   *
   * @param format the chem elements format
   * @param afterId only ids greater than this are returned
   * @param limit the maximum number of ids
   * @return a possibly empty list of ids
   */
  List<Long> getIdPageWithFormat(ChemElementsFormat format, long afterId, int limit);

  /**
   * Loads the elements with the given ids as managed entities, so changes to them are flushed.
   *
   * @param ids the element ids
   * @return the elements ordered by id; empty, without a query, if {@code ids} is empty
   */
  List<RSChemElement> getByIds(List<Long> ids);
}
