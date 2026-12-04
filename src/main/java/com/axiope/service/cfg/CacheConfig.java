package com.axiope.service.cfg;

import com.researchspace.CacheNames;
import java.io.IOException;
import java.net.URI;
import java.util.Set;
import javax.cache.Caching;
import javax.cache.spi.CachingProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.jcache.JCacheCacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/**
 * Configure caching settings. <br>
 * Caching is defined in ehcache.xml </br/>
 *
 * <p>To override:
 *
 * <ul>
 *   <li>Set a deployment property named after the cache, prefixed with 'cache'
 *   <li>Add a new injected property value
 *   <li>Set into the cache configuration
 * </ul>
 *
 * Runtime cache sizes can be viewed in JavaMelody Monitoring page
 */
@Configuration
@EnableCaching
public class CacheConfig {
  private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

  /** Caches whose reads use {@code @Cacheable(sync = true)} and whose writers only evict. */
  private static final Set<String> COMMIT_ORDERED =
      Set.of(CacheNames.USER_PREFERENCE, CacheNames.INTEGRATION_INFO);

  @Value("${cache.apply:true}")
  private String useCacheStr = "true";

  /**
   * Gets Spring CacheManage ( ehcache) or a no-op manager depending on value of deployment property
   * 'cache.apply'
   *
   * @return
   */
  @Bean
  public CacheManager cacheManager(
      @Autowired EhCacheConfigurer configurer, @Autowired CacheWriteSequence writes) {
    Boolean useCache = Boolean.parseBoolean(useCacheStr);
    if (useCache) {
      javax.cache.CacheManager jCacheManager = jCacheManager();
      configurer.configure(jCacheManager);
      return new JCacheCacheManager(jCacheManager) {
        @Override
        protected Cache decorateCache(Cache cache) {
          return COMMIT_ORDERED.contains(cache.getName())
              ? new CommitOrderedCache(cache, writes)
              : cache;
        }
      };
    } else {
      return new NoOpCacheManager();
    }
  }

  /** Registered on the transaction manager in applicationContext-service.xml. */
  @Bean
  public CacheWriteSequence cacheWriteSequence() {
    return new CacheWriteSequence();
  }

  @Bean
  EhCacheConfigurer ehCacheConfigurer() {
    return new EhCacheConfigurer();
  }

  // Empty destroyMethod stops Spring calling close() on context shutdown: the Ehcache provider
  // returns one shared CacheManager per (classloader, config URI), and Hibernate's L2 cache uses
  // the same instance (see applicationContext-dao.xml), so the provider owns its lifecycle.
  @Bean(destroyMethod = "")
  javax.cache.CacheManager jCacheManager() {
    CachingProvider provider = Caching.getCachingProvider();
    URI configUri = getEhcacheConfigUri();
    if (configUri != null) {
      try {
        return provider.getCacheManager(configUri, getClass().getClassLoader());
      } catch (RuntimeException e) {
        log.warn("Unable to load ehcache.xml; falling back to default JCache manager", e);
      }
    }
    return provider.getCacheManager();
  }

  private URI getEhcacheConfigUri() {
    try {
      return new ClassPathResource("ehcache.xml").getURI();
    } catch (IOException e) {
      log.warn("Unable to locate ehcache.xml; using default JCache manager", e);
      return null;
    }
  }
}
