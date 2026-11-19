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
import com.researchspace.model.field.ChoiceFieldForm;
import com.researchspace.model.field.NumberFieldForm;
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
import com.researchspace.service.FolderManager;
import com.researchspace.service.RecordSigningManager;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.session.SessionAttributeUtils;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.testutils.TestFactory;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.subject.support.SubjectThreadState;
import org.apache.shiro.util.ThreadState;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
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
  @Mock private IPermissionUtils permissionUtilsMock;

  private MockServletContext sc;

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

    journalController.setServletContext(sc);
    setUpSearchResults();
  }

  @Override
  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
    journalController.setPermissionUtils(permissionUtils);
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

  @Test
  public void fieldsCarryEscapedDisplayRuleAttributes() {
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    String sourceKey = "6f1c2e0a-0000-4000-8000-000000000001";
    RSForm form = recordFactory.createNewForm();
    ChoiceFieldForm choice = new ChoiceFieldForm("Is it \"<GMO>\"?");
    choice.setChoiceOptions("fieldChoices=a&fieldChoices=b");
    choice.setDefaultChoiceOption("fieldChoices=b");
    choice.setFieldKey(sourceKey);
    choice.setColumnIndex(0);
    choice.setId(1L);
    form.addFieldForm(choice);
    StringFieldForm dependent = new StringFieldForm("Permit");
    String rule =
        "{\"sourceFieldKey\":\"" + sourceKey + "\",\"operator\":\"IS_ANY_OF\",\"values\":[\"b\"]}";
    dependent.setDisplayRule(rule);
    dependent.setDefaultStringValue("P-\"1\"");
    dependent.setColumnIndex(1);
    dependent.setId(2L);
    form.addFieldForm(dependent);
    TextFieldForm notes = new TextFieldForm("Notes");
    notes.setDefaultValue("<p>hunter2</p>");
    notes.setColumnIndex(2);
    notes.setId(3L);
    form.addFieldForm(notes);
    NumberFieldForm dose = new NumberFieldForm("Dose");
    dose.setColumnIndex(3);
    dose.setId(4L);
    form.addFieldForm(dose);
    StructuredDocument doc = recordFactory.createStructuredDocument("rules", user, form);
    doc.getFields().get(3).setFieldData("2.5");

    String html = journalController.prepareStructuredDocumentContent(doc);

    Elements fields = Jsoup.parseBodyFragment(html).select("body > div.journalField");
    assertEquals(4, fields.size());
    Element source = fields.get(0);
    assertEquals("CHOICE", source.attr("data-field-type"));
    assertEquals("OPTIONS", source.attr("data-field-source-kind"));
    assertEquals(sourceKey, source.attr("data-field-key"));
    assertEquals("Is it \"<GMO>\"?", source.attr("data-field-name"));
    assertEquals("fieldChoices=b", source.attr("data-field-value"));
    assertThat(source.select("h2.formTitles")).hasSize(1);
    Element target = fields.get(1);
    assertEquals("STRING", target.attr("data-field-type"));
    assertEquals("TEXT", target.attr("data-field-source-kind"));
    assertEquals("P-\"1\"", target.attr("data-field-value"));
    assertEquals(rule, target.attr("data-display-rule"));
    Element notesField = fields.get(2);
    assertEquals("NONE", notesField.attr("data-field-source-kind"));
    assertThat(notesField.hasAttr("data-field-value")).isFalse();
    assertEquals("NUMBER", fields.get(3).attr("data-field-source-kind"));
    assertEquals("2.5", fields.get(3).attr("data-field-value"));
    assertThat(html).contains("data-display-rule=\"{&quot;sourceFieldKey&quot;:");
  }

  @Test
  public void eachFieldsTextStaysInsideItsOwnWrapper() {
    User user = createAndSaveUserIfNotExists(getRandomAlphabeticString("any"));
    RSForm form = recordFactory.createNewForm();
    TextFieldForm notes = new TextFieldForm("Notes");
    // an unclosed div, a spoofed field wrapper, and more end tags than start tags
    notes.setDefaultValue(
        "<div>unclosed <div class=\"journalField\" data-field-type=\"RADIO\""
            + " data-field-key=\"spoof\" data-field-value=\"Yes\">spoof</div></div></div><p>tail");
    notes.setColumnIndex(0);
    notes.setId(1L);
    form.addFieldForm(notes);
    StringFieldForm after = new StringFieldForm("After");
    after.setColumnIndex(1);
    after.setId(2L);
    form.addFieldForm(after);
    StructuredDocument doc = recordFactory.createStructuredDocument("malformed", user, form);

    String html = journalController.prepareStructuredDocumentContent(doc);

    Elements wrappers = Jsoup.parseBodyFragment(html).select("body > div.journalField");
    assertEquals(2, wrappers.size());
    assertEquals("Notes", wrappers.get(0).attr("data-field-name"));
    assertEquals("After", wrappers.get(1).attr("data-field-name"));
    Elements spoofs = wrappers.get(0).select("div.journalField[data-field-key=spoof]");
    assertEquals(1, spoofs.size());
    assertThat(wrappers.get(0).text()).contains("tail");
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

    // override so we can test what happens when no records are returned
    public void makeEmpty(Boolean isEmpty) {
      this.isEmpty = isEmpty;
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
      List<Record> results = new ArrayList<>();
      if (!isEmpty) {
        for (long i = 1L; i < 20; i++) {
          if (i == 2L || i == 4L || i == 6L) {
            continue;
          }
          results.add(createRecordForStub(i));
        }
      }
      return results;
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
