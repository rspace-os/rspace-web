package com.axiope.service.cfg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class CommitOrderedCacheTest {
  private final CacheWriteSequence writes = new CacheWriteSequence();
  private final Cache target = new ConcurrentMapCache("target");
  private final CommitOrderedCache cache = new CommitOrderedCache(target, writes);

  @AfterEach
  void endTransaction() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void aReadFillsOnlyWhenItsTransactionCommits() {
    begin();
    assertEquals("loaded", cache.get("key", () -> "loaded"));
    assertNull(target.get("key"));
    commit();
    assertEquals("loaded", target.get("key", String.class));
  }

  @Test
  void aRolledBackReadDoesNotFill() {
    begin();
    cache.get("key", () -> "loaded");
    TransactionSynchronizationManager.clearSynchronization();
    assertNull(target.get("key"));
  }

  @Test
  void aReadThatBeganBeforeAWriteCommittedDoesNotFill() {
    begin();
    // another request's write commits after this transaction began
    CompletableFuture.runAsync(() -> cache.evict("key")).join();
    cache.get("key", () -> "read before the write");
    commit();
    assertNull(target.get("key"));
  }

  @Test
  void aHitReturnsTheCachedValueWithoutLoading() {
    target.put("key", "cached");
    begin();
    assertEquals(
        "cached",
        cache.get(
            "key",
            () -> {
              throw new AssertionError("loaded despite a hit");
            }));
  }

  @Test
  void writesEvictOnlyWhenTheirTransactionCommits() {
    target.put("key", "old");
    target.put("other", "old");
    begin();
    cache.evict("key");
    assertEquals("old", target.get("key", String.class));
    commit();
    assertNull(target.get("key"));
    assertEquals("old", target.get("other", String.class));

    begin();
    cache.clear();
    assertEquals("old", target.get("other", String.class));
    commit();
    assertNull(target.get("other"));
  }

  @Test
  void outsideATransactionReadsFillAndWritesEvictAtOnce() {
    cache.get("key", () -> "loaded");
    assertEquals("loaded", target.get("key", String.class));
    cache.evict("key");
    assertNull(target.get("key"));
  }

  @Test
  void putIsRefusedBecauseItCouldReplaceANewerValue() {
    assertThrows(UnsupportedOperationException.class, () -> cache.put("key", "value"));
  }

  private void begin() {
    writes.beforeBegin(null);
    TransactionSynchronizationManager.initSynchronization();
    writes.afterBegin(null, null);
  }

  private void commit() {
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
    TransactionSynchronizationManager.clearSynchronization();
  }
}
