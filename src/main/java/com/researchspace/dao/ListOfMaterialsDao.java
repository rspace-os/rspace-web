package com.researchspace.dao;

import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.elninventory.ListOfMaterials;
import java.util.List;

/** For DAO operations on List of Materials. */
public interface ListOfMaterialsDao extends GenericDao<ListOfMaterials, Long> {

  List<ListOfMaterials> findLomsByElnFieldIds(Long... elnFieldIds);

  List<ListOfMaterials> findLomsByInvRecGlobalId(GlobalIdentifier invRecGlobalId);

  /**
   * Whether {@link #findLomsByInvRecGlobalId} can find lists for records with this prefix.
   * Workbenches and sample templates are never treated as list materials, so the lookup returns an
   * empty list for them.
   *
   * @param prefix global id prefix of an inventory record
   * @return {@code false} for workbenches, sample templates and non-inventory prefixes
   */
  static boolean supportsReverseLookup(GlobalIdPrefix prefix) {
    return GlobalIdPrefix.SA.equals(prefix)
        || GlobalIdPrefix.SS.equals(prefix)
        || GlobalIdPrefix.IC.equals(prefix)
        || GlobalIdPrefix.IN.equals(prefix)
        || GlobalIdPrefix.NT.equals(prefix);
  }
}
