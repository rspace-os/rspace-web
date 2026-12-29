package com.researchspace.service.audit.search;

import com.researchspace.core.util.IPagination;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.audittrail.AuditData;
import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.model.sort.AuditTrailSort;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.filefilter.IOFileFilter;
import org.apache.commons.io.filefilter.RegexFileFilter;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.StopWatch;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * Searches the audit trail in the {@code RSLogs.txt*} files by streaming each selected file.
 *
 * <p>Lines are first tested against cheap substring filters (oid, usernames) and only candidates
 * are parsed with {@link LogLineParser#AUDIT_LOG_LINE}; the full match test on parsed lines is
 * unchanged. The search keeps at most the hits up to the end of the requested page (once per file
 * being read and once for the page), and counts the rest.
 *
 * <p>Malformed lines, as before streaming: an unparseable timestamp or a read error discards the
 * hits of that file, stops reading later files and returns the hits found so far (logged at WARN);
 * an unknown domain or action fails the search; a logged username ending in {@code ->} fails a
 * username search at the end of its file unless a later line in that file has an unparseable
 * timestamp. Difference: a malformed line that the oid or username substring filter skips no longer
 * affects the search.
 */
public class BasicLogQuerySearcher implements IAuditFileSearch {
  private static final String OPERATE_AS_DELIMITER = "->";

  /** Date format used by log4j logger */
  static final String DATE_FORMAT = "dd MMM yyyy HH:mm:ss,SSS";

  private File logFolder = null;

  private String logFilePrefix = "RSLogs"; // default

  private final ILogResourceTracker tracker;

  private final LogLineParser parser = new LogLineParser();

  @Value("${logging.dir}")
  private String loggingDir;

  public BasicLogQuerySearcher(@Autowired ILogResourceTracker logFileTracker) {
    this.tracker = logFileTracker;
  }

  public void setLogFilePrefix(String logFilePrefix) {
    if (StringUtils.isBlank(logFilePrefix)) {
      throw new IllegalArgumentException("logFilePrefix cannot be empty");
    }
    this.logFilePrefix = logFilePrefix;
  }

  public void setLogFolder(File logFolder) {
    if (logFolder == null || !logFolder.isDirectory()) {
      throw new IllegalArgumentException("logfolder [" + logFolder + "] is not a folder.");
    }
    this.logFolder = logFolder;
  }

  private void initLogFolder() {
    if (logFolder == null) {
      if (StringUtils.isEmpty(loggingDir)) {
        loggingDir = ".";
      }
      File file = new File(loggingDir);
      setLogFolder(file);
    }
  }

  private org.slf4j.Logger log = LoggerFactory.getLogger(BasicLogQuerySearcher.class);

  private boolean idMatches(AuditTrailSearchElement searchConfig, LogLine logline) {
    // need quotes to specifiy delimiters. E.g., to make sure SD10 doesn't
    // match SD101
    return logline.data.contains("\"" + searchConfig.getOid() + "\"");
  }

  private boolean matches(AuditTrailSearchElement searchConfig, LogLine logline) {
    // if oid is set, and doesn't match, we don't need to test the others.
    if (searchConfig.getOid() != null && !idMatches(searchConfig, logline)) {
      return false;
    }
    return (searchConfig.getUsernames().isEmpty() || isUserNameMatch(searchConfig, logline))
        && searchConfig.getActions().contains(logline.action)
        && searchConfig.getDomains().contains(logline.domain)
        && searchConfig.getDateRange().contains(logline.date);
  }

  /**
   * A test on the raw line that every line passing {@link #matches} also passes, so lines failing
   * it need not be parsed.
   */
  Predicate<String> rawFilter(AuditTrailSearchElement searchConfig) {
    Predicate<String> filter = line -> true;
    if (searchConfig.getOid() != null) {
      String quotedOid = "\"" + searchConfig.getOid() + "\"";
      filter = filter.and(line -> line.contains(quotedOid));
    }
    List<String> usernames = searchConfig.getUsernames().stream().filter(Objects::nonNull).toList();
    if (!usernames.isEmpty()) {
      filter = filter.and(line -> usernames.stream().anyMatch(line::contains));
    }
    return filter;
  }

  @SuppressWarnings("rawtypes")
  @Override
  public ISearchResults<AuditTrailSearchResult> search(
      IPagination pgCrit, AuditTrailSearchElement searchConfig) {
    if (pgCrit == null || searchConfig == null) {
      throw new IllegalArgumentException(
          "Both arguments cannot be null, but were: [" + pgCrit + searchConfig + "]");
    }
    StopWatch sw = new StopWatch();
    sw.start();

    initLogFolder();
    if (logFolder == null) {
      log.error("Could not find log file folder");
      return createEmptyResults(pgCrit);
    }
    long offset = saturatedMultiply(pgCrit.getPageNumber(), pgCrit.getResultsPerPage().longValue());
    long pageEnd = saturatedAdd(offset, pgCrit.getResultsPerPage().longValue());
    Comparator<TopHits.Entry> order = TopHits.fullOrder(getComparator(pgCrit));
    Predicate<String> rawFilter = rawFilter(searchConfig);

    Selection selection = tracker.select(getLogFiles(), searchConfig);
    TopHits hits = searchFiles(selection.getFiles(), searchConfig, rawFilter, order, pageEnd);
    if (!tracker.unchanged(selection, getLogFiles())) {
      log.info("Audit log files changed during the search, searching again");
      selection = tracker.select(getLogFiles(), searchConfig);
      hits = searchFiles(selection.getFiles(), searchConfig, rawFilter, order, pageEnd);
      Collection<File> listedNow = getLogFiles();
      if (!tracker.unchanged(selection, listedNow)) {
        log.warn("Audit log files changed during the search again, searching every file");
        hits = searchFiles(new ArrayList<>(listedNow), searchConfig, rawFilter, order, pageEnd);
      }
    }

    List<AuditTrailSearchResult> results = new ArrayList<>();
    for (TopHits.Entry entry : hits.page(offset)) {
      results.add(toResult(entry.line()));
    }
    sw.stop();
    log.info("Searched audit logs in {} ms, {} hits", sw.getTime(), hits.count());
    return new SearchResultsImpl<>(results, pgCrit, hits.count());
  }

  /**
   * Reads {@code files} in order and keeps the hits up to {@code pageEnd}. A file's hits count only
   * once the whole file was read.
   */
  private TopHits searchFiles(
      List<File> files,
      AuditTrailSearchElement searchConfig,
      Predicate<String> rawFilter,
      Comparator<TopHits.Entry> order,
      long pageEnd) {
    TopHits pageHits = new TopHits(order, pageEnd);
    int filesRead = 0;
    long bytesRead = 0;
    for (int i = 0; i < files.size(); i++) {
      File file = files.get(i);
      int fileIndex = i;
      TopHits fileHits = new TopHits(order, pageEnd);
      RuntimeException[] matchFailure = new RuntimeException[1];
      try {
        parser.forEachLine(
            file,
            rawFilter,
            (logline, lineNumber) -> {
              if (matchFailure[0] != null) {
                return;
              }
              try {
                if (matches(searchConfig, logline)) {
                  fileHits.offer(new TopHits.Entry(logline, fileIndex, lineNumber));
                }
              } catch (RuntimeException e) {
                // rethrown once the file is read, so a later parse failure takes precedence
                matchFailure[0] = e;
              }
            });
      } catch (IOException | ParseException e) {
        log.warn("parsing problem", e);
        break;
      }
      if (matchFailure[0] != null) {
        throw matchFailure[0];
      }
      filesRead++;
      bytesRead += file.length();
      pageHits.addAll(fileHits);
    }
    log.info("Read {} of {} audit log files, {} bytes", filesRead, files.size(), bytesRead);
    return pageHits;
  }

  private AuditTrailSearchResult toResult(LogLine hit) {
    HistoricData hd =
        new HistoricData(
            hit.domain, hit.action, hit.fullname, AuditData.fromJson(hit.data), hit.username);
    if (hit.description != null) {
      hd.setDescription(hit.description);
    }
    hd.setTimestamp(hit.date);
    return new AuditTrailSearchResult(hd, hit.date.getTime());
  }

  private static long saturatedMultiply(long a, long b) {
    long high = Math.multiplyHigh(a, b);
    long low = a * b;
    if ((high == 0 && low >= 0) || (high == -1 && low < 0)) {
      return low;
    }
    return Long.MAX_VALUE;
  }

  private static long saturatedAdd(long a, long b) {
    long sum = a + b;
    return ((a ^ sum) & (b ^ sum)) < 0 ? Long.MAX_VALUE : sum;
  }

  private boolean isUserNameMatch(AuditTrailSearchElement searchConfig, LogLine logline) {
    boolean rc = false;
    if (searchConfig.getUsernames().contains(logline.username)) {
      rc = true;
    } else if (logline.username.contains(OPERATE_AS_DELIMITER)) {
      String[] operateAs = logline.username.split(OPERATE_AS_DELIMITER);
      rc =
          searchConfig.getUsernames().contains(operateAs[0])
              || searchConfig.getUsernames().contains(operateAs[1]);
    }
    return rc;
  }

  private Collection<File> getLogFiles() {
    IOFileFilter fileFilter = new RegexFileFilter("^" + logFilePrefix + ".*$");
    return FileUtils.listFiles(logFolder, fileFilter, null);
  }

  ISearchResults<AuditTrailSearchResult> createEmptyResults(IPagination<?> pgCrit) {
    return new SearchResultsImpl<>(Collections.emptyList(), pgCrit, 0);
  }

  Comparator<LogLine> getComparator(IPagination<?> pgcrit) {
    switch (AuditTrailSort.fromRequest(pgcrit.getOrderBy())) {
      case USERNAME:
        return new LogLineFullnameComparator(pgcrit.getSortOrder());
      case ACTION:
        return new LogLineActionComparator(pgcrit.getSortOrder());
      case DATE:
      default:
        return new LogLineDateComparator(pgcrit.getSortOrder());
    }
  }

  static class LogLineFullnameComparator implements Comparator<LogLine>, Serializable {

    private static final long serialVersionUID = 1L;
    private SortOrder sortOrder;

    @Override
    public int compare(LogLine arg0, LogLine arg1) {
      int rc;

      if (SortOrder.ASC.equals(sortOrder)) {
        rc = arg0.fullname.toLowerCase().compareTo(arg1.fullname.toLowerCase());
      } else {
        rc = arg1.fullname.toLowerCase().compareTo(arg0.fullname.toLowerCase());
      }
      if (rc != 0) {
        return rc;
      } else {
        return arg1.date.compareTo(arg0.date);
      }
    }

    LogLineFullnameComparator(SortOrder sortOrder) {
      super();
      this.sortOrder = sortOrder;
    }
  }

  static class LogLineDateComparator implements Comparator<LogLine>, Serializable {
    /** */
    private static final long serialVersionUID = 1L;

    private SortOrder sortOrder;

    @Override
    public int compare(LogLine arg0, LogLine arg1) {

      if (SortOrder.ASC.equals(sortOrder)) {
        return arg0.date.compareTo(arg1.date);
      } else {
        return arg1.date.compareTo(arg0.date);
      }
    }

    LogLineDateComparator(SortOrder sortOrder) {
      super();
      this.sortOrder = sortOrder;
    }
  }

  static class LogLineActionComparator implements Comparator<LogLine>, Serializable {

    private static final long serialVersionUID = 1L;
    private SortOrder sortOrder;

    @Override
    public int compare(LogLine arg0, LogLine arg1) {
      int rc;
      if (SortOrder.ASC.equals(sortOrder)) {
        rc = arg0.action.compareTo(arg1.action);
      } else {
        rc = arg1.action.compareTo(arg0.action);
      }
      if (rc != 0) {
        return rc;
      } else {
        return arg1.date.compareTo(arg0.date);
      }
    }

    LogLineActionComparator(SortOrder sortOrder) {
      super();
      this.sortOrder = sortOrder;
    }
  }
}
