package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.dao.hibernate.FieldDaoHibernate;
import com.researchspace.model.User;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.field.Field;
import com.researchspace.model.record.IconEntity;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.net.URI;
import java.util.List;
import java.util.function.Function;
import javax.cache.Cache;
import javax.cache.CacheManager;
import javax.cache.Caching;
import javax.cache.spi.CachingProvider;
import org.ehcache.config.ResourceType;
import org.ehcache.config.SizedResourcePool;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.stat.CacheRegionStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Exercises the production Hibernate second-level cache stack: {@code JCacheRegionFactory} backed
 * by EhCache 3 configured from {@code ehcache.xml}, using the same {@code hibernate.javax.cache.*}
 * settings as {@code applicationContext-dao.xml}.
 *
 * <p>The shared test {@code SessionFactory} disables L2 ({@code NoCachingRegionFactory}) to avoid
 * JCache CacheManager lifecycle conflicts between Spring test contexts, so these tests build a
 * dedicated {@code SessionFactory} with the production cache settings against the test database.
 *
 * <p>Besides hit/miss behaviour this guards the config wiring itself: with a wrong provider/uri
 * key, hibernate-jcache silently falls back to an empty default CacheManager and every region
 * becomes an untuned create-warn default, ignoring all of {@code ehcache.xml}.
 */
public class SecondLevelCacheTestIT extends RealTransactionSpringTestBase {

  private static final String EHCACHE3_PROVIDER = "org.ehcache.jsr107.EhcacheCachingProvider";
  private static final String ICON_REGION = "com.researchspace.model.record.IconEntity";

  private @Autowired DocumentHTMLPreviewHandler previewer;

  private SessionFactory l2SessionFactory;

  @BeforeEach
  public void setUpL2SessionFactory() throws Exception {
    super.setUp();
    StandardServiceRegistryBuilder registryBuilder =
        new StandardServiceRegistryBuilder()
            .applySetting(AvailableSettings.DATASOURCE, dataSource)
            .applySetting(AvailableSettings.USE_SECOND_LEVEL_CACHE, "true")
            .applySetting(AvailableSettings.USE_QUERY_CACHE, "true")
            .applySetting(AvailableSettings.CURRENT_SESSION_CONTEXT_CLASS, "thread")
            .applySetting(
                AvailableSettings.CACHE_REGION_FACTORY,
                "org.hibernate.cache.jcache.JCacheRegionFactory")
            .applySetting("hibernate.javax.cache.provider", EHCACHE3_PROVIDER)
            .applySetting("hibernate.javax.cache.uri", "ehcache.xml")
            .applySetting(AvailableSettings.GENERATE_STATISTICS, "true")
            .applySetting("hibernate.search.enabled", "false");
    // Inherit the shared test SessionFactory's explicit dialect: Hibernate's metadata-based
    // dialect detection fails on DB versions newer than it knows (e.g. MariaDB 12 on
    // Hibernate 6.4), which is why the rest of the stack never relies on it.
    Object dialect = sessionFactory.getProperties().get(AvailableSettings.DIALECT);
    if (dialect != null) {
      registryBuilder.applySetting(AvailableSettings.DIALECT, dialect);
    }
    StandardServiceRegistry registry = registryBuilder.build();
    l2SessionFactory =
        new MetadataSources(registry)
            .addAnnotatedClass(IconEntity.class)
            .buildMetadata()
            .buildSessionFactory();
  }

  @AfterEach
  public void tearDownL2SessionFactory() throws Exception {
    if (l2SessionFactory != null) {
      // closes the JCache CacheManager the region factory resolved (releaseFromUse)
      l2SessionFactory.close();
    }
    contentInitializer.setCustomInitActive(true);
    super.tearDown();
  }

  @Test
  public void secondLevelCacheServesEntityReadsAcrossSessions() {
    Long id = saveIconEntity();
    try {
      l2SessionFactory.getCache().evictAllRegions();
      Statistics stats = l2SessionFactory.getStatistics();
      stats.clear();

      inL2Transaction(session -> session.get(IconEntity.class, id));
      assertEquals(
          1, stats.getSecondLevelCacheMissCount(), "first read in a fresh session must miss");
      assertEquals(1, stats.getSecondLevelCachePutCount(), "first read must populate the region");

      inL2Transaction(session -> session.get(IconEntity.class, id));
      assertEquals(
          1,
          stats.getSecondLevelCacheHitCount(),
          "second read in a fresh session must be served from L2");
    } finally {
      deleteIconEntity(id);
    }
  }

  @Test
  public void hibernateRegionsAreBackedByEhcacheXmlConfiguration() throws Exception {
    Long id = saveIconEntity();
    try {
      l2SessionFactory.getCache().evictAllRegions();
      inL2Transaction(session -> session.get(IconEntity.class, id));

      // Resolve the CacheManager exactly as JCacheRegionFactory does (same uri + classloader
      // yields the same instance) and verify Hibernate's region is the ehcache.xml-configured
      // cache, not a create-warn default in some other manager.
      CachingProvider provider = Caching.getCachingProvider(EHCACHE3_PROVIDER);
      URI uri = getClass().getClassLoader().getResource("ehcache.xml").toURI();
      CacheManager cacheManager = provider.getCacheManager(uri, provider.getDefaultClassLoader());
      Cache<Object, Object> iconRegion = cacheManager.getCache(ICON_REGION);
      assertNotNull(iconRegion, ICON_REGION + " region missing from the ehcache.xml CacheManager");

      SizedResourcePool heap =
          iconRegion
              .unwrap(org.ehcache.Cache.class)
              .getRuntimeConfiguration()
              .getResourcePools()
              .getPoolForResource(ResourceType.Core.HEAP);
      assertEquals(
          1000,
          heap.getSize(),
          "region must carry the ehcache.xml sizing, not a create-warn default");

      boolean hasEntry = iconRegion.iterator().hasNext();
      assertTrue(hasEntry, "Hibernate's L2 put must land in the ehcache.xml-configured region");
    } finally {
      deleteIconEntity(id);
    }
  }

  @Test
  public void cacheDocHtmlView() throws Exception {
    User any = createInitAndLoginAnyUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(any, "some text");
    DocHtmlPreview preview = previewer.generateHtmlPreview(doc.getId(), any);
    // should be cached; same instance
    assertTrue(preview == previewer.generateHtmlPreview(doc.getId(), any));
    // should trigger cache eviction of preview
    recordMgr.saveStructuredDocument(doc.getId(), any.getUsername(), true, new ErrorList());
    assertFalse(preview == previewer.generateHtmlPreview(doc.getId(), any));
  }

  @Test
  public void autosaveLogInsertKeepsEntityAndQueryCaches() throws Exception {
    User user = createInitAndLoginAnyUser();
    Field field = createBasicDocumentInRootFolderWithText(user, "autosave").getFields().get(0);
    Long iconId = saveIconEntity();
    try {
      l2SessionFactory.getCache().evictAllRegions();
      inL2Transaction(session -> session.get(IconEntity.class, iconId));
      inL2Transaction(this::findTestIconsCached);
      Statistics stats = l2SessionFactory.getStatistics();
      stats.clear();

      FieldDaoHibernate fieldDao = new FieldDaoHibernate();
      fieldDao.setSessionFactory(l2SessionFactory);
      Transaction autosave = l2SessionFactory.getCurrentSession().beginTransaction();
      int logRows;
      try {
        logRows = fieldDao.logAutosave(field, field);
        autosave.commit();
      } catch (RuntimeException e) {
        if (autosave.isActive()) {
          autosave.rollback();
        }
        throw e;
      }
      assertEquals(1, logRows);

      inL2Transaction(session -> session.get(IconEntity.class, iconId));
      inL2Transaction(this::findTestIconsCached);
      CacheRegionStatistics iconRegion = stats.getDomainDataRegionStatistics(ICON_REGION);
      assertEquals(0, iconRegion.getMissCount(), "autosave must not evict unrelated entities");
      assertTrue(iconRegion.getHitCount() > 0, "entity read must be served from L2");
      assertEquals(0, stats.getQueryCacheMissCount(), "autosave must not invalidate queries");
      assertEquals(1, stats.getQueryCacheHitCount(), "query must be served from the query cache");
    } finally {
      deleteIconEntity(iconId);
      inL2Transaction(
          session ->
              session
                  .createNativeQuery("delete from FieldAutosaveLog where fieldID = :fieldId")
                  .addSynchronizedQuerySpace("FieldAutosaveLog")
                  .setParameter("fieldId", field.getId())
                  .executeUpdate());
    }
  }

  private List<IconEntity> findTestIconsCached(Session session) {
    return session
        .createQuery("from IconEntity where imgName = :name", IconEntity.class)
        .setParameter("name", "l2-cache-test")
        .setCacheable(true)
        .list();
  }

  private Long saveIconEntity() {
    return inL2Transaction(
        session -> {
          IconEntity icon = new IconEntity();
          icon.setIconImage(new byte[] {1, 2, 3});
          icon.setImgName("l2-cache-test");
          icon.setImgType("png");
          icon.setParentId(1L);
          session.persist(icon);
          return icon.getId();
        });
  }

  private void deleteIconEntity(Long id) {
    inL2Transaction(
        session -> {
          IconEntity saved = session.get(IconEntity.class, id);
          if (saved != null) {
            session.remove(saved);
          }
          return null;
        });
  }

  private <T> T inL2Transaction(Function<Session, T> work) {
    try (Session session = l2SessionFactory.openSession()) {
      session.beginTransaction();
      try {
        T result = work.apply(session);
        session.getTransaction().commit();
        return result;
      } catch (RuntimeException e) {
        session.getTransaction().rollback();
        throw e;
      }
    }
  }
}
