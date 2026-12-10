package com.researchspace.webapp.controller;

import static com.researchspace.service.impl.DocumentTagManagerImpl.RSPACTAGS_FORSL__;

import com.axiope.search.SearchConstants;
import com.axiope.search.SearchManager;
import com.axiope.search.SearchQueryParseException;
import com.axiope.search.WorkspaceSearchInputValidator;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.dtos.WorkspaceListingConfig;
import com.researchspace.model.field.ChoiceField;
import com.researchspace.model.field.Field;
import com.researchspace.model.field.TextField;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.JournalEntry;
import com.researchspace.model.views.NotebookEntryLookup;
import com.researchspace.model.views.NotebookPositionLookup;
import com.researchspace.service.RecordSigningManager;
import com.researchspace.service.SystemPropertyPermissionManager;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * The following controller feeds information to the jquery journal plugin. It was used for browsing
 * workspace documents in the past, but now it's just for notebook view.
 */
@Controller
@RequestMapping({"/journal*", "/public/publicView/journal*"})
public class JournalController extends BaseController {

  private static final int NUM_HISTORY_ITEMS = 7;
  // held a List<Record> before the history kept only ids; removed on the next walk
  private static final String HISTORY_SESSION_KEY = "EcatJournalControllerHistory";
  private static final String HISTORY_IDS_SESSION_KEY = "EcatJournalControllerHistoryIds";
  private static final int THIS_DOC = 0;
  private static final int NEXT_DOC = 1;

  private SearchManager searchManager;
  private @Autowired SystemPropertyPermissionManager sysPropPermissionsMgr;

  @Value("${server.urls.prefix}")
  private String baseURL;

  @Autowired
  public void setSearchManager(SearchManager searchManager) {
    this.searchManager = searchManager;
  }

  private RecordSigningManager signingManager;

  @Autowired
  public void setSigningManager(RecordSigningManager signingManager) {
    this.signingManager = signingManager;
  }

  /** Load notebook entry by record id (and notebook id) */
  @GetMapping("/ajax/retrieveEntryById/{notebookId}/{recordId}")
  @ResponseBody
  public JournalEntry retrieveEntry(
      @PathVariable("notebookId") Long notebookId,
      @PathVariable("recordId") Long recordId,
      Principal principal) {

    User user = userManager.getUserByUsername(principal.getName());
    NotebookEntryLookup lookup = recordManager.findNotebookEntryById(user, notebookId, recordId);
    if (lookup.entry() == null) {
      return new JournalEntry("EMPTY", "");
    }
    // a missing or unreadable id gets the first readable entry, not an error or a hint
    return retrieveJournalEntry(lookup.entry(), user, lookup.notebookIndex());
  }

  /** Load notebook entry after opening the notebook or using previuos/next entry arrows */
  @GetMapping("/ajax/retrieveEntry/{notebookId}/{position}/{positionmodifier}")
  @ResponseBody
  public JournalEntry retrieveEntry(
      @PathVariable("notebookId") Long notebookId,
      @PathVariable("position") Integer position,
      @PathVariable("positionmodifier")
          Integer positionModifier, // used when clicking on arrow tags
      Principal principal) {

    User user = userManager.getUserByUsername(principal.getName());
    return retrieveEntryByPosition(notebookId, position, positionModifier, user);
  }

  private JournalEntry retrieveEntryByPosition(
      Long notebookId, int position, int positionModifier, User user) {

    // index of the requested entry among the entries the user can read
    int requestedEntryPosition = position + positionModifier;
    boolean countAllOnMiss = positionModifier == THIS_DOC || positionModifier == NEXT_DOC;
    NotebookPositionLookup lookup =
        recordManager.findNotebookEntryAtReadableIndex(
            user, notebookId, requestedEntryPosition, countAllOnMiss);
    if (lookup.entry() != null) {
      return retrieveJournalEntry(lookup.entry(), user, lookup.notebookIndex());
    }

    // this is returned if user is unauthorised but not sure why?
    // mk: this is used for new notebook too
    if (lookup.readableSeen() == 0) {
      return new JournalEntry("EMPTY", "");
    }

    // entry not found
    JournalEntry noResultEntry = new JournalEntry("NO_RESULT", "");
    noResultEntry.setPosition(countAllOnMiss ? lookup.readableSeen() : -1);
    return noResultEntry;
  }

  /* Creates a journal entry based on the type of record */
  private JournalEntry retrieveJournalEntry(BaseRecord currentRecord, User user, Integer position) {

    StructuredDocument doc =
        recordManager.getRecordWithFields(currentRecord.getId(), user).asStrucDoc();
    JournalEntry journalEntry = new JournalEntry(doc, prepareStructuredDocumentContent(doc));
    journalEntry.setBaseURL(baseURL);
    journalEntry.setPosition(position);
    if (doc.getDocTag() != null) {
      journalEntry.setTags(doc.getDocTag().replaceAll(RSPACTAGS_FORSL__, "/"));
    }
    if (doc.getTagMetaData() != null) {
      journalEntry.setTagMetaData(doc.getTagMetaData().replaceAll(RSPACTAGS_FORSL__, "/"));
    }
    journalEntry.setEditStatus(recordManager.requestRecordView(currentRecord.getId(), user));
    signingManager.updateSigningAttributes(journalEntry, doc.getId(), user);

    boolean canShare =
        user.equals(doc.getOwner()) && permissionUtils.isPermitted(doc, PermissionType.SHARE, user);
    journalEntry.setCanShare(canShare);

    boolean canSign = doc.isAllFieldsValid() && !doc.isSigned();
    journalEntry.setCanSign(canSign);

    return journalEntry;
  }

  // rspac-359 LoM support
  private static final String LIST_OF_MATERIALS_DIV =
      "<div class='invMaterialsListing' data-field-id='%d'></div>";

  private static final String EXTERNAL_WORKFLOWS_DIV =
      "<div class='ext-workflows-textfield' data-field-id='%d' data-document-id='%d'></div>";
  private static final String JUPYTER_NOTEBOOKS_DIV =
      "<button style=\"display:none; \" class=\"bootstrap-custom-flat btn btn-default\" "
          + " id=\"jupyter_notebooks_button_%d\" onclick=\"window.dispatchEvent(new"
          + " CustomEvent('jupyter_viewer_click',{detail:{id: %d}}))\">   Open Jupyter Notebook(s)"
          + " </button><span><div class='jupyter_notebooks_contents' style='display:none;"
          + " max-width:950px' data-field-id='%d'  data-document-id='%d'></div></span>  ";

  /* Creates html string containing all the named fields and contents. Escapes content of non-text fields. */
  protected String prepareStructuredDocumentContent(StructuredDocument doc) {
    StringBuffer buffer = new StringBuffer();
    List<Field> allFields = doc.getFields();
    Boolean inventoryEnabled = null;
    Boolean galaxyEnabled = null;
    for (Field field : allFields) {
      if (!doc.isBasicDocument()) {
        buffer.append("<h2 class='formTitles'>" + field.getName() + "</h2>");
      }
      if (field instanceof TextField) {
        // just calculate this once if needed if there are multiple text fields
        if (inventoryEnabled == null) {
          inventoryEnabled =
              sysPropPermissionsMgr.isPropertyAllowed((User) null, "inventory.available");
        }
        if (inventoryEnabled) {
          buffer.append(String.format(LIST_OF_MATERIALS_DIV, field.getId()));
        }
        if (galaxyEnabled == null) {
          galaxyEnabled = sysPropPermissionsMgr.isPropertyAllowed((User) null, "galaxy.available");
        }
        if (galaxyEnabled) {
          buffer.append(String.format(EXTERNAL_WORKFLOWS_DIV, field.getId(), doc.getId()));
        }
        buffer.append(
            String.format(
                JUPYTER_NOTEBOOKS_DIV, field.getId(), field.getId(), field.getId(), doc.getId()));
      }
      Field latestField = field;
      if (field.getTempField() != null) {
        // RSTEST-284: show autosaved content, if present
        latestField = field.getTempField();
      }

      String fieldContent;
      if (latestField instanceof ChoiceField) {
        fieldContent = ((ChoiceField) latestField).getChoiceOptionSelectedAsString();
      } else {
        fieldContent = latestField.getFieldData();
      }
      if (!(latestField instanceof TextField)) {
        fieldContent = StringEscapeUtils.escapeHtml4(fieldContent);
      }

      buffer.append(fieldContent);
      buffer.append("<br/><br/>");
    }
    return buffer.toString();
  }

  @GetMapping("/ajax/retrieveHistory/{recordid}/{position}/{refresh}")
  @ResponseBody
  public ResponseEntity<List<JournalEntry>> retrieveHistory(
      @PathVariable("recordid") Long notebookId,
      @PathVariable("position") Integer position,
      @PathVariable("refresh") Boolean refresh,
      HttpSession session,
      Principal principal) {

    User u = userManager.getUserByUsername(principal.getName());

    JournalHistory history = refresh ? null : storedHistory(session, u, notebookId);
    List<Record> walked = null;
    if (history == null) {
      walked = recordManager.getLoadableNotebookEntries(u, notebookId);
      history =
          new JournalHistory(
              u.getId(), notebookId, walked.stream().mapToLong(Record::getId).toArray());
      session.setAttribute(HISTORY_IDS_SESSION_KEY, history);
      // drops the entity list kept by earlier versions
      session.removeAttribute(HISTORY_SESSION_KEY);
    }

    // position is 'page' of history, 1-based. e.g., 15 entries; page is 1,2,or 3
    long size = history.readableIds().length;
    long end = (long) position * NUM_HISTORY_ITEMS;
    long start = end - NUM_HISTORY_ITEMS;
    boolean moreItemsAvailable = end < size;

    List<JournalEntry> results = new ArrayList<>();
    if (position >= 1 && start < size) {
      int from = (int) start;
      int to = (int) Math.min(end, size);
      List<Record> page;
      if (walked != null) {
        page = walked.subList(from, to);
      } else {
        List<Long> pageIds = Arrays.stream(history.readableIds(), from, to).boxed().toList();
        page = recordManager.getLoadableNotebookEntriesByIds(u, notebookId, pageIds);
      }
      for (Record record : page) {
        results.add(new JournalEntry(record, ""));
      }
    }

    HttpHeaders responseHeaders = new HttpHeaders();
    responseHeaders.set("MoreItemsAvailable", Boolean.toString(moreItemsAvailable));
    return new ResponseEntity<>(results, responseHeaders, HttpStatus.OK);
  }

  /** The stored history when it was built for this user and notebook, else {@code null}. */
  private static JournalHistory storedHistory(HttpSession session, User user, Long notebookId) {
    if (session.getAttribute(HISTORY_IDS_SESSION_KEY) instanceof JournalHistory stored
        && stored.userId() == user.getId()
        && stored.notebookId() == notebookId) {
      return stored;
    }
    return null;
  }

  /**
   * Readable notebook entry ids from the last full walk, kept in the session instead of entities.
   */
  private record JournalHistory(long userId, long notebookId, long[] readableIds)
      implements Serializable {
    @Serial private static final long serialVersionUID = 1L;
  }

  // search checks permissions
  @GetMapping("/ajax/quicksearch/{recordid}/{pagenum}/{term}")
  @ResponseBody
  public ResponseEntity<List<JournalEntry>> searchText(
      @PathVariable String term,
      @PathVariable("recordid") Long recordId,
      @PathVariable("pagenum") Integer pageNum,
      Principal subject) {

    String options[] = {SearchConstants.ALL_SEARCH_OPTION};
    String[] terms = {term};
    PaginationCriteria<BaseRecord> pgCrit =
        PaginationCriteria.createDefaultForClass(BaseRecord.class);
    pgCrit.setPageNumber((long) pageNum);
    pgCrit.setResultsPerPage(NUM_HISTORY_ITEMS);
    WorkspaceListingConfig config =
        new WorkspaceListingConfig(pgCrit, options, terms, recordId, false);

    // Set notebookFilter = true to filter the results by notebook in
    // FullTextSearcher.java, by default is false.
    config.setNotebookFilter(true);

    BindingResult br = new BeanPropertyBindingResult(config, "config");
    User user = userManager.getAuthenticatedUserInSession();
    new WorkspaceSearchInputValidator(
            user,
            properties.getUserMinSearchTermLength(),
            properties.getSysadminMinSearchTermLength())
        .validate(config, br);
    if (br.hasErrors()) {
      return null;
    }

    List<JournalEntry> results = new ArrayList<JournalEntry>();
    boolean hasMoreResults = false;

    try {
      // The method "searchManager.searchRecords()" filters the results by
      // permission, so we retrieve only records which
      // the user can see and they are included in the recordId (Notebook)
      // in this case.
      if (user.isAnonymousGuestAccount()) {
        Notebook nb = folderManager.getNotebook(recordId);
        if (!permissionUtils.isPermitted(nb, PermissionType.READ, user)) {
          throw new AuthorizationException(getResourceNotFoundMessage("Notebook", recordId));
        }
        user = nb.getOwner();
      }
      ISearchResults<BaseRecord> recordsx = searchManager.searchWorkspaceRecords(config, user);
      if (recordsx.getResults().isEmpty()) {
        return null;
      }

      // Create a series of journal entries and find and set correct
      // position from lineage list
      List<Long> currentRecords = recordManager.getDescendantRecordIdsExcludeFolders(recordId);

      for (BaseRecord record : recordsx.getResults()) {
        JournalEntry entry = new JournalEntry(record, "");
        entry.setPosition(currentRecords.indexOf(record.getId()));
        results.add(entry);
      }

      // If we are not at the end of the results, inform the caller via a header
      hasMoreResults = ((pageNum + 1) * NUM_HISTORY_ITEMS) < recordsx.getTotalHits();

    } catch (IOException | SearchQueryParseException e) {
      // user can freely swipe in the journal which cause the above
      // search manager logic to through exceptions
      // to prevent this spamming the log we catch the exception and don't
      // log it. Instead just a warning
      log.warn("No results were found, search manager threw an exception: " + e.getMessage());
      return null;
    }

    HttpHeaders responseHeaders = new HttpHeaders();
    responseHeaders.set("MoreItemsAvailable", Boolean.toString(hasMoreResults));
    return new ResponseEntity<List<JournalEntry>>(results, responseHeaders, HttpStatus.OK);
  }

  void setSysPropPermissionsMgr(SystemPropertyPermissionManager sysPropPermissionsMgr) {
    this.sysPropPermissionsMgr = sysPropPermissionsMgr;
  }
}
