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
import com.researchspace.model.record.RecordToFolder;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.sort.DeletedRecordSort;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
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
import org.hibernate.type.StandardBasicTypes;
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
  private @Autowired SessionFactory sessionFactory;

  private final Logger log = LoggerFactory.getLogger(getClass());

  /*
   * Utility method to get the AuditReader which provides access to Envers API.
   */
  private AuditReader getAuditReader() {
    return AuditReaderFactory.get(sessionFactory.getCurrentSession());
  }

  /**
   * Restorable trash rows: the user's deleted folder edges whose record name matches the term,
   * excluding records that sit (as deleted edges) inside a folder this user deleted, so only
   * top-level deleted items are listed. The audit table is the source of truth for deleted folders
   * because {@link #updateDeletedFolderAsRestored(Long)} clears the flag on restore.
   *
   * <p>The subquery must start from {@code Folder_AUD}, as the Envers lookup it replaced did, and
   * be evaluated once: starting from {@code BaseRecord_AUD} reads every revision of the user's
   * documents, and starting from the edges probes a folder's whole revision history once per
   * trashed row. STRAIGHT_JOIN fixes that join order.
   */
  private static final String DELETED_RECORDS_FROM_WHERE =
      " FROM RecordToFolder rtf JOIN BaseRecord br ON br.id = rtf.record_id"
          + " WHERE br.name LIKE :searchTerm AND rtf.recordInFolderDeleted = 1"
          + " AND rtf.userName = :username"
          + " AND NOT EXISTS (SELECT 1 FROM Folder_AUD f"
          + " STRAIGHT_JOIN BaseRecord_AUD fa ON fa.id = f.id AND fa.REV = f.REV"
          + " STRAIGHT_JOIN RecordToFolder p ON p.folder_id = f.id"
          + " WHERE fa.owner_id = :userId AND fa.deleted = 1"
          + " AND p.recordInFolderDeleted = 1 AND p.record_id = rtf.record_id)";

  /** Gets a list of deleted documents - all data inside the SDs will be null, except for the ID */
  public ISearchResults<AuditedRecord> getRestorableDeletedRecords(
      User user, String searchTerm, PaginationCriteria<AuditedRecord> pgCrit) {
    String term = searchTerm == null ? "" : searchTerm;
    // escape backslashes as the HQL this replaced did, so they match literally in MariaDB LIKE
    String likeTerm = "%" + term.replace("\\", "\\\\") + "%";
    Session session = sessionFactory.getCurrentSession();
    int pageSize = pgCrit.getResultsPerPage();
    int firstResult = pgCrit.getPageNumber().intValue() * pageSize;

    List<RecordToFolder> page = new ArrayList<>();
    long count = 0;
    if (pageSize > 0) {
      // the window count totals the filtered rows before LIMIT, so the exclusion subquery runs once
      NativeQuery<?> recordsQuery =
          session
              .createNativeQuery(
                  "SELECT rtf.*, COUNT(*) OVER () AS totalCount"
                      + DELETED_RECORDS_FROM_WHERE
                      + makeOrderBy(pgCrit))
              .addEntity("rtf", RecordToFolder.class)
              .addScalar("totalCount", StandardBasicTypes.LONG);
      bindDeletedRecordsQuery(recordsQuery, user, likeTerm);
      recordsQuery.setFirstResult(firstResult).setMaxResults(pageSize);
      for (Object row : recordsQuery.list()) {
        Object[] columns = (Object[]) row;
        page.add((RecordToFolder) columns[0]);
        count = (Long) columns[1];
      }
    }
    if (page.isEmpty() && (firstResult > 0 || pageSize == 0)) {
      // a page past the end, or a zero-sized page, carries no window total
      NativeQuery<?> countQuery =
          session.createNativeQuery("SELECT COUNT(rtf.id)" + DELETED_RECORDS_FROM_WHERE);
      bindDeletedRecordsQuery(countQuery, user, likeTerm);
      count = ((Number) countQuery.uniqueResult()).longValue();
    }

    List<AuditedRecord> deletedAudRecords = processRecordToFolderResults(page);
    return new SearchResultsImpl<>(deletedAudRecords, pgCrit, count);
  }

  private void bindDeletedRecordsQuery(NativeQuery<?> query, User user, String likeTerm) {
    // native queries auto-flush only for their declared query spaces; the HQL this replaced
    // flushed pending RecordToFolder and BaseRecord changes, so delete-then-list still works
    query.addSynchronizedEntityClass(RecordToFolder.class);
    query.addSynchronizedEntityClass(BaseRecord.class);
    query.setParameter("searchTerm", likeTerm);
    query.setParameter("username", user.getUsername());
    query.setParameter("userId", user.getId());
  }

  /** Builds the native ORDER BY clause for the deleted-records listing, with a stable tie-break. */
  static String makeOrderBy(PaginationCriteria<AuditedRecord> pgCrit) {
    String column;
    switch (DeletedRecordSort.fromRequest(pgCrit.getOrderBy())) {
      case NAME:
        column = "br.name";
        break;
      case CREATION_DATE:
        column = "br.creationDate";
        break;
      case MODIFICATION_DATE:
        column = "br.modificationDate";
        break;
      case DELETED_DATE:
      default:
        column = "rtf.deletedDate";
        break;
    }
    String direction = pgCrit.getSortOrder().toString();
    return " ORDER BY " + column + " " + direction + ", rtf.id " + direction;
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

    List<AuditedRecord> auditedRecords = new ArrayList<>();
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
            .addProjection(AuditEntity.revisionNumber())
            .add(AuditEntity.id().eq(id))
            .setFirstResult(firstResult)
            .setMaxResults(maxResults);

    List<Number> revisions;

    if (pgCrit != null && pgCrit.getSearchCriteria() != null) {
      FilterCriteria searchCriteria = pgCrit.getSearchCriteria();
      try {
        AuditQuery withSearchCriteria = addSearchCriteria(searchCriteria, auditQuery);
        revisions = typedAuditResults(withSearchCriteria, Number.class);
      } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
        return logAndReturnEmptyList(e);
      }
    } else {
      revisions = typedAuditResults(auditQuery, Number.class);
    }

    for (Number revisionNumber : revisions) {
      StructuredDocument sd =
          auditReader.find(StructuredDocument.class, doc.getId(), revisionNumber);
      // initialise for perm checking
      sd.getForm().getName();
      sd.getOwner().getUsername();
      auditedRecords.add(new AuditedRecord(sd, revisionNumber));
    }

    return auditedRecords;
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
            .add(AuditEntity.id().eq(doc.getId()));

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
