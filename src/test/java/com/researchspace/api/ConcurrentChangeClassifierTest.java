package com.researchspace.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class ConcurrentChangeClassifierTest {

  @Test
  void findsANestedSqlErrorCode() {
    var failure =
        new IllegalStateException(
            "outer", new RuntimeException("inner", new SQLException("x", "HY000", 1205)));

    assertTrue(ConcurrentChangeClassifier.hasSqlErrorCode(failure, 1213, 1205));
    assertFalse(ConcurrentChangeClassifier.hasSqlErrorCode(failure, 1020));
  }

  @Test
  void stopsOnSelfReferencingAndCyclicChains() {
    RuntimeException selfCaused =
        new RuntimeException("self") {
          @Override
          public synchronized Throwable getCause() {
            return this;
          }
        };
    RuntimeException first = new RuntimeException("first");
    RuntimeException second = new RuntimeException("second", first);
    first.initCause(second);

    assertFalse(ConcurrentChangeClassifier.hasSqlErrorCode(selfCaused, 1020));
    assertFalse(ConcurrentChangeClassifier.hasSqlErrorCode(first, 1020));
  }
}
