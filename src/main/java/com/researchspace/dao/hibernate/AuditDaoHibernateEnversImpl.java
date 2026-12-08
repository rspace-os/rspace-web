package com.researchspace.dao.hibernate;

import com.researchspace.core.util.DateRange;
import com.researchspace.core.util.FilterCriteria;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.dao.AuditDao;
import com.researchspace.model.EcatCommentItem;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.FieldAttachment;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.Version;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.audit.AuditedRecord;
import com.researchspace.model.dtos.RevisionSearchCriteria;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.RecordToFolder;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.sort.DeletedRecordSort;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.envers.AuditReader;
import org.hibernate.envers.AuditReaderFactory;
import org.hibernate.envers.DefaultRevisionEntity;
import org.hibernate.envers.RevisionType;
import org.hibernate.envers.exception.AuditException;
import org.hibernate.envers.query.AuditEntity;
import org.hibernate.envers.query.AuditQuery;
import org.hibernate.envers.query.criteria.AuditDisjunction;
import org.hibernate.envers.query.criteria.MatchMode;
import org.hibernate.query.NativeQuery;
import org.hibernate.query.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Repository;

@Repository("auditDao")
public class AuditDaoHibernateEnversImpl implements AuditDao {

  public static final String DELETED = "deleted";
  public static final String EDIT_INFO_MODIFIED_BY = "editInfo_modifiedBy";
  public static final String EDIT_INFO_MODIFICATION_DATE = "editInfo_modificationDate";
  static final int MAX_REVISIONS_PER_FORM_QUERY = 1000;
  static final int MAX_FORM_VERSIONS_PER_QUERY = 100;
  private @Autowired SessionFactory sessionFactory;

  private final Logger log = LoggerFactory.getLogger(getClass());

  /*
   * Utility method to get the AuditReader which provides access to Envers API.
   */
  private AuditReader getAuditReader() {
    return AuditReaderFactory.get(sessionFactory.getCurrentSession());
  }

  /** Gets a list of deleted documents - all data inside the SDs will be null, except for the ID */
  public ISearchResults<AuditedRecord> getRestorableDeletedRecords(
      User user, String searchTerm, PaginationCriteria<AuditedRecord> pgCrit) {

    AuditReader auditReader = getAuditReader();
    String orderBy = makeOrderBy(pgCrit);

    // Query for all user's deleted folders; we will then exclude their contents from the final
    // results as only 'top level' deleted items can be restored
    AuditQuery folderIdsQuery =
        auditReader
            .createQuery()
            .forRevisionsOfEntity(Folder.class, false, true)
            .add(AuditEntity.property(DELETED).eq(true))
            .add(AuditEntity.property("owner").eq(user))
            .addProjection(AuditEntity.id());
    List<Long> allDeletedFolderIDs = typedAuditResults(folderIdsQuery, Long.class);
    List<Long> deletedFolderContentsIDsToExclude =
        getContentsIDsFromDeletedFolders(allDeletedFolderIDs);
    if (searchTerm == null) {
      searchTerm = "";
    }
    boolean excludedIDsExist = !deletedFolderContentsIDsToExclude.isEmpty();
    Query<Long> countRecordsQuery =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "select count (id) "
                    + "from RecordToFolder rtf "
                    + "where rtf.record.editInfo.name like :searchTerm "
                    + "and recordInFolderDeleted=true "
                    + "and userName=:username"
                    + (excludedIDsExist ? " and not rtf.record.id in (:ids)" : " "),
                Long.class);
    countRecordsQuery.setParameter("username", user.getUsername());
    countRecordsQuery.setParameter("searchTerm", "%" + searchTerm + "%");
    if (excludedIDsExist) {
      countRecordsQuery.setParameter("ids", deletedFolderContentsIDsToExclude);
    }
    Long count = countRecordsQuery.uniqueResult();

    Query<RecordToFolder> recordsQuery =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "from RecordToFolder rtf "
                    + "where rtf.record.editInfo.name like :searchTerm "
                    + "and recordInFolderDeleted=true "
                    + "and userName=:username"
                    + (excludedIDsExist ? " and not rtf.record.id in (:ids) " : " ")
                    + orderBy,
                RecordToFolder.class);
    recordsQuery.setParameter("username", user.getUsername());
    recordsQuery.setParameter("searchTerm", "%" + searchTerm + "%");
    if (excludedIDsExist) {
      recordsQuery.setParameter("ids", deletedFolderContentsIDsToExclude);
    }
    recordsQuery
        .setFirstResult(pgCrit.getPageNumber().intValue() * pgCrit.getResultsPerPage())
        .setMaxResults(pgCrit.getResultsPerPage());

    List<RecordToFolder> deletedRecordToFolder = recordsQuery.list();
    List<AuditedRecord> deletedAudRecords = processRecordToFolderResults(deletedRecordToFolder);
    return new SearchResultsImpl<>(deletedAudRecords, pgCrit, count);
  }

  /** Builds the ORDER BY clause for the deleted-records listing. */
  static String makeOrderBy(PaginationCriteria<AuditedRecord> pgCrit) {
    String path;
    switch (DeletedRecordSort.fromRequest(pgCrit.getOrderBy())) {
      case NAME:
        path = "rtf.record.editInfo.name";
        break;
      case CREATION_DATE:
        path = "rtf.record.editInfo.creationDate";
        break;
      case MODIFICATION_DATE:
        path = "rtf.record.editInfo.modificationDate";
        break;
      case DELETED_DATE:
      default:
        path = "rtf.deletedDate";
        break;
    }
    return " order by " + path + " " + pgCrit.getSortOrder();
  }

  private List<Long> getContentsIDsFromDeletedFolders(List<Long> deletedFolderIds) {
    // get Records that match deleted folder IDs
    Query<Long> recordsQuery =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "select rtf.record.id from RecordToFolder rtf where rtf.folder.id in (:ids)  and"
                    + " recordInFolderDeleted=true ",
                Long.class);
    recordsQuery.setParameter("ids", deletedFolderIds);
    return recordsQuery.list();
  }

  public int updateDeletedFolderAsRestored(Long folderId) {
    AuditReader ar = getAuditReader();
    int totalUpdated = 0;
    AuditQuery query =
        ar.createQuery()
            .forRevisionsOfEntity(Folder.class, false, true)
            .add(AuditEntity.revisionType().eq(RevisionType.MOD))
            .add(AuditEntity.id().eq(folderId))
            .add(AuditEntity.property(DELETED).eq(true));
    List<AuditedRecord> allDeleted = new ArrayList<>();
    List<AuditedRecord> deletedASD = processRecordResults(query.getResultList());
    allDeleted.addAll(deletedASD);
    for (AuditedRecord del : allDeleted) {
      NativeQuery<?> q2 =
          sessionFactory
              .getCurrentSession()
              .createNativeQuery(
                  "update "
                      + "BaseRecord_AUD "
                      + " set deleted=:deleted where REV=:REV and id=:id");
      q2.setParameter(DELETED, false);
      q2.setParameter("REV", del.getRevision().intValue());
      q2.setParameter("id", del.getRecord().getId());
      int updated = q2.executeUpdate();
      totalUpdated += updated;
    }
    return totalUpdated;
  }

  public List<AuditedRecord> getRevisionsForDocument(
      StructuredDocument doc, PaginationCriteria<AuditedRecord> pgCrit) {
    AuditReader auditReader = getAuditReader();
    Long id = doc.getId();

    int maxResults = Integer.MAX_VALUE;
    int firstResult = 0;
    if (pgCrit != null) {
      maxResults = pgCrit.getResultsPerPage();
      firstResult = pgCrit.getFirstResultIndex();
    }

    AuditQuery auditQuery =
        auditReader
            .createQuery()
            .forRevisionsOfEntity(StructuredDocument.class, false, true)
            .add(AuditEntity.id().eq(id))
            .add(AuditEntity.revisionType().ne(RevisionType.DEL))
            .addOrder(AuditEntity.revisionNumber().asc())
            .setFirstResult(firstResult)
            .setMaxResults(maxResults);

    if (pgCrit != null && pgCrit.getSearchCriteria() != null) {
      try {
        addSearchCriteria(pgCrit.getSearchCriteria(), auditQuery);
      } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
        return logAndReturnEmptyList(e);
      }
    }

    Map<Integer, StructuredDocument> docsByRevision = new LinkedHashMap<>();
    for (Object result : auditQuery.getResultList()) {
      Object[] row = Object[].class.cast(result);
      docsByRevision.put(
          DefaultRevisionEntity.class.cast(row[1]).getId(), StructuredDocument.class.cast(row[0]));
    }
    if (docsByRevision.isEmpty()) {
      return new ArrayList<>();
    }

    List<Integer> revisions = new ArrayList<>(docsByRevision.keySet());
    Map<Integer, FormRow> formRows = loadFormRows(id, revisions);
    Set<FormRevisionKey> pairs = new LinkedHashSet<>();
    for (FormRow formRow : formRows.values()) {
      formRow.bulkKey().ifPresent(pairs::add);
    }
    Map<FormRevisionKey, RSForm> formVersions =
        pairs.isEmpty() ? Collections.emptyMap() : loadFormVersions(pairs);
    FormAssignment assignment = assignFormVersions(revisions, formRows, formVersions);

    for (Entry<Integer, RSForm> bulk : assignment.bulk().entrySet()) {
      docsByRevision.get(bulk.getKey()).setForm(bulk.getValue());
    }
    if (!assignment.fallback().isEmpty()) {
      log.warn(
          "Document {}: {} revision(s) have no usable audited form version; resolving them one"
              + " by one",
          id,
          assignment.fallback().size());
      for (Integer revision : assignment.fallback()) {
        StructuredDocument sd = auditReader.find(StructuredDocument.class, id, revision);
        // initialise for perm checking
        sd.getForm().getName();
        docsByRevision.put(revision, sd);
      }
    }

    List<AuditedRecord> auditedRecords = new ArrayList<>();
    for (Entry<Integer, StructuredDocument> entry : docsByRevision.entrySet()) {
      StructuredDocument sd = entry.getValue();
      sd.getOwner().getUsername();
      auditedRecords.add(new AuditedRecord(sd, entry.getKey()));
    }
    return auditedRecords;
  }

  /** A form id and the revision of one of its audit rows. */
  record FormRevisionKey(Long formId, Integer revision) {}

  /**
   * One document revision's form, as Envers resolves it: the latest form audit row at or below the
   * document revision. {@code formRevision} is null when the form has no such row.
   */
  record FormRow(Long formId, Integer formRevision, Integer formRevType) {

    /** The form version to load in bulk, or empty when Envers resolves no usable form. */
    Optional<FormRevisionKey> bulkKey() {
      if (formId == null
          || formRevision == null
          || Integer.valueOf(RevisionType.DEL.getRepresentation()).equals(formRevType)) {
        return Optional.empty();
      }
      return Optional.of(new FormRevisionKey(formId, formRevision));
    }
  }

  /** Bulk-resolved forms by document revision, and the revisions left to per-row Envers reads. */
  record FormAssignment(Map<Integer, RSForm> bulk, List<Integer> fallback) {}

  static FormAssignment assignFormVersions(
      List<Integer> revisions,
      Map<Integer, FormRow> formRows,
      Map<FormRevisionKey, RSForm> formVersions) {
    Map<Integer, RSForm> bulk = new LinkedHashMap<>();
    List<Integer> fallback = new ArrayList<>();
    for (Integer revision : revisions) {
      RSForm form =
          Optional.ofNullable(formRows.get(revision))
              .flatMap(FormRow::bulkKey)
              .map(formVersions::get)
              .orElse(null);
      if (form == null) {
        fallback.add(revision);
      } else {
        bulk.put(revision, form);
      }
    }
    return new FormAssignment(bulk, fallback);
  }

  static List<List<Integer>> chunkRevisions(List<Integer> revisions) {
    return ListUtils.partition(revisions, MAX_REVISIONS_PER_FORM_QUERY);
  }

  /*
   * Same rule as Envers' default audit strategy: take the form's latest audit row at or below the
   * document revision, then look at its type.
   */
  private Map<Integer, FormRow> loadFormRows(Long docId, List<Integer> revisions) {
    Map<Integer, FormRow> rows = new HashMap<>();
    for (List<Integer> chunk : chunkRevisions(revisions)) {
      List<Object[]> results =
          sessionFactory
              .getCurrentSession()
              .createNativeQuery(
                  "select sd.REV, sd.form_id, f.REV as formRev, f.REVTYPE as formRevType"
                      + " from StructuredDocument_AUD sd"
                      + " left join RSForm_AUD f on f.id = sd.form_id and f.REV ="
                      + " (select max(f2.REV) from RSForm_AUD f2"
                      + " where f2.id = sd.form_id and f2.REV <= sd.REV)"
                      + " where sd.id = :docId and sd.REV in (:revs)",
                  Object[].class)
              .setParameter("docId", docId)
              .setParameterList("revs", chunk)
              .list();
      for (Object[] row : results) {
        rows.put(
            toInteger(row[0]),
            new FormRow(
                row[1] == null ? null : ((Number) row[1]).longValue(),
                toInteger(row[2]),
                toInteger(row[3])));
      }
    }
    return rows;
  }

  private static Integer toInteger(Object value) {
    return value == null ? null : ((Number) value).intValue();
  }

  /**
   * Loads exactly the requested form versions, keyed by form id and revision. An unpaged call can
   * need one version per form edit made between document saves, so the pairs are queried in batches
   * to keep each statement's parameter list bounded.
   *
   * @param pairs form id and revision pairs; must not be empty
   * @return the audited forms found, at most one per requested pair
   */
  Map<FormRevisionKey, RSForm> loadFormVersions(Set<FormRevisionKey> pairs) {
    return loadFormVersions(pairs, MAX_FORM_VERSIONS_PER_QUERY);
  }

  Map<FormRevisionKey, RSForm> loadFormVersions(Set<FormRevisionKey> pairs, int batchSize) {
    Map<FormRevisionKey, RSForm> versions = new HashMap<>();
    for (List<FormRevisionKey> batch : ListUtils.partition(new ArrayList<>(pairs), batchSize)) {
      versions.putAll(loadFormVersionBatch(batch));
    }
    return versions;
  }

  /* One disjunction of exact (id, revision) pairs, so no unrequested pair is fetched */
  private Map<FormRevisionKey, RSForm> loadFormVersionBatch(List<FormRevisionKey> pairs) {
    AuditDisjunction anyPair = AuditEntity.disjunction();
    for (FormRevisionKey pair : pairs) {
      anyPair.add(
          AuditEntity.conjunction()
              .add(AuditEntity.id().eq(pair.formId()))
              .add(AuditEntity.revisionNumber().eq(pair.revision())));
    }
    AuditQuery query =
        getAuditReader()
            .createQuery()
            .forRevisionsOfEntity(RSForm.class, false, false)
            .add(anyPair);
    Map<FormRevisionKey, RSForm> versions = new HashMap<>();
    for (Object result : query.getResultList()) {
      Object[] row = Object[].class.cast(result);
      RSForm form = RSForm.class.cast(row[0]);
      versions.put(
          new FormRevisionKey(form.getId(), DefaultRevisionEntity.class.cast(row[1]).getId()),
          form);
    }
    return versions;
  }

  private static AuditQuery addSearchCriteria(FilterCriteria searchCriteria, AuditQuery auditQuery)
      throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
    Map<String, Object> key2Value = searchCriteria.getSearchTermField2Values();
    for (Entry<String, Object> entry : key2Value.entrySet()) {
      if ("modifiedBy".equals(entry.getKey())) {
        auditQuery.add(AuditEntity.property(EDIT_INFO_MODIFIED_BY).eq(entry.getValue()));

      } else if ("dateRange".equals(entry.getKey())
          && !StringUtils.isBlank((String) entry.getValue())) {
        DateRange dateRange = DateRange.parse((String) entry.getValue());
        if (dateRange.getFromDate() != null) {
          auditQuery.add(
              AuditEntity.property(EDIT_INFO_MODIFICATION_DATE).ge(dateRange.getFromDate()));
        }
        if (dateRange.getToDate() != null) {
          auditQuery.add(
              AuditEntity.property(EDIT_INFO_MODIFICATION_DATE).le(dateRange.getToDate()));
        }

      } else if ("selectedFields".equals(entry.getKey()) && entry.getValue() != null) {
        AuditDisjunction ad = AuditEntity.disjunction();
        // these are 'or'd together.
        String[] values = (String[]) entry.getValue();
        for (String fieldName : values) {
          ad.add(AuditEntity.property("delta_deltaString").like(fieldName, MatchMode.ANYWHERE));
        }
        auditQuery.add(ad);
      }
    }
    return auditQuery;
  }

  @Override
  public List<AuditedEntity<StructuredDocument>> getRevisionsForDocumentVersion(
      Long docId, Number userVersion) {
    AuditReader ar = getAuditReader();
    AuditQuery q =
        ar.createQuery()
            .forRevisionsOfEntity(StructuredDocument.class, false, false)
            .add(AuditEntity.id().eq(docId))
            .add(AuditEntity.property("userVersion").eq(new Version(userVersion)))
            .addOrder(AuditEntity.revisionNumber().desc());
    return processGenericResults(q.getResultList(), StructuredDocument.class);
  }

  @Override
  public List<AuditedEntity<EcatMediaFile>> getRevisionsForMediaFileVersion(
      Long mediaId, Number version) {
    AuditReader ar = getAuditReader();
    AuditQuery q =
        ar.createQuery()
            .forRevisionsOfEntity(EcatMediaFile.class, false, false)
            .add(AuditEntity.id().eq(mediaId))
            .add(AuditEntity.property("version").eq(version))
            .addOrder(AuditEntity.revisionNumber().desc());
    return processGenericResults(q.getResultList(), EcatMediaFile.class);
  }

  @Override
  public <T> List<AuditedEntity<T>> getRevisionsForInventoryRecordVersion(
      Class<T> cls, Long recordId, Number version) {
    AuditReader ar = getAuditReader();
    AuditQuery q =
        ar.createQuery()
            .forRevisionsOfEntity(cls, false, false)
            .add(AuditEntity.id().eq(recordId))
            .add(AuditEntity.property("version").eq(version))
            .addOrder(AuditEntity.revisionNumber().desc());
    return processGenericResults(q.getResultList(), cls);
  }

  private List<AuditedRecord> logAndReturnEmptyList(Exception e) {
    log.error(
        "Problem handling search criteria; returning empty result list. " + e.getMessage(), e);
    return Collections.emptyList();
  }

  // returns new list with records in the same order as in the results
  private List<AuditedRecord> processRecordToFolderResults(List<RecordToFolder> results) {
    List<AuditedRecord> rc = new ArrayList<>();
    for (int i = 0; i < results.size(); i++) {
      RecordToFolder rtf = results.get(i);
      // run in try-catch to ameliorate RSPAC-1401
      try {
        AuditedEntity<BaseRecord> rec =
            getNewestRevisionForEntity(BaseRecord.class, rtf.getRecord().getId());
        rc.add(
            new AuditedRecord(
                rec.getEntity(),
                rec.getRevision().intValue(),
                rec.getRevType(),
                rtf.getDeletedDate()));
      } catch (AuditException auditException) {
        log.error(
            "Record with id {} could not be loaded, omitting from results - RSPAC-1401?: {}",
            rtf.getRecord().getId(),
            auditException.getMessage());
      } catch (DataAccessException auditException) {
        log.error(
            "Record with id {} could not be loaded due to data access exception, omitting from"
                + " results - RSPAC-1401?: {}",
            rtf.getRecord().getId(),
            auditException.getMessage());
      } catch (Exception e) { // catchall.
        log.error(
            "Record with id {} could not be loaded, omitting from results. {}",
            rtf.getRecord().getId(),
            e.getMessage());
      }
    }
    return rc;
  }

  private List<AuditedRecord> processRecordResults(List<?> results) {
    List<AuditedRecord> rc = new ArrayList<>();

    for (int i = 0; i < results.size(); i++) {
      Object[] row = Object[].class.cast(results.get(i));
      BaseRecord recordOrFolder = BaseRecord.class.cast(row[0]);
      DefaultRevisionEntity dre = DefaultRevisionEntity.class.cast(row[1]);

      RevisionType revType = RevisionType.class.cast(row[2]);
      rc.add(
          new AuditedRecord(recordOrFolder, dre.getId(), revType, recordOrFolder.getDeletedDate()));
    }
    return rc;
  }

  private <T> List<AuditedEntity<T>> processGenericResults(List<?> results, Class<T> entityType) {
    List<AuditedEntity<T>> rc = new ArrayList<>();

    for (Object result : results) {
      Object[] row = Object[].class.cast(result);
      T entity = entityType.cast(row[0]);
      DefaultRevisionEntity dre = DefaultRevisionEntity.class.cast(row[1]);

      RevisionType revType = RevisionType.class.cast(row[2]);
      rc.add(new AuditedEntity<>(entity, dre.getId(), revType));
    }
    return rc;
  }

  public AuditedRecord getDocumentForRevision(StructuredDocument doc, Number revision) {
    AuditReader ar = getAuditReader();
    StructuredDocument sd = ar.find(StructuredDocument.class, doc.getId(), revision);
    sd.setForm(doc.getForm());
    return new AuditedRecord(sd, revision);
  }

  @Override
  public AuditedRecord getAttachmentForRevision(long mediaFileId, Number revision) {
    AuditReader ar = getAuditReader();

    EcatDocumentFile media = ar.find(EcatDocumentFile.class, mediaFileId, revision);
    // initialise collection
    media.getLinkedFields().size();
    for (FieldAttachment field : media.getLinkedFields()) {
      field.getClass();
    }
    return new AuditedRecord(media, revision);
  }

  @Override
  public Integer getRevisionCountForDocument(StructuredDocument doc, RevisionSearchCriteria sc) {

    AuditReader ar = getAuditReader();
    AuditQuery q =
        ar.createQuery()
            .forRevisionsOfEntity(StructuredDocument.class, false, true)
            .addProjection(AuditEntity.revisionNumber().count())
            .add(AuditEntity.id().eq(doc.getId()))
            .add(AuditEntity.revisionType().ne(RevisionType.DEL));

    if (sc != null) {
      if (sc.getModifiedBy() != null) {
        q.add(AuditEntity.property(EDIT_INFO_MODIFIED_BY).eq(sc.getModifiedBy()));
      }
      if (sc.getDateRange() != null) {
        DateRange dateRange = DateRange.parse(sc.getDateRange());
        if (dateRange.getFromDate() != null) {
          q.add(AuditEntity.property(EDIT_INFO_MODIFICATION_DATE).ge(dateRange.getFromDate()));
        }
        if (dateRange.getToDate() != null) {
          q.add(AuditEntity.property(EDIT_INFO_MODIFICATION_DATE).le(dateRange.getToDate()));
        }
      }
      if (sc.getSelectedFields() != null) {
        AuditDisjunction ad = AuditEntity.disjunction();
        // these are 'or'd together.
        for (String fieldName : sc.getSelectedFields()) {
          ad.add(AuditEntity.property("delta_deltaString").like(fieldName, MatchMode.ANYWHERE));
        }
        q.add(ad);
      }
    }
    return ((Number) q.getSingleResult()).intValue();
  }

  @Override
  public <T> List<AuditedEntity<T>> getRevisionsForObject(Class<T> cls, Long primaryKey) {
    AuditReader ar = getAuditReader();
    AuditQuery q =
        ar.createQuery()
            .forRevisionsOfEntity(cls, false, false)
            .add(AuditEntity.id().eq(primaryKey));
    return processGenericResults(q.getResultList(), cls);
  }

  @Override
  public <T> AuditedEntity<T> getObjectForRevision(Class<T> cls, Long primaryKey, Number revision) {
    AuditReader ar = getAuditReader();
    T entity = ar.find(cls, primaryKey, revision.intValue());
    if (entity == null) {
      return null;
    }
    return new AuditedEntity<>(entity, revision);
  }

  public <T> AuditedEntity<T> getNewestRevisionForEntity(Class<T> clazz, Long objectId) {
    AuditReader ar = getAuditReader();
    List<?> results =
        ar.createQuery()
            .forRevisionsOfEntity(clazz, false, false)
            .add(AuditEntity.id().eq(objectId))
            .addOrder(AuditEntity.revisionNumber().desc())
            .getResultList();

    List<AuditedEntity<T>> processed = processGenericResults(results, clazz);
    if (processed.isEmpty()) {
      return null; // should never happen except into tests
    } else {
      return processed.get(0);
    }
  }

  @Override
  public List<EcatCommentItem> getCommentItemsForCommentAtDocumentRevision(
      Long commentId, Integer revision) {
    AuditReader ar = getAuditReader();
    /* all comment items at or before this revision */
    AuditQuery query =
        ar.createQuery()
            .forRevisionsOfEntity(EcatCommentItem.class, true, false)
            .add(AuditEntity.property("comId").eq(commentId))
            .add(AuditEntity.revisionNumber().le(revision));
    return typedAuditResults(query, EcatCommentItem.class);
  }

  /* ============================
   *  test helper methods below
   * ============================ */

  public List<StructuredDocument> getEveryDocumentAndRevisionModifiedByUser(User user) {
    AuditReader ar = getAuditReader();

    AuditQuery query =
        ar.createQuery()
            .forRevisionsOfEntity(StructuredDocument.class, false, true)
            .add(AuditEntity.property(EDIT_INFO_MODIFIED_BY).eq(user.getUsername()));

    List<?> results = query.getResultList();
    List<StructuredDocument> rc = new ArrayList<>();
    for (int i = 0; i < results.size(); i++) {
      Object[] row = Object[].class.cast(results.get(i));
      StructuredDocument sd = StructuredDocument.class.cast(row[0]);
      rc.add(sd);
    }
    return rc;
  }

  public Collection<BaseRecord> getRecordsToArchive(final int maxToKeep) {
    List<BaseRecord> results = new ArrayList<>();
    List<AuditedRecord> allresults = getRecordsToArchiveInternal(maxToKeep);
    for (AuditedRecord asd : allresults) {
      results.add(asd.getRecord());
    }
    return results;
  }

  @Override
  public int deleteOldArchives(int numToKeep) {
    int totalnumDeleted = 0;
    List<AuditedRecord> allresults = getRecordsToArchiveInternal(numToKeep);
    Session sess = sessionFactory.getCurrentSession();

    for (AuditedRecord asd : allresults) {
      NativeQuery<?> deleteOld =
          sess.createNativeQuery(
              "delete  from StructuredDocument_AUD where id =:id and REV = :REV");

      deleteOld.setParameter("id", asd.getRecord().getId());
      deleteOld.setParameter("REV", asd.getRevision().intValue());
      int deleted = deleteOld.executeUpdate();
      totalnumDeleted += deleted;

      NativeQuery<?> deleteOldFields =
          sess.createNativeQuery(
              "delete  from Field_AUD where structuredDocument_id =:id and REV = :REV");

      deleteOldFields.setParameter("id", asd.getRecord().getId());
      deleteOldFields.setParameter("REV", asd.getRevision().intValue());
    }

    return totalnumDeleted;
  }

  private List<AuditedRecord> getRecordsToArchiveInternal(int maxToKeep) {
    List<AuditedRecord> allresults = new ArrayList<>();
    String distinctIdsQuery = "select distinct id from StructuredDocument_AUD";
    NativeQuery<Long> getIds =
        sessionFactory.getCurrentSession().createNativeQuery(distinctIdsQuery, Long.class);
    NativeQuery<Object[]> getOld =
        sessionFactory
            .getCurrentSession()
            .createNativeQuery(
                "select REV, id  from StructuredDocument_AUD where id =? order by REV desc",
                Object[].class);
    // Hibernate 6: native SQL returns Long, not BigInteger
    List<Long> ids = getIds.list();
    for (Long id : ids) {
      getOld.setParameter(1, id);
      getOld.setFirstResult(maxToKeep);
      List<Object[]> res = getOld.list();
      if (!res.isEmpty()) {
        Object[] toDelete0 = res.get(0);

        List<?> res2 =
            getAuditReader()
                .createQuery()
                .forRevisionsOfEntity(StructuredDocument.class, false, false)
                .add(AuditEntity.id().eq(id))
                .add(AuditEntity.revisionNumber().le((Number) (toDelete0[0])))
                .getResultList();
        List<AuditedRecord> asds = processRecordResults(res2);
        allresults.addAll(asds);
      }
    }
    return allresults;
  }

  private static <T> List<T> typedAuditResults(AuditQuery query, Class<T> type) {
    List<?> results = query.getResultList();
    return results.stream().map(type::cast).toList();
  }
}
