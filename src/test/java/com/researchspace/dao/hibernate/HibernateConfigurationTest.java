package com.researchspace.dao.hibernate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.dao.BaseDaoTestCase;
import com.researchspace.model.resourceaccess.ResourceAccess;
import com.researchspace.model.resourceaccess.ResourceRoleAssignment;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.Metamodel;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.cfg.Configuration;
import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.query.Query;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class HibernateConfigurationTest extends BaseDaoTestCase {
  @Autowired EntityManagerFactory emf;

  @Test
  public void testColumnMapping() throws Exception {

    Session session = sessionFactory.getCurrentSession();
    try {
      Metamodel model = emf.getMetamodel();

      for (EntityType<?> o : model.getEntities()) {

        Class<?> className = o.getJavaType();
        String name = o.getName();
        // emf doesn't pick up hibernate-envers entities
        if (name.endsWith("AUD") || name.endsWith("DefaultRevisionEntity")) {
          continue;
        }
        try {
          log.info("Trying select * from: " + name);
          Query<?> q = session.createQuery("from " + name, className);
          q.list();
          log.debug("ok: " + name);
        } catch (Exception e) {
          log.warn("Failed for entity {} of class {}", name, className);
        }
      }
    } finally {
      //	session.close();
    }
  }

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

  @Test
  public void resourceAccessEntitiesAreMapped() {
    Metamodel model = emf.getMetamodel();

    List.of(ResourceAccess.class, ResourceRoleAssignment.class).forEach(model::entity);
  }
}
