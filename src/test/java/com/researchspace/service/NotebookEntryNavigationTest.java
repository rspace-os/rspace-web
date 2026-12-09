package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.model.User;
import com.researchspace.model.dtos.ShareConfigElement;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.JournalEntry;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestGroup;
import com.researchspace.webapp.controller.JournalController;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpSession;

/** Entity loads and responses of notebook entry navigation with real permissions. */
public class NotebookEntryNavigationTest extends SpringTransactionalTest {

  private static final String HISTORY_IDS_KEY = "EcatJournalControllerHistoryIds";
  private static final String LEGACY_HISTORY_KEY = "EcatJournalControllerHistory";

  private @Autowired JournalController journalController;

  private User owner;
  private User reader;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    TestGroup group = createTestGroup(2);
    owner = group.getUserByPrefix("u1");
    reader = group.getUserByPrefix("u2");
  }

  @Test
  public void byIdLoadsOneEntry() throws Exception {
    logoutAndLoginAs(owner);
    Notebook single = createNotebookWithNEntries(rootId(owner), "single", 1, owner);
    Long singleEntryId = entryIds(single).get(0);
    Notebook large = createNotebookWithNEntries(rootId(owner), "large", 120, owner);
    Long middleEntryId = entryIds(large).get(60);

    long singleEntryLoads = byIdLoads(owner, single, singleEntryId);
    AtomicReference<JournalEntry> response = new AtomicReference<>();
    long largeNotebookLoads =
        entityStatisticsFor(
                StructuredDocument.class,
                () -> response.set(byId(owner, large.getId(), middleEntryId)))
            .getLoadCount();

    assertEquals(singleEntryLoads, largeNotebookLoads);
    assertEquals(middleEntryId, response.get().getId());
    assertEquals(60, response.get().getPosition());
  }

  @Test
  public void byIdMissReturnsFirstReadableEntry() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "partial", 8, owner);
    List<Long> ids = entryIds(notebook);
    for (Long readableId : ids.subList(2, 6)) {
      shareRecordWithUser(owner, doc(readableId), reader);
    }
    Long deletedId = ids.get(7);
    recordDeletionMgr.deleteRecord(notebook.getId(), deletedId, owner);
    Notebook foreign = createNotebookWithNEntries(rootId(owner), "foreign", 1, owner);
    Long foreignEntryId = entryIds(foreign).get(0);
    shareRecordWithUser(owner, doc(foreignEntryId), reader);
    Long sameNotebookUnreadableId = ids.get(1);
    Notebook single = createNotebookWithNEntries(rootId(owner), "single", 1, owner);
    shareRecordWithUser(owner, doc(entryIds(single).get(0)), reader);
    long singleEntryLoads = byIdLoads(reader, single, entryIds(single).get(0));

    for (Long missingId :
        List.of(foreignEntryId, deletedId, Long.MAX_VALUE, sameNotebookUnreadableId)) {
      AtomicReference<JournalEntry> response = new AtomicReference<>();
      long loads =
          entityStatisticsFor(
                  StructuredDocument.class,
                  () -> response.set(byId(reader, notebook.getId(), missingId)))
              .getLoadCount();

      assertEquals(ids.get(2), response.get().getId(), "requested id " + missingId);
      assertEquals(2, response.get().getPosition(), "requested id " + missingId);
      // the walk stops at the first readable entry: entries 0 and 1 are loaded and skipped
      assertEquals(singleEntryLoads + 2, loads, "requested id " + missingId);
    }

    Long unreadableAfterFirstReadableId = ids.get(6);
    AtomicReference<JournalEntry> response = new AtomicReference<>();
    long loads =
        entityStatisticsFor(
                StructuredDocument.class,
                () -> response.set(byId(reader, notebook.getId(), unreadableAfterFirstReadableId)))
            .getLoadCount();

    assertEquals(ids.get(2), response.get().getId());
    assertEquals(2, response.get().getPosition());
    // the READ check of the requested entry is one load on top of the walk
    assertEquals(singleEntryLoads + 3, loads);
  }

  @Test
  public void byIdMissWithNothingReadableReturnsEmpty() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "unreadable", 3, owner);
    List<Long> ids = entryIds(notebook);
    Long deletedId = ids.get(2);
    recordDeletionMgr.deleteRecord(notebook.getId(), deletedId, owner);
    Notebook foreign = createNotebookWithNEntries(rootId(owner), "foreign", 1, owner);
    Long foreignEntryId = entryIds(foreign).get(0);
    shareRecordWithUser(owner, doc(foreignEntryId), reader);

    for (Long missingId : List.of(foreignEntryId, deletedId, Long.MAX_VALUE, ids.get(1))) {
      assertEmpty(byId(reader, notebook.getId(), missingId));
    }
  }

  @Test
  public void positionPastTrailingUnreadableEntriesReturnsNoResult() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "trailing", 6, owner);
    List<Long> ids = entryIds(notebook);
    for (Long readableId : ids.subList(0, 3)) {
      shareRecordWithUser(owner, doc(readableId), reader);
    }

    for (int position = 3; position < 6; position++) {
      assertNoResult(byPosition(reader, notebook.getId(), position, 0), 3);
    }
    assertNoResult(byPosition(reader, notebook.getId(), 2, 1), 3);
    assertNoResult(byPosition(reader, notebook.getId(), 0, -1), -1);
  }

  @Test
  public void allUnreadableNotebookReturnsEmpty() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "unreadable", 3, owner);
    List<Long> ids = entryIds(notebook);

    assertEmpty(byPosition(reader, notebook.getId(), 0, 0));
    assertEmpty(byPosition(reader, notebook.getId(), 2, 0));
    assertEmpty(byId(reader, notebook.getId(), ids.get(0)));
  }

  @Test
  public void firstEntryOpenStopsAfterFirstBatch() throws Exception {
    logoutAndLoginAs(owner);
    Notebook single = createNotebookWithNEntries(rootId(owner), "single", 1, owner);
    Notebook large = createNotebookWithNEntries(rootId(owner), "large", 120, owner);

    long singleEntryLoads = positionCost(owner, single, 0, 0).loads();
    PositionCost largeCost = positionCost(owner, large, 0, 0);

    // one window of 50 ids instead of all 120
    assertEquals(49, largeCost.loads() - singleEntryLoads);
    assertEquals(entryIds(large).get(0), largeCost.response().getId());
  }

  @Test
  public void middlePositionStopsAtItsBatch() throws Exception {
    logoutAndLoginAs(owner);
    Notebook single = createNotebookWithNEntries(rootId(owner), "single", 1, owner);
    Notebook large = createNotebookWithNEntries(rootId(owner), "large", 120, owner);

    long singleEntryLoads = positionCost(owner, single, 0, 0).loads();
    PositionCost largeCost = positionCost(owner, large, 60, 0);

    // windows [0,50) and [50,100)
    assertEquals(99, largeCost.loads() - singleEntryLoads);
    assertEquals(entryIds(large).get(60), largeCost.response().getId());
    assertEquals(60, largeCost.response().getPosition());
  }

  @Test
  public void previousOfFirstEntryStopsAtFirstReadableEntry() throws Exception {
    logoutAndLoginAs(owner);
    Notebook single = createNotebookWithNEntries(rootId(owner), "single", 1, owner);
    Notebook large = createNotebookWithNEntries(rootId(owner), "large", 120, owner);

    long singleEntryLoads = positionCost(owner, single, 0, -1).loads();
    PositionCost largeCost = positionCost(owner, large, 0, -1);

    // modifier -1 needs no readable count: at most the first window, not all 120
    long extraLoads = largeCost.loads() - singleEntryLoads;
    assertTrue(extraLoads <= 49, "extra loads " + extraLoads);
    assertNoResult(largeCost.response(), -1);
  }

  @Test
  public void lastEntryOpenUsesBatchedSelects() throws Exception {
    logoutAndLoginAs(owner);
    Notebook single = createNotebookWithNEntries(rootId(owner), "single", 1, owner);
    Notebook large = createNotebookWithNEntries(rootId(owner), "large", 120, owner);

    PositionCost singleCost = positionCost(owner, single, 0, 0);
    PositionCost largeCost = positionCost(owner, large, 119, 0);

    assertEquals(119, largeCost.loads() - singleCost.loads());
    // 3 primary selects plus association batches; one select per entry would be at least 119
    long extraStatements = largeCost.statements() - singleCost.statements();
    assertTrue(extraStatements <= 20, "extra statements " + extraStatements);
    assertEquals(entryIds(large).get(119), largeCost.response().getId());
    assertEquals(119, largeCost.response().getPosition());
  }

  @Test
  public void partialAccessPositionsMatchStage1() throws Exception {
    logoutAndLoginAs(owner);
    Notebook firstThree = createNotebookWithNEntries(rootId(owner), "firstThree", 120, owner);
    List<Long> firstThreeIds = entryIds(firstThree);
    for (Long readableId : firstThreeIds.subList(0, 3)) {
      shareRecordWithUser(owner, doc(readableId), reader);
    }
    Notebook gap = createNotebookWithNEntries(rootId(owner), "gap", 60, owner);
    List<Long> gapIds = entryIds(gap);
    List<Integer> gapReadable = new ArrayList<>();
    for (int i = 0; i < gapIds.size(); i++) {
      // entries 48-52 span the boundary between the first and second window
      if (i < 48 || i > 52) {
        shareRecordWithUser(owner, doc(gapIds.get(i)), reader);
        gapReadable.add(i);
      }
    }
    Notebook unreadable = createNotebookWithNEntries(rootId(owner), "unreadable", 3, owner);

    List<Integer> firstThreePositions = List.of(0, 1, 2, 3, 4, 5);
    List<Integer> gapPositions = List.of(0, 1, 2, 3, 4, 5, 46, 47, 48, 49, 53, 54, 55, 56);
    for (int modifier : List.of(-1, 0, 1)) {
      for (int position : firstThreePositions) {
        assertMatchesStage1(firstThree, firstThreeIds, List.of(0, 1, 2), position, modifier);
      }
      for (int position : gapPositions) {
        assertMatchesStage1(gap, gapIds, gapReadable, position, modifier);
      }
    }

    assertNoResult(byPosition(reader, firstThree.getId(), 0, -1), -1);
    assertEmpty(byPosition(reader, unreadable.getId(), 0, -1));
    assertNoResult(byPosition(reader, firstThree.getId(), -1, 0), 3);
    assertNoResult(byPosition(reader, firstThree.getId(), -2, 1), 3);
  }

  @Test
  public void historySessionHoldsOnlyIds() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "ids", 20, owner);
    List<Long> ids = entryIds(notebook);
    MockHttpSession session = new MockHttpSession();

    history(owner, notebook, 1, true, session);

    Object stored = session.getAttribute(HISTORY_IDS_KEY);
    assertStoredHistory(stored, owner, notebook, ids);
    RecordComponent[] components = stored.getClass().getRecordComponents();
    assertEquals(
        List.of(long.class, long.class, long[].class),
        List.of(components[0].getType(), components[1].getType(), components[2].getType()));
    assertNull(session.getAttribute(LEGACY_HISTORY_KEY));
    for (String name : Collections.list(session.getAttributeNames())) {
      Object value = session.getAttribute(name);
      assertFalse(value instanceof BaseRecord, name);
      if (value instanceof Collection<?> collection) {
        assertTrue(collection.stream().noneMatch(BaseRecord.class::isInstance), name);
      }
    }
    // a persisted or replicated session must restore the history
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      out.writeObject(stored);
    }
    try (ObjectInputStream in =
        new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      assertStoredHistory(in.readObject(), owner, notebook, ids);
    }
  }

  @Test
  public void historyPageWithoutRefreshDropsEntryNoLongerReadable() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "revoked", 10, owner);
    List<Long> ids = entryIds(notebook);
    for (Long id : ids) {
      shareRecordWithUser(owner, doc(id), reader);
    }
    MockHttpSession session = new MockHttpSession();
    history(reader, notebook, 1, true, session);
    newRequest();

    logoutAndLoginAs(owner);
    ShareConfigElement unshare = new ShareConfigElement(reader.getId(), "read");
    unshare.setUserId(reader.getId());
    sharingMgr.unshareRecord(owner, ids.get(3), new ShareConfigElement[] {unshare});
    newRequest();

    List<Long> expected = new ArrayList<>(ids.subList(0, 7));
    expected.remove(ids.get(3));
    assertEquals(expected, historyIds(history(reader, notebook, 1, false, session)));
  }

  @Test
  public void historyPageWithoutRefreshDropsDeletedEntry() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "deleted", 10, owner);
    List<Long> ids = entryIds(notebook);
    MockHttpSession session = new MockHttpSession();
    history(owner, notebook, 1, true, session);
    newRequest();

    recordDeletionMgr.deleteRecord(notebook.getId(), ids.get(2), owner);
    newRequest();

    List<Long> expected = new ArrayList<>(ids.subList(0, 7));
    expected.remove(ids.get(2));
    assertEquals(expected, historyIds(history(owner, notebook, 1, false, session)));
  }

  @Test
  public void historyPageWithoutRefreshDropsMovedReadableEntry() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebookX = createNotebookWithNEntries(rootId(owner), "x", 10, owner);
    Notebook notebookY = createNotebookWithNEntries(rootId(owner), "y", 2, owner);
    List<Long> ids = entryIds(notebookX);
    MockHttpSession session = new MockHttpSession();
    history(owner, notebookX, 1, true, session);
    newRequest();

    assertTrue(
        recordMgr.move(ids.get(4), notebookY.getId(), notebookX.getId(), owner).isSucceeded());
    newRequest();

    List<Long> expected = new ArrayList<>(ids.subList(0, 7));
    expected.remove(ids.get(4));
    assertEquals(expected, historyIds(history(owner, notebookX, 1, false, session)));
  }

  @Test
  public void historyWithoutRefreshForAnotherNotebookUsesThatNotebook() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebookX = createNotebookWithNEntries(rootId(owner), "x", 3, owner);
    Notebook notebookY = createNotebookWithNEntries(rootId(owner), "y", 4, owner);
    MockHttpSession session = new MockHttpSession();
    history(owner, notebookX, 1, true, session);
    newRequest();

    ResponseEntity<List<JournalEntry>> response = history(owner, notebookY, 1, false, session);

    assertEquals(entryIds(notebookY), historyIds(response));
    assertStoredHistory(
        session.getAttribute(HISTORY_IDS_KEY), owner, notebookY, entryIds(notebookY));
  }

  @Test
  public void historyWithoutRefreshForAnotherUserRebuilds() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "users", 20, owner);
    List<Long> ids = entryIds(notebook);
    List<Long> readerIds = new ArrayList<>();
    for (int i = 1; i < 20; i += 2) {
      shareRecordWithUser(owner, doc(ids.get(i)), reader);
      readerIds.add(ids.get(i));
    }
    MockHttpSession session = new MockHttpSession();
    history(owner, notebook, 1, true, session);
    newRequest();

    ResponseEntity<List<JournalEntry>> response = history(reader, notebook, 1, false, session);

    assertEquals(readerIds.subList(0, 7), historyIds(response));
    assertEquals("true", moreItems(response));
    assertEquals("false", moreItems(history(reader, notebook, 2, false, session)));
    assertStoredHistory(session.getAttribute(HISTORY_IDS_KEY), reader, notebook, readerIds);
  }

  @Test
  public void historyWithoutRefreshAndNoSessionHistoryWalks() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "fresh", 9, owner);

    ResponseEntity<List<JournalEntry>> response =
        history(owner, notebook, 1, false, new MockHttpSession());

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(entryIds(notebook).subList(0, 7), historyIds(response));
    assertEquals("true", moreItems(response));
  }

  @Test
  public void historyPageZeroReturnsEmpty() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "zero", 3, owner);
    MockHttpSession session = new MockHttpSession();

    for (boolean refresh : List.of(true, false)) {
      ResponseEntity<List<JournalEntry>> response = history(owner, notebook, 0, refresh, session);

      assertEquals(HttpStatus.OK, response.getStatusCode(), "refresh " + refresh);
      assertTrue(response.getBody().isEmpty(), "refresh " + refresh);
      assertEquals("true", moreItems(response), "refresh " + refresh);
    }
  }

  @Test
  public void historyPagePastEndReturnsEmpty() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "ten", 10, owner);
    Notebook empty = createNotebookWithNEntries(rootId(owner), "empty", 0, owner);
    MockHttpSession session = new MockHttpSession();

    ResponseEntity<List<JournalEntry>> refreshed = history(owner, notebook, 3, true, session);
    assertTrue(refreshed.getBody().isEmpty());
    assertEquals("false", moreItems(refreshed));
    AtomicReference<ResponseEntity<List<JournalEntry>>> cached = new AtomicReference<>();
    long loads =
        entityStatisticsFor(
                StructuredDocument.class,
                () -> cached.set(history(owner, notebook, 3, false, session)))
            .getLoadCount();
    assertTrue(cached.get().getBody().isEmpty());
    assertEquals("false", moreItems(cached.get()));
    assertEquals(0, loads);

    for (boolean refresh : List.of(true, false)) {
      ResponseEntity<List<JournalEntry>> response = history(owner, empty, 1, refresh, session);
      assertTrue(response.getBody().isEmpty(), "refresh " + refresh);
      assertEquals("false", moreItems(response), "refresh " + refresh);
    }
  }

  @Test
  public void legacySessionAttributeIsIgnoredAndRemoved() throws Exception {
    logoutAndLoginAs(owner);
    Notebook notebook = createNotebookWithNEntries(rootId(owner), "current", 3, owner);
    Notebook other = createNotebookWithNEntries(rootId(owner), "legacy", 2, owner);
    List<Record> legacy = entryIds(other).stream().map(recordMgr::get).toList();
    MockHttpSession session = new MockHttpSession();
    session.setAttribute(LEGACY_HISTORY_KEY, new ArrayList<>(legacy));

    assertEquals(entryIds(notebook), historyIds(history(owner, notebook, 1, false, session)));

    session.setAttribute(LEGACY_HISTORY_KEY, new ArrayList<>(legacy));
    history(owner, notebook, 1, true, session);
    assertNull(session.getAttribute(LEGACY_HISTORY_KEY));
  }

  @Test
  public void historyPageWithoutRefreshLoadsOnlyItsEntries() throws Exception {
    logoutAndLoginAs(owner);
    Notebook small = createNotebookWithNEntries(rootId(owner), "small", 7, owner);
    Notebook large = createNotebookWithNEntries(rootId(owner), "large", 120, owner);
    MockHttpSession smallSession = new MockHttpSession();
    MockHttpSession largeSession = new MockHttpSession();
    history(owner, small, 1, true, smallSession);
    ResponseEntity<List<JournalEntry>> refreshed = history(owner, large, 17, true, largeSession);

    HistoryCost smallCost = historyCost(owner, small, 1, smallSession);
    HistoryCost largeCost = historyCost(owner, large, 17, largeSession);

    assertTrue(largeCost.loads() <= 7, "loads " + largeCost.loads());
    assertEquals(smallCost.statements(), largeCost.statements());
    assertEquals(entryIds(large).subList(112, 119), historyIds(largeCost.response()));
    assertEquals(historyIds(refreshed), historyIds(largeCost.response()));
    assertEquals(
        refreshed.getBody().stream().map(JournalEntry::getName).toList(),
        largeCost.response().getBody().stream().map(JournalEntry::getName).toList());
  }

  private record HistoryCost(
      long loads, long statements, ResponseEntity<List<JournalEntry>> response) {}

  private HistoryCost historyCost(
      User viewer, Notebook notebook, int page, MockHttpSession session) {
    AtomicReference<ResponseEntity<List<JournalEntry>>> response = new AtomicReference<>();
    AtomicLong statements = new AtomicLong();
    long loads =
        entityStatisticsFor(
                StructuredDocument.class,
                () -> {
                  response.set(history(viewer, notebook, page, false, session));
                  statements.set(sessionFactory.getStatistics().getPrepareStatementCount());
                })
            .getLoadCount();
    return new HistoryCost(loads, statements.get(), response.get());
  }

  private void assertStoredHistory(
      Object stored, User user, Notebook notebook, List<Long> expectedIds) throws Exception {
    assertTrue(stored != null && stored.getClass().isRecord(), String.valueOf(stored));
    RecordComponent[] components = stored.getClass().getRecordComponents();
    assertEquals(3, components.length);
    assertEquals(user.getId(), componentValue(stored, components[0]));
    assertEquals(notebook.getId(), componentValue(stored, components[1]));
    long[] storedIds = assertInstanceOf(long[].class, componentValue(stored, components[2]));
    assertArrayEquals(expectedIds.stream().mapToLong(Long::longValue).toArray(), storedIds);
  }

  private static Object componentValue(Object stored, RecordComponent component) throws Exception {
    Method accessor = component.getAccessor();
    accessor.setAccessible(true);
    return accessor.invoke(stored);
  }

  /** Ends a request: later reads start from an empty persistence context. */
  private void newRequest() {
    flushDatabaseState();
    clearSessionAndEvictAll();
  }

  private ResponseEntity<List<JournalEntry>> history(
      User viewer, Notebook notebook, int page, boolean refresh, MockHttpSession session) {
    logoutAndLoginAs(viewer);
    return journalController.retrieveHistory(
        notebook.getId(), page, refresh, session, new MockPrincipal(viewer));
  }

  private static List<Long> historyIds(ResponseEntity<List<JournalEntry>> response) {
    return response.getBody().stream().map(JournalEntry::getId).toList();
  }

  private static String moreItems(ResponseEntity<List<JournalEntry>> response) {
    return response.getHeaders().getFirst("MoreItemsAvailable");
  }

  /** Stage 1 response for a position request: the readable index maps to its all-id index. */
  private void assertMatchesStage1(
      Notebook notebook, List<Long> ids, List<Integer> readable, int position, int modifier) {
    JournalEntry entry = byPosition(reader, notebook.getId(), position, modifier);
    String context = notebook.getName() + " " + position + "/" + modifier;
    int requested = position + modifier;
    if (requested >= 0 && requested < readable.size()) {
      int allIdIndex = readable.get(requested);
      assertEquals(ids.get(allIdIndex), entry.getId(), context);
      assertEquals(allIdIndex, entry.getPosition(), context);
    } else {
      assertEquals("NO_RESULT", entry.getName(), context);
      assertNull(entry.getId(), context);
      assertEquals(modifier == -1 ? -1 : readable.size(), entry.getPosition(), context);
    }
  }

  private record PositionCost(long loads, long statements, JournalEntry response) {}

  private PositionCost positionCost(User viewer, Notebook notebook, int position, int modifier) {
    AtomicReference<JournalEntry> response = new AtomicReference<>();
    AtomicLong statements = new AtomicLong();
    long loads =
        entityStatisticsFor(
                StructuredDocument.class,
                () -> {
                  response.set(byPosition(viewer, notebook.getId(), position, modifier));
                  // before the flush that ends the measurement: it updates every loaded entry
                  statements.set(sessionFactory.getStatistics().getPrepareStatementCount());
                })
            .getLoadCount();
    return new PositionCost(loads, statements.get(), response.get());
  }

  private long byIdLoads(User viewer, Notebook notebook, Long entryId) {
    return entityStatisticsFor(
            StructuredDocument.class, () -> byId(viewer, notebook.getId(), entryId))
        .getLoadCount();
  }

  private JournalEntry byId(User viewer, Long notebookId, Long entryId) {
    logoutAndLoginAs(viewer);
    return journalController.retrieveEntry(notebookId, entryId, new MockPrincipal(viewer));
  }

  private JournalEntry byPosition(User viewer, Long notebookId, int position, int modifier) {
    logoutAndLoginAs(viewer);
    return journalController.retrieveEntry(
        notebookId, position, modifier, new MockPrincipal(viewer));
  }

  private void assertNoResult(JournalEntry entry, int expectedPosition) {
    assertEquals("NO_RESULT", entry.getName());
    assertNull(entry.getId());
    assertEquals(expectedPosition, entry.getPosition());
  }

  private void assertEmpty(JournalEntry entry) {
    assertEquals("EMPTY", entry.getName());
    assertNull(entry.getId());
  }

  private Long rootId(User user) {
    return folderMgr.getRootFolderForUser(user).getId();
  }

  private List<Long> entryIds(Notebook notebook) {
    return recordMgr.getDescendantRecordIdsExcludeFolders(notebook.getId());
  }

  private StructuredDocument doc(Long id) {
    return recordMgr.get(id).asStrucDoc();
  }
}
