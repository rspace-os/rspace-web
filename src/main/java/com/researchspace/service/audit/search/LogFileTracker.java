package com.researchspace.service.audit.search;

import com.researchspace.core.util.DateRange;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.input.ReversedLinesFileReader;
import org.apache.commons.lang3.StringUtils;

/**
 * Lets date-restricted audit searches skip rolled log files whose audit lines all lie outside the
 * search range.
 *
 * <p>The current file ({@code RSLogs.txt}, no numeric suffix) is always searched. For a rolled file
 * the tracker first reads the timestamps of its first and last lines (a rough range). If that
 * range, widened by {@link #ROUGH_MARGIN_MS} on each side, misses the search, the file is skipped
 * without being read. Otherwise the file is read once for the earliest and latest timestamp of its
 * audit lines (its true bounds), which then decide. A search with no date limit therefore reads
 * every rolled file once; a narrow search reads only the files near its range.
 *
 * <p>Results are kept under the file's identity ({@code fileKey}, the inode on Linux) with its
 * length and modification time, so a rollover, which renames files, does not lose them. A rolled
 * file whose identity is unavailable, or changed while it was read, is always searched; the
 * searcher's retry covers the rename that caused it. A rolled file that cannot be read (an I/O
 * error) while its identity stays the same is left out of the search with a WARN, as before
 * streaming, so the other files are still searched; it is tried again on the next search. One whose
 * first or last line has no readable timestamp is read for its true bounds. A rolled file with no
 * audit line with a readable timestamp is never searched once read.
 *
 * <p>The margin covers audit lines that sit outside the first/last-line range: events appended
 * slightly out of order by concurrent threads, the hour repeated when daylight saving time ends
 * (timestamps are local time without a zone), and small clock steps. An audit line further than the
 * margin outside its file's first/last range is found only once that file has been read for its
 * true bounds, for example by a search without date limits.
 *
 * <p>Supported replacement model: rolled files are created by Log4j's rename rollover and not
 * modified afterwards; deleting old rolled files is supported. A file restored in place that keeps
 * its inode, length and modification time, or a reused inode with the same length and modification
 * time to the millisecond, is not detected.
 *
 * <p>Reading a file for its true bounds is single-flight per file: concurrent searches that need
 * the same file wait for one read. Searches read the selected files themselves outside the tracker.
 */
@Slf4j
public class LogFileTracker implements ILogResourceTracker {

  /** How far outside a file's first/last-line range its audit lines may lie. */
  static final long ROUGH_MARGIN_MS = TimeUnit.DAYS.toMillis(1);

  /** The prefix of an audit line, a superset of {@link LogLineParser#AUDIT_LOG_LINE} matches. */
  private static final Pattern AUDIT_LINE_PREFIX =
      Pattern.compile("^" + LogLineParser.LOG_TIME_STAMPPATTERN + "\\- domain:");

  private static final Pattern LINE_TIMESTAMP =
      Pattern.compile("^" + LogLineParser.LOG_TIME_STAMPPATTERN + "\\- ");

  record FileIdentity(Object fileKey, long length, long lastModified) {}

  /** What is known about a rolled file's dates. */
  sealed interface ScanResult permits Rough, Bounds, Empty, Failed, Unreadable {}

  /** Timestamps of the first and last lines only; {@code to} is exclusive. Not true bounds. */
  record Rough(DateRange range) implements ScanResult {}

  /** True bounds of the file's audit lines; {@code to} is exclusive. */
  record Bounds(DateRange range) implements ScanResult {}

  /** The file was read and holds no audit line with a readable timestamp. */
  record Empty() implements ScanResult {}

  /**
   * The dates are unknown: the first or last line has no readable timestamp, or the file changed
   * while it was read. Not cached.
   */
  record Failed() implements ScanResult {}

  /** Reading the file failed with an {@link IOException}. The file is left out. Not cached. */
  record Unreadable() implements ScanResult {}

  private record CachedRange(long length, long lastModified, ScanResult result) {}

  private final Map<Object, CachedRange> index = new ConcurrentHashMap<>();

  /** Reads for true bounds in progress, by fileKey. */
  private final Map<Object, CompletableFuture<ScanResult>> scans = new ConcurrentHashMap<>();

  @Override
  public Selection select(Collection<File> listed, AuditTrailSearchElement searchConfig) {
    List<File> sorted = new ArrayList<>(listed);
    sorted.sort(new LogFileComparator());
    File current = sorted.isEmpty() ? null : sorted.get(0);
    Map<String, Object> fileKeysByName = new HashMap<>();
    Set<Object> liveKeys = new HashSet<>();
    List<File> selected = new ArrayList<>();
    for (File file : listed) {
      FileIdentity identity = identityOf(file.toPath());
      Object fileKey = identity == null ? null : identity.fileKey();
      fileKeysByName.put(file.getName(), fileKey);
      if (file.equals(current)) {
        selected.add(file);
        continue;
      }
      if (fileKey != null) {
        liveKeys.add(fileKey);
      }
      if (include(file, identity, searchConfig.getDateRange())) {
        selected.add(file);
      }
    }
    index.keySet().retainAll(liveKeys);
    log.info("Selected {} of {} audit log files", selected.size(), listed.size());
    return new Selection(selected, fileKeysByName);
  }

  @Override
  public boolean unchanged(Selection selection, Collection<File> listedNow) {
    Map<String, Object> now = new HashMap<>();
    for (File file : listedNow) {
      FileIdentity identity = identityOf(file.toPath());
      now.put(file.getName(), identity == null ? null : identity.fileKey());
    }
    return now.equals(selection.getFileKeysByName());
  }

  private boolean include(File file, FileIdentity identity, DateRange searchRange) {
    if (identity == null || identity.fileKey() == null) {
      return true;
    }
    ScanResult known = cached(identity);
    if (known == null) {
      known = roughBounds(file);
      if (!identity.equals(identityOf(file.toPath()))) {
        known = new Failed();
      } else if (known instanceof Rough rough) {
        known = cacheRough(identity, rough);
      }
    }
    if (known instanceof Unreadable) {
      return false;
    }
    if (known instanceof Rough rough) {
      if (!searchRange.overlapsWith(widen(rough.range()))) {
        return false;
      }
      known = scanOnce(file, identity);
    } else if (known instanceof Failed) {
      known = scanOnce(file, identity);
    }
    return known instanceof Failed
        || (known instanceof Bounds bounds && searchRange.overlapsWith(bounds.range()));
  }

  private static DateRange widen(DateRange range) {
    long from = Math.max(0, range.getFrom() - ROUGH_MARGIN_MS);
    long to =
        range.getTo() > Long.MAX_VALUE - ROUGH_MARGIN_MS
            ? Long.MAX_VALUE
            : range.getTo() + ROUGH_MARGIN_MS;
    return new DateRange(from, to);
  }

  /** The cached result for this identity, or null if none is valid. */
  private ScanResult cached(FileIdentity identity) {
    CachedRange cached = index.get(identity.fileKey());
    if (cached != null
        && cached.length() == identity.length()
        && cached.lastModified() == identity.lastModified()) {
      return cached.result();
    }
    return null;
  }

  /**
   * Caches a rough range unless a concurrent read already cached true bounds for this identity;
   * returns whichever result is kept.
   */
  private ScanResult cacheRough(FileIdentity identity, Rough rough) {
    CachedRange fresh = new CachedRange(identity.length(), identity.lastModified(), rough);
    return index
        .compute(
            identity.fileKey(),
            (key, old) ->
                old != null
                        && old.length() == identity.length()
                        && old.lastModified() == identity.lastModified()
                        && !(old.result() instanceof Rough)
                    ? old
                    : fresh)
        .result();
  }

  private void cache(FileIdentity identity, ScanResult result) {
    index.put(
        identity.fileKey(), new CachedRange(identity.length(), identity.lastModified(), result));
  }

  /** Reads the file for its true bounds, once even when several searches need it at once. */
  private ScanResult scanOnce(File file, FileIdentity identity) {
    CompletableFuture<ScanResult> mine = new CompletableFuture<>();
    CompletableFuture<ScanResult> running = scans.putIfAbsent(identity.fileKey(), mine);
    if (running != null) {
      return running.join();
    }
    try {
      ScanResult result = cached(identity);
      if (!(result instanceof Bounds || result instanceof Empty)) {
        result = scanBounds(file);
        if (!(result instanceof Failed)) {
          if (!identity.equals(identityOf(file.toPath()))) {
            log.warn("Audit log file {} changed while its date range was read", file.getName());
            result = new Failed();
          } else if (!(result instanceof Unreadable)) {
            cache(identity, result);
          }
        }
      }
      mine.complete(result);
      return result;
    } catch (Throwable t) {
      // waiters in join() must not hang, even on an Error such as OutOfMemoryError
      mine.completeExceptionally(t);
      throw t;
    } finally {
      scans.remove(identity.fileKey(), mine);
    }
  }

  /**
   * Reads the timestamps of the first and last lines. {@link Failed} if either line is missing or
   * has no parseable timestamp; {@link Unreadable} if the file cannot be read.
   */
  ScanResult roughBounds(File file) {
    SimpleDateFormat logTimeStampFormat = new SimpleDateFormat(BasicLogQuerySearcher.DATE_FORMAT);
    try (BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
        ReversedLinesFileReader reversed =
            ReversedLinesFileReader.builder()
                .setFile(file)
                .setCharset(StandardCharsets.UTF_8)
                .get()) {
      Long first = timestampOf(reader.readLine(), logTimeStampFormat);
      String lastLine = reversed.readLine();
      while (lastLine != null && lastLine.isEmpty()) {
        lastLine = reversed.readLine();
      }
      Long last = timestampOf(lastLine, logTimeStampFormat);
      if (first == null || last == null) {
        return new Failed();
      }
      return new Rough(new DateRange(Math.min(first, last), Math.max(first, last) + 1));
    } catch (IOException e) {
      log.warn("Cannot read first and last lines of audit log file {}", file.getName(), e);
      return new Unreadable();
    }
  }

  private static Long timestampOf(String line, SimpleDateFormat format) {
    if (line == null) {
      return null;
    }
    Matcher m = LINE_TIMESTAMP.matcher(line);
    if (!m.find()) {
      return null;
    }
    try {
      return format.parse(m.group(1)).getTime();
    } catch (ParseException e) {
      log.warn("Unparseable timestamp in audit log line: {}", e.getMessage());
      return null;
    }
  }

  /** Identity of a file, or null if its attributes cannot be read. */
  FileIdentity identityOf(Path path) {
    try {
      BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
      return new FileIdentity(attrs.fileKey(), attrs.size(), attrs.lastModifiedTime().toMillis());
    } catch (IOException e) {
      log.warn("Cannot read attributes of audit log file {}: {}", path, e.toString());
      return null;
    }
  }

  /**
   * Reads a rolled file once for the earliest and latest timestamp of its audit lines. Lines whose
   * timestamp does not parse are skipped: they can never be hits, and a search that reads the file
   * still meets them.
   */
  ScanResult scanBounds(File file) {
    long started = System.nanoTime();
    SimpleDateFormat logTimeStampFormat = new SimpleDateFormat(BasicLogQuerySearcher.DATE_FORMAT);
    long min = Long.MAX_VALUE;
    long max = Long.MIN_VALUE;
    long unparseable = 0;
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        Matcher m = AUDIT_LINE_PREFIX.matcher(line);
        if (!m.find()) {
          continue;
        }
        try {
          long time = logTimeStampFormat.parse(m.group(1)).getTime();
          min = Math.min(min, time);
          max = Math.max(max, time);
        } catch (ParseException e) {
          unparseable++;
        }
      }
    } catch (IOException e) {
      log.warn("Cannot read audit log file {} for its date range", file.getName(), e);
      return new Unreadable();
    }
    log.info(
        "Scanned audit log file {} ({} bytes) for its date range in {} ms; {} audit lines with an"
            + " unparseable timestamp",
        file.getName(),
        file.length(),
        (System.nanoTime() - started) / 1_000_000,
        unparseable);
    if (min > max) {
      return new Empty();
    }
    return new Bounds(new DateRange(min, max + 1));
  }

  /** Orders the current file (no numeric suffix) first, then rolled files by suffix. */
  static class LogFileComparator implements Comparator<File>, Serializable {

    /** */
    private static final long serialVersionUID = -1341127247466404788L;

    @Override
    public int compare(File arg0, File arg1) {
      String f1name = arg0.getName();
      String f2name = arg1.getName();
      String f1suffix = f1name.substring(f1name.lastIndexOf('.') + 1);
      String f2suffix = f2name.substring(f2name.lastIndexOf('.') + 1);
      // make sure earliest log file is alwasys hte first
      if (!StringUtils.isNumeric(f1suffix)) {
        return -1;
      } else if (!StringUtils.isNumeric(f2suffix)) {
        return 1;
      } else {
        Integer suffix1 = Integer.parseInt(f1name.substring(f1name.lastIndexOf('.') + 1));
        Integer suffix2 = Integer.parseInt(f2name.substring(f2name.lastIndexOf('.') + 1));
        return suffix1.compareTo(suffix2);
      }
    }
  }
}
