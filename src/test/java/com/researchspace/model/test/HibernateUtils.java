package com.researchspace.model.test;

import com.researchspace.dao.hibernate.RSpaceMariaDBDialect;
import com.researchspace.search.impl.RSpaceLuceneAnalysisConfigurer;
import java.util.Properties;
import org.hibernate.SessionFactory;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.Configuration;
import org.hibernate.cfg.Environment;
import org.hibernate.service.ServiceRegistry;

public class HibernateUtils {
  private static SessionFactory sessionFactory;

  public static SessionFactory getSessionFactory(String databaseName, Class<?>... clazzes) {
    try {
      Configuration configuration = createConfiguration(databaseName);
      for (Class<?> clazz : clazzes) {
        configuration.addAnnotatedClass(clazz);
      }
      doBuild(configuration);
    } catch (Exception e) {
      e.printStackTrace();
      throw new RuntimeException(e);
    }
    return sessionFactory;
  }

  private static void doBuild(Configuration configuration) {
    ServiceRegistry serviceRegistry =
        new StandardServiceRegistryBuilder().applySettings(configuration.getProperties()).build();
    sessionFactory = configuration.buildSessionFactory(serviceRegistry);
  }

  /** Builds a scratch-database URL on the server used by the Gradle database reset. */
  static String jdbcUrl(String dbName) {
    String server =
        System.getProperty(
            "jdbc.server.url", System.getProperty("jdbc.url.maven", "jdbc:mysql://localhost:3306"));
    return server.replaceFirst("/+$", "") + "/" + dbName;
  }

  private static Configuration createConfiguration(String dbName) {
    Configuration configuration = new Configuration();
    // Hibernate settings equivalent to hibernate.cfg.xml's properties
    Properties settings = new Properties();
    settings.put(Environment.DRIVER, "com.mysql.cj.jdbc.Driver");
    settings.put(Environment.URL, jdbcUrl(dbName) + "?useSSL=false");
    settings.put(Environment.USER, "rspacedbuser");
    settings.put(Environment.PASS, "rspacedbpwd");
    settings.put("hibernate.search.backend.type", "lucene");
    settings.put("hibernate.search.backend.directory.type", "local-filesystem");
    settings.put("hibernate.search.backend.directory.root", dbName);
    // Hibernate Search 7 bootstraps strictly: every analyzer and normalizer referenced by an
    // indexed entity must be defined or the SessionFactory build fails. Use the production
    // configurer so these tests fail when it stops matching the entity annotations.
    settings.put(
        "hibernate.search.backend.analysis.configurer",
        RSpaceLuceneAnalysisConfigurer.class.getName());

    // The dialect the app runs with. Unlike MySQLDialect it drops constraints with IF EXISTS, so
    // create-drop on an empty schema does not log a failed DDL statement for every foreign key.
    settings.put(Environment.DIALECT, RSpaceMariaDBDialect.class.getName());
    settings.put(Environment.MAX_FETCH_DEPTH, "2");
    // Off by default: with it on, one test class printed over 10 MB of SQL, which broke the CI
    // test report. Pass -Dhibernate.show_sql=true to see the statements.
    settings.put(Environment.SHOW_SQL, System.getProperty("hibernate.show_sql", "false"));
    settings.put(Environment.CURRENT_SESSION_CONTEXT_CLASS, "thread");
    settings.put(Environment.HBM2DDL_AUTO, "create-drop");
    // Off, as in the Spring test contexts: these tests do not exercise caching, and without
    // ehcache.xml Hibernate warns for every cached entity.
    settings.put(Environment.USE_SECOND_LEVEL_CACHE, "false");
    settings.put(
        Environment.CACHE_REGION_FACTORY, "org.hibernate.cache.internal.NoCachingRegionFactory");
    configuration.setProperties(settings);
    return configuration;
  }
}
