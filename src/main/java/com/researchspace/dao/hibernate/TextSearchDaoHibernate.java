package com.researchspace.dao.hibernate;

import com.axiope.search.IFullTextSearcher;
import com.axiope.search.InventorySearchConfig;
import com.axiope.search.SearchConfig;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.dao.TextSearchDao;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.search.impl.IndexRebuildProgress;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.search.mapper.orm.Search;
import org.hibernate.search.mapper.orm.entity.SearchIndexedEntity;
import org.hibernate.search.mapper.orm.session.SearchSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

/** Implementation of textSearchDao should be used with createTransction/closeSession first */
@Repository("textSearchDao")
public class TextSearchDaoHibernate implements TextSearchDao {

  private final Logger log = LoggerFactory.getLogger(getClass());

  private static final int DEFAULT_BATCH_SIZE = 100;

  private @Autowired SessionFactory sessionFactory;
  private @Autowired IFullTextSearcher fullTextSearcher;
  private @Autowired BaseRecordAdaptable baseRecordAdapter;

  public TextSearchDaoHibernate() {}

  @Override
  public void indexText() throws InterruptedException {
    Session ssn = sessionFactory.getCurrentSession();
    if (ssn == null) {
      throw new IllegalStateException("Error: sessionFactory cannot create session");
    }

    SearchSession fullTxt = Search.session(ssn);
    log.info("Starting to rebuild text index.");
    fullTxt
        .massIndexer()
        .batchSizeToLoadObjects(DEFAULT_BATCH_SIZE)
        // "processed": the mass indexer also reports entities that routing keeps out of the index
        .monitor(
            new IndexRebuildProgress("Database search index", "processed", countIndexedEntities()))
        .startAndWait();
    log.info("Finished rebuilding text index.");
  }

  // Counts what the mass indexer will index (a type's count includes its indexed subtypes).
  // Own transaction: like the mass indexer, it sees only committed rows.
  private long countIndexedEntities() {
    Collection<? extends SearchIndexedEntity<?>> entities =
        Search.mapping(sessionFactory).allIndexedEntities();
    return sessionFactory.fromStatelessTransaction(
        session ->
            entities.stream()
                .filter(
                    entity ->
                        entities.stream()
                            .noneMatch(
                                other ->
                                    other != entity
                                        && other.javaClass().isAssignableFrom(entity.javaClass())))
                .mapToLong(
                    entity ->
                        session
                            .createQuery(
                                "select count(e) from " + entity.jpaName() + " e", Long.class)
                            .getSingleResult())
                .sum());
  }

  @Override
  public ISearchResults<BaseRecord> getSearchedElnResults(SearchConfig srchCfg) throws IOException {
    fullTextSearcher.setBaseRecordAdaptable(baseRecordAdapter);
    if (srchCfg.getSearchStrategy() == IFullTextSearcher.ADVANCED_LUCENE_SEARCH_STRATEGY) {
      srchCfg.setAdvancedSearch(true);
    }
    return fullTextSearcher.getSearchedElnRecords(srchCfg);
  }

  @Override
  public ISearchResults<InventoryRecord> getSearchedInventoryResults(
      InventorySearchConfig searchConfig) {
    return fullTextSearcher.getSearchedInventoryRecords(searchConfig);
  }

  @Override
  public <T> List<T> searchText(String[] fields, String match, Class<T> persistentClass) {
    Session ssn = sessionFactory.getCurrentSession();

    SearchSession fullTxt = Search.session(ssn);
    log.debug("Transaction start");
    List<T> results =
        fullTxt
            .search(persistentClass)
            .where(f -> f.match().fields(fields).matching(match))
            .fetchAllHits();

    log.debug("Transaction commit");
    return results;
  }
}
