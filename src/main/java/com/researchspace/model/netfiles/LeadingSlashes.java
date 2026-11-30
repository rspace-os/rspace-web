package com.researchspace.model.netfiles;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * How many slashes a filesystem path starts with: what its normalised form ({@link
 * NfsFieldLink#normalisePath}) leaves out, and what can make a client open another file.
 */
public enum LeadingSlashes {
  NONE,
  ONE,
  MORE;

  public static LeadingSlashes of(String path) {
    return path.startsWith("//") ? MORE : path.startsWith("/") ? ONE : NONE;
  }

  /** The normalised path spelled with these leading slashes. */
  public String spell(String normalisedPath) {
    return "/".repeat(ordinal()) + normalisedPath;
  }

  /**
   * An HQL condition, starting with {@code and}, keeping the links whose path, the filestore path
   * {@code basePath} as {@link NfsFileStore#getAbsolutePath} uses it followed by {@code
   * relativePath}, is spelled with one of {@code spellings}; empty when that is every spelling.
   * Both arguments are concatenated into the query, so they must be fixed HQL expressions, never
   * user input.
   */
  public static String hqlCondition(
      String basePath, String relativePath, Set<LeadingSlashes> spellings) {
    if (spellings == null || spellings.size() == values().length) {
      return "";
    }
    // as NfsFileStore.validateTargetPath, trim the base, then drop one trailing slash from any
    // base but "/": a base saved as "//" or "/ " is used as "/"
    // only spaces are trimmed here; Java's trim() also strips tabs and line breaks, which only
    // the API can save
    String trimmed = "trim(trailing ' ' from " + basePath + ")";
    String usedBase =
        String.format(
            "case when length(%1$s) > 1 and %1$s like '%%/'"
                + " then substring(%1$s, 1, length(%1$s) - 1) else coalesce(%1$s, '') end",
            trimmed);
    String path = "concat(" + usedBase + ", " + relativePath + ")";
    return spellings.stream()
        .map(spelling -> spelling.hql(path))
        .collect(Collectors.joining(" or ", " and (", ")"));
  }

  private String hql(String path) {
    return switch (this) {
      case NONE -> path + " not like '/%'";
      case ONE -> "(" + path + " like '/%' and " + path + " not like '//%')";
      case MORE -> path + " like '//%'";
    };
  }
}
