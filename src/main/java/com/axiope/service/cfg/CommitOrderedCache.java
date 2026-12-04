package com.axiope.service.cfg;

import java.util.concurrent.Callable;
import org.springframework.cache.Cache;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A cache whose writers evict and whose readers fill, kept in commit order. Evictions wait for the
 * writer's commit. A read fills its entry after its own commit, and only if no write committed
 * since its transaction began (see {@link CacheWriteSequence}), so a read that loaded data before a
 * write committed cannot put that old value back after the write's eviction. Readers must use
 * {@code @Cacheable(sync = true)}, which loads through {@link #get(Object, Callable)}; writers
 * evict, since a put could replace a newer value.
 */
class CommitOrderedCache implements Cache {

  private final Cache target;
  private final CacheWriteSequence writes;

  CommitOrderedCache(Cache target, CacheWriteSequence writes) {
    this.target = target;
    this.writes = writes;
  }

  @Override
  public String getName() {
    return target.getName();
  }

  @Override
  public Object getNativeCache() {
    return target.getNativeCache();
  }

  @Override
  public ValueWrapper get(Object key) {
    return target.get(key);
  }

  @Override
  public <T> T get(Object key, Class<T> type) {
    return target.get(key, type);
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T> T get(Object key, Callable<T> valueLoader) {
    ValueWrapper cached = target.get(key);
    if (cached != null) {
      return (T) cached.get();
    }
    long readStart = writes.readStart();
    T value;
    try {
      value = valueLoader.call();
    } catch (Exception e) {
      throw new ValueRetrievalException(key, valueLoader, e);
    }
    afterCommit(() -> writes.fillIfCurrent(readStart, () -> target.putIfAbsent(key, value)));
    return value;
  }

  @Override
  public void put(Object key, Object value) {
    throw new UnsupportedOperationException(
        getName() + " is filled by reads only; evict the entry instead");
  }

  @Override
  public void evict(Object key) {
    afterCommit(() -> writes.write(() -> target.evict(key)));
  }

  @Override
  public void clear() {
    afterCommit(() -> writes.write(target::clear));
  }

  private static void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            action.run();
          }
        });
  }
}
