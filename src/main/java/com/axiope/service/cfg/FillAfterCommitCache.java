package com.axiope.service.cfg;

import org.springframework.cache.Cache;
import org.springframework.cache.transaction.TransactionAwareCacheDecorator;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A cache for {@code @Cacheable} reads whose writer puts the new value after its commit. Like
 * {@link TransactionAwareCacheDecorator}, a read's put waits for its transaction to commit; unlike
 * it, the put then only fills an empty entry. So a read that loaded a value before a save committed
 * cannot replace the value the save put afterwards.
 */
class FillAfterCommitCache extends TransactionAwareCacheDecorator {

  FillAfterCommitCache(Cache targetCache) {
    super(targetCache);
  }

  @Override
  public void put(Object key, Object value) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      getTargetCache().putIfAbsent(key, value);
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            getTargetCache().putIfAbsent(key, value);
          }
        });
  }
}
