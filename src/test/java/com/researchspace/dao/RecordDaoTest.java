package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.SortOrder;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.FormState;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.RecordFactory;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.RecordTypeFilter;
import com.researchspace.testutils.TestFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectRetrievalFailureException;

public class RecordDaoTest extends BaseDaoTestCase {
  static RecordFactory factoryAPI;
  static StructuredDocument d1, d2, d3;
  static Folder f1, f2;
  static User anyuser = new User("any");

  @Autowired private RecordDao dao;
  @Autowired private FormDao formDao;

  @Test
  public void testGetRecordInvalid() {
    assertThrows(ObjectRetrievalFailureException.class, () -> dao.get(-1000L));
  }

  public void testIsRecord() {
    assertFalse(dao.isRecord(-1000L));
    User u = createAndSaveRandomUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any");
    assertTrue(dao.isRecord(doc.getId()));
    assertFalse(dao.isRecord(folderDao.getRootRecordForUser(u).getId()));
  }

  @Test
  public void getMediaLinkedRecords() {
    assertThat(dao.getInfosOfDocumentsLinkedToMediaFile(1L)).isEmpty();
  }

  @Test
  public void testCountAllRecords() throws InterruptedException {
    // create 2 users with different record count.
    User u1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("u1"));
    User u2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("u2"));
    initialiseContentWithEmptyContent(u1, u2);
    logoutAndLoginAs(u1);
    createNotebookWithNEntries(u1.getRootFolder().getId(), "u1Notebook", 1, u1);
    logoutAndLoginAs(u2);
    createNotebookWithNEntries(u2.getRootFolder().getId(), "u1Notebook", 2, u2);

    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    pgCrit.setSortOrder(SortOrder.ASC);
    Map<String, DatabaseUsageByUserGroupByResult> res =
        dao.getTotalRecordsForUsers(List.of(u1, u2), pgCrit);
    assertThat(res).hasSize(2);
    final long U1Count = res.get(u1.getUsername()).getUsage().longValue();
    assertEquals(U1Count + 1, res.get(u2.getUsername()).getUsage().longValue());

    assertEquals(u1.getUsername(), res.keySet().iterator().next());

    pgCrit.setSortOrder(SortOrder.DESC);
    res = dao.getTotalRecordsForUsers(List.of(u1, u2), pgCrit);
    assertEquals(u2.getUsername(), res.keySet().iterator().next());
  }

  @Test
  public void testGetNotebookContentsExcludeFolders() throws Exception {
    // create the test data
    Folder root = createTestData();

    // test the results of retrieveChildRecordIdsExcludeFolders
    List<Long> results = dao.getNotebookContentsExcludeFolders(root.getId());
    assertThat(results).hasSize(1);

    results = dao.getNotebookContentsExcludeFolders(f1.getId());
    assertThat(results).hasSize(1);

    results = dao.getNotebookContentsExcludeFolders(f2.getId());
    assertThat(results).hasSize(1);
  }

  @Test
  public void testGetRecordCountByUser() throws Exception {
    PaginationCriteria<User> pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    Map<String, DatabaseUsageByUserGroupByResult> res = dao.getTotalRecordsForUsers(pgCrit);
    int INITIAL_COUNT = res.size();

    createTestData(); // add user and data
    Map<String, DatabaseUsageByUserGroupByResult> res2 = dao.getTotalRecordsForUsers(pgCrit);
    assertThat(res2).hasSize(INITIAL_COUNT + 1);
  }

  @Test
  public void getAllDocumentsInNotebookForUser() throws InterruptedException {
    User u = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(u);
    Notebook nb = createNotebookWithNEntries(u.getRootFolder().getId(), "nb", 4, u);
    StructuredDocument sd = createBasicDocumentInRootFolderWithText(u, "any");
    List<Long> docIdsInNotebooks = dao.getAllDocumentIdsInNotebooksForUser(u);
    assertThat(docIdsInNotebooks).doesNotContain(sd.getId());
    assertThat(docIdsInNotebooks).hasSize(4);
    assertEquals(
        1,
        dao.getRecordCountForUser(new RecordTypeFilter(EnumSet.of(RecordType.NOTEBOOK), true), u)
            .intValue());
  }

  /**
   * Makes a 3-deep nested folder structure a structured document at each level t1 /t2/t3/rtd
   *
   * @throws Exception
   */
  private Folder createTestData() throws Exception {

    factoryAPI = new RecordFactory();

    // create fake user
    String uname = "anyuser";
    anyuser = new User(uname);

    anyuser.setAccountExpired(false);
    anyuser.setFirstName("first");
    anyuser.setLastName("last");
    anyuser.setPassword("any");
    anyuser.setEmail(uname + "@b");
    anyuser.setAccountLocked(false);

    userDao.save(anyuser);

    Thread.sleep(2);

    // create 3 levels of folder adding a document at each level

    Folder root = factoryAPI.createRootFolder("root", anyuser);
    folderDao.save(root);
    Thread.sleep(2);

    f1 = TestFactory.createAFolder("level1", anyuser);
    addChild(root, f1, anyuser);
    Thread.sleep(2);

    f2 = TestFactory.createAFolder("level2", anyuser);
    addChild(f1, f2, anyuser);
    Thread.sleep(2);

    // create fake form and structured record instances
    RSForm t = TestFactory.createAnyForm("test form");
    t.setOwner(anyuser);
    t.setPublishingState(FormState.PUBLISHED);
    formDao.save(t);
    Thread.sleep(2);

    d1 = factoryAPI.createStructuredDocument(StructuredDocument.DEFAULT_NAME, anyuser, t);
    addChild(root, d1, anyuser);
    Thread.sleep(2);

    d2 = factoryAPI.createStructuredDocument(StructuredDocument.DEFAULT_NAME, anyuser, t);
    addChild(f1, d2, anyuser);
    Thread.sleep(2);

    d3 = factoryAPI.createStructuredDocument(StructuredDocument.DEFAULT_NAME, anyuser, t);
    addChild(f2, d3, anyuser);
    Thread.sleep(2);

    return root;
  }

  /**
   * This is duplicated from FolderMger to avoid a cyclic dependency between foldermgr and recordMgr
   * which buggers up the spring wiring. Handles all persistence of a adding a newly created object
   * to a persisted parent
   *
   * @throws IllegalAddChildOperation
   */
  public Folder addChild(Folder f, BaseRecord newTransientChild, User owner)
      throws IllegalAddChildOperation {

    saveChild(newTransientChild);
    f.addChild(newTransientChild, owner);
    folderDao.save(f);
    saveChild(newTransientChild);
    return f;
  }

  private void saveChild(BaseRecord newTransientChild) {
    if (newTransientChild.isFolder()) {
      folderDao.save((Folder) newTransientChild);
    } else {
      dao.save((Record) newTransientChild);
    }
  }

  @Test
  public void getRecordsByIdsInOrderKeepsRequestOrder() {
    User u = createInitAndLoginAnyUser();
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < 120; i++) {
      ids.add(createBasicDocumentInRootFolderWithText(u, "doc" + i).getId());
    }
    // the database returns primary-key order, so only a shuffled request shows the reordering
    Collections.shuffle(ids, new Random(42));

    AtomicReference<List<Record>> loaded = new AtomicReference<>();
    AtomicLong allIdsStatements = new AtomicLong();
    long docLoads =
        entityStatisticsFor(
                StructuredDocument.class,
                () -> {
                  loaded.set(dao.getRecordsByIdsInOrder(ids));
                  allIdsStatements.set(statementsSoFar());
                })
            .getLoadCount();
    AtomicLong oneWindowStatements = new AtomicLong();
    entityStatisticsFor(
        StructuredDocument.class,
        () -> {
          dao.getRecordsByIdsInOrder(ids.subList(0, 50));
          oneWindowStatements.set(statementsSoFar());
        });

    assertEquals(ids, loaded.get().stream().map(Record::getId).toList());
    assertEquals(120, docLoads);
    assertThat(allIdsStatements.get())
        .isLessThanOrEqualTo(3 * oneWindowStatements.get())
        .isLessThan(120);
  }

  @Test
  public void getRecordsByIdsInOrderReturnsNullForMissingRow() {
    User u = createInitAndLoginAnyUser();
    Long a = createBasicDocumentInRootFolderWithText(u, "a").getId();
    Long b = createBasicDocumentInRootFolderWithText(u, "b").getId();
    flushDatabaseState();
    clearSessionAndEvictAll();

    List<Record> loaded = dao.getRecordsByIdsInOrder(Arrays.asList(a, -1000L, b));

    assertEquals(3, loaded.size());
    assertEquals(a, loaded.get(0).getId());
    assertNull(loaded.get(1));
    assertEquals(b, loaded.get(2).getId());
    assertThrows(ObjectRetrievalFailureException.class, () -> dao.get(-1000L));
  }

  @Test
  public void getNotebookEntryIdsAmongMatchesNotebookQuery() throws Exception {
    User u = createInitAndLoginAnyUser();
    Long root = folderMgr.getRootFolderForUser(u).getId();
    Notebook notebook = createNotebookWithNEntries(root, "nb", 5, u);
    Notebook other = createNotebookWithNEntries(root, "other", 0, u);
    List<Long> all = dao.getNotebookContentsExcludeFolders(notebook.getId());
    List<Long> ids = all.subList(0, 4);
    recordDeletionMgr.deleteRecord(notebook.getId(), ids.get(1), u);
    StructuredDocument temporary = dao.get(ids.get(2)).asStrucDoc();
    temporary.setTemporaryDoc(true);
    dao.save(temporary);
    assertTrue(recordMgr.move(ids.get(3), other.getId(), notebook.getId(), u).isSucceeded());
    flushDatabaseState();
    clearSessionAndEvictAll();

    List<Long> among = dao.getNotebookEntryIdsAmong(notebook.getId(), ids);

    List<Long> expected =
        dao.getNotebookContentsExcludeFolders(notebook.getId()).stream()
            .filter(ids::contains)
            .toList();
    assertTrue(dao.getNotebookContentsExcludeFolders(notebook.getId()).contains(all.get(4)));
    assertEquals(List.of(ids.get(0)), expected);
    assertThat(among).containsExactlyInAnyOrderElementsOf(expected);
    assertTrue(dao.getNotebookEntryIdsAmong(notebook.getId(), List.of()).isEmpty());
  }

  /** Statements prepared since the statistics were cleared, before the flush that ends a test. */
  private long statementsSoFar() {
    return sessionFactory.getStatistics().getPrepareStatementCount();
  }
}
