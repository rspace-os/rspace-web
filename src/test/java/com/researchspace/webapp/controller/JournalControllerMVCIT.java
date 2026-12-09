package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.preference.HierarchicalPermission;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.JournalEntry;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestGroup;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@WebAppConfiguration
@TestMethodOrder(MethodName.class)
public class JournalControllerMVCIT extends MVCTestBase {

  private static final String JOURNAL = "/journal";
  private static final String PUBLIC_JOURNAL = "/public/publicView/journal";

  @Autowired private WebApplicationContext wac;

  private MockMvc mockMvc;
  @Autowired private MvcTestUtils mvcUtils;

  @BeforeEach
  public void setup() throws Exception {
    this.mockMvc = MockMvcBuilders.webAppContextSetup(this.wac).build();
    super.setUp();
  }

  @AfterEach
  public void tearDown() throws Exception {
    RSpaceTestUtils.logout();
  }

  @Test
  public void testRetrieveNotebookEntryById() throws Exception {
    User user = createAndSaveUser(getRandomAlphabeticString("any"));
    initUser(user);
    logoutAndLoginAs(user);

    Folder rootFolder = folderMgr.getRootRecordForUser(user, user);
    Notebook nbook = createNotebookWithNEntries(rootFolder.getId(), "any", 2, user);
    StructuredDocument entry = createEntryInNotebook(nbook, user);

    MvcResult result =
        mockMvc
            .perform(
                get(
                        "/journal/ajax/retrieveEntryById/{notebookId}/{entryId}",
                        nbook.getId(),
                        entry.getId())
                    .principal(new MockPrincipal(user.getUsername())))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    JournalEntry retrievedEntry = getFromJsonResponseBody(result, JournalEntry.class);
    assertEquals(entry.getGlobalIdentifier(), retrievedEntry.getGlobalId());
    assertEquals(2, retrievedEntry.getPosition()); // it's a 3rd entry
  }

  @Test
  public void testNotebookSearch() throws Exception {

    User user = createAndSaveUser(getRandomAlphabeticString("any"));
    initUser(user);
    logoutAndLoginAs(user);

    Folder rootFolder = folderMgr.getRootRecordForUser(user, user);
    Notebook nbook = createNotebookWithNEntries(rootFolder.getId(), "any", 1, user);
    StructuredDocument entry = createEntryInNotebook(nbook, user);
    Field f1 = entry.getFields().get(0);
    // via autosave
    addContentToEntry("<p> wasp bee honey hornet evangelism</p>", entry.getId(), user, f1);
    // search doesn't work on autosaved only items, requires 'saved'
    saveEntry(entry.getId(), user);

    // should get hit
    assertSearchForTermRetrievesEntrry("bee", entry, user, true);
    assertSearchForTermRetrievesEntrry("'honey hornet'", entry, user, true);
    assertSearchForTermRetrievesEntrry("hon*", entry, user, true);

    // should miss
    assertSearchForTermRetrievesEntrry("noh*", entry, user, false);
  }

  @Test
  public void testFullTextNotebookSearch() throws Exception {

    User user = createAndSaveUser(getRandomAlphabeticString("any"));
    initUser(user);
    logoutAndLoginAs(user);

    Folder rootFolder = folderMgr.getRootRecordForUser(user, user);

    Notebook nbook = createNotebookWithNEntries(rootFolder.getId(), "nb", 2, user);
    List<Long> ids = folderMgr.getFolderChildrenIds(nbook);
    StructuredDocument entry1 = getNotebookEntry(user, ids, 0);
    StructuredDocument entry2 = getNotebookEntry(user, ids, 1);
    Field f1 = entry1.getFields().get(0);
    Field f2 = entry2.getFields().get(0);
    // via autosave
    addContentToEntry("rna protein entry", entry1.getId(), user, f1);
    addContentToEntry("rna protein entry", entry2.getId(), user, f2);

    // search doesn't work on autosaved only items, requires 'saved'
    saveEntry(entry1.getId(), user);
    saveEntry(entry2.getId(), user);

    MvcResult result =
        this.mockMvc
            .perform(
                get("/journal/ajax/quicksearch/" + nbook.getId() + "/0/" + "protein")
                    .principal(new MockPrincipal(user.getUsername())))
            .andExpect(status().isOk())
            .andExpect(MockMvcResultMatchers.jsonPath("$.length()").value(2))
            .andReturn();
  }

  private StructuredDocument getNotebookEntry(User user, List<Long> ids, int index) {
    return recordMgr.getRecordWithFields(ids.get(index), user).asStrucDoc();
  }

  private void assertSearchForTermRetrievesEntrry(
      String term, StructuredDocument entry, User user, boolean isMatch) throws Exception {
    ResultActions result =
        this.mockMvc
            .perform(
                get("/journal/ajax/quicksearch/" + entry.getParent().getId() + "/0/" + term)
                    .principal(new MockPrincipal(user.getUsername())))
            .andExpect(status().isOk());

    if (isMatch) {
      result.andExpect(jsonPath("$[0].id").value(entry.getId().intValue()));
    } else {
      String body = result.andReturn().getResponse().getContentAsString();
      assertThat(body).as(body).doesNotContain(entry.getId() + "");
    }
    if (isMatch) {
      result.andExpect(jsonPath("$.length()").value(1));
    }
  }

  private void saveEntry(Long entryId, User user) throws Exception {
    this.mockMvc
        .perform(
            post("/workspace/editor/structuredDocument/ajax/saveStructuredDocument")
                .param("structuredDocumentId", entryId + "")
                .param("unlock", "true")
                .principal(new MockPrincipal(user.getUsername())))
        .andExpect(status().isOk())
        .andReturn();
  }

  private void addContentToEntry(String data, Long entryId, User user, Field field)
      throws Exception {
    mvcUtils.doAutosaveAndSaveMVC(field, data, user, mockMvc);
  }

  private StructuredDocument createEntryInNotebook(Notebook nbook, User user) {
    return recordMgr.createBasicDocument(nbook.getId(), user);
  }

  @Test
  @EnabledIfSystemProperty(named = "nightly", matches = "(|true)")
  public void testNavigating150EntriesNotebook() throws Exception {
    User u = createAndSaveUser(getRandomAlphabeticString("u"));
    initUsers(u);
    logoutAndLoginAs(u);

    final int NUM_ENTRIES = 150;
    Folder rootFolder = folderMgr.getRootRecordForUser(u, u);
    Notebook notebook = createNotebookWithNEntries(rootFolder.getId(), "any", NUM_ENTRIES, u);

    // open notebook
    Instant openStart = Instant.now();
    MvcResult result =
        mockMvc
            .perform(
                get("/journal/ajax/retrieveEntry/{notebookId}/0/0", notebook.getId())
                    .principal(new MockPrincipal(u.getUsername())))
            .andReturn();
    Instant openEnd = Instant.now();
    Duration notebookOpeningTime = Duration.between(openStart, openEnd);

    assertNull(result.getResolvedException());
    // initial entry retrieval may be a bit longer, as classes/tables are being loaded first time
    assertTrue(
        notebookOpeningTime.getSeconds() < 4,
        "opening notebook should take under 4 seconds, but was: " + notebookOpeningTime.toString());

    // switch to next entry
    Instant nextEntryStart = Instant.now();
    MvcResult result2 =
        mockMvc
            .perform(
                get("/journal/ajax/retrieveEntry/{notebookId}/0/1", notebook.getId())
                    .principal(new MockPrincipal(u.getUsername())))
            .andReturn();
    Instant nextEntryEnd = Instant.now();
    Duration entrySwitchTime = Duration.between(nextEntryStart, nextEntryEnd);

    assertNull(result2.getResolvedException());
    // subsequent entry retrieval should be faster
    assertTrue(
        entrySwitchTime.getSeconds() < 2,
        "switching entry should take under 2 second, but was: " + entrySwitchTime.toString());
  }

  @Test
  public void ownerPiAndShareeNavigationParity() throws Exception {
    TestGroup group = createTestGroup(2);
    User owner = group.getUserByPrefix("u1");
    User sharee = group.getUserByPrefix("u2");
    logoutAndLoginAs(owner);
    Notebook notebook =
        createNotebookWithNEntries(getRootFolderForUser(owner).getId(), "nb", 5, owner);
    shareNotebookWithGroupMember(owner, notebook, sharee);
    List<Long> allIds = entryIds(notebook);

    assertNavigationParity(JOURNAL, notebook, owner, allIds);
    assertNavigationParity(JOURNAL, notebook, group.getPi(), allIds);
    assertNavigationParity(JOURNAL, notebook, sharee, allIds);
  }

  @Test
  public void partialAccessNavigationParity() throws Exception {
    TestGroup group = createTestGroup(2);
    User owner = group.getUserByPrefix("u1");
    User reader = group.getUserByPrefix("u2");
    logoutAndLoginAs(owner);
    Long root = getRootFolderForUser(owner).getId();
    Notebook lastReadable = createNotebookWithNEntries(root, "lastReadable", 6, owner);
    Notebook trailingUnreadable = createNotebookWithNEntries(root, "trailing", 6, owner);
    List<Long> lastReadableShared = shareEntries(owner, reader, lastReadable, 1, 3, 5);
    List<Long> trailingUnreadableShared = shareEntries(owner, reader, trailingUnreadable, 1, 3);

    assertNavigationParity(JOURNAL, lastReadable, reader, lastReadableShared);
    assertNavigationParity(JOURNAL, trailingUnreadable, reader, trailingUnreadableShared);
  }

  @Test
  public void deletedEntriesAndTemporaryDocNavigationParity() throws Exception {
    User owner = createAndSaveUser(getRandomAlphabeticString("any"));
    initUser(owner);
    logoutAndLoginAs(owner);
    Notebook notebook =
        createNotebookWithNEntries(getRootFolderForUser(owner).getId(), "nb", 6, owner);
    List<Long> ids = entryIds(notebook);
    recordDeletionMgr.deleteRecord(notebook.getId(), ids.get(1), owner);
    recordDeletionMgr.deleteRecord(notebook.getId(), ids.get(4), owner);
    StructuredDocument autosaved = recordMgr.getRecordWithFields(ids.get(2), owner).asStrucDoc();
    recordMgr.saveTemporaryDocument(autosaved.getFields().get(0), owner, "<p>draft</p>");
    List<Long> remaining = entryIds(notebook);
    assertEquals(4, remaining.size());

    assertNavigationParity(JOURNAL, notebook, owner, remaining);
  }

  @Test
  public void publishedNotebookGuestNavigationParity() throws Exception {
    logoutAndLoginAsSysAdmin();
    setPublishing(HierarchicalPermission.ALLOWED);
    User owner = createTestGroup(1).getUserByPrefix("u1");
    logoutAndLoginAs(owner);
    Notebook notebook =
        createNotebookWithNEntries(getRootFolderForUser(owner).getId(), "nb", 4, owner);
    publishDocumentForUser(owner, notebook.getId(), true, false, "");
    try {
      logoutCurrentUser();
      PublicDocumentsUtilities.loginAnonymousUser();
      assertNavigationParity(
          PUBLIC_JOURNAL,
          notebook,
          userMgr.getUserByUsername(RecordGroupSharing.ANONYMOUS_USER),
          entryIds(notebook));
    } finally {
      logoutAndLoginAs(owner);
      for (RecordGroupSharing share : sharingMgr.getRecordSharingInfo(notebook.getId())) {
        unPublishDocumentForUser(owner, share.getId());
      }
    }
  }

  /**
   * Every position request (positions 0 to n, modifiers -1, 0 and 1) and every by-ID request of a
   * readable entry returns the readable entry at the requested readable index, with its index among
   * all entries as the position. Out-of-range requests on notebooks whose last entry is unreadable
   * fail on main and are covered by NotebookEntryNavigationTest instead.
   */
  private void assertNavigationParity(
      String urlPrefix, Notebook notebook, User viewer, List<Long> readableIds) throws Exception {
    if (!RecordGroupSharing.ANONYMOUS_USER.equals(viewer.getUsername())) {
      logoutAndLoginAs(viewer);
    }
    List<Long> allIds = entryIds(notebook);
    boolean lastEntryReadable = readableIds.contains(allIds.get(allIds.size() - 1));
    for (int position = 0; position <= allIds.size(); position++) {
      for (int modifier = -1; modifier <= 1; modifier++) {
        int target = position + modifier;
        boolean inRange = target >= 0 && target < readableIds.size();
        if (!inRange && !lastEntryReadable) {
          continue;
        }
        String context = viewer.getUsername() + " position " + position + "/" + modifier;
        JournalEntry entry =
            journalEntry(
                viewer,
                urlPrefix + "/ajax/retrieveEntry/{notebookId}/{position}/{modifier}",
                notebook.getId(),
                position,
                modifier);
        if (inRange) {
          assertEntry(entry, readableIds.get(target), allIds, context);
        } else {
          assertEquals("NO_RESULT", entry.getName(), context);
          assertEquals(modifier == -1 ? -1 : readableIds.size(), entry.getPosition(), context);
        }
      }
    }
    for (Long readableId : readableIds) {
      JournalEntry entry =
          journalEntry(
              viewer,
              urlPrefix + "/ajax/retrieveEntryById/{notebookId}/{entryId}",
              notebook.getId(),
              readableId);
      assertEntry(entry, readableId, allIds, viewer.getUsername() + " id " + readableId);
    }
    assertHistoryParity(urlPrefix, notebook, viewer, readableIds);
  }

  /**
   * Every history page (1 to the last) with refresh=true, then again with refresh=false in the same
   * session, lists the readable entries of that page in order, with the MoreItemsAvailable header.
   */
  private void assertHistoryParity(
      String urlPrefix, Notebook notebook, User viewer, List<Long> readableIds) throws Exception {
    MockHttpSession session = new MockHttpSession();
    int pages = Math.max(1, (readableIds.size() + 6) / 7);
    for (boolean refresh : List.of(true, false)) {
      for (int page = 1; page <= pages; page++) {
        String context = viewer.getUsername() + " history " + page + "/" + refresh;
        MvcResult result =
            mockMvc
                .perform(
                    get(
                            urlPrefix + "/ajax/retrieveHistory/{notebookId}/{page}/{refresh}",
                            notebook.getId(),
                            page,
                            refresh)
                        .session(session)
                        .principal(new MockPrincipal(viewer.getUsername())))
                .andExpect(status().isOk())
                .andReturn();
        List<Long> expectedIds =
            readableIds.subList((page - 1) * 7, Math.min(page * 7, readableIds.size()));
        JournalEntry[] entries = getFromJsonResponseBody(result, JournalEntry[].class);
        assertEquals(
            expectedIds, Arrays.stream(entries).map(JournalEntry::getId).toList(), context);
        assertEquals(
            expectedIds.stream().map(id -> recordMgr.get(id).getName()).toList(),
            Arrays.stream(entries).map(JournalEntry::getName).toList(),
            context);
        assertEquals(
            Boolean.toString(page * 7 < readableIds.size()),
            result.getResponse().getHeader("MoreItemsAvailable"),
            context);
      }
    }
  }

  private void assertEntry(JournalEntry entry, Long expectedId, List<Long> allIds, String context) {
    StructuredDocument expected = recordMgr.get(expectedId).asStrucDoc();
    assertEquals(expectedId, entry.getId(), context);
    assertEquals(allIds.indexOf(expectedId), entry.getPosition(), context);
    assertEquals(expected.getName(), entry.getName(), context);
    assertEquals(expected.getGlobalIdentifier(), entry.getGlobalId(), context);
    assertEquals(expected.getFormName(), entry.getFormName(), context);
    assertEquals(expected.isSigned(), entry.isSigned(), context);
  }

  private JournalEntry journalEntry(User viewer, String url, Object... vars) throws Exception {
    MvcResult result =
        mockMvc
            .perform(get(url, vars).principal(new MockPrincipal(viewer.getUsername())))
            .andExpect(status().isOk())
            .andReturn();
    return getFromJsonResponseBody(result, JournalEntry.class);
  }

  private List<Long> shareEntries(User owner, User sharee, Notebook notebook, int... indices) {
    List<Long> ids = entryIds(notebook);
    List<Long> shared = new ArrayList<>();
    for (int index : indices) {
      shareRecordWithUser(owner, recordMgr.get(ids.get(index)).asStrucDoc(), sharee);
      shared.add(ids.get(index));
    }
    return shared;
  }

  private List<Long> entryIds(Notebook notebook) {
    return recordMgr.getDescendantRecordIdsExcludeFolders(notebook.getId());
  }
}
