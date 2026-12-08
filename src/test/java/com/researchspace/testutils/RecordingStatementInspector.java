package com.researchspace.testutils;

import java.util.ArrayList;
import java.util.List;
import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Records the SQL Hibernate prepares on the current thread between {@link #start()} and {@link
 * #stop()}; records nothing otherwise. Registered for every test session factory in
 * applicationContext-dao.xml.
 */
public class RecordingStatementInspector implements StatementInspector {

  private static final ThreadLocal<List<String>> RECORDED = new ThreadLocal<>();

  /** Starts recording on this thread, discarding anything recorded before. */
  public static void start() {
    RECORDED.set(new ArrayList<>());
  }

  /** Stops recording on this thread and returns the statements, in the order prepared. */
  public static List<String> stop() {
    List<String> recorded = RECORDED.get();
    RECORDED.remove();
    return recorded == null ? List.of() : recorded;
  }

  @Override
  public String inspect(String sql) {
    List<String> recorded = RECORDED.get();
    if (recorded != null) {
      recorded.add(sql);
    }
    return sql;
  }
}
