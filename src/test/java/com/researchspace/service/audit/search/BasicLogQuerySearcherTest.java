package com.researchspace.service.audit.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.researchspace.core.util.BasicPaginationCriteria;
import com.researchspace.core.util.DateRange;
import com.researchspace.core.util.IPagination;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.JacksonUtil;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditDomain;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.joda.time.DateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class BasicLogQuerySearcherTest {

  BasicLogQuerySearcher searcher;
  static final SimpleDateFormat dateFormat =
      new SimpleDateFormat(BasicLogQuerySearcher.DATE_FORMAT);
  static final SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
  static final long BASE = new DateTime(2020, 3, 1, 10, 0).getMillis();
  static final String BAD_TIMESTAMP = "01 Foo 2020 10:00:00,000";
  IPagination<AuditTrailSearchResult> pgCrit =
      BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class);
  @TempDir File folder;
  int nextLine;

  @BeforeEach
  public void setUp() {
    searcher = new BasicLogQuerySearcher(new LogFileTracker());
    pgCrit = BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class);
  }

  @AfterEach
  public void tearDown() {}

  @Test
  void testFullSearchResultOrdering() throws ParseException {
    searcher.setLogFolder(new File("src/test/resources/TestResources/auditLogSearch"));
    searcher.setLogFilePrefix("RSLogs");
    AuditTrailSearchElement cfg = new AuditTrailSearchElement();
    pgCrit.setGetAllResults();

    // name ascending
    pgCrit.setOrderBy("username");
    pgCrit.setSortOrder(SortOrder.ASC);
    ISearchResults<AuditTrailSearchResult> results3 = searcher.search(pgCrit, cfg);
    Assertions.assertEquals("user1a", results3.getFirstResult().getEvent().getSubject());
    Assertions.assertEquals("user2b", results3.getLastResult().getEvent().getSubject());
    // name descending
    pgCrit.setSortOrder(SortOrder.DESC);
    ISearchResults<AuditTrailSearchResult> results = searcher.search(pgCrit, cfg);
    Assertions.assertEquals("user2b", results.getFirstResult().getEvent().getSubject());
    Assertions.assertEquals("user1a", results.getLastResult().getEvent().getSubject());

    // action ascending
    pgCrit.setOrderBy("action");
    pgCrit.setSortOrder(SortOrder.ASC);
    ISearchResults<AuditTrailSearchResult> results4 = searcher.search(pgCrit, cfg);
    Assertions.assertEquals(AuditAction.CREATE, results4.getFirstResult().getEvent().getAction());
    Assertions.assertEquals(AuditAction.WRITE, results4.getLastResult().getEvent().getAction());

    // action ascending
    pgCrit.setSortOrder(SortOrder.DESC);
    ISearchResults<AuditTrailSearchResult> results5 = searcher.search(pgCrit, cfg);
    Assertions.assertEquals(AuditAction.WRITE, results5.getFirstResult().getEvent().getAction());
    Assertions.assertEquals(AuditAction.CREATE, results5.getLastResult().getEvent().getAction());

    // date ascending
    pgCrit.setOrderBy("date");
    pgCrit.setSortOrder(SortOrder.ASC);
    ISearchResults<AuditTrailSearchResult> results6 = searcher.search(pgCrit, cfg);
    assertThat(results6.getFirstResult().getEvent().getTimestamp())
        .hasToString(inputFormat.parse("2014-05-16 12:49:53").toString());
    assertThat(results6.getLastResult().getEvent().getTimestamp())
        .hasToString(inputFormat.parse("2014-05-19 16:06:27").toString());

    // date ascending
    pgCrit.setSortOrder(SortOrder.DESC);
    ISearchResults<AuditTrailSearchResult> results7 = searcher.search(pgCrit, cfg);
    assertThat(results7.getFirstResult().getEvent().getTimestamp())
        .hasToString(inputFormat.parse("2014-05-19 16:06:27").toString());
    assertThat(results7.getLastResult().getEvent().getTimestamp())
        .hasToString(inputFormat.parse("2014-05-16 12:49:53").toString());

    // check null is handled gracefully
    pgCrit.setOrderBy(null);
    searcher.search(pgCrit, cfg);
  }

  @Test
  void testArguments1() {
    AuditTrailSearchElement cfg = new AuditTrailSearchElement();
    assertThrows(IllegalArgumentException.class, () -> searcher.search(null, cfg));
  }

  @Test
  void testArguments2() {
    assertThrows(IllegalArgumentException.class, () -> searcher.search(pgCrit, null));
  }

  @Test
  void bothOperatorAndOperatedAsCanSeeAuditLog() {
    searcher.setLogFolder(new File("src/test/resources/TestResources/auditLogSearch"));
    searcher.setLogFilePrefix("RSLogs");
    AuditTrailSearchElement cfg = new AuditTrailSearchElement();
    cfg.addUsernameTerm("sysadmin1");
    // chronological, matching the order in the log file
    pgCrit.setOrderBy("date");
    pgCrit.setSortOrder(SortOrder.ASC);

    ISearchResults<AuditTrailSearchResult> sysAdminresults = searcher.search(pgCrit, cfg);
    assertThat(sysAdminresults.getResults()).hasSize(2);

    cfg.clear();
    cfg.addUsernameTerm("user1b");
    cfg.setDomains(EnumSet.of(AuditDomain.GROUP));
    ISearchResults<AuditTrailSearchResult> user1bResults2 = searcher.search(pgCrit, cfg);
    assertThat(user1bResults2.getResults()).hasSize(1);
    Assertions.assertEquals(
        user1bResults2.getResults().get(0), sysAdminresults.getResults().get(1));
  }

  @Test
  void testFullSearch() {

    searcher.setLogFolder(new File("src/test/resources/TestResources/auditLogSearch"));
    searcher.setLogFilePrefix("RSLogs");
    AuditTrailSearchElement cfg = new AuditTrailSearchElement();
    cfg.addUsernameTerm("user1a");
    DateTime from = new DateTime(2014, 1, 1, 1, 1);
    DateTime to = new DateTime(2016, 1, 1, 1, 1);
    cfg.setDateRange(new DateRange(from.toDate(), to.toDate()));
    ISearchResults<AuditTrailSearchResult> results =
        searcher.search(
            BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class), cfg);
    assertThat(results.getResults()).hasSize(3);
    Assertions.assertEquals(3, results.getTotalHits().intValue());

    // date range is outside log range
    DateTime from2 = new DateTime(2015, 1, 1, 1, 1);
    cfg.setDateRange(new DateRange(from2.toDate(), to.toDate()));
    ISearchResults<AuditTrailSearchResult> results2 =
        searcher.search(
            BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class), cfg);
    assertThat(results2.getResults()).isEmpty();
    Assertions.assertEquals(0, results2.getTotalHits().intValue());
    final int TOTAL_HITS = 28;
    // now check that date range is inclusive
    cfg.clear();
    DateTime from3 = new DateTime(2014, 5, 16, 0, 0, 0);
    DateTime to3 = new DateTime(2019, 6, 18, 23, 0, 0);
    cfg.setDateRange(new DateRange(from3.toDate(), to3.toDate()));
    ISearchResults<AuditTrailSearchResult> results8 =
        searcher.search(
            BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class), cfg);
    Assertions.assertEquals(TOTAL_HITS, results8.getTotalHits().intValue());

    cfg.clear();
    cfg.setActions(EnumSet.of(AuditAction.DUPLICATE));
    cfg.addUsernameTerm("user2b");
    ISearchResults<AuditTrailSearchResult> results3 = searcher.search(pgCrit, cfg);
    Assertions.assertEquals(13, results3.getTotalHits().intValue());

    // now we just use defaults, we should get ALL results in the file
    // for all users
    cfg.clear();

    ISearchResults<AuditTrailSearchResult> results4 = searcher.search(pgCrit, cfg);
    assertThat(results4.getResults()).hasSize(pgCrit.getResultsPerPage().intValue());
    Assertions.assertEquals(TOTAL_HITS, results4.getTotalHits().intValue());

    // now lets check pagination, for last page we should get less results
    pgCrit.setPageNumber((long) (TOTAL_HITS / IPagination.DEFAULT_RESULTS_PERPAGE));
    ISearchResults<AuditTrailSearchResult> results7 = searcher.search(pgCrit, cfg);
    assertThat(results7.getResults()).hasSize(TOTAL_HITS % IPagination.DEFAULT_RESULTS_PERPAGE);

    pgCrit.setPageNumber(0L);
    cfg.clear();
    cfg.setOid("SD6997"); // should be unique look up
    final int EXPECTED_HIT_COUNT = 2;
    ISearchResults<AuditTrailSearchResult> results5 = searcher.search(pgCrit, cfg);
    assertThat(results5.getResults()).hasSize(EXPECTED_HIT_COUNT);
    Assertions.assertEquals(EXPECTED_HIT_COUNT, results5.getTotalHits().intValue());

    cfg.setOid("SD699"); // should be no hits
    final int EXPECTED_HIT_COUNT2 = 0;
    ISearchResults<AuditTrailSearchResult> results6 = searcher.search(pgCrit, cfg);
    assertThat(results6.getResults()).hasSize(EXPECTED_HIT_COUNT2);
  }

  @Test
  void searchReturnsTimeStampsInISO601UTC() {
    searcher.setLogFolder(new File("src/test/resources/TestResources/auditLogSearch"));
    searcher.setLogFilePrefix("RSLogs");
    AuditTrailSearchElement cfg = new AuditTrailSearchElement();
    ISearchResults<AuditTrailSearchResult> results4 = searcher.search(pgCrit, cfg);
    assertThat(results4.getResults()).allMatch(utcTimeStamp());
  }

  private Predicate<? super AuditTrailSearchResult> utcTimeStamp() {
    return result -> JacksonUtil.toJson(result).contains("Z");
  }

  // malformed lines: closest to the behaviour before streaming

  @Test
  void badTimestampDiscardsItsFileAndStops() throws IOException {
    List<File> files =
        List.of(
            write("RSLogs.txt.1", hit(0, "bob")),
            write("RSLogs.txt.2", hit(1, "bob"), auditLine(BAD_TIMESTAMP, "bob", "{\"data\":{}}")),
            write("RSLogs.txt.3", hit(2, "bob")));
    useStub(files);

    ISearchResults<AuditTrailSearchResult> results = searcher.search(pgCrit, everything());

    assertEquals(List.of("L0"), descriptions(results));
    assertEquals(1, results.getTotalHits());
  }

  @Test
  void ioExceptionDiscardsItsFileAndStops() throws IOException {
    File unreadable = new File(folder, "RSLogs.txt.2");
    Assertions.assertTrue(unreadable.mkdir());
    List<File> files =
        List.of(write("RSLogs.txt.1", hit(0, "bob")), unreadable, write("RSLogs.txt.3", hit(2)));
    useStub(files);

    ISearchResults<AuditTrailSearchResult> results = searcher.search(pgCrit, everything());

    assertEquals(List.of("L0"), descriptions(results));
    assertEquals(1, results.getTotalHits());
  }

  @Test
  void unreadableRolledFileLeftOutAndOtherFilesSearched() throws IOException {
    write("RSLogs.txt.1", hit(0));
    File unreadable = write("RSLogs.txt.2", hit(1));
    write("RSLogs.txt.3", hit(2));
    write("RSLogs.txt", hit(3));
    unreadable.setReadable(false);
    assumeFalse(unreadable.canRead(), "running as a user that can read any file");
    // rolled files in suffix order, so without the exclusion the search would stop before .3
    searcher =
        new BasicLogQuerySearcher(
            new LogFileTracker() {
              @Override
              public Selection select(
                  Collection<File> listed, AuditTrailSearchElement searchConfig) {
                List<File> sorted = new ArrayList<>(listed);
                sorted.sort(new LogFileComparator());
                return super.select(sorted, searchConfig);
              }
            });
    searcher.setLogFolder(folder);

    ISearchResults<AuditTrailSearchResult> results = searcher.search(pgCrit, everything());

    assertThat(descriptions(results)).containsExactlyInAnyOrder("L0", "L2", "L3");
  }

  @Test
  void badLineSkippedByOidFilter() throws IOException {
    String oidData = "{\"data\":{\"id\":\"SD42\"}}";
    List<File> files =
        List.of(
            write("RSLogs.txt.1", line(BASE, "bob", oidData)),
            write(
                "RSLogs.txt.2",
                line(BASE + 1, "bob", oidData),
                auditLine(BAD_TIMESTAMP, "bob", "{\"data\":{}}")),
            write("RSLogs.txt.3", line(BASE + 2, "bob", oidData)));
    useStub(files);
    AuditTrailSearchElement cfg = everything();
    cfg.setOid("SD42");

    ISearchResults<AuditTrailSearchResult> results = searcher.search(pgCrit, cfg);

    assertEquals(3, results.getTotalHits());
  }

  @Test
  void unknownDomainOrActionFails() throws IOException {
    String unknownDomain = hit(0).replace("domain:RECORD", "domain:NOSUCHDOMAIN");
    useStub(List.of(write("RSLogs.txt.1", hit(1), unknownDomain)));
    assertThrows(IllegalArgumentException.class, () -> searcher.search(pgCrit, everything()));

    String unknownAction = hit(2).replace("action:WRITE", "action:NOSUCHACTION");
    useStub(List.of(write("RSLogs.txt.2", hit(3), unknownAction)));
    assertThrows(IllegalArgumentException.class, () -> searcher.search(pgCrit, everything()));
  }

  @Test
  void operateAsTrailingArrowFails() throws IOException {
    useStub(List.of(write("RSLogs.txt.1", hit(0, "bob"), arrowLineMentioning("bob", 1))));
    AuditTrailSearchElement cfg = everything();
    cfg.addUsernameTerm("bob");

    assertThrows(ArrayIndexOutOfBoundsException.class, () -> searcher.search(pgCrit, cfg));
  }

  @Test
  void badTimestampAfterArrowTakesPrecedence() throws IOException {
    List<File> files =
        List.of(
            write("RSLogs.txt.1", hit(0, "bob")),
            write(
                "RSLogs.txt.2",
                arrowLineMentioning("bob", 1),
                auditLine(BAD_TIMESTAMP, "bob", "{\"data\":{}}")),
            write("RSLogs.txt.3", hit(2, "bob")));
    useStub(files);
    AuditTrailSearchElement cfg = everything();
    cfg.addUsernameTerm("bob");

    ISearchResults<AuditTrailSearchResult> results = searcher.search(pgCrit, cfg);

    assertEquals(List.of("L0"), descriptions(results));
    assertEquals(1, results.getTotalHits());
  }

  @Test
  void nullUsernameIgnored() throws IOException {
    useStub(List.of(write("RSLogs.txt.1", hit(0, "bob"), hit(1, "alice"), hit(2, "bob"))));
    AuditTrailSearchElement cfg = everything();
    cfg.setUsernames(new HashSet<>(Arrays.asList(null, "bob")));
    pgCrit.setOrderBy("date");
    pgCrit.setSortOrder(SortOrder.ASC);

    assertEquals(List.of("L0", "L2"), descriptions(searcher.search(pgCrit, cfg)));
  }

  // results and paging against a reference built the way the search worked before streaming

  @Test
  void filtersMatchReference() throws IOException {
    List<File> files =
        List.of(
            write(
                "RSLogs.txt.1",
                line(BASE, "bob", "{\"data\":{\"id\":\"SD5\"}}"),
                line(BASE + 1000, "sysadmin1->bob", "{\"data\":{\"id\":\"SD5\"}}"),
                line(BASE + 2000, "alice", "{\"data\":{\"id\":\"SD5\"}}"),
                requestLine(BASE + 2500)),
            write(
                "RSLogs.txt.2",
                line(BASE + 3000, "bob", "{\"data\":{\"id\":\"SD55\"}}"),
                hit(4, "bob").replace("action:WRITE", "action:CREATE"),
                line(BASE + 10_000, "bob", "{\"data\":{\"id\":\"SD5\"}}")));
    useStub(files);
    IPagination<AuditTrailSearchResult> all = page("date", SortOrder.ASC, 100, 0);

    AuditTrailSearchElement combined = everything();
    combined.setOid("SD5");
    combined.addUsernameTerm("bob");
    combined.setActions(EnumSet.of(AuditAction.WRITE));
    assertMatchesReference(files, combined, all);
    assertEquals(3, searcher.search(all, combined).getTotalHits());

    for (String user : List.of("sysadmin1", "bob")) {
      AuditTrailSearchElement operateAs = everything();
      operateAs.addUsernameTerm(user);
      assertMatchesReference(files, operateAs, all);
      assertThat(descriptions(searcher.search(all, operateAs))).contains("L1");
    }

    AuditTrailSearchElement range = everything();
    range.setDateRange(new DateRange(BASE, BASE + 10_000));
    assertMatchesReference(files, range, all);
    List<String> inRange = descriptions(searcher.search(all, range));
    assertThat(inRange).contains("L0").doesNotContain("L5");
  }

  @Test
  void pagesMatchFullSortedList() throws IOException {
    List<String> first = new ArrayList<>();
    List<String> second = new ArrayList<>();
    String[] users = {"bob", "alice", "Carol", "dave"};
    for (int i = 0; i < 30; i++) {
      // 22 hits share one timestamp, spread over both files
      long time = i < 22 ? BASE : BASE + i * 1000L;
      String action = i % 3 == 0 ? "CREATE" : "WRITE";
      String text =
          line(time, users[i % 4], "{\"data\":{}}").replace("action:WRITE", "action:" + action);
      (i % 2 == 0 ? first : second).add(text);
    }
    List<File> files =
        List.of(
            write("RSLogs.txt.1", first.toArray(new String[0])),
            write("RSLogs.txt.2", second.toArray(new String[0])));
    useStub(files);
    AuditTrailSearchElement cfg = everything();

    for (String orderBy : List.of("date", "username", "action")) {
      for (SortOrder order : List.of(SortOrder.ASC, SortOrder.DESC)) {
        List<String> expected = reference(files, cfg, page(orderBy, order, 1, 0));
        for (int size : List.of(2, 3)) {
          for (long number = 0; number <= expected.size() / size + 1; number++) {
            assertPage(expected, cfg, page(orderBy, order, size, number));
          }
        }
        assertPage(expected, cfg, page(orderBy, order, 0, 0));
        IPagination<AuditTrailSearchResult> getAll = page(orderBy, order, 1, 0);
        getAll.setGetAllResults();
        assertPage(expected, cfg, getAll);
      }
    }
  }

  @Test
  void deepPageMatchesReference() throws IOException {
    List<File> files = new ArrayList<>();
    for (int f = 0; f < 3; f++) {
      List<String> lines = new ArrayList<>();
      for (int i = f; i < 10_030; i += 3) {
        lines.add(line(BASE + (i / 7) * 1000L, "bob", "{\"data\":{}}"));
      }
      files.add(write("RSLogs.txt." + (f + 1), lines.toArray(new String[0])));
    }
    useStub(files);
    AuditTrailSearchElement cfg = everything();
    List<String> expected = reference(files, cfg, page("date", SortOrder.DESC, 1, 0));

    assertPage(expected, cfg, page("date", SortOrder.DESC, 10, 1001));
  }

  @Test
  void singleFileWithMoreHitsThanPageEnd() throws IOException {
    List<String> lines = new ArrayList<>();
    for (int i = 0; i < 600; i++) {
      lines.add(line(BASE + (i / 10) * 1000L, i % 2 == 0 ? "bob" : "alice", "{\"data\":{}}"));
    }
    List<File> files = List.of(write("RSLogs.txt.1", lines.toArray(new String[0])));
    useStub(files);
    AuditTrailSearchElement cfg = everything();
    List<String> expected = reference(files, cfg, page("username", SortOrder.ASC, 1, 0));

    assertPage(expected, cfg, page("username", SortOrder.ASC, 50, 5));
    assertEquals(600, searcher.search(page("date", SortOrder.ASC, 50, 5), cfg).getTotalHits());
  }

  @Test
  void oidSearchParsesOnlyCandidateLines() throws IOException {
    String oidData = "{\"data\":{\"id\":\"SD7\"}}";
    List<File> files =
        List.of(
            write(
                "RSLogs.txt.1",
                hit(0),
                line(BASE, "bob", oidData),
                requestLine(BASE),
                hit(1),
                line(BASE, "bob", "{\"data\":{\"id\":\"SD77\"}}"),
                line(BASE, "alice", oidData)));
    AtomicInteger parsed = new AtomicInteger();
    StubTracker stub = new StubTracker(files);
    searcher =
        new BasicLogQuerySearcher(stub) {
          @Override
          Predicate<String> rawFilter(AuditTrailSearchElement searchConfig) {
            Predicate<String> filter = super.rawFilter(searchConfig);
            return line -> {
              boolean candidate = filter.test(line);
              if (candidate) {
                parsed.incrementAndGet();
              }
              return candidate;
            };
          }
        };
    searcher.setLogFolder(folder);
    AuditTrailSearchElement cfg = everything();
    cfg.setOid("SD7");

    assertEquals(2, searcher.search(pgCrit, cfg).getTotalHits());
    assertEquals(2, parsed.get());
  }

  @Test
  void fileReplacedDuringSearchRetried() throws IOException {
    File a = write("RSLogs.txt.1", hit(0));
    File b = write("RSLogs.txt.2", hit(1));
    write("RSLogs.txt.3", hit(2));
    StubTracker stub = useStub(List.of(a));
    stub.secondSelection = List.of(b);
    stub.unchangedAnswers.add(false);

    assertEquals(List.of("L1"), descriptions(searcher.search(pgCrit, everything())));
    assertEquals(2, stub.selectCalls);

    stub.selectCalls = 0;
    stub.unchangedAnswers.addAll(List.of(false, false));
    ISearchResults<AuditTrailSearchResult> unindexed = searcher.search(pgCrit, everything());

    assertEquals(2, stub.selectCalls);
    assertThat(descriptions(unindexed)).containsExactlyInAnyOrder("L0", "L1", "L2");
  }

  static class StubTracker implements ILogResourceTracker {
    final List<File> files;
    List<File> secondSelection;
    final Deque<Boolean> unchangedAnswers = new ArrayDeque<>();
    int selectCalls;

    StubTracker(List<File> files) {
      this.files = files;
    }

    @Override
    public Selection select(Collection<File> listed, AuditTrailSearchElement searchConfig) {
      selectCalls++;
      List<File> chosen = selectCalls % 2 == 0 && secondSelection != null ? secondSelection : files;
      return new Selection(chosen, new HashMap<>());
    }

    @Override
    public boolean unchanged(Selection selection, Collection<File> listedNow) {
      return unchangedAnswers.isEmpty() || unchangedAnswers.poll();
    }
  }

  private StubTracker useStub(List<File> files) {
    StubTracker stub = new StubTracker(files);
    searcher = new BasicLogQuerySearcher(stub);
    searcher.setLogFolder(folder);
    return stub;
  }

  private File write(String name, String... lines) throws IOException {
    File file = new File(folder, name);
    Files.write(file.toPath(), Arrays.asList(lines), StandardCharsets.UTF_8);
    return file;
  }

  private static AuditTrailSearchElement everything() {
    return new AuditTrailSearchElement();
  }

  /** An audit line by {@code user} at {@code BASE + seconds}, described by its line counter. */
  private String hit(int seconds, String user) {
    return line(BASE + seconds * 1000L, user, "{\"data\":{}}");
  }

  private String hit(int seconds) {
    return hit(seconds, "user" + seconds);
  }

  private String line(long time, String user, String data) {
    return auditLine(dateFormat.format(new Date(time)), user, data);
  }

  /** An audit line described as {@code L<n>}, n counting the lines built in a test. */
  private String auditLine(String timestamp, String user, String data) {
    return timestamp
        + " - domain:RECORD action:WRITE ["
        + data
        + "] "
        + user
        + "(Name of "
        + user
        + ")description:[L"
        + nextLine++
        + "]";
  }

  /** A line logged by {@code alice->}, mentioning {@code user} in its data. */
  private String arrowLineMentioning(String user, int seconds) {
    return line(BASE + seconds * 1000L, "alice->", "{\"data\":{\"name\":\"" + user + "\"}}");
  }

  private static String requestLine(long time) {
    return dateFormat.format(new Date(time))
        + " - [/app/workspace/1] from 127.0.0.1 with args: [] made by: [bob]";
  }

  private static IPagination<AuditTrailSearchResult> page(
      String orderBy, SortOrder order, int size, long number) {
    IPagination<AuditTrailSearchResult> pg =
        BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class);
    pg.setOrderBy(orderBy);
    pg.setSortOrder(order);
    pg.setResultsPerPage(size);
    pg.setPageNumber(number);
    return pg;
  }

  private static List<String> descriptions(ISearchResults<AuditTrailSearchResult> results) {
    return results.getResults().stream().map(r -> r.getEvent().getDescription()).toList();
  }

  private void assertPage(
      List<String> expected,
      AuditTrailSearchElement cfg,
      IPagination<AuditTrailSearchResult> page) {
    ISearchResults<AuditTrailSearchResult> results = searcher.search(page, cfg);
    long from = Math.min((long) page.getPageNumber() * page.getResultsPerPage(), expected.size());
    long to = Math.min(from + page.getResultsPerPage(), expected.size());
    assertEquals(expected.size(), results.getTotalHits(), page.toString());
    assertEquals(expected.subList((int) from, (int) to), descriptions(results), page.toString());
  }

  private void assertMatchesReference(
      List<File> files, AuditTrailSearchElement cfg, IPagination<AuditTrailSearchResult> page)
      throws IOException {
    assertEquals(reference(files, cfg, page), descriptions(searcher.search(page, cfg)));
  }

  /** Every hit, sorted: each line parsed, the filters and a stable sort as before streaming. */
  private List<String> reference(
      List<File> files, AuditTrailSearchElement cfg, IPagination<AuditTrailSearchResult> page)
      throws IOException {
    LogLineParser parser = new LogLineParser();
    SimpleDateFormat format = new SimpleDateFormat(BasicLogQuerySearcher.DATE_FORMAT);
    List<LogLine> hits = new ArrayList<>();
    for (File file : files) {
      for (String text : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
        LogLine logLine;
        try {
          logLine = parser.parseLine(text, format);
        } catch (ParseException e) {
          throw new IllegalStateException(e);
        }
        if (logLine != null && referenceMatch(cfg, logLine)) {
          hits.add(logLine);
        }
      }
    }
    hits.sort(searcher.getComparator(page));
    return hits.stream().map(LogLine::getDescription).toList();
  }

  private static boolean referenceMatch(AuditTrailSearchElement cfg, LogLine line) {
    boolean oid = cfg.getOid() == null || line.getData().contains("\"" + cfg.getOid() + "\"");
    boolean user =
        cfg.getUsernames().isEmpty()
            || cfg.getUsernames().contains(line.getUsername())
            || (line.getUsername().contains("->")
                && Arrays.stream(line.getUsername().split("->"))
                    .anyMatch(cfg.getUsernames()::contains));
    return oid
        && user
        && cfg.getActions().contains(line.getAction())
        && cfg.getDomains().contains(line.getDomain())
        && cfg.getDateRange().contains(line.getDate());
  }
}
