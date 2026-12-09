package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.model.User;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.JournalEntry;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestGroup;
import com.researchspace.webapp.controller.JournalController;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Entity loads and responses of notebook entry navigation with real permissions. */
public class NotebookEntryNavigationTest extends SpringTransactionalTest {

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
