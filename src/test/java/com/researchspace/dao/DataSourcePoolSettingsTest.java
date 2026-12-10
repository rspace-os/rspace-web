package com.researchspace.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.testutils.WithSpringContext;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;

@ContextConfiguration(locations = "classpath:applicationContext-resources.xml")
@WithSpringContext
class DataSourcePoolSettingsTest {

  private @Autowired BasicDataSource dataSource;

  @Test
  void validatesIdleConnectionsInsteadOfEveryBorrow() {
    assertFalse(dataSource.getTestOnBorrow(), "a borrow must not cost a validation round trip");
    assertTrue(dataSource.getTestWhileIdle());
    assertTrue(
        dataSource.getTimeBetweenEvictionRunsMillis() > 0,
        "testWhileIdle only runs when the evictor runs");
    assertEquals(-1, dataSource.getNumTestsPerEvictionRun(), "every idle connection, every run");
    assertTrue(dataSource.getValidationQueryTimeout() > 0);
  }

  @Test
  void keepsAWarmFloorOfIdleConnections() {
    assertEquals(8, dataSource.getMinIdle());
    assertTrue(dataSource.getMinIdle() <= dataSource.getMaxIdle());
    assertEquals(600_000, dataSource.getMinEvictableIdleTimeMillis());
  }

  @Test
  void capsThePreparedStatementCachePerConnection() {
    assertTrue(dataSource.isPoolPreparedStatements());
    assertTrue(dataSource.getMaxOpenPreparedStatements() > 0, "unbounded by default");
  }
}
