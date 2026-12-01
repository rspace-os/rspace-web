package com.researchspace.service.impl;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.axiope.search.IFileIndexer;
import com.researchspace.dao.TextSearchDao;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

@ExtendWith(MockitoExtension.class)
public class LuceneSearchIndexInitialisorTest {
  private @Mock TextSearchDao searchDao;
  private @Mock IFileIndexer indexer;
  private LuceneSearchIndexInitialisor luceneInit;

  @BeforeEach
  public void setUp() throws Exception {
    luceneInit = new LuceneSearchIndexInitialisor();
    luceneInit.setIndexer(indexer);
    luceneInit.setTextDao(searchDao);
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

  // an empty cell means the property isn't set
  @ParameterizedTest(name = "old={0}, db={1}, attachment={2}")
  @CsvSource({
    "true,  ,      ,      true,  true",
    "false, ,      ,      false, false",
    "true,  false, ,      false, true",
    "true,  ,      false, true,  false",
    "false, true,  ,      true,  false",
    "false, ,      true,  false, true",
    "false, true,  true,  true,  true",
    "true,  false, false, false, false",
  })
  public void onAppStartupRebuildsIndexesPerPropertyFallingBackToOldOne(
      String old,
      String db,
      String attachment,
      boolean expectDbRebuild,
      boolean expectAttachmentRebuild)
      throws Exception {
    Map<String, Object> properties = new HashMap<>();
    properties.put("rs.indexOnstartup", old);
    if (db != null) {
      properties.put("rs.db.indexOnstartup", db);
    }
    if (attachment != null) {
      properties.put("rs.attachment.indexOnstartup", attachment);
    }

    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context
          .getEnvironment()
          .getPropertySources()
          .addFirst(new MapPropertySource("test", properties));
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
}
