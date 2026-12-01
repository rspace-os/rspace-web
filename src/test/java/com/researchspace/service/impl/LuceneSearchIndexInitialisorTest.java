package com.researchspace.service.impl;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.axiope.search.IFileIndexer;
import com.researchspace.dao.TextSearchDao;
import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

@ExtendWith(MockitoExtension.class)
public class LuceneSearchIndexInitialisorTest {
  private @Mock TextSearchDao searchDao;
  private @Mock IFileIndexer indexer;
  private LuceneSearchIndexInitialisor luceneInit;

  @BeforeEach
  public void setUp() throws Exception {
    luceneInit = new LuceneSearchIndexInitialisor(searchDao, indexer, "true", "true");
  }

  @Test
  public void onInitialAppDeploymentInitialisesIndex() throws IOException {
    luceneInit.onInitialAppDeployment();
    verify(indexer).init(true);
  }

  @Test
  public void onAppVersionUpdateDoesntInitIndex() throws IOException {
    luceneInit.onAppVersionUpdate();
    verify(indexer, never()).init(true);
  }

  @Test
  public void onAppStartupRebuildsDatabaseIndexBeforeAttachments() throws Exception {
    luceneInit.onAppStartup(null);

    InOrder inOrder = inOrder(searchDao, indexer);
    inOrder.verify(searchDao).indexText();
    inOrder.verify(indexer).init(true);
    inOrder.verify(indexer).indexFileStore(false);
  }

  @Test
  public void interruptedDatabaseRebuildStillRebuildsAttachments() throws Exception {
    doThrow(new InterruptedException()).when(searchDao).indexText();

    luceneInit.onAppStartup(null);

    verify(indexer).init(true);
    verify(indexer).indexFileStore(false);
  }

  // Columns are deployment.properties values (empty: not set); defaultDeployment.properties sets
  // rs.indexOnstartup=true. Two lenient placeholder configurers, as in
  // applicationContext-resources.xml, resolve them.
  @ParameterizedTest(name = "old={0}, db={1}, attachment={2}")
  @CsvSource({
    "     , ,      ,      true,  true",
    "false, ,      ,      false, false",
    "false, true,  ,      true,  false",
    "false, ,      true,  false, true",
    "true,  false, ,      false, true",
    "     , ,      false, true,  false",
  })
  public void onAppStartupRebuildsIndexesPerPropertyFallingBackToOldOne(
      String old,
      String db,
      String attachment,
      boolean expectDbRebuild,
      boolean expectAttachmentRebuild)
      throws Exception {
    Properties deployment = new Properties();
    putIfSet(deployment, "rs.indexOnstartup", old);
    putIfSet(deployment, "rs.db.indexOnstartup", db);
    putIfSet(deployment, "rs.attachment.indexOnstartup", attachment);
    Properties defaults = new Properties();
    defaults.setProperty("rs.indexOnstartup", "true");

    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      // only the properties above count, not -D options or environment variables of the test JVM
      MutablePropertySources sources = context.getEnvironment().getPropertySources();
      sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
      sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
      context.registerBean(
          "deploymentProperties",
          PropertySourcesPlaceholderConfigurer.class,
          () -> placeholderConfigurer(deployment, -1));
      context.registerBean(
          "defaultProperties",
          PropertySourcesPlaceholderConfigurer.class,
          () -> placeholderConfigurer(defaults, 0));
      context.registerBean(TextSearchDao.class, () -> searchDao);
      context.registerBean(IFileIndexer.class, () -> indexer);
      context.registerBean(LuceneSearchIndexInitialisor.class);
      context.refresh();

      context.getBean(LuceneSearchIndexInitialisor.class).onAppStartup(context);
    }

    verify(searchDao, times(expectDbRebuild ? 1 : 0)).indexText();
    verify(indexer, times(expectAttachmentRebuild ? 1 : 0)).init(true);
    verify(indexer, times(expectAttachmentRebuild ? 1 : 0)).indexFileStore(false);
  }

  private static void putIfSet(Properties properties, String key, String value) {
    if (value != null) {
      properties.setProperty(key, value);
    }
  }

  private static PropertySourcesPlaceholderConfigurer placeholderConfigurer(
      Properties properties, int order) {
    PropertySourcesPlaceholderConfigurer configurer = new PropertySourcesPlaceholderConfigurer();
    configurer.setProperties(properties);
    configurer.setOrder(order);
    configurer.setIgnoreUnresolvablePlaceholders(true);
    return configurer;
  }
}
