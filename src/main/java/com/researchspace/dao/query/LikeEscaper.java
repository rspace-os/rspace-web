package com.researchspace.dao.query;

/** Escapes values used with SQL {@code LIKE ... ESCAPE '!'} expressions. */
public final class LikeEscaper {

  private LikeEscaper() {}

  public static String escape(String value) {
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  /** Escapes the value and wraps it in {@code %} so it matches anywhere in the column. */
  public static String containsPattern(String value) {
    return "%" + escape(value) + "%";
  }
}
