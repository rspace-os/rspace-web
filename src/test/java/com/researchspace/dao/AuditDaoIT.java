package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.audit.AuditedRecord;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.RecordFactory;
import com.researchspace.model.record.RecordToFolder;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.sort.DeletedRecordSort;
import com.researchspace.service.AuditManager;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.hibernate5.SessionHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
  private @Autowired AuditManager auditMgr;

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

  public static TransactionStatus openTransaction(PlatformTransactionManager txMgr) {
    return txMgr.getTransaction(
        new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRED));
  }

  @Test
  public void trashExcludesContentsOfDeletedFoldersIncludingNested() throws Exception {
    Folder root = getRootFolderForUser(user);
    Folder folderA = createSubFolder(root, "A", user);
    recordMgr.createBasicDocument(folderA.getId(), user);
    Folder folderB = createSubFolder(folderA, "B", user);
    recordMgr.createBasicDocument(folderB.getId(), user);
    StructuredDocument topLevelDoc = recordMgr.createBasicDocument(root.getId(), user);

    recordDeletionMgr.deleteFolder(root.getId(), folderA.getId(), user);
    recordDeletionMgr.deleteRecord(root.getId(), topLevelDoc.getId(), user);

    doInTransaction(
        () -> {
          ISearchResults<AuditedRecord> trash =
              dao.getRestorableDeletedRecords(user, null, createDefaultPagCrit());
          assertEquals(2, trash.getTotalHits().intValue());
          assertEquals(Set.of(folderA.getId(), topLevelDoc.getId()), recordIds(trash));
        });
  }

  @Test
  public void trashAfterRestoringFolderListsLaterDeletedChild() throws Exception {
    Folder root = getRootFolderForUser(user);
    Folder folderA = createSubFolder(root, "A", user);
    StructuredDocument childDoc = recordMgr.createBasicDocument(folderA.getId(), user);

    recordDeletionMgr.deleteFolder(root.getId(), folderA.getId(), user);
    auditMgr.fullRestore(folderA.getId(), user);
    recordDeletionMgr.deleteRecord(folderA.getId(), childDoc.getId(), user);

    doInTransaction(
        () -> {
          ISearchResults<AuditedRecord> trash =
              dao.getRestorableDeletedRecords(user, "", createDefaultPagCrit());
          assertEquals(1, trash.getTotalHits().intValue());
          assertEquals(Set.of(childDoc.getId()), recordIds(trash));
        });
  }

  @Test
  public void trashKeepsDeletedEdgeInFolderDeletedByAnotherOwner() throws Exception {
    StructuredDocument doc =
        recordMgr.createBasicDocument(getRootFolderForUser(user).getId(), user);
    User otherOwner = createInitAndLoginAnyUser();
    Folder foreignFolder = createSubFolder(getRootFolderForUser(otherOwner), "foreign", otherOwner);
    doInTransaction(
        () -> {
          Folder folder = folderDao.get(foreignFolder.getId());
          RecordToFolder edge = folder.addChild(recordDao.get(doc.getId()), user);
          edge.markRecordInFolderDeleted(true);
          folder.setRecordDeleted(true);
          folderDao.save(folder);
        });

    // only folders the listing user owns hide their contents
    doInTransaction(
        () -> {
          ISearchResults<AuditedRecord> trash =
              dao.getRestorableDeletedRecords(user, "", createDefaultPagCrit());
          assertEquals(1, trash.getTotalHits().intValue());
          assertEquals(Set.of(doc.getId()), recordIds(trash));
        });
  }

  @Test
  public void trashPagesSortedByNameContainEveryRecordOnce() throws Exception {
    Folder root = getRootFolderForUser(user);
    List<Long> expectedIdsByNameDesc = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      StructuredDocument doc = recordMgr.createBasicDocument(root.getId(), user);
      recordMgr.renameRecord(String.format("page-doc-%02d", i), doc.getId(), user);
      recordDeletionMgr.deleteRecord(root.getId(), doc.getId(), user);
      expectedIdsByNameDesc.add(0, doc.getId());
    }

    List<Long> listedIds = new ArrayList<>();
    doInTransaction(
        () -> {
          for (int page = 0; page < 3; page++) {
            PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
            pgCrit.setResultsPerPage(10);
            pgCrit.setPageNumber((long) page);
            pgCrit.setOrderBy("name");
            pgCrit.setSortOrder(SortOrder.DESC);
            ISearchResults<AuditedRecord> trash =
                dao.getRestorableDeletedRecords(user, "page-doc", pgCrit);
            assertEquals(25, trash.getTotalHits().intValue());
            trash.getResults().forEach(r -> listedIds.add(r.getRecord().getId()));
          }
        });
    assertEquals(expectedIdsByNameDesc, listedIds);
  }

  @Test
  public void trashZeroSizedPageReturnsNoRowsAndTheExactTotal() throws Exception {
    Folder root = getRootFolderForUser(user);
    for (int i = 0; i < 3; i++) {
      StructuredDocument doc = recordMgr.createBasicDocument(root.getId(), user);
      recordDeletionMgr.deleteRecord(root.getId(), doc.getId(), user);
    }

    doInTransaction(
        () -> {
          PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
          pgCrit.setResultsPerPage(0);
          ISearchResults<AuditedRecord> trash = dao.getRestorableDeletedRecords(user, "", pgCrit);
          assertThat(trash.getResults()).isEmpty();
          assertEquals(3, trash.getTotalHits().intValue());
        });
  }

  @Test
  public void trashListsWithEverySortKey() throws Exception {
    Folder root = getRootFolderForUser(user);
    StructuredDocument doc = recordMgr.createBasicDocument(root.getId(), user);
    recordDeletionMgr.deleteRecord(root.getId(), doc.getId(), user);

    doInTransaction(
        () -> {
          for (DeletedRecordSort sort : DeletedRecordSort.values()) {
            PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
            pgCrit.setOrderBy(sort.key());
            assertEquals(
                Set.of(doc.getId()),
                recordIds(dao.getRestorableDeletedRecords(user, "", pgCrit)),
                sort.name());
          }
        });
  }

  @Test
  public void trashSearchMatchesBackslashLiterally() throws Exception {
    Folder root = getRootFolderForUser(user);
    StructuredDocument doc = recordMgr.createBasicDocument(root.getId(), user);
    recordMgr.renameRecord("slashless-ab", doc.getId(), user);
    recordDeletionMgr.deleteRecord(root.getId(), doc.getId(), user);

    doInTransaction(
        () -> {
          PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
          assertEquals(
              1, dao.getRestorableDeletedRecords(user, "ab", pgCrit).getTotalHits().intValue());
          assertEquals(
              0, dao.getRestorableDeletedRecords(user, "a\\b", pgCrit).getTotalHits().intValue());
        });
  }

  @Test
  public void trashListingStaysBoundedAsDeletedHistoryGrows() throws Exception {
    Folder root = getRootFolderForUser(user);
    deleteFolderWithNDocuments(root, "history1", 30);
    List<String> after30 = captureTrashPageSql(10L);
    deleteFolderWithNDocuments(root, "history2", 30);
    List<String> after60 = captureTrashPageSql(10L);
    List<String> firstPage = captureTrashPageSql(0L);

    // a page past the end runs only the page query and the fallback count
    for (List<String> pastTheEnd : List.of(after30, after60)) {
      assertThat(pastTheEnd).hasSize(2).allMatch(AuditDaoIT::isListingSql);
      assertThat(pastTheEnd.get(0)).contains("COUNT(*) OVER ()");
      assertThat(pastTheEnd.get(1)).contains("SELECT COUNT(rtf.id)");
      assertThat(maxBoundParameters(pastTheEnd)).isLessThanOrEqualTo(6);
    }
    assertEquals(totalBoundParameters(after30), totalBoundParameters(after60));
    // a non-empty page runs one listing statement; the rest are per-row revision fetches
    List<String> firstPageListing =
        firstPage.stream().filter(AuditDaoIT::isListingSql).collect(Collectors.toList());
    assertThat(firstPageListing).hasSize(1);
    assertThat(maxBoundParameters(firstPageListing)).isLessThanOrEqualTo(6);
    // the exclusion must start from folder revisions, not from all of the user's audit rows
    assertThat(firstPageListing.get(0))
        .contains("SELECT 1 FROM Folder_AUD f STRAIGHT_JOIN BaseRecord_AUD fa");
  }

  private void deleteFolderWithNDocuments(Folder parent, String name, int n) {
    Folder folder = createSubFolder(parent, name, user);
    for (int i = 0; i < n; i++) {
      recordMgr.createBasicDocument(folder.getId(), user);
    }
    recordDeletionMgr.deleteFolder(parent.getId(), folder.getId(), user);
  }

  /* Lists one trash page (page size 10) and returns every statement the session ran. */
  private List<String> captureTrashPageSql(long pageNumber) throws Exception {
    List<String> statements = new ArrayList<>();
    Session session =
        sessionFactory
            .withOptions()
            .statementInspector(
                sql -> {
                  statements.add(sql);
                  return sql;
                })
            .openSession();
    TransactionSynchronizationManager.bindResource(sessionFactory, new SessionHolder(session));
    ISearchResults<AuditedRecord> trash;
    try {
      trash =
          doInTransaction(
              () -> {
                PaginationCriteria<AuditedRecord> pgCrit = createDefaultPagCrit();
                pgCrit.setResultsPerPage(10);
                pgCrit.setPageNumber(pageNumber);
                return dao.getRestorableDeletedRecords(user, "", pgCrit);
              });
    } finally {
      TransactionSynchronizationManager.unbindResource(sessionFactory);
      session.close();
    }
    if (pageNumber == 0) {
      assertThat(trash.getResults()).isNotEmpty();
    } else {
      assertThat(trash.getResults()).isEmpty();
    }
    assertThat(trash.getTotalHits()).isPositive();
    return statements;
  }

  private static boolean isListingSql(String sql) {
    return sql.contains("FROM RecordToFolder rtf");
  }

  private static long boundParameters(String sql) {
    return sql.chars().filter(c -> c == '?').count();
  }

  private static long maxBoundParameters(List<String> statements) {
    return statements.stream().mapToLong(AuditDaoIT::boundParameters).max().orElse(0);
  }

  private static long totalBoundParameters(List<String> statements) {
    return statements.stream().mapToLong(AuditDaoIT::boundParameters).sum();
  }

  private static Set<Long> recordIds(ISearchResults<AuditedRecord> results) {
    return results.getResults().stream()
        .map(r -> r.getRecord().getId())
        .collect(Collectors.toSet());
  }
}
