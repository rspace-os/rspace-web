package com.researchspace.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.testutils.WithSpringContext;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;

@ContextConfiguration(locations = "classpath:applicationContext-resources.xml")
@WithSpringContext
class DataSourcePoolSettingsTest {

  private @Autowired BasicDataSource dataSource;

  @Test
  void validatesConnectionsOnBorrowAndWhileIdle() {
    assertTrue(
        dataSource.getTestOnBorrow(), "a dead connection must never be handed out to a request");
    assertTrue(dataSource.getTestWhileIdle());
    assertTrue(
        dataSource.getTimeBetweenEvictionRunsMillis() > 0,
        "testWhileIdle only runs when the evictor runs");
    assertEquals(-1, dataSource.getNumTestsPerEvictionRun(), "every idle connection, every run");
    assertTrue(dataSource.getValidationQueryTimeout() > 0);
  }

  @Test
  void keepsAWarmFloorOfIdleConnectionsByDefault() throws IOException {
    Properties defaults = new Properties();
    try (InputStream in =
        getClass().getResourceAsStream("/deployments/defaultDeployment.properties")) {
      assertNotNull(in, "deployments/defaultDeployment.properties not on classpath");
      defaults.load(in);
    }
    int productionMinIdle = Integer.parseInt(defaults.getProperty("jdbc.pool.minIdle"));

    assertEquals(8, productionMinIdle);
    assertTrue(productionMinIdle <= dataSource.getMaxIdle());
    assertEquals(600_000, dataSource.getMinEvictableIdleTimeMillis());
  }

  @Test
  void testContextsKeepNoIdleFloor() {
    assertEquals(
        0,
        dataSource.getMinIdle(),
        "the build sets jdbc.pool.minIdle=0 so cached test contexts fit in max_connections");
  }

  @Test
  void capsThePreparedStatementCachePerConnection() {
    assertTrue(dataSource.isPoolPreparedStatements());
    assertTrue(dataSource.getMaxOpenPreparedStatements() > 0, "unbounded by default");
  }

  @Test
  void handsOutConnectionsWithAutoCommitOff() {
    assertFalse(dataSource.getDefaultAutoCommit());
    assertFalse(dataSource.getAutoCommitOnReturn(), "otherwise every return sends SET autocommit");
    assertTrue(
        dataSource.getRollbackOnReturn(), "uncommitted work must not reach the next borrower");
  }
}
