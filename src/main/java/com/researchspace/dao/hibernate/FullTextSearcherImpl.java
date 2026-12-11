package com.researchspace.dao.hibernate;

import com.axiope.search.FieldNames;
import com.axiope.search.IFileSearcher;
import com.axiope.search.IFullTextSearcher;
import com.axiope.search.InventorySearchConfig;
import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.InventorySearchConfig.InventorySearchType;
import com.axiope.search.SearchConfig;
import com.axiope.search.SearchConstants;
import com.axiope.search.SearchQueryParseException;
import com.axiope.search.SearchUtils;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.dao.DAOUtils;
import com.researchspace.dao.RecordGroupSharingDao;
import com.researchspace.dao.RecordUserFavoritesDao;
import com.researchspace.model.EcatAudio;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatVideo;
import com.researchspace.model.IFieldLinkableElement;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.dtos.SearchOperator;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InstrumentTemplate;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.MovableInventoryRecord;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.Snippet;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.search.impl.LuceneSearchTermListFactory;
import com.researchspace.search.impl.LuceneSrchCfg;
import com.researchspace.search.impl.PostTextSearchResultFilterer;
import com.researchspace.service.impl.CustomFormAppInitialiser;
import com.researchspace.service.inventory.BarcodeApiManager;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.service.inventory.InventoryRecordRetriever;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.lucene.index.Term;
import org.hibernate.SessionFactory;
import org.hibernate.search.engine.search.predicate.SearchPredicate;
import org.hibernate.search.mapper.orm.Search;
import org.hibernate.search.mapper.orm.scope.SearchScope;
import org.hibernate.search.mapper.orm.session.SearchSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Performs Lucene-based search operations. */
@Component("fullTextSearcher")
public class FullTextSearcherImpl implements IFullTextSearcher {

  private final Logger log = LoggerFactory.getLogger(getClass());

  private final DAOUtils daoUtils;
  private final IPermissionUtils permissionUtils;
  private final InventoryPermissionUtils inventoryPermissionUtils;
  private final SessionFactory sessionFactory;
  private final LuceneSearchTermListFactory termListFactory;
  private final IFileSearcher fileSearcher;
  private final RecordUserFavoritesDao recordUserFavoritesDao;
  private final RecordGroupSharingDao recordGroupSharingDao;

  public FullTextSearcherImpl(
      DAOUtils daoUtils,
      IPermissionUtils permissionUtils,
      InventoryPermissionUtils inventoryPermissionUtils,
      SessionFactory sessionFactory,
      LuceneSearchTermListFactory termListFactory,
      IFileSearcher fileSearcher,
      RecordUserFavoritesDao recordUserFavoritesDao,
      RecordGroupSharingDao recordGroupSharingDao) {
    this.daoUtils = daoUtils;
    this.permissionUtils = permissionUtils;
    this.inventoryPermissionUtils = inventoryPermissionUtils;
    this.sessionFactory = sessionFactory;
    this.termListFactory = termListFactory;
    this.fileSearcher = fileSearcher;
    this.recordUserFavoritesDao = recordUserFavoritesDao;
    this.recordGroupSharingDao = recordGroupSharingDao;
  }

  private final RSQueryBuilder queryBuilder = new RSQueryBuilder();
  private BaseRecordAdaptable baseRecordAdapter;

  @Override
  public void setBaseRecordAdaptable(BaseRecordAdaptable baseRecordAdapter) {
    this.baseRecordAdapter = baseRecordAdapter;
  }

  @Override
  public ISearchResults<BaseRecord> getSearchedElnRecords(SearchConfig searchConfig)
      throws SearchQueryParseException {

    LuceneSrchCfg luceneSearchConfig = new LuceneSrchCfg(searchConfig, termListFactory);
    List<BaseRecord> hits;
    try {
      List<IFieldLinkableElement> hibList = getElnHibernateList(luceneSearchConfig);
      hits = filterAndSortQueryList(hibList, luceneSearchConfig);

    } catch (Exception e) {
      log.error("Error in getting the Lucene query list", e);
      throw new SearchQueryParseException(e);
    }
    if (hits.isEmpty()) {
      PaginationCriteria<?> criteria = luceneSearchConfig.getPaginationCriteria();
      return new SearchResultsImpl<>(
          List.of(), criteria.getPageNumber().intValue(), 0L, criteria.getResultsPerPage());
    }

    ISearchResults<BaseRecord> recordHits =
        new SearchResultsImpl<>(
            hits,
            luceneSearchConfig.getPaginationCriteria().getPageNumber().intValue(),
            hits.size());
    ISearchResults<BaseRecord> records = repaginateResults(luceneSearchConfig, recordHits);
    // Just unproxy if need be at the end once we have final result.
    records.getResults().replaceAll(daoUtils::initializeAndUnproxy);
    return records;
  }

  /** Paginate the results. */
  <T> ISearchResults<T> repaginateResults(LuceneSrchCfg srchConfig, ISearchResults<T> srchResults) {

    PaginationCriteria<?> pgCrit = srchConfig.getPaginationCriteria();
    int pageSize = pgCrit == null ? srchConfig.getPageSize() : pgCrit.getResultsPerPage();
    int startPage = pgCrit == null ? srchConfig.getPageNumber() : pgCrit.getPageNumber().intValue();

    int totalHits = srchResults.getResults().size();
    log.info(
        "Paginating results for pageSize={}, startPage={}, for results of size {}",
        pageSize,
        startPage,
        totalHits);

    List<T> sub = SearchUtils.repaginateResults(srchResults.getResults(), pageSize, startPage);
    return new SearchResultsImpl<>(sub, startPage, totalHits, pageSize);
  }

  /** Does final filtering on results retrieved by Lucene */
  private List<BaseRecord> filterAndSortQueryList(
      List<IFieldLinkableElement> hits, LuceneSrchCfg srchConfig) throws IOException {
    List<BaseRecord> hibernateBaseRecordList = new ArrayList<>();
    List<BaseRecord> attachmentBaseRecordList = new ArrayList<>();

    if (!hits.isEmpty()) {
      hibernateBaseRecordList =
          new PostTextSearchResultFilterer(filterResultsByPermission(srchConfig, hits), srchConfig)
              .filterAll();
      if (srchConfig.getFilters().isDocumentsFilter()) {
        hibernateBaseRecordList =
            hibernateBaseRecordList.stream()
                .filter(BaseRecord::isStructuredDocument)
                .collect(Collectors.toList());
      }
      if (srchConfig.getFilters().isOntologiesFilter()) {
        hibernateBaseRecordList =
            hibernateBaseRecordList.stream()
                .filter(
                    br ->
                        br.isStructuredDocument()
                            && br.asStrucDoc()
                                .getFormName()
                                .equals(CustomFormAppInitialiser.ONTOLOGY_FORM_NAME))
                .collect(Collectors.toList());
      }
      if (srchConfig.getFilters().isTemplatesFilter()) {
        hibernateBaseRecordList =
            hibernateBaseRecordList.stream()
                .filter(BaseRecord::isTemplate)
                .collect(Collectors.toList());
      }
    }

    Optional<String> fullTextOption = srchConfig.getFullTextOption();
    if (fullTextOption.isPresent()
        && !srchConfig.isNotebookFilter()
        && !srchConfig.getFilters().isSomeFilterActive()) {
      List<BaseRecord> attachmentList =
          srchConfig.getSearchStrategy() == ADVANCED_LUCENE_SEARCH_STRATEGY
                  && srchConfig.getOperator() == SearchOperator.AND
              ? getAttachmentsMatchingAllTerms(srchConfig)
              : getAttachmentList(
                  srchConfig, fullTextOption.get(), srchConfig.getPaginationCriteria());
      if (!attachmentList.isEmpty()) {
        attachmentBaseRecordList =
            new PostTextSearchResultFilterer(
                    filterResultsByPermission(srchConfig, attachmentList), srchConfig)
                .filterAll();
      }
    }

    List<BaseRecord> resultList = new ArrayList<>();
    resultList.addAll(hibernateBaseRecordList);
    resultList.addAll(attachmentBaseRecordList);

    if (srchConfig.getFilters().isSharedFilter()) {
      List<BaseRecord> sharedRecords =
          recordGroupSharingDao.getSharedRecordsWithUser(srchConfig.getAuthenticatedUser());
      resultList.retainAll(sharedRecords);
    }

    if (srchConfig.getFilters().isFavoritesFilter()) {
      List<BaseRecord> userFavourites =
          recordUserFavoritesDao.getFavoriteRecordsByUser(
              srchConfig.getAuthenticatedUser().getId());
      resultList.retainAll(userFavourites);
    }

    // When we retrieve only results from LuceneFTsearchIndices.
    // We don't need order the results.
    if (!hibernateBaseRecordList.isEmpty()) {
      SearchUtils.sortList(resultList, srchConfig.getPaginationCriteria());
    }

    return resultList;
  }

  /** Filter textFieldHits list checking if authenticated user has "READ" permission. */
  private List<BaseRecord> filterResultsByPermission(
      LuceneSrchCfg srchConfig, List<? extends IFieldLinkableElement> textFieldHits) {

    List<BaseRecord> filtered = new LinkedList<>();
    Set<Long> sids = new HashSet<>(); // reduce duplicate

    for (IFieldLinkableElement field : textFieldHits) {
      Optional<BaseRecord> owningRecordOpt = baseRecordAdapter.getAsBaseRecord(field);
      if (owningRecordOpt.isEmpty()) {
        log.warn("Couldn't adapt null result to BaseRecord");
        continue;
      }

      BaseRecord owningRecord = owningRecordOpt.get();
      Long baseRecordId = owningRecord.getId();
      if (!sids.contains(baseRecordId)
          && permissionUtils.isPermitted(
              owningRecord, PermissionType.READ, srchConfig.getAuthenticatedUser())) {
        filtered.add(owningRecord);
        sids.add(owningRecord.getId());
      }
    }

    return filtered;
  }

  /**
   * Search through ELN records.
   *
   * @return List<IFieldLinkableElement> found elements
   */
  // All @Indexed entity types that participate in ELN full-text search.
  // Mirrors the original Hibernate Search 5 scope of BaseRecord subclasses + EcatCommentItem.
  private static final List<Class<? extends IFieldLinkableElement>> ELN_SEARCH_CLASSES =
      List.of(
          StructuredDocument.class,
          Folder.class,
          Notebook.class,
          Snippet.class,
          EcatCommentItem.class,
          EcatAudio.class,
          EcatImage.class,
          EcatVideo.class,
          EcatDocumentFile.class,
          EcatChemistryFile.class);

  List<IFieldLinkableElement> getElnHibernateList(LuceneSrchCfg srchConfig) {
    SearchSession searchSession = getSearchSession();
    SearchScope<IFieldLinkableElement> scope = searchSession.scope(ELN_SEARCH_CLASSES);
    SearchPredicate predicate = queryBuilder.getSearchPredicate(scope, srchConfig);
    if (predicate == null) {
      log.info("Field is NULL on search");
      return new ArrayList<>();
    }
    List<IFieldLinkableElement> results =
        new ArrayList<>(
            searchSession.search(scope).where(predicate).fetchHits(srchConfig.getMaxResults()));
    return results;
  }

  private List<BaseRecord> filterAttachmentMetadata(
      List<BaseRecord> attachments, LuceneSrchCfg config, List<Term> metadataTerms) {
    SearchSession session = getSearchSession();
    SearchScope<IFieldLinkableElement> scope = session.scope(ELN_SEARCH_CLASSES);
    SearchPredicate predicate = queryBuilder.getSearchPredicate(scope, config, metadataTerms);
    if (predicate == null) {
      return List.of();
    }
    // An ID predicate uses a set query, avoiding one Boolean clause per candidate.
    Set<Long> candidateIds =
        attachments.stream().map(BaseRecord::getId).collect(Collectors.toSet());
    Set<Long> matchingIds =
        session
            .search(scope)
            .where(f -> f.bool().must(predicate).filter(f.id().matchingAny(candidateIds)))
            .fetchHits(config.getMaxResults())
            .stream()
            .flatMap(hit -> baseRecordAdapter.getAsBaseRecord(hit).stream())
            .map(BaseRecord::getId)
            .collect(Collectors.toSet());
    return attachments.stream()
        .filter(file -> matchingIds.contains(file.getId()))
        .collect(Collectors.toList());
  }

  /** Returns Search Session */
  private SearchSession getSearchSession() {
    return Search.session(sessionFactory.getCurrentSession());
  }

  /**
   * Searching content in Ecat Documents File (pdf, docs,...). The result is included in the full
   * text search.
   */
  private List<BaseRecord> getAttachmentList(
      LuceneSrchCfg config, String term, PaginationCriteria<?> criteria) throws IOException {
    if (term.startsWith(SearchConstants.NATIVE_LUCENE_PREFIX)) {
      term = term.substring(2);
    }

    return fileSearcher
        .searchContents(term, baseRecordCriteria(criteria), config.getAuthenticatedUser())
        .getResults();
  }

  /**
   * Files matching every Text row and every other condition of an advanced AND search. Each row is
   * searched across the first {@code maxResults} files, not one page, so the merged workspace
   * results are paginated only after filtering.
   */
  private List<BaseRecord> getAttachmentsMatchingAllTerms(LuceneSrchCfg config) throws IOException {
    PaginationCriteria<?> page = config.getPaginationCriteria();
    PaginationCriteria<BaseRecord> candidates = new PaginationCriteria<>(BaseRecord.class);
    candidates.setOrderBy(page.getOrderBy());
    candidates.setSortOrder(page.getSortOrder());
    candidates.setPageNumber(0L);
    candidates.setResultsPerPage(config.getMaxResults());
    List<Term> textTerms = config.getTermList().get(FieldNames.FIELD_DATA);
    List<BaseRecord> attachments =
        new ArrayList<>(getAttachmentList(config, textTerms.get(0).text(), candidates));
    for (Term textTerm : textTerms.subList(1, textTerms.size())) {
      if (attachments.isEmpty()) {
        return attachments;
      }
      Set<Long> matchingIds =
          getAttachmentList(config, textTerm.text(), candidates).stream()
              .map(BaseRecord::getId)
              .collect(Collectors.toSet());
      attachments.removeIf(file -> !matchingIds.contains(file.getId()));
    }
    List<Term> metadataTerms =
        config.getAllTerms().stream()
            .filter(term -> !FieldNames.FIELD_DATA.equals(term.field()))
            .collect(Collectors.toList());
    if (attachments.isEmpty() || metadataTerms.isEmpty()) {
      return attachments;
    }
    return filterAttachmentMetadata(attachments, config, metadataTerms);
  }

  List<InventoryRecord> getLuceneInventoryQueryList(LuceneSrchCfg srchConfig) {
    SearchSession searchSession = getSearchSession();
    List<Class<? extends InventoryRecord>> resultClasses;
    SearchPredicate predicate;
    InventorySearchType searchType = srchConfig.getSearchType();
    switch (searchType) {
      case SAMPLE_TEMPLATE:
      case SAMPLE:
        // Sample and SampleTemplate have separate Lucene indexes; targeting the abstract
        // SampleEntity searches both, and search-type post-filtering picks the right kind
        resultClasses = List.of(SampleEntity.class);
        break;
      case SUBSAMPLE:
        resultClasses = List.of(SubSample.class);
        break;
      case CONTAINER:
        resultClasses = List.of(Container.class);
        break;
      case INSTRUMENT:
        resultClasses = List.of(Instrument.class);
        break;
      case INSTRUMENT_TEMPLATE:
        resultClasses = List.of(InstrumentTemplate.class);
        break;
      case ALL:
        resultClasses =
            List.of(
                SampleEntity.class,
                SubSample.class,
                Container.class,
                Instrument.class,
                InstrumentTemplate.class);
        break;
      default:
        throw new IllegalArgumentException("unknown requested search type: " + searchType);
    }
    SearchScope<InventoryRecord> scope = searchSession.scope(resultClasses);
    predicate = queryBuilder.getSearchPredicate(scope, srchConfig);
    if (predicate == null) {
      log.info("Query is null on search, returning empty result list");
      return new ArrayList<>();
    }
    List<InventoryRecord> result =
        new ArrayList<>(
            searchSession
                .search(scope)
                .where(predicate)
                .sort(
                    f ->
                        f.composite(
                            b -> {
                              b.add(f.score());
                              b.add(f.field("id_sort").asc());
                            }))
                .fetchHits(srchConfig.getMaxResults()));

    if (!result.isEmpty()) {
      SearchUtils.sortInventoryList(result, srchConfig.getPaginationCriteria());
    }

    return result;
  }

  @SuppressWarnings("unchecked") // PaginationCriteria's T is a compile-time result marker only.
  private static PaginationCriteria<BaseRecord> baseRecordCriteria(PaginationCriteria<?> criteria) {
    return (PaginationCriteria<BaseRecord>) criteria;
  }

  @Override
  public ISearchResults<InventoryRecord> getSearchedInventoryRecords(
      InventorySearchConfig srchConfigInput) {
    LuceneSrchCfg srchConfig = new LuceneSrchCfg(srchConfigInput, termListFactory);
    // The default-owner and read-permission filters apply to LUCENE hits only. Direct global-id /
    // barcode hits are deliberately exempt: by design they may return records the user cannot
    // fully read, which the API layer then strips down to public-view fields
    // (ApiInventoryRecordInfo.clearPropertiesForPublicView; contract pinned by
    // SearchManagerTest.inventorySearchForLimitedAndPublicView). The default-owner post-filter
    // exists only to compensate for the default owners being added to the Lucene username filter
    // (RSDEV-1219 E2), so it has no role on the direct-lookup path either: a default owner's
    // ordinary record found by exact id/barcode is public-view sanitised like anyone else's.
    List<InventoryRecord> luceneHits =
        getLuceneInventoryQueryList(srchConfig).stream()
            .filter(
                rec ->
                    isNotOwnedByDefaultTemplatesOwnerOrTemplate(
                        rec, srchConfigInput.getDefaultTemplatesOwners()))
            .filter(rec -> canCurrentUserReadInvRec(rec, srchConfigInput.getAuthenticatedUser()))
            .collect(Collectors.toList());
    List<InventoryRecord> dbHits =
        findInvRecordsWithGlobalIdOrBarcodeMatchingSearchQuery(srchConfigInput);
    List<InventoryRecord> finalHits =
        Stream.concat(luceneHits.stream(), dbHits.stream())
            .distinct()
            .filter(rec -> isMatchingDeletedItemsOption(rec, srchConfigInput.getDeletedOption()))
            .filter(this::isNotSubSampleOfTemplate)
            .filter(this::isNotWorkbench)
            .filter(rec -> isMatchingTemplateOption(rec, srchConfigInput.getSearchType()))
            .collect(Collectors.toList());
    finalHits = limitToRecordsWithGlobalId(finalHits, srchConfigInput.getLimitResultsToGlobalIds());

    ISearchResults<InventoryRecord> searchResults =
        new SearchResultsImpl<>(
            finalHits,
            srchConfig.getPaginationCriteria().getPageNumber().intValue(),
            finalHits.size());
    return repaginateResults(srchConfig, searchResults);
  }

  @Autowired private InventoryRecordRetriever invRecRetriever;

  @Autowired private BarcodeApiManager barcodeApiMgr;

  private List<InventoryRecord> findInvRecordsWithGlobalIdOrBarcodeMatchingSearchQuery(
      InventorySearchConfig srchConfigInput) {
    if (ArrayUtils.isEmpty(srchConfigInput.getOptions())
        || !srchConfigInput.getOptions()[0].equals(SearchConstants.INVENTORY_SEARCH_OPTION)) {
      return null;
    }
    String query = srchConfigInput.getOriginalSearchQuery();

    List<InventoryRecord> hits = new ArrayList<>();
    // add global id match
    if (GlobalIdentifier.isValid(query)) {
      InventoryRecord foundRec =
          invRecRetriever.getInvRecordByGlobalId(new GlobalIdentifier(query));
      addSearchByIdResultIfMatchingSearchConfig(foundRec, hits, srchConfigInput);
    }
    // add barcode match
    List<InventoryRecord> itemsWithMatchingBarcode = barcodeApiMgr.findItemsByBarcodeData(query);
    for (InventoryRecord foundRec : itemsWithMatchingBarcode) {
      addSearchByIdResultIfMatchingSearchConfig(foundRec, hits, srchConfigInput);
    }
    return hits;
  }

  private void addSearchByIdResultIfMatchingSearchConfig(
      InventoryRecord foundRec, List<InventoryRecord> hits, InventorySearchConfig srchConfigInput) {

    if (foundRec == null
        || hits.contains(foundRec)
        || !isMatchingSearchType(foundRec, srchConfigInput.getSearchType())
        || !isMatchingParentOid(foundRec, srchConfigInput.getParentOid())) {
      return;
    }

    hits.add(foundRec);
  }

  private boolean isMatchingSearchType(InventoryRecord foundRec, InventorySearchType searchType) {
    // a template's type is SAMPLE_TEMPLATE, so the type-name arm no longer matches templates for
    // SAMPLE searches (isMatchingTemplateOption used to drop them later; same outcome), and the
    // explicit last arm matches them for SAMPLE_TEMPLATE searches
    return searchType == null
        || searchType.equals(InventorySearchType.ALL)
        || searchType.toString().equals(foundRec.getType().toString())
        || (searchType.equals(InventorySearchType.SAMPLE_TEMPLATE)
            && foundRec.isSample()
            && ((Sample) foundRec).isTemplate());
  }

  private boolean isMatchingDeletedItemsOption(
      InventoryRecord record, InventorySearchDeletedOption deletedOption) {
    switch (deletedOption) {
      case DELETED_ONLY:
        return record.isDeleted();
      case EXCLUDE:
        return !record.isDeleted();
      case INCLUDE:
      default:
        return true;
    }
  }

  private boolean isMatchingParentOid(InventoryRecord foundRec, GlobalIdentifier parentOid) {
    if (parentOid == null) {
      return true;
    }
    if (GlobalIdPrefix.IC.equals(parentOid.getPrefix())
        || GlobalIdPrefix.BE.equals(parentOid.getPrefix())) {
      if (foundRec instanceof MovableInventoryRecord) {
        Container foundRecParent = ((MovableInventoryRecord) foundRec).getParentContainer();
        return foundRecParent != null && foundRecParent.getOid().equals(parentOid);
      }
    } else if (GlobalIdPrefix.IT.equals(parentOid.getPrefix())) {
      // only concrete samples have a parent template; a template hit fails the isSample() check,
      // matching the old behavior where a template's parentTemplateId was always null
      return foundRec.isSample()
          && parentOid.getDbId().equals(((Sample) foundRec).getParentTemplateId());
    } else if (GlobalIdPrefix.SA.equals(parentOid.getPrefix())) {
      return foundRec.isSubSample()
          && parentOid.getDbId().equals(((SubSample) foundRec).getParentSampleId());
    }
    return false;
  }

  private boolean isNotSubSampleOfTemplate(InventoryRecord record) {
    return !(record.isSubSample() && ((SubSample) record).getSample().isTemplate());
  }

  private boolean isNotWorkbench(InventoryRecord record) {
    return !(record.isContainer() && ((Container) record).isWorkbench());
  }

  private boolean isMatchingTemplateOption(InventoryRecord record, InventorySearchType searchType) {
    boolean isTemplate = record.isSampleTemplate();
    if (isTemplate
        && !(searchType == InventorySearchType.ALL
            || searchType == InventorySearchType.SAMPLE_TEMPLATE)) {
      return false;
    }
    return isTemplate || searchType != InventorySearchType.SAMPLE_TEMPLATE;
  }

  // package-private + static for unit testing: a pure predicate over (record, default owners).
  static boolean isNotOwnedByDefaultTemplatesOwnerOrTemplate(
      InventoryRecord rec, Set<String> defaultTemplatesOwners) {
    if (defaultTemplatesOwners == null || defaultTemplatesOwners.isEmpty()) {
      return true; // we were not adding any default templates owner to the search filter
    }
    boolean notOwnedByDefaultTemplateOwner =
        !defaultTemplatesOwners.contains(rec.getOwner().getUsername());
    // keep every default owner's templates (sample and instrument) but exclude their other records
    return notOwnedByDefaultTemplateOwner || rec.isSampleTemplate() || rec.isInstrumentTemplate();
  }

  private boolean canCurrentUserReadInvRec(InventoryRecord rec, User authenticatedUser) {
    return inventoryPermissionUtils.canUserReadInventoryRecord(rec, authenticatedUser);
  }

  private List<InventoryRecord> limitToRecordsWithGlobalId(
      List<InventoryRecord> hits, List<String> limitResultsToGlobalIds) {
    if (limitResultsToGlobalIds == null || CollectionUtils.isEmpty(hits)) {
      return hits;
    }
    return hits.stream()
        .filter(hit -> limitResultsToGlobalIds.contains((hit.getGlobalIdentifier())))
        .collect(Collectors.toList());
  }
}
