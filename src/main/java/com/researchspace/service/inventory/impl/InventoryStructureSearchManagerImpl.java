package com.researchspace.service.inventory.impl;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.axiope.search.SearchManager;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.dao.InventoryFileDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.InventoryFile;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventoryRecord.InventoryRecordType;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.inventory.field.InventoryAttachmentField;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.IntegrationsHandler;
import com.researchspace.service.chemistry.ChemistryProvider;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.service.inventory.InventoryStructureHit;
import com.researchspace.service.inventory.InventoryStructureSearchManager;
import com.researchspace.service.inventory.SampleApiManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service("inventoryStructureSearchManager")
public class InventoryStructureSearchManagerImpl implements InventoryStructureSearchManager {

  private @Autowired ChemistryProvider chemistryProvider;
  private @Autowired RSChemElementDao rsChemElementDao;
  private @Autowired InventoryFileDao inventoryFileDao;
  private @Autowired InventoryPermissionUtils invPermissions;
  private @Autowired SampleApiManager sampleApiManager;
  private @Autowired SearchManager searchManager;
  private @Autowired IPropertyHolder properties;
  private @Autowired IntegrationsHandler integrationsHandler;

  static final String CHEMISTRY_INTEGRATION = "CHEMISTRY";
  static final String INDIGO_PROVIDER = "indigo";

  /** Same batch size the Workspace structure search uses for chem id queries. */
  @Value("${chemistry.search.chemIdsDbQuery.pageSize:1000}")
  @Setter
  private Integer idsBatchSize = 1000;

  /** The most structure hits a search collects; same default as Lucene's hit limit. */
  @Value("${inventory.structureSearch.maxHits:1000}")
  @Setter
  private Integer maxHits = 1000;

  @Override
  public boolean isStructureSearchAvailable(User user) {
    if (!INDIGO_PROVIDER.equals(properties.getChemistryProvider())) {
      return false;
    }
    IntegrationInfo chemistry = integrationsHandler.getIntegration(user, CHEMISTRY_INTEGRATION);
    return chemistry.isAvailable() && chemistry.isEnabled();
  }

  @Override
  public ApiInventorySearchResult searchByStructure(
      String smiles,
      String chemSearchType,
      String textQuery,
      InventorySearchType resultType,
      String ownedBy,
      InventorySearchDeletedOption deletedOption,
      PaginationCriteria<InventoryRecord> pgCrit,
      User user) {

    List<Long> chemIds = chemistryProvider.search(smiles, chemSearchType).getChemicalHits();
    log.info("Inventory structure search: chemistry service reported {} hits", chemIds.size());

    // one past the cap shows whether the cap cut the hits off
    List<InventoryRecord> hits =
        collectReadableHits(
            chemIds,
            user,
            rec ->
                isMatchingDeletedOption(rec, deletedOption)
                    && isMatchingType(rec, resultType)
                    && (StringUtils.isBlank(ownedBy)
                        || ownedBy.equals(rec.getOwner().getUsername())),
            maxHits + 1);
    boolean limitReached = hits.size() > maxHits;
    if (limitReached) {
      log.info("Inventory structure search: stopped at {} structure hits", maxHits);
      hits = hits.subList(0, maxHits);
    }

    ApiInventorySearchResult result;
    if (StringUtils.isBlank(textQuery)) {
      result =
          sampleApiManager.sortRepaginateConvertToApiInventorySearchResult(
              pgCrit, new ArrayList<>(hits), user);
    } else if (hits.isEmpty()) {
      result = ApiInventorySearchResult.emptyResult();
    } else {
      List<String> hitGlobalIds = hits.stream().map(InventoryRecord::getGlobalIdentifier).toList();
      result =
          searchManager.searchInventoryWithSimpleQuery(
              textQuery, resultType, null, ownedBy, deletedOption, hitGlobalIds, pgCrit, user);
    }
    if (limitReached) {
      result.setStructureSearchLimitReached(true);
    }
    return result;
  }

  @Override
  public List<InventoryStructureHit> findReadableStructureHits(
      List<Long> chemIds, int limit, User user) {
    return collectReadableHits(chemIds, user, Predicate.not(InventoryRecord::isDeleted), limit)
        .stream()
        .map(
            rec ->
                new InventoryStructureHit(
                    rec.getGlobalIdentifier(),
                    rec.getName(),
                    rec.getType(),
                    rec.getOwner().getFullName(),
                    rec.getModificationDate()))
        .toList();
  }

  /**
   * Up to {@code limit} distinct records carrying a Gallery chemistry file among the given chem
   * element ids, that the user can read, that some Inventory search lists, and that pass {@code
   * filter}. Records are loaded one batch of Gallery files at a time, stopping once the limit is
   * reached.
   */
  private List<InventoryRecord> collectReadableHits(
      List<Long> chemIds, User user, Predicate<InventoryRecord> filter, int limit) {
    List<InventoryRecord> hits = new ArrayList<>();
    if (chemIds.isEmpty() || limit <= 0) {
      return hits;
    }
    Set<Long> galleryFileIds = new LinkedHashSet<>();
    forEachBatch(
        chemIds, batch -> galleryFileIds.addAll(rsChemElementDao.getGalleryChemFileIds(batch)));

    List<Long> fileIds = new ArrayList<>(galleryFileIds);
    Set<String> seenGlobalIds = new HashSet<>();
    for (int from = 0; from < fileIds.size() && hits.size() < limit; from += idsBatchSize) {
      List<Long> batch = fileIds.subList(from, Math.min(from + idsBatchSize, fileIds.size()));
      for (InventoryRecord rec : recordsCarrying(batch)) {
        if (seenGlobalIds.add(rec.getGlobalIdentifier())
            && isReadableListedRecord(rec, user)
            && filter.test(rec)) {
          hits.add(rec);
          if (hits.size() == limit) {
            break;
          }
        }
      }
    }
    return hits;
  }

  /** The records the given Gallery files are attached to, as attachments or in fields. */
  private List<InventoryRecord> recordsCarrying(List<Long> galleryFileIds) {
    // record attachments resolve their own record; attachment-field files resolve to null
    // here and are reached through their field instead
    return Stream.concat(
            inventoryFileDao.findByMediaFileIds(galleryFileIds).stream()
                .map(InventoryFile::getInventoryRecord),
            inventoryFileDao.findAttachmentFieldsByMediaFileIds(galleryFileIds).stream()
                .map(InventoryAttachmentField::getInventoryRecord))
        .filter(Objects::nonNull)
        .toList();
  }

  /** Whether the user can read the record, and some Inventory search lists it. */
  private boolean isReadableListedRecord(InventoryRecord rec, User user) {
    return invPermissions.canUserReadInventoryRecord(rec, user)
        && !isSubSampleOfTemplate(rec)
        && !isWorkbench(rec);
  }

  private void forEachBatch(List<Long> ids, Consumer<List<Long>> action) {
    for (int from = 0; from < ids.size(); from += idsBatchSize) {
      action.accept(ids.subList(from, Math.min(from + idsBatchSize, ids.size())));
    }
  }

  private static boolean isMatchingDeletedOption(
      InventoryRecord record, InventorySearchDeletedOption option) {
    if (option == null) {
      return !record.isDeleted();
    }
    return switch (option) {
      case DELETED_ONLY -> record.isDeleted();
      case EXCLUDE -> !record.isDeleted();
      case INCLUDE -> true;
    };
  }

  private static boolean isMatchingType(InventoryRecord record, InventorySearchType type) {
    return type == null
        || type == InventorySearchType.ALL
        || record.getType() == InventoryRecordType.valueOf(type.name());
  }

  private static boolean isSubSampleOfTemplate(InventoryRecord record) {
    return record.isSubSample() && ((SubSample) record).getSample().isTemplate();
  }

  private static boolean isWorkbench(InventoryRecord record) {
    return record.isContainer() && ((Container) record).isWorkbench();
  }
}
