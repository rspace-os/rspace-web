package com.researchspace.webapp.controller;

import static com.researchspace.session.UserSessionTracker.USERS_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.axiope.search.SearchManager;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.model.User;
import com.researchspace.model.dtos.WorkspaceListingConfig;
import com.researchspace.model.field.StringFieldForm;
import com.researchspace.model.field.TextField;
import com.researchspace.model.field.TextFieldForm;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.JournalEntry;
import com.researchspace.model.views.NotebookEntryLookup;
import com.researchspace.model.views.NotebookPositionLookup;
import com.researchspace.service.FolderManager;
import com.researchspace.service.RecordSigningManager;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.session.SessionAttributeUtils;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.subject.support.SubjectThreadState;
import org.apache.shiro.util.ThreadState;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

@ExtendWith(MockitoExtension.class)
public class JournalControllerTest extends SpringTransactionalTest {

  private static final String EXPECTED_FIELD_HEADER_HTML = "<h2 class='formTitles'>";
  private static ThreadState subjectThreadState;

  private static final String TEXT_FIELD_TEST_DATA = "I AM A TEXT FIELD BELONGING TO ";
  private static final String TEXT_FIELD_NAME = "TEXT ";
  private static final String TEST_DATA_RECORD_NAME = "RECORD NAME ";
  private @Autowired JournalController journalController;
  private @Autowired IPermissionUtils permissionUtils;
  private @Autowired SearchManager searchManager;
  private @Autowired RecordSigningManager realSigningManager;
  private @Autowired SystemPropertyPermissionManager sysPropPermissionsMgr;
  @Mock private IPermissionUtils permissionUtilsMock;

  private MockServletContext sc;
  private ServletContext originalServletContext;

  private JournalRecordManagerStub recordManagerStub;
  private JournalSearchManagerStub searchManagerStub;
  @Mock private RecordSigningManager signingManager;
  @Mock private FolderManager folderManager;
  @Mock private SearchManager searchMgr;
  @Mock private SystemPropertyPermissionManager systemPropertyPermissionManager;
  @Mock private Session shiroSessionMock;
  private HttpSession session;
  @Mock private Subject subject;
  @Mock private User userMock;

  private Principal mockPrincipal =
      new Principal() {
        @Override
        public String getName() {
          return "user1a";
        }
      };
  private ISearchResults<BaseRecord> searchResults;
  private ISearchResults<BaseRecord> noSearchResults;
  @Mock private Notebook notebookMock;

  @BeforeEach
  public void setUp() throws IOException {
    subjectThreadState = new SubjectThreadState(subject);
    subjectThreadState.bind();
    recordManagerStub = new JournalRecordManagerStub();
    searchManagerStub = new JournalSearchManagerStub();
    journalController.setRecordManager(recordManagerStub);
    journalController.setSearchManager(searchMgr);
    journalController.setSigningManager(signingManager);
    journalController.setFolderManager(folderManager);
    journalController.setSysPropPermissionsMgr(systemPropertyPermissionManager);
    session = new MockHttpSession();

    sc = new MockServletContext();
    sc.setAttribute(USERS_KEY, anySessionTracker());

    originalServletContext = journalController.getServletContext();
    journalController.setServletContext(sc);
    setUpSearchResults();
  }

  @Override
  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
    // the controller is a shared singleton: put back the beans replaced in setUp
    journalController.setPermissionUtils(permissionUtils);
    journalController.setRecordManager(recordMgr);
    journalController.setSearchManager(searchManager);
    journalController.setSigningManager(realSigningManager);
    journalController.setFolderManager(folderMgr);
    journalController.setSysPropPermissionsMgr(sysPropPermissionsMgr);
    journalController.setServletContext(originalServletContext);
    RSpaceTestUtils.logout();
    subjectThreadState.clear();
  }

  private void stubSessionUserLookup(String userName) {
    when(subject.getSession(false)).thenReturn(shiroSessionMock);
    when(shiroSessionMock.getAttribute(eq(SessionAttributeUtils.USER))).thenReturn(userMock);
    when(userMock.getUsername()).thenReturn(userName);
  }

  private void stubAuthenticatedUser(boolean anonymous) {
    when(subject.getSession()).thenReturn(shiroSessionMock);
    when(shiroSessionMock.getAttribute(eq(SessionAttributeUtils.USER))).thenReturn(userMock);
    when(userMock.isAnonymousGuestAccount()).thenReturn(anonymous);
  }

  private void setUpSearchResults() throws IOException {
    ArrayList<BaseRecord> found = new ArrayList<BaseRecord>();
    for (int i = 0; i < 20; i++) {
      found.add(createRecordForStub((long) i));
    }
    searchResults = new SearchResultsImpl<BaseRecord>(found, 7, 3L);
    noSearchResults = new SearchResultsImpl<BaseRecord>(new ArrayList<BaseRecord>(), 7, 3L);
  }

  private void stubSearchResults() throws IOException {
    when(searchMgr.searchWorkspaceRecords(any(WorkspaceListingConfig.class), eq(userMock)))
        .thenReturn(searchResults);
  }

  @Test
  public void retrieveEntryTest() throws Exception {
    stubSessionUserLookup("user1a");

    // 0L represents root record and is not used in the stubs
    final Long targetParent = 0L;
    // test retrieval of first record call used when editing a record or
    // when you first open the editor
    JournalEntry entry = journalController.retrieveEntry(targetParent, 0, 0, mockPrincipal);

    assertNotNull(entry);
    assertEquals(new Long(1), entry.getId());
    assertEquals(new Integer(0), entry.getPosition());
    assertEquals(TEST_DATA_RECORD_NAME + 1L, entry.getName());
    assertThat(entry.getHtml()).contains(TEXT_FIELD_NAME + 1L);

    // test retrieval of next record should skip 2L
    JournalEntry nextEntry = journalController.retrieveEntry(targetParent, 0, 1, mockPrincipal);
    assertNotNull(nextEntry);
    assertEquals(new Long(3), nextEntry.getId());
    assertEquals(new Integer(2), nextEntry.getPosition());
    assertEquals(TEST_DATA_RECORD_NAME + 3L, nextEntry.getName());
    assertThat(nextEntry.getHtml()).contains(TEXT_FIELD_NAME + 3L);

    // test retrieval of previous record should skip 2L
    JournalEntry previousEntry =
        journalController.retrieveEntry(targetParent, 1, -1, mockPrincipal);
    assertNotNull(previousEntry);
    assertEquals(new Long(1), previousEntry.getId());
    assertEquals(new Integer(0), previousEntry.getPosition());
    assertEquals(TEST_DATA_RECORD_NAME + 1L, previousEntry.getName());
    assertThat(previousEntry.getHtml()).contains(TEXT_FIELD_NAME + 1L);

    // test nothing to the left of position
    JournalEntry nothingLeftEntry =
        journalController.retrieveEntry(targetParent, 0, -1, mockPrincipal);
    assertNotNull(nothingLeftEntry);
    assertNull(nothingLeftEntry.getId());
    assertEquals("NO_RESULT", nothingLeftEntry.getName()); // name should be
    // NO RESULT

    // test nothing to the right of position
    JournalEntry nothingRightEntry =
        journalController.retrieveEntry(targetParent, 20, 1, mockPrincipal);
    assertNotNull(nothingRightEntry);
    assertNull(nothingRightEntry.getId());
    assertEquals("NO_RESULT", nothingRightEntry.getName()); // name should
    // be NO RESULT

    // test when no records exist
    recordManagerStub.makeEmpty(true);
    JournalEntry emptyEntry = journalController.retrieveEntry(targetParent, 0, 0, mockPrincipal);
    assertNotNull(emptyEntry);
    assertNull(emptyEntry.getId());
    assertNull(emptyEntry.getPosition());
    assertThat(emptyEntry.getHtml()).isEmpty();
    assertEquals("EMPTY", emptyEntry.getName()); // name should be EMPTY

    recordManagerStub.makeEmpty(false);
  }

  @Test
  public void retrieveEntryByIdTest() {
    stubSessionUserLookup("user1a");
    final Long targetParent = 0L;

    JournalEntry entry = journalController.retrieveEntry(targetParent, 5L, mockPrincipal);
    assertEquals(5L, entry.getId());
    assertEquals(4, entry.getPosition());

    // ids that are unreadable (2) or not in the notebook (50) get the first readable entry
    for (Long missingId : List.of(2L, 50L)) {
      JournalEntry firstReadable =
          journalController.retrieveEntry(targetParent, missingId, mockPrincipal);
      assertEquals(1L, firstReadable.getId());
      assertEquals(0, firstReadable.getPosition());
    }

    recordManagerStub.makeEmpty(true);
    assertEquals(
        "EMPTY", journalController.retrieveEntry(targetParent, 5L, mockPrincipal).getName());
  }

  @Test
  public void onlyTextFieldsContainLoMDivd() {
    assertLoMIncluded(true, 1);
  }

  @Test
  public void listOfMaterialsDivOmittedIfInventoryUnavailable() {
    assertLoMIncluded(false, 0);
  }

  void assertLoMIncluded(final boolean include, final int expectedLoMCount) {
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    RSForm form = createTestForm();
    StructuredDocument doc =
        recordFactory.createStructuredDocument("testDocWithHtmlContent", user, form);
    Mockito.when(
            systemPropertyPermissionManager.isPropertyAllowed((User) null, "inventory.available"))
        .thenReturn(include);
    String combinedEntryContent = journalController.prepareStructuredDocumentContent(doc);
    Document d = Jsoup.parse(combinedEntryContent);
    Elements divs = d.select("div.invMaterialsListing");
    assertThat(divs).hasSize(expectedLoMCount);
  }

  @Test
  public void testEscapingOfFieldsContent() {
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    RSForm form = createTestForm();
    StructuredDocument doc =
        recordFactory.createStructuredDocument("testDocWithHtmlContent", user, form);
    String combinedEntryContent = journalController.prepareStructuredDocumentContent(doc);

    // non-text field content should be escaped
    assertThat(combinedEntryContent).contains("<p>default text</p><br/><br/>");
    assertThat(combinedEntryContent).contains("&lt;p&gt;default string&lt;/p&gt;<br/>");
  }

  private RSForm createTestForm() {
    RSForm form = recordFactory.createNewForm();
    TextFieldForm textField = new TextFieldForm("Text");
    textField.setDefaultValue("<p>default text</p>");
    textField.setColumnIndex(0);
    textField.setId(1L);
    form.addFieldForm(textField);

    StringFieldForm stringField = new StringFieldForm("String");
    stringField.setDefaultStringValue("<p>default string</p>");
    stringField.setColumnIndex(1);
    stringField.setId(2L);
    form.addFieldForm(stringField);
    return form;
  }

  @Test
  public void retrieveHistoryTest() {
    stubSessionUserLookup("user1a");
    // 0l represents root record and is not used in the stubs
    final Long targetParent = 0l;

    // test retrieval of page -1 should be 0 enteries
    List<JournalEntry> pageMinus1enteries =
        journalController.retrieveHistory(targetParent, -1, true, session, mockPrincipal).getBody();
    assertNotNull(pageMinus1enteries);
    assertThat(pageMinus1enteries).isEmpty();

    // test retrieval of page 1 should be 7 enteries
    List<JournalEntry> page1enteries =
        journalController.retrieveHistory(targetParent, 1, true, session, mockPrincipal).getBody();
    assertNotNull(page1enteries);
    assertThat(page1enteries).hasSize(7);

    // test retrieval of page 2 should be 7 enteries
    List<JournalEntry> page2enteries =
        journalController.retrieveHistory(targetParent, 2, true, session, mockPrincipal).getBody();
    assertNotNull(page2enteries);
    assertThat(page2enteries).hasSize(7);

    // test retrieval of page 3 should be 2 enteries
    List<JournalEntry> page3enteries =
        journalController.retrieveHistory(targetParent, 3, true, session, mockPrincipal).getBody();
    assertNotNull(page3enteries);
    assertThat(page3enteries).hasSize(2);

    // test retrieval of page 4 should be 0 enteries
    List<JournalEntry> page4enteries =
        journalController.retrieveHistory(targetParent, 4, true, session, mockPrincipal).getBody();
    assertNotNull(page4enteries);
    assertThat(page4enteries).isEmpty();

    // page 4 of the 16 stored ids starts past the end: no entry is loaded
    ResponseEntity<List<JournalEntry>> cachedPage4 =
        journalController.retrieveHistory(targetParent, 4, false, session, mockPrincipal);
    assertThat(cachedPage4.getBody()).isEmpty();
    assertEquals("false", cachedPage4.getHeaders().getFirst("MoreItemsAvailable"));
    assertEquals(0, recordManagerStub.pageLoads);

    ResponseEntity<List<JournalEntry>> cachedPage3 =
        journalController.retrieveHistory(targetParent, 3, false, session, mockPrincipal);
    assertThat(cachedPage3.getBody()).hasSize(2);
    assertEquals("false", cachedPage3.getHeaders().getFirst("MoreItemsAvailable"));
    assertEquals(1, recordManagerStub.pageLoads);
  }

  @Test
  public void searchTextTest() throws IOException {
    stubAuthenticatedUser(false);
    stubSearchResults();
    final Long targetParent = 0l;

    // test search should return 20 records
    List<JournalEntry> searchEntries =
        journalController.searchText("abc", targetParent, 0, mockPrincipal).getBody();
    assertNotNull(searchEntries);
    assertThat(searchEntries).hasSize(20);

    JournalEntry anEntry = searchEntries.get(0);
    assertThat(anEntry.getName()).contains(TEST_DATA_RECORD_NAME);
    assertNotNull(anEntry.getPosition()); // plugin sets and relies heavily
    // on position needs to
    // always be returned

    // test no results
    when(searchMgr.searchWorkspaceRecords(any(WorkspaceListingConfig.class), eq(userMock)))
        .thenReturn(noSearchResults);
    assertNull(journalController.searchText("abc", targetParent, 0, mockPrincipal));
  }

  @Test
  public void shouldSearchWhenAnonymousUserLoggedInSearchingAsTheDocumentOwner()
      throws IOException {
    final Long targetParent = 0l;
    when(folderManager.getNotebook(eq(targetParent))).thenReturn(notebookMock);
    when(notebookMock.getOwner()).thenReturn(userMock);
    journalController.setPermissionUtils(permissionUtilsMock);
    when(permissionUtilsMock.isPermitted(notebookMock, PermissionType.READ, userMock))
        .thenReturn(true);
    stubAuthenticatedUser(true);
    stubSearchResults();
    // test search should return 20 records
    List<JournalEntry> searchEntries =
        journalController.searchText("abc", targetParent, 0, mockPrincipal).getBody();
    assertNotNull(searchEntries);
    assertThat(searchEntries).hasSize(20);
  }

  @Test
  public void shouldThrowExceptionWhenSearchAsAnonymousUserForUnpublishedDocument()
      throws IOException {
    final Long targetParent = 0l;
    when(folderManager.getNotebook(eq(targetParent))).thenReturn(notebookMock);
    journalController.setPermissionUtils(permissionUtilsMock);
    when(permissionUtilsMock.isPermitted(notebookMock, PermissionType.READ, userMock))
        .thenReturn(false);
    stubAuthenticatedUser(true);
    Exception exception =
        assertThrows(
            AuthorizationException.class,
            () -> journalController.searchText("abc", targetParent, 0, mockPrincipal));
    assertEquals(
        journalController.getResourceNotFoundMessage("Notebook", targetParent),
        exception.getMessage());
  }

  /** I've extended the stub because I need getRecord to not return certain records */
  private class JournalRecordManagerStub extends RecordManagerStub {

    private Boolean isEmpty = false;
    private int pageLoads;

    // override so we can test what happens when no records are returned
    public void makeEmpty(Boolean isEmpty) {
      this.isEmpty = isEmpty;
    }

    @Override
    public List<Record> getLoadableNotebookEntriesByIds(
        User user, Long notebookId, List<Long> ids) {
      pageLoads++;
      return getLoadableNotebookEntries(user, ids);
    }

    @Override
    public Record get(long id) {
      if (2L == id || 4L == id || 6L == id) {
        return null;
      }
      return createRecordForStub(id);
    }

    public List<Long> getDescendantRecordIdsExcludeFolders(Long parentId) {
      ArrayList<Long> results = new ArrayList<Long>();
      if (!isEmpty) {
        for (int i = 1; i < 20; i++) {
          results.add((long) i);
        }
      }
      return results;
    }

    public List<Record> getLoadableNotebookEntries(User user, Long notebookId) {
      return getLoadableNotebookEntries(user, getDescendantRecordIdsExcludeFolders(notebookId));
    }

    @Override
    public List<Record> getLoadableNotebookEntries(User user, List<Long> notebookEntryIds) {
      return notebookEntryIds.stream().map(this::get).filter(Objects::nonNull).toList();
    }

    @Override
    public NotebookEntryLookup findNotebookEntryById(User user, Long notebookId, Long recordId) {
      List<Long> ids = getDescendantRecordIdsExcludeFolders(notebookId);
      int index = ids.indexOf(recordId);
      if (index >= 0 && get(recordId) != null) {
        return new NotebookEntryLookup(get(recordId), index);
      }
      for (int i = 0; i < ids.size(); i++) {
        Record candidate = get(ids.get(i));
        if (candidate != null) {
          return new NotebookEntryLookup(candidate, i);
        }
      }
      return NotebookEntryLookup.NONE;
    }

    @Override
    public NotebookPositionLookup findNotebookEntryAtReadableIndex(
        User user, Long notebookId, int readableIndex, boolean countAllOnMiss) {
      List<Long> ids = getDescendantRecordIdsExcludeFolders(notebookId);
      int readableSeen = 0;
      for (int i = 0; i < ids.size(); i++) {
        Record candidate = get(ids.get(i));
        if (candidate == null) {
          continue;
        }
        if (readableSeen == readableIndex) {
          return new NotebookPositionLookup(candidate, i, readableSeen + 1);
        }
        readableSeen++;
        if (readableIndex < 0 && !countAllOnMiss) {
          break;
        }
      }
      return new NotebookPositionLookup(null, -1, readableSeen);
    }
  }

  private class JournalSearchManagerStub {

    private Boolean isEmpty = false;

    // override so we can test what happens when no records are returned
    public void makeEmpty(Boolean isEmpty) {
      this.isEmpty = isEmpty;
    }

    public ISearchResults<BaseRecord> searchRecords(WorkspaceListingConfig cfg, User u) {
      ArrayList<BaseRecord> results = new ArrayList<BaseRecord>();
      if (!isEmpty) {
        for (int i = 0; i < 20; i++) {
          results.add(createRecordForStub((long) i));
        }
      }
      return new SearchResultsImpl<BaseRecord>(results, 7, cfg.getParentFolderId());
    }
  }

  private StructuredDocument createRecordForStub(Long id) {
    StructuredDocument sd = new StructuredDocument(TestFactory.createAnyForm());
    sd.setId(id);
    sd.setName(TEST_DATA_RECORD_NAME + id);
    // add some fake fields using id as unique identifier
    TextField tf = new TextField(new TextFieldForm());
    tf.setName(TEXT_FIELD_NAME + id);
    tf.setFieldData(TEXT_FIELD_TEST_DATA + id);
    sd.addField(tf);
    return sd;
  }
}
