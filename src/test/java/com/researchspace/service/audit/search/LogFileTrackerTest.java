package com.researchspace.service.audit.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.BasicPaginationCriteria;
import com.researchspace.core.util.DateRange;
import com.researchspace.core.util.ISearchResults;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.filefilter.FileFilterUtils;
import org.apache.commons.io.filefilter.PrefixFileFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class LogFileTrackerTest {
  CountingTracker tracker;
  File logFolder;
  SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy");
  @TempDir public File folder;

  /** Counts the files it scans for their date range. */
  static class CountingTracker extends LogFileTracker {
    final List<String> scanned = Collections.synchronizedList(new ArrayList<>());

    @Override
    ScanResult scanBounds(File file) {
      scanned.add(file.getName());
      return super.scanBounds(file);
    }
  }

  @BeforeEach
  public void setUp() {
    tracker = new CountingTracker();
    // audit lines in 2013 (.3), 2014 (.2) and 2016 (.1); RSLogs.txt.4 and the current file hold
    // request lines only
    this.logFolder = new File("src/test/resources/TestResources/sampleLogs");
  }

  @AfterEach
  public void tearDown() {}

  @Test
  public void testFilter() throws ParseException {
    Collection<File> logs = FileUtils.listFiles(logFolder, new PrefixFileFilter("RSLogs"), null);
    AuditTrailSearchElement element = new AuditTrailSearchElement();
    // no restriction: every file but RSLogs.txt.4, which holds no audit line
    element.setDateRange(new DateRange(null, Long.MAX_VALUE));
    assertThat(names(tracker.select(logs, element)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1", "RSLogs.txt.2", "RSLogs.txt.3");

    // now lets set a range before 2010
    element.setDateRange(range("21/12/1975", "21/12/1976"));
    // will always look at current log file
    assertThat(names(tracker.select(logs, element))).containsExactly("RSLogs.txt");

    // current + .1
    element.setDateRange(range("12/05/2016", "12/05/2017"));
    assertThat(names(tracker.select(logs, element)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");

    // now lets set a range that is totally within an old log file
    element.setDateRange(range("13/05/2014", "17/12/2014"));
    assertThat(names(tracker.select(logs, element)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.2");

    // set a range too far in the future: current file only
    element.setDateRange(range("01/01/2021", "31/12/2021"));
    assertThat(names(tracker.select(logs, element))).containsExactly("RSLogs.txt");

    // completely unconstrained search: every file with audit lines
    element.clear();
    assertThat(tracker.select(logs, element).getFiles()).hasSize(4);
  }

  private Set<String> searchBetween2Dates(Collection<File> logs) throws ParseException {
    AuditTrailSearchElement element = new AuditTrailSearchElement();
    // now lets span 2 log files: current + 2 files
    element.setDateRange(range("01/01/2011", "31/12/2014"));
    Set<String> names = names(tracker.select(logs, element));
    assertThat(names).hasSize(3);
    return names;
  }

  @Test
  public void testFileRolloverDetected() throws ParseException, IOException {
    File tempDir = folder;
    FileUtils.copyDirectory(logFolder, tempDir, null);
    assertThat(getAllFilesInFolder(tempDir)).hasSize(5);
    Set<String> fileNames = searchBetween2Dates(getAllFilesInFolder(tempDir));

    assertThat(fileNames).contains("RSLogs.txt.3");
    assertThat(fileNames).contains("RSLogs.txt.2");
    assertThat(fileNames).contains("RSLogs.txt");
    rolloverLogFiles(tempDir);
    fileNames = searchBetween2Dates(getAllFilesInFolder(tempDir));
    assertThat(fileNames).contains("RSLogs.txt.4");
    assertThat(fileNames).contains("RSLogs.txt.3");
    assertThat(fileNames).contains("RSLogs.txt");
  }

  @Test
  public void rolloverKeepsBoundsOfUnchangedFiles() throws IOException {
    FileUtils.copyDirectory(logFolder, folder, null);
    tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());
    tracker.scanned.clear();

    // max-style roll: the current file gets the next index, the others keep their names
    assertTrue(new File(folder, "RSLogs.txt").renameTo(new File(folder, "RSLogs.txt.5")));
    writeLines(new File(folder, "RSLogs.txt"), requestLine("12 May 2018 16:10:06,627"));
    tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());

    assertThat(tracker.scanned).containsExactly("RSLogs.txt.5");
  }

  @Test
  public void minStyleRenameKeepsCorrectBounds() throws IOException, ParseException {
    FileUtils.copyDirectory(logFolder, folder, null);
    tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());
    tracker.scanned.clear();

    rolloverLogFiles(folder);
    AuditTrailSearchElement in2014 = new AuditTrailSearchElement();
    in2014.setDateRange(range("13/05/2014", "17/12/2014"));
    AuditTrailSearchElement in2016 = new AuditTrailSearchElement();
    in2016.setDateRange(range("12/05/2016", "12/05/2017"));

    assertThat(names(tracker.select(getAllFilesInFolder(folder), in2014)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.3");
    assertThat(names(tracker.select(getAllFilesInFolder(folder), in2016)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.2");
    // only the old current file, never scanned before, is read
    assertThat(tracker.scanned).containsExactly("RSLogs.txt.1");
  }

  @Test
  public void coldNarrowSearchScansOnlyOverlappingFiles() throws IOException, ParseException {
    FileUtils.copyDirectory(logFolder, folder, null);

    assertThat(
            names(
                tracker.select(getAllFilesInFolder(folder), searchIn("13/05/2014", "17/12/2014"))))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.2");
    assertThat(tracker.scanned).containsExactly("RSLogs.txt.2");
  }

  @Test
  public void trueRangeWithinMarginFound() throws IOException, ParseException {
    // first/last lines from 10 Mar 12:00; an audit line 16 hours earlier
    writeLines(
        new File(folder, "RSLogs.txt.1"),
        auditLine("10 Mar 2020 12:00:00,000"),
        auditLine("09 Mar 2020 20:00:00,000"),
        auditLine("12 Mar 2020 10:00:00,000"));
    writeLines(new File(folder, "RSLogs.txt"), requestLine("13 Mar 2020 10:00:00,000"));
    AuditTrailSearchElement ninthOfMarch = searchIn("09/03/2020", "10/03/2020");

    BasicLogQuerySearcher searcher = new BasicLogQuerySearcher(tracker);
    searcher.setLogFolder(folder);
    ISearchResults<AuditTrailSearchResult> results =
        searcher.search(
            BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class),
            ninthOfMarch);

    assertEquals(1, results.getTotalHits());
  }

  @Test
  public void interiorHitBeyondMarginFoundOnceFileIsRead() throws IOException, ParseException {
    writeLines(
        new File(folder, "RSLogs.txt.1"),
        auditLine("10 Mar 2020 10:00:00,000"),
        auditLine("15 Jan 2020 10:00:00,000"),
        auditLine("20 Mar 2020 10:00:00,000"));
    writeLines(new File(folder, "RSLogs.txt"), requestLine("21 Mar 2020 10:00:00,000"));
    AuditTrailSearchElement january = searchIn("01/01/2020", "31/01/2020");

    // cold: the first/last-line range is two months away, so the file is not read
    assertThat(names(tracker.select(getAllFilesInFolder(folder), january)))
        .containsExactly("RSLogs.txt");
    // a search without date limits reads it, and its true bounds then include January
    tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());
    assertThat(names(tracker.select(getAllFilesInFolder(folder), january)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");
  }

  @Test
  public void concurrentColdNarrowSearchesShareEachScan() throws Exception {
    FileUtils.copyDirectory(logFolder, folder, null);
    CountDownLatch start = new CountDownLatch(1);
    CountingTracker slow =
        new CountingTracker() {
          @Override
          ScanResult scanBounds(File file) {
            ScanResult result = super.scanBounds(file);
            try {
              Thread.sleep(200);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return result;
          }
        };
    AuditTrailSearchElement in2014 = searchIn("13/05/2014", "17/12/2014");
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Selection>> selections = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        selections.add(
            pool.submit(
                () -> {
                  start.await();
                  return slow.select(getAllFilesInFolder(folder), in2014);
                }));
      }
      start.countDown();
      for (Future<Selection> selection : selections) {
        assertThat(names(selection.get())).containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.2");
      }
    } finally {
      pool.shutdownNow();
    }
    assertThat(slow.scanned).containsExactly("RSLogs.txt.2");
  }

  @Test
  public void badTimestampLineDoesNotWidenSelection() throws IOException, ParseException {
    writeLines(
        new File(folder, "RSLogs.txt.1"),
        auditLine("10 Jan 2020 10:00:00,000"),
        auditLine("11 Jan 2020 10:00:00,000"));
    writeLines(
        new File(folder, "RSLogs.txt.2"),
        auditLine("10 Mar 2020 10:00:00,000"),
        auditLine("11 Foo 2020 10:00:00,000"),
        auditLine("12 Mar 2020 10:00:00,000"));
    writeLines(new File(folder, "RSLogs.txt"), requestLine("13 Mar 2020 10:00:00,000"));
    AuditTrailSearchElement january = searchIn("01/01/2020", "31/01/2020");

    assertThat(names(tracker.select(getAllFilesInFolder(folder), january)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");

    BasicLogQuerySearcher searcher = new BasicLogQuerySearcher(tracker);
    searcher.setLogFolder(folder);
    ISearchResults<AuditTrailSearchResult> results =
        searcher.search(
            BasicPaginationCriteria.createDefaultForClass(AuditTrailSearchResult.class), january);
    assertEquals(2, results.getTotalHits());
  }

  @Test
  public void ioExceptionDuringScanExcludesFile() throws IOException, ParseException {
    writeSmallFolder();
    AtomicInteger scans = new AtomicInteger();
    LogFileTracker failing =
        new LogFileTracker() {
          @Override
          ScanResult scanBounds(File file) {
            scans.incrementAndGet();
            return new Unreadable();
          }
        };
    AuditTrailSearchElement january = searchIn("01/01/2020", "31/01/2020");

    assertThat(names(failing.select(getAllFilesInFolder(folder), january)))
        .containsExactly("RSLogs.txt");
    assertThat(names(failing.select(getAllFilesInFolder(folder), january)))
        .containsExactly("RSLogs.txt");
    assertEquals(2, scans.get());
  }

  @Test
  public void noAuditLinesCachedAsEmpty() throws IOException, ParseException {
    writeLines(new File(folder, "RSLogs.txt.1"), requestLine("10 Jan 2020 10:00:00,000"));
    writeLines(new File(folder, "RSLogs.txt"), requestLine("13 Mar 2020 10:00:00,000"));

    assertThat(names(tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement())))
        .containsExactly("RSLogs.txt");
    assertThat(
            names(
                tracker.select(getAllFilesInFolder(folder), searchIn("01/01/2020", "31/01/2020"))))
        .containsExactly("RSLogs.txt");
    assertThat(tracker.scanned).containsExactly("RSLogs.txt.1");
  }

  @Test
  public void replacementWithSameSizeAndMtimeRescanned() throws IOException, ParseException {
    File rolled = writeSmallFolder();
    AuditTrailSearchElement january = searchIn("01/01/2020", "31/01/2020");
    AuditTrailSearchElement march = searchIn("01/03/2020", "31/03/2020");
    assertThat(names(tracker.select(getAllFilesInFolder(folder), january)))
        .contains("RSLogs.txt.1");

    replaceWithMarchCopy(rolled);

    assertThat(names(tracker.select(getAllFilesInFolder(folder), january)))
        .containsExactly("RSLogs.txt");
    assertThat(names(tracker.select(getAllFilesInFolder(folder), march)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");
    assertThat(tracker.scanned).containsExactly("RSLogs.txt.1", "RSLogs.txt.1");
  }

  @Test
  public void warmReplacementBetweenSelectionAndRead() throws IOException {
    File rolled = writeSmallFolder();
    tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());
    Selection selection =
        tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());

    // the current file growing is not a change
    Files.writeString(
        new File(folder, "RSLogs.txt").toPath(),
        auditLine("14 Mar 2020 10:00:00,000") + "\n",
        StandardOpenOption.APPEND);
    assertTrue(tracker.unchanged(selection, getAllFilesInFolder(folder)));

    replaceWithMarchCopy(rolled);
    assertFalse(tracker.unchanged(selection, getAllFilesInFolder(folder)));
  }

  @Test
  public void identityUnavailableAlwaysSearched() throws IOException, ParseException {
    writeSmallFolder();
    CountingTracker noIdentity =
        new CountingTracker() {
          @Override
          FileIdentity identityOf(Path path) {
            return new FileIdentity(null, 0, 0);
          }
        };
    AuditTrailSearchElement disjoint = searchIn("21/12/1975", "21/12/1976");

    assertThat(names(noIdentity.select(getAllFilesInFolder(folder), disjoint)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");
    assertThat(noIdentity.scanned).isEmpty();
  }

  @Test
  public void concurrentColdSelectScansOnce() throws Exception {
    FileUtils.copyDirectory(logFolder, folder, null);
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Selection>> selections = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        selections.add(
            pool.submit(
                () -> {
                  start.await();
                  return tracker.select(getAllFilesInFolder(folder), new AuditTrailSearchElement());
                }));
      }
      start.countDown();
      for (Future<Selection> selection : selections) {
        assertThat(selection.get().getFiles()).hasSize(4);
      }
    } finally {
      pool.shutdownNow();
    }
    assertThat(tracker.scanned)
        .containsExactlyInAnyOrder("RSLogs.txt.1", "RSLogs.txt.2", "RSLogs.txt.3", "RSLogs.txt.4");
  }

  @Test
  public void identityChangedDuringScanNotCached() throws IOException, ParseException {
    writeSmallFolder();
    AtomicInteger calls = new AtomicInteger();
    CountingTracker changing =
        new CountingTracker() {
          @Override
          FileIdentity identityOf(Path path) {
            FileIdentity real = super.identityOf(path);
            if (!path.getFileName().toString().equals("RSLogs.txt.1")) {
              return real;
            }
            return new FileIdentity(
                real.fileKey(), real.length() + calls.incrementAndGet(), real.lastModified());
          }
        };
    AuditTrailSearchElement january = searchIn("01/01/2020", "31/01/2020");

    assertThat(names(changing.select(getAllFilesInFolder(folder), january)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");
    assertThat(names(changing.select(getAllFilesInFolder(folder), january)))
        .containsExactlyInAnyOrder("RSLogs.txt", "RSLogs.txt.1");
    assertThat(changing.scanned).containsExactly("RSLogs.txt.1", "RSLogs.txt.1");
  }

  @Test
  public void currentFileAlwaysIncluded() throws IOException, ParseException {
    writeSmallFolder();

    assertThat(
            names(
                tracker.select(getAllFilesInFolder(folder), searchIn("21/12/1975", "21/12/1976"))))
        .containsExactly("RSLogs.txt");
    // its first/last-line range misses the search, so the rolled file is not read
    assertThat(tracker.scanned).isEmpty();
  }

  /** Writes a rolled file with January audit lines and a current file; returns the rolled file. */
  private File writeSmallFolder() throws IOException {
    File rolled = new File(folder, "RSLogs.txt.1");
    writeLines(
        rolled, auditLine("10 Jan 2020 10:00:00,000"), auditLine("11 Jan 2020 10:00:00,000"));
    writeLines(new File(folder, "RSLogs.txt"), requestLine("13 Mar 2020 10:00:00,000"));
    return rolled;
  }

  /** Replaces {@code rolled} by a new file (new inode) of the same size and mtime, in March. */
  private void replaceWithMarchCopy(File rolled) throws IOException {
    long lastModified = rolled.lastModified();
    String march = Files.readString(rolled.toPath()).replace(" Jan ", " Mar ");
    File replacement = new File(folder, "replacement.tmp");
    Files.writeString(replacement.toPath(), march);
    assertTrue(replacement.setLastModified(lastModified));
    Files.move(
        replacement.toPath(),
        rolled.toPath(),
        StandardCopyOption.REPLACE_EXISTING,
        StandardCopyOption.ATOMIC_MOVE);
    assertEquals(lastModified, rolled.lastModified());
  }

  private static String auditLine(String timestamp) {
    return timestamp + " - domain:RECORD action:WRITE [{\"data\":{}}] bob(Bob Smith)";
  }

  private static String requestLine(String timestamp) {
    return timestamp + " - [/app/workspace/7141] from 127.0.0.1 with args: [] made by: [user2b]";
  }

  private static void writeLines(File file, String... lines) throws IOException {
    Files.write(file.toPath(), List.of(lines), StandardCharsets.UTF_8);
  }

  private DateRange range(String from, String to) throws ParseException {
    Date start = sdf.parse(from);
    Date end = sdf.parse(to);
    return new DateRange(start, end);
  }

  private AuditTrailSearchElement searchIn(String from, String to) throws ParseException {
    AuditTrailSearchElement element = new AuditTrailSearchElement();
    element.setDateRange(range(from, to));
    return element;
  }

  private static Set<String> names(Selection selection) {
    return selection.getFiles().stream().map(File::getName).collect(Collectors.toSet());
  }

  private Collection<File> getAllFilesInFolder(File tempDir) {
    return FileUtils.listFiles(tempDir, FileFilterUtils.prefixFileFilter("RSLogs"), null);
  }

  private void rolloverLogFiles(File tempDir) throws IOException {
    File currFile = new File(tempDir, "RSLogs.txt");
    // now rename each of the 4 log files:
    IntStream.of(4, 3, 2, 1)
        .forEach(
            i -> {
              File f = new File(tempDir, "RSLogs.txt." + i);
              Assertions.assertTrue(f.renameTo(new File(tempDir, "RSLogs.txt." + (i + 1))));
            });
    Assertions.assertTrue(currFile.renameTo(new File(tempDir, "RSLogs.txt.1")));
    File newCurLog = new File(tempDir, "RSLogs.txt");
    FileUtils.write(
        newCurLog,
        "12 May 2018 16:10:06,627 - [/app/workspace/7141] from 127.0.0.1 with args: [] made by:"
            + " [user2b]",
        "UTF-8");
    assertThat(getAllFilesInFolder(tempDir)).hasSize(6);
  }
}
