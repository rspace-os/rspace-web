package com.researchspace.dao.hibernate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.dao.BaseDaoTestCase;
import org.hibernate.cfg.Configuration;
import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.api.Test;

public class HibernateConfigurationTest extends BaseDaoTestCase {

  // ORM 7.4 dropped the MySQL/MariaDB dialect default of 2. Without a limit the eager to-one graph
  // in Inventory is fetched in one query with more joins than MariaDB's 61-table limit. ORM 6.4
  // still supplies the default, so check the explicit setting as well as the effective value.
  @Test
  public void maximumFetchDepthIsTwo() {
    assertEquals(
        "2",
        new Configuration()
            .configure("hibernate.cfg.xml")
            .getProperty("hibernate.max_fetch_depth"));
    assertEquals(2, sessionFactoryImplementor().getSessionFactoryOptions().getMaximumFetchDepth());
  }

  // Connector/J 8 cannot report a MariaDB version Hibernate can use, so the dialect pins it.
  @Test
  public void dialectRunsAsMariaDb106() {
    DatabaseVersion version =
        sessionFactoryImplementor().getJdbcServices().getDialect().getVersion();
    assertEquals(
        "10.6", version.getDatabaseMajorVersion() + "." + version.getDatabaseMinorVersion());
  }

  private SessionFactoryImplementor sessionFactoryImplementor() {
    return sessionFactory.unwrap(SessionFactoryImplementor.class);
  }
}
