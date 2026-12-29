package com.researchspace.service.audit.search;

import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditDomain;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LogLineParser {

  static final String LOG_TIME_STAMPPATTERN = "([^\\-]+)";
  static final String ALLOWED_USERNAME_CHARS = "[A-Za-z0-9@\\.\\->]{1,}";
  static final Pattern AUDIT_LOG_LINE =
      Pattern.compile(
          "^"
              + LOG_TIME_STAMPPATTERN // timestamp
              + "\\- domain:(\\w+)" // domain
              + "\\s+action:(\\w+)" // action
              + "\\s+\\[(.+)\\]" // arbitrary JSON data
              + "\\s+("
              + ALLOWED_USERNAME_CHARS
              + ")" // username
              + "\\((.+)\\)" // full name
              + "\\s*(description:\\[(.+)\\])?$"); // optional description

  /** Receives the parsed audit lines of a file, with the 0-based line number in that file. */
  @FunctionalInterface
  interface LineSink {
    void accept(LogLine line, long lineNumber);
  }

  /**
   * Streams a file line by line. Lines rejected by {@code rawFilter} are not parsed; the others go
   * through {@link #parseLine} and every audit line reaches {@code sink}. Malformed UTF-8 bytes are
   * replaced, as {@code FileUtils.readLines} did.
   *
   * @throws ParseException if a line passing {@code rawFilter} looks like an audit line but its
   *     timestamp cannot be parsed
   * @throws IllegalArgumentException if such a line names an unknown domain or action
   */
  void forEachLine(File file, Predicate<String> rawFilter, LineSink sink)
      throws IOException, ParseException {
    SimpleDateFormat logTimeStampFormat = new SimpleDateFormat(BasicLogQuerySearcher.DATE_FORMAT);
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
      long lineNumber = 0;
      String line;
      while ((line = reader.readLine()) != null) {
        long current = lineNumber++;
        if (!rawFilter.test(line)) {
          continue;
        }
        LogLine logline = parseLine(line, logTimeStampFormat);
        if (logline != null) {
          sink.accept(logline, current);
        }
      }
    }
  }

  LogLine parseLine(String line, SimpleDateFormat logTimeStampFormat) throws ParseException {
    Matcher m = AUDIT_LOG_LINE.matcher(line);
    if (m.find()) {
      LogLine logline = new LogLine();
      String date = m.group(1);
      logline.date = logTimeStampFormat.parse(date);
      logline.domain = AuditDomain.valueOf(m.group(2));
      logline.action = AuditAction.valueOf(sanitizeAuditAction(m.group(3)));
      logline.data = m.group(4);
      logline.username = m.group(5);
      logline.fullname = m.group(6);
      logline.description = m.group(8);
      return logline;
    } else {
      return null;
    }
  }

  /***
   * This his needed since we have renamed the deprecated COPY action
   * to DUPLICATE
   *
   */
  private String sanitizeAuditAction(String actionFromlog) {
    final String OLD_ACTION = "COPY";
    final String NEW_ACTION = "DUPLICATE";
    return OLD_ACTION.equalsIgnoreCase(actionFromlog) ? NEW_ACTION : actionFromlog;
  }
}
