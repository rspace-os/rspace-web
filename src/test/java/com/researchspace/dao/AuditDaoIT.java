package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.dao.hibernate.AuditDaoHibernateEnversImpl;
import com.researchspace.dao.hibernate.AuditDaoHibernateEnversImpl.FormRevisionKey;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.audit.AuditedRecord;
import com.researchspace.model.dtos.RevisionSearchCriteria;
import com.researchspace.model.field.Field;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.RecordFactory;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.hibernate.Session;
import org.hibernate.envers.AuditReader;
import org.hibernate.envers.AuditReaderFactory;
import org.hibernate.query.NativeQuery;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

/**
 * This test class is outside of the Spring tests transaction environment. This is because auditing
 * only happens after a transaction is really committed to the database, and regular Spring Tests
 * always roll back. <br>
 * Therefore it's really important to ensure that all entries made to the DB during these tests are
 * removed afterwards.
 */
public class AuditDaoIT extends RealTransactionSpringTestBase {

  private static final String OLD_DATE = "1970-10-23";
  private static final String NEW_DATE = "2000-12-22";
  private static final String SDOC_NAME = "SDOC_NAME";

  private @Autowired AuditDao dao;
  private @Autowired FormDao formDao;
  private @Autowired RecordDao recordDao;

  private RecordFactory recordFactory = new RecordFactory();
  private User user;
  private RSForm form;
  private List<BaseRecord> recorded = new ArrayList<BaseRecord>();

  @BeforeEach
  public void setUp() {

    user = createInitAndLoginAnyUser();
    form = recordFactory.createFormForSeleniumTests("sed", "", user);
    recorded.clear();
  }

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  public void testGetHistoryForArchiving() throws Exception {

    openTransaction();
    int initDocs = dao.getRecordsToArchive(1).size();
    int initDocsBeyondTwo = dao.getRecordsToArchive(2).size();
    commitTransaction();

    StructuredDocument[] sdocs = createNDocuments(4);
    makeNModifications(3, sdocs);
    final int EXPECTED_TO_REMOVE = 12;
    doInTransaction(
        () -> {
          Collection<BaseRecord> test1 = dao.getRecordsToArchive(2);
          assertTrue(test1.size() > 0);
          // 4 records * 2 modifications to archive
          assertEquals(initDocsBeyondTwo + 8, test1.size());

          Collection<BaseRecord> test2 = dao.getRecordsToArchive(1);
          assertEquals(
              initDocs + EXPECTED_TO_REMOVE,
              test2.size()); // 4 records * 3 modifications to archive
        });
    doInTransaction(
        () -> {
          int numDeleted = dao.deleteOldArchives(1);
          assertEquals(initDocs + EXPECTED_TO_REMOVE, numDeleted);
          PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();

          // check there is now only 1 revision left for each entity after deletion
          for (StructuredDocument deleted : sdocs) {
            assertEquals(1, dao.getRevisionsForDocument(deleted, pgCrit).size());
          }
        });
  }

  private PaginationCriteria<AuditedRecord> createDefaultPagCrit() {
    return PaginationCriteria.createDefaultForClass(AuditedRecord.class);
  }

  @Test
  public void testGetDeleted() throws Exception {

    StructuredDocument sd1 = insertFormAndDocument();
    // now modify a field several times and commit each change
    modifyDocument(sd1, NEW_DATE);
    modifyDocument(sd1, "2000-11-27");
    modifyDocument(sd1, "2000-11-28");

    deleteDocAndCommit(sd1);
    // now check revisions
    openTransaction();

    // insert, 3 mods + delete
    assertEquals(5, dao.getRevisionCountForDocument(sd1, null).intValue());
    PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
    assertThat(dao.getRevisionsForDocument(sd1, pgCrit)).hasSize(5); // sanity check
    ISearchResults<AuditedRecord> asd =
        dao.getRestorableDeletedRecords(user, sd1.getName(), pgCrit);
    assertEquals(1, asd.getHits().intValue());
    // test substring
    ISearchResults<AuditedRecord> asd2 =
        dao.getRestorableDeletedRecords(user, sd1.getName().substring(0, 4), pgCrit);
    assertEquals(1, asd2.getHits().intValue());

    ISearchResults<AuditedRecord> asd3 = dao.getRestorableDeletedRecords(user, "nohit", pgCrit);
    assertEquals(0, asd3.getHits().intValue());

    // the SD will have all null fields
    // assertEquals("DEL",asd.get(0).getRevisionTypeString());
    commitTransaction();
  }

  private void deleteDocAndCommit(StructuredDocument sd1) throws Exception {
    // now delete the  document
    doInTransaction(
        () -> { // none deleted at the moment
          assertEquals(
              0,
              dao.getRestorableDeletedRecords(
                      user,
                      sd1.getName(),
                      PaginationCriteria.createDefaultForClass(AuditedRecord.class))
                  .getHits()
                  .intValue());
          sd1.setRecordDeleted(true);
          sd1.getParents().iterator().next().markRecordInFolderDeleted(true);
          recordDao.save(sd1);
        });
  }

  /*
   * Opens and closes transactions
   */
  private void modifyDocument(StructuredDocument sd1, String data) throws InterruptedException {

    openTransaction();
    StructuredDocument sd2 = (StructuredDocument) recordDao.get(sd1.getId());
    Collections.sort(sd2.getFields());
    // text data
    sd2.getFields().get(4).setFieldData(data);
    Thread.sleep(10); // ensure is later.
    sd2.setModificationDate(new Date().getTime());
    recordDao.save(sd2);
    commitTransaction();
  }

  @Test
  public void testLatestModifications() throws IllegalAddChildOperation, InterruptedException {
    StructuredDocument sd1 = insertFormAndDocument();
    makeNModifications(3, new StructuredDocument[] {sd1});
    openTransaction();
    List<AuditedRecord> revisions = dao.getRevisionsForDocument(sd1, null);
    int maxRevision = getNewestRevisionManually(revisions);
    assertEquals(
        maxRevision,
        dao.getNewestRevisionForEntity(StructuredDocument.class, sd1.getId()).getRevision());
    commitTransaction();
  }

  private int getNewestRevisionManually(List<AuditedRecord> revisions) {
    int maxRevision = Integer.MIN_VALUE;
    for (AuditedRecord ar : revisions) {
      if (ar.getRevision().intValue() > maxRevision) {
        maxRevision = ar.getRevision().intValue();
      }
    }
    return maxRevision;
  }

  @Test
  public void testBasicAuditOfDocument() throws InterruptedException, IllegalAddChildOperation {

    StructuredDocument sd1 = insertFormAndDocument();

    // now modify a field
    openTransaction();
    StructuredDocument sd2 = (StructuredDocument) recordDao.get(sd1.getId());
    Collections.sort(sd2.getFields());
    sd2.getFields().get(0).setFieldData(NEW_DATE);
    Thread.sleep(1000); // ensure is later.
    sd2.setModificationDate(new Date().getTime());
    recordDao.save(sd2);
    commitTransaction();

    // now check revisions
    openTransaction();
    PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
    List<AuditedRecord> rc = dao.getRevisionsForDocument(sd1, pgCrit);

    assertThat(rc).hasSize(2); // original insert, plus modification
    assertEquals(NEW_DATE, rc.get(1).getRecordAsDocument().getFields().get(0).getFieldData());
    commitTransaction();

    // now check getting the old version
    openTransaction();
    Number firstRevision = rc.get(0).getRevision();
    AuditedRecord asd = dao.getDocumentForRevision(sd1, firstRevision);
    assertEquals(OLD_DATE, asd.getRecordAsDocument().getFields().get(0).getFieldData());
    commitTransaction();
  }

  @Test
  public void testBasicAuditOfGalleryFile() throws Exception {

    // let's add two gallery items
    EcatDocumentFile docFile = addDocumentToGallery(user);
    String docFileOrgFile = docFile.getName();
    String docFileOrgFilenameFromFP = docFile.getFileProperty().getFileName();
    EcatImage imageFile = addImageToGallery(user);

    // confirm one revision
    openTransaction();
    List<AuditedEntity<EcatDocumentFile>> docFileRevisions =
        dao.getRevisionsForObject(EcatDocumentFile.class, docFile.getId());
    assertThat(docFileRevisions).hasSize(1);
    commitTransaction();

    // now let's change doc file: fileproperty pointing to image file and new modification date
    openTransaction();
    Thread.sleep(50); // ensure is later.
    docFile.setFileProperty(imageFile.getFileProperty());
    docFile.setModificationDate(new Date().getTime());
    recordDao.save(docFile);
    commitTransaction();

    // now check both doc file revisions
    openTransaction();
    docFileRevisions = dao.getRevisionsForObject(EcatDocumentFile.class, docFile.getId());
    assertThat(docFileRevisions).hasSize(2);
    EcatDocumentFile firstRev = docFileRevisions.get(0).getEntity();
    EcatDocumentFile secondRev = docFileRevisions.get(1).getEntity();
    assertEquals(docFileOrgFile, firstRev.getName());
    assertEquals(docFileOrgFilenameFromFP, firstRev.getFileName());
    assertEquals(docFileOrgFile, secondRev.getName());
    assertEquals(
        imageFile.getFileProperty().getFileName(), secondRev.getFileProperty().getFileName());
    commitTransaction();
  }

  @Test
  public void testGetEveryDocByUser() throws IllegalAddChildOperation, InterruptedException {

    openTransaction();
    int initDocs = dao.getEveryDocumentAndRevisionModifiedByUser(user).size();
    commitTransaction();

    // inserts and modify doc for user
    StructuredDocument sd = insertFormAndDocument();
    modifyDocument(sd, "newData");

    openTransaction();
    assertThat(dao.getEveryDocumentAndRevisionModifiedByUser(user)).hasSize(initDocs + 2);
    assertThat(dao.getEveryDocumentAndRevisionModifiedByUser(new User("unnown"))).isEmpty();
    commitTransaction();
  }

  private StructuredDocument[] createNDocuments(int n) throws IllegalAddChildOperation {
    StructuredDocument[] rc = new StructuredDocument[n];
    for (int i = 0; i < n; i++) {
      rc[i] = insertFormAndDocument();
    }
    return rc;
  }

  private int curr = 1;
  private String newData = curr + "";

  /*
   * gets  a new data that will trigger a new audit
   */
  private String newData() {
    curr++;
    newData = curr + "";
    return newData;
  }

  private void makeNModifications(int n, StructuredDocument[] docs) throws InterruptedException {
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < docs.length; j++) {
        modifyDocument(docs[j], newData());
      }
    }
  }

  // inserts and commits a template and document
  private StructuredDocument insertFormAndDocument() throws IllegalAddChildOperation {

    openTransaction();
    formDao.save(form);
    Folder f1 = folderDao.get(user.getRootFolder().getId());
    StructuredDocument sd = recordFactory.createStructuredDocument(SDOC_NAME, user, form);
    recorded.add(sd);
    recorded.add(f1);
    Collections.sort(sd.getFields());
    sd.getFields().get(0).setFieldData(OLD_DATE);
    f1.addChild(sd, user);
    recordDao.save(sd);
    folderDao.save(f1);
    commitTransaction();

    return sd;
  }

  // Query A (documents with their revision rows), Query B (form row per revision), Query C (form
  // versions), and the owner load with its eager roles and groups
  private static final long MAX_STATEMENTS_TO_LIST_REVISIONS = 12;

  @Test
  public void getRevisionsForDocumentUsesConstantStatementCount() throws Exception {
    StructuredDocument fourRevisions = createDocumentWithRevisions(4);
    StructuredDocument tenRevisions = createDocumentWithRevisions(10);

    long forFour = statementsToListRevisions(fourRevisions);
    long forTen = statementsToListRevisions(tenRevisions);

    assertEquals(forFour, forTen);
    assertThat(forTen).isLessThanOrEqualTo(MAX_STATEMENTS_TO_LIST_REVISIONS);
  }

  @Test
  public void getRevisionsForDocumentWithLongFormHistory() throws Exception {
    StructuredDocument shortHistory = createDocumentWithRevisions(10);
    long forShortHistory = statementsToListRevisions(shortHistory);
    for (int i = 0; i < 30; i++) {
      renameForm(form, "renamed" + i);
    }
    StructuredDocument longHistory = createDocumentWithRevisions(10);

    assertEquals(forShortHistory, statementsToListRevisions(longHistory));
    doInTransaction(
        () -> {
          assertThat(countRows("select count(*) from RSForm_AUD where id = ?1", form.getId()))
              .isGreaterThan(30);
          List<AuditedRecord> revisions = dao.getRevisionsForDocument(longHistory, null);
          assertThat(revisions).hasSize(10);
          assertThat(revisions)
              .allSatisfy(r -> assertEquals("renamed29", r.getRecordAsDocument().getFormName()));
        });
  }

  @Test
  public void getRevisionsForDocumentKeepsOrderPagingAndCriteria() throws Exception {
    StructuredDocument sd = createDocumentWithRevisions(7);
    doInTransaction(
        () -> {
          List<Integer> all =
              revisionsFromSql("select REV from StructuredDocument_AUD where id = ?1", sd.getId());
          assertThat(all).hasSize(7).isSorted();
          List<AuditedRecord> unpaged = dao.getRevisionsForDocument(sd, null);
          assertEquals(all, revisionsOf(unpaged));
          assertThat(unpaged).allSatisfy(r -> assertEquals("MOD", r.getRevisionTypeString()));

          PaginationCriteria<AuditedRecord> secondPage = createDefaultPagCrit();
          secondPage.setResultsPerPage(3);
          secondPage.setPageNumber(1L);
          assertEquals(all.subList(3, 6), revisionsOf(dao.getRevisionsForDocument(sd, secondPage)));

          assertRevisionsMatch(sd, new RevisionSearchCriteria(user.getUsername(), null), all);
          assertRevisionsMatch(sd, new RevisionSearchCriteria("nobody", null), List.of());
          assertRevisionsMatch(sd, new RevisionSearchCriteria(null, "1900-01-01,2100-01-01"), all);
          assertRevisionsMatch(
              sd, new RevisionSearchCriteria(null, "1900-01-01,1900-12-31"), List.of());

          String fieldName = sortedFields(sd).get(4).getName();
          List<Integer> withField =
              revisionsFromSql(
                  "select REV from StructuredDocument_AUD where id = ?1 and deltaString like ?2",
                  sd.getId(),
                  "%" + fieldName + "%");
          assertThat(withField).isNotEmpty().hasSizeLessThan(all.size());
          RevisionSearchCriteria byField = new RevisionSearchCriteria();
          byField.setSelectedFields(new String[] {fieldName});
          assertRevisionsMatch(sd, byField, withField);
        });
  }

  @Test
  public void deletionRevisionExcludedFromListAndCount() throws Exception {
    StructuredDocument sd = createDocumentWithRevisions(4);
    int deletion = insertDocumentDeletionRow(sd.getId());
    doInTransaction(
        () -> {
          int total = dao.getRevisionCountForDocument(sd, null);
          assertEquals(4, total);
          int pageSize = 3;
          List<Integer> listed = new ArrayList<>();
          for (long page = 0; page * pageSize < total; page++) {
            PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
            pgCrit.setResultsPerPage(pageSize);
            pgCrit.setPageNumber(page);
            List<Integer> onPage = revisionsOf(dao.getRevisionsForDocument(sd, pgCrit));
            assertEquals(Math.min(pageSize, total - (int) page * pageSize), onPage.size());
            listed.addAll(onPage);
          }
          assertThat(listed).hasSize(total).doesNotContain(deletion);
        });
  }

  @Test
  public void getRevisionsForDocumentKeepsHistoricalFormName() throws Exception {
    form.setName("oldFormName");
    StructuredDocument sd = insertFormAndDocument();
    modifyDocument(sd, newData());
    renameForm(form, "newFormName");
    modifyDocument(sd, newData());
    modifyDocument(sd, newData());

    doInTransaction(
        () -> {
          List<AuditedRecord> revisions = dao.getRevisionsForDocument(sd, null);
          assertEquals(
              List.of("oldFormName", "oldFormName", "newFormName", "newFormName"),
              formNamesOf(revisions));
          AuditReader auditReader = AuditReaderFactory.get(sessionFactory.getCurrentSession());
          for (AuditedRecord revision : revisions) {
            assertEquals(
                auditReader
                    .find(StructuredDocument.class, sd.getId(), revision.getRevision())
                    .getForm()
                    .getName(),
                revision.getRecordAsDocument().getFormName());
          }
        });
  }

  @Test
  public void twoFormsEditedInOneRevisionFetchExactPairs() throws Exception {
    RSForm formA = saveNewForm("formA");
    RSForm formB = saveNewForm("formB");
    doInTransaction(
        () -> {
          renameLoaded(formA, "formA-x");
          renameLoaded(formB, "formB-x");
        });
    int x = newestRevision(formA);
    assertEquals(x, newestRevision(formB));
    renameForm(formB, "formB-y");
    int y = newestRevision(formB);

    FormRevisionKey ax = new FormRevisionKey(formA.getId(), x);
    FormRevisionKey bx = new FormRevisionKey(formB.getId(), x);
    FormRevisionKey by = new FormRevisionKey(formB.getId(), y);
    doInTransaction(
        () -> {
          Map<FormRevisionKey, RSForm> versions = enversDao().loadFormVersions(Set.of(ax, by));
          assertEquals(Set.of(ax, by), versions.keySet());
          assertThat(versions).doesNotContainKey(bx);
          assertEquals(formNameAt(formA.getId(), x), versions.get(ax).getName());
          assertEquals(formNameAt(formB.getId(), y), versions.get(by).getName());
          assertEquals("formA-x", versions.get(ax).getName());
          assertEquals("formB-y", versions.get(by).getName());
        });
  }

  @Test
  public void formDeletedBeforeDocumentRevisionMatchesEnvers() throws Exception {
    form.setName("beforeDeletion");
    StructuredDocument sd = insertFormAndDocument();
    insertFormDeletionRow(form.getId());
    modifyDocument(sd, newData());

    String expected = enversFormNamesOutcome(sd);
    String actual = listedFormNamesOutcome(sd);

    assertEquals(expected, actual);
    assertThat(actual).isNotEqualTo("[beforeDeletion, beforeDeletion]");
  }

  @Test
  public void missingHistoricalFormUsesTodaysResolution() throws Exception {
    form.setName("preAudit");
    StructuredDocument sd = insertFormAndDocument();
    modifyDocument(sd, newData());
    int firstRevision = revisionsOfDocument(sd).get(0);
    doInTransaction(
        () -> {
          sessionFactory
              .getCurrentSession()
              .createNativeMutationQuery("delete from RSForm_AUD where id = ?1 and REV <= ?2")
              .setParameter(1, form.getId())
              .setParameter(2, firstRevision)
              .executeUpdate();
        });

    String expected = enversFormNamesOutcome(sd);
    Logger daoLogger = (Logger) LogManager.getLogger(AuditDaoHibernateEnversImpl.class);
    StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
    capture.start();
    daoLogger.addAppender(capture);
    String actual;
    try {
      actual = listedFormNamesOutcome(sd);
    } finally {
      daoLogger.removeAppender(capture);
      capture.stop();
    }

    assertEquals(expected, actual);
    assertThat(actual).doesNotContain("preAudit");
    assertEquals(1, StringUtils.countMatches(capture.logContents, "no usable audited form"));
  }

  private StructuredDocument createDocumentWithRevisions(int revisions)
      throws IllegalAddChildOperation, InterruptedException {
    StructuredDocument sd = insertFormAndDocument();
    for (int i = 1; i < revisions; i++) {
      modifyDocument(sd, newData());
    }
    return sd;
  }

  private long statementsToListRevisions(StructuredDocument sd) {
    openTransaction();
    sessionFactory.getCache().evictAllRegions();
    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.clear();
    stats.setStatisticsEnabled(true);
    try {
      assertThat(dao.getRevisionsForDocument(sd, null)).isNotEmpty();
      return stats.getPrepareStatementCount();
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
      commitTransaction();
    }
  }

  private void renameForm(RSForm toRename, String name) throws Exception {
    doInTransaction(() -> renameLoaded(toRename, name));
    if (toRename == form) {
      form = sessionFactoryGetForm(toRename.getId());
    }
  }

  private void renameLoaded(RSForm toRename, String name) {
    sessionFactory.getCurrentSession().get(RSForm.class, toRename.getId()).setName(name);
  }

  private RSForm sessionFactoryGetForm(Long id) {
    openTransaction();
    RSForm loaded = formDao.get(id);
    commitTransaction();
    return loaded;
  }

  private RSForm saveNewForm(String name) {
    openTransaction();
    RSForm newForm = recordFactory.createFormForSeleniumTests(name, "", user);
    newForm = formDao.save(newForm);
    commitTransaction();
    return newForm;
  }

  private int newestRevision(RSForm aForm) {
    openTransaction();
    int revision =
        dao.getNewestRevisionForEntity(RSForm.class, aForm.getId()).getRevision().intValue();
    commitTransaction();
    return revision;
  }

  private String formNameAt(Long formId, int revision) {
    return dao.getObjectForRevision(RSForm.class, formId, revision).getEntity().getName();
  }

  private AuditDaoHibernateEnversImpl enversDao() {
    return AopTestUtils.getUltimateTargetObject(dao);
  }

  private List<Integer> revisionsOfDocument(StructuredDocument sd) {
    openTransaction();
    List<Integer> revisions =
        revisionsFromSql("select REV from StructuredDocument_AUD where id = ?1", sd.getId());
    commitTransaction();
    return revisions;
  }

  private List<Integer> revisionsFromSql(String sql, Object... params) {
    NativeQuery<Integer> query =
        sessionFactory.getCurrentSession().createNativeQuery(sql + " order by REV", Integer.class);
    for (int i = 0; i < params.length; i++) {
      query.setParameter(i + 1, params[i]);
    }
    return query.list();
  }

  private long countRows(String sql, Object param) {
    return sessionFactory
        .getCurrentSession()
        .createNativeQuery(sql, Long.class)
        .setParameter(1, param)
        .uniqueResult();
  }

  private void assertRevisionsMatch(
      StructuredDocument sd, RevisionSearchCriteria criteria, List<Integer> expected) {
    PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
    pgCrit.setSearchCriteria(criteria);
    assertEquals(expected, revisionsOf(dao.getRevisionsForDocument(sd, pgCrit)));
    assertEquals(expected.size(), dao.getRevisionCountForDocument(sd, criteria).intValue());
  }

  private static List<Integer> revisionsOf(List<AuditedRecord> records) {
    return records.stream().map(r -> r.getRevision().intValue()).toList();
  }

  private static List<String> formNamesOf(List<AuditedRecord> records) {
    return records.stream().map(r -> r.getRecordAsDocument().getForm().getName()).toList();
  }

  private List<Field> sortedFields(StructuredDocument sd) {
    StructuredDocument loaded = (StructuredDocument) recordDao.get(sd.getId());
    List<Field> fields = new ArrayList<>(loaded.getFields());
    Collections.sort(fields);
    return fields;
  }

  /* What Envers resolves per revision today: form names, or the root cause it throws. */
  private String enversFormNamesOutcome(StructuredDocument sd) {
    List<Integer> revisions = revisionsOfDocument(sd);
    openTransaction();
    try {
      AuditReader auditReader = AuditReaderFactory.get(sessionFactory.getCurrentSession());
      List<String> names = new ArrayList<>();
      for (Integer revision : revisions) {
        names.add(
            auditReader.find(StructuredDocument.class, sd.getId(), revision).getForm().getName());
      }
      return names.toString();
    } catch (RuntimeException e) {
      return rootCauseName(e);
    } finally {
      getTxMger().rollback(status);
    }
  }

  private String listedFormNamesOutcome(StructuredDocument sd) {
    openTransaction();
    try {
      return formNamesOf(dao.getRevisionsForDocument(sd, null)).toString();
    } catch (RuntimeException e) {
      return rootCauseName(e);
    } finally {
      getTxMger().rollback(status);
    }
  }

  private static String rootCauseName(RuntimeException e) {
    Throwable root = ExceptionUtils.getRootCause(e);
    return "threw " + (root == null ? e : root).getClass().getName();
  }

  private int insertRevision() {
    Session session = sessionFactory.getCurrentSession();
    session
        .createNativeMutationQuery("insert into REVINFO (REVTSTMP) values (?1)")
        .setParameter(1, System.currentTimeMillis())
        .executeUpdate();
    return session.createNativeQuery("select max(REV) from REVINFO", Integer.class).uniqueResult();
  }

  /* An Envers deletion row, as written when the document is deleted from the database */
  private int insertDocumentDeletionRow(Long docId) {
    openTransaction();
    int revision = insertRevision();
    Session session = sessionFactory.getCurrentSession();
    for (String sql :
        List.of(
            "insert into BaseRecord_AUD (id, REV, REVTYPE) values (?1, ?2, 2)",
            "insert into Record_AUD (id, REV) values (?1, ?2)",
            "insert into StructuredDocument_AUD (id, REV) values (?1, ?2)")) {
      session
          .createNativeMutationQuery(sql)
          .setParameter(1, docId)
          .setParameter(2, revision)
          .executeUpdate();
    }
    commitTransaction();
    return revision;
  }

  /* An Envers deletion row for the form, newer than its existing rows */
  private void insertFormDeletionRow(Long formId) {
    openTransaction();
    int revision = insertRevision();
    sessionFactory
        .getCurrentSession()
        .createNativeMutationQuery(
            "insert into RSForm_AUD (id, REV, REVTYPE, DTYPE) select id, ?2, 2, DTYPE"
                + " from RSForm_AUD where id = ?1 order by REV desc limit 1")
        .setParameter(1, formId)
        .setParameter(2, revision)
        .executeUpdate();
    commitTransaction();
  }

  public static TransactionStatus openTransaction(PlatformTransactionManager txMgr) {
    return txMgr.getTransaction(
        new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRED));
  }
}
