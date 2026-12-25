package com.researchspace.service.audit.search;

import com.researchspace.model.core.Person;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared audit line syntax; callers decide how to handle malformed lines and timestamps. */
public final class AuditLogLineFormat {
  private static final String START =
      "^(.*?)- domain:(\\w+)\\s+action:(\\w+)\\s+\\[(.+)]\\s+(["
          + Person.ALLOWED_USERNAME_CHARS
          + ">]+)\\(";
  // DOTALL because values can hold separators such as U+2028, which '.' excludes by default.
  private static final Pattern LINE =
      Pattern.compile(START + "(.+)\\)\\s*(?:description:\\[(.*)])?$", Pattern.DOTALL);
  private static final Pattern CUT_OFF_LINE = Pattern.compile(START + ".*$", Pattern.DOTALL);

  private AuditLogLineFormat() {}

  /** Returns the fields without interpreting the timestamp, invoking the policy on a mismatch. */
  public static Optional<Fields> parse(String line, Consumer<String> malformedLine) {
    Matcher matcher = LINE.matcher(line);
    if (!matcher.matches()) {
      malformedLine.accept(line);
      return Optional.empty();
    }
    return Optional.of(fields(matcher, matcher.group(6), matcher.group(7)));
  }

  /**
   * Returns the fields before the full name, for a line that a line break inside the full name or
   * description has cut off. The full name and description are null.
   */
  public static Optional<Fields> parseCutOff(String line) {
    Matcher matcher = CUT_OFF_LINE.matcher(line);
    return matcher.matches() ? Optional.of(fields(matcher, null, null)) : Optional.empty();
  }

  private static Fields fields(Matcher matcher, String fullName, String description) {
    String action = matcher.group(3);
    return new Fields(
        matcher.group(1),
        matcher.group(2),
        "COPY".equalsIgnoreCase(action) ? "DUPLICATE" : action,
        matcher.group(4),
        matcher.group(5),
        fullName,
        description);
  }

  public record Fields(
      String timestamp,
      String domain,
      String action,
      String data,
      String username,
      String fullName,
      String description) {}
}
