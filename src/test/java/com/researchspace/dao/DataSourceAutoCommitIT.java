package com.researchspace.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Pooled connections are handed out in manual-commit mode; only committed work is kept. */
class DataSourceAutoCommitIT extends RealTransactionSpringTestBase {

  private static final String TABLE = "AutoCommitProbe";

  private JdbcTemplate jdbc;
  private TransactionTemplate tx;

  @BeforeEach
  void createProbeTable() throws SQLException {
    jdbc = new JdbcTemplate(dataSource);
    tx = new TransactionTemplate(getTxMger());
    executeOnFreshConnection("CREATE TABLE IF NOT EXISTS " + TABLE + " (id INT PRIMARY KEY)");
  }

  @AfterEach
  void dropProbeTable() throws SQLException {
    executeOnFreshConnection("DROP TABLE IF EXISTS " + TABLE);
  }

  @Test
  void borrowedConnectionHasAutoCommitOffOnTheServer() throws SQLException {
    try (Connection connection = dataSource.getConnection()) {
      assertFalse(connection.getAutoCommit());
      assertEquals(0, serverAutoCommit(connection));
    }
  }

  @Test
  void connectionReturnedWithAutoCommitOnIsHandedOutWithItOff() throws SQLException {
    try (Connection connection = dataSource.getConnection()) {
      connection.setAutoCommit(true);
    }
    try (Connection connection = dataSource.getConnection()) {
      assertEquals(0, serverAutoCommit(connection));
    }
  }

  @Test
  void committedWriteIsSeenFromAFreshConnection() throws SQLException {
    tx.executeWithoutResult(status -> jdbc.update("INSERT INTO " + TABLE + " VALUES (1)"));
    assertEquals(1, countOnFreshConnection());
  }

  @Test
  void rolledBackWriteIsNotSeenFromAFreshConnection() throws SQLException {
    tx.executeWithoutResult(
        status -> {
          jdbc.update("INSERT INTO " + TABLE + " VALUES (1)");
          status.setRollbackOnly();
        });
    assertEquals(0, countOnFreshConnection());
  }

  @Test
  void writeOutsideATransactionIsRolledBackWhenTheConnectionReturns() throws SQLException {
    jdbc.update("INSERT INTO " + TABLE + " VALUES (1)");
    assertEquals(0, countOnFreshConnection());
    // LIFO pool: this reuses the connection that wrote, which sees the row unless rolled back
    assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + TABLE, Integer.class));
  }

  private static int serverAutoCommit(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery("SELECT @@autocommit")) {
      rs.next();
      return rs.getInt(1);
    }
  }

  /** A connection opened outside the pool, so pool state cannot affect what it sees. */
  private Connection freshConnection() throws SQLException {
    BasicDataSource pool = (BasicDataSource) dataSource;
    return DriverManager.getConnection(pool.getUrl(), pool.getUsername(), pool.getPassword());
  }

  private int countOnFreshConnection() throws SQLException {
    try (Connection connection = freshConnection();
        Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + TABLE)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private void executeOnFreshConnection(String sql) throws SQLException {
    try (Connection connection = freshConnection();
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }
}
