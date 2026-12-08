package com.researchspace.service.impl;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import com.google.common.util.concurrent.Striped;
import com.researchspace.model.User;
import com.researchspace.model.record.Folder;
import com.researchspace.service.FolderManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ApiUploadTargetFolderLocatorTest {

  @Mock private FolderManager folderManager;
  @InjectMocks private ApiUploadTargetFolderLocator locator;

  @Test
  void sameUserCallsAreSerialised() throws Exception {
    User user = user("user", 1L);
    Folder inbox = new Folder();
    AtomicInteger inside = new AtomicInteger();
    AtomicInteger maxInside = new AtomicInteger();
    when(folderManager.getApiUploadTargetFolder(eq(""), eq(user), isNull()))
        .thenAnswer(
            invocation -> {
              maxInside.accumulateAndGet(inside.incrementAndGet(), Math::max);
              Thread.sleep(20);
              inside.decrementAndGet();
              return inbox;
            });

    int threads = 8;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Folder>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(
            executor.submit(
                () -> {
                  start.await();
                  return locator.getApiUploadTargetFolder("", user, null);
                }));
      }
      start.countDown();
      for (Future<Folder> result : results) {
        assertSame(inbox, result.get(10, SECONDS));
      }
    } finally {
      start.countDown();
      executor.shutdownNow();
    }

    assertEquals(1, maxInside.get());
  }

  @Test
  void differentUsersRunInParallel() throws Exception {
    User userA = user("userA", 1L);
    User userB = user("userB", idOnAnotherStripeThan(1L));
    CountDownLatch aEntered = new CountDownLatch(1);
    CountDownLatch releaseA = new CountDownLatch(1);
    when(folderManager.getApiUploadTargetFolder(eq(""), eq(userA), isNull()))
        .thenAnswer(
            invocation -> {
              aEntered.countDown();
              releaseA.await(10, SECONDS);
              return new Folder();
            });
    Folder inboxB = new Folder();
    when(folderManager.getApiUploadTargetFolder(eq(""), eq(userB), isNull())).thenReturn(inboxB);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<Folder> lookupA =
          executor.submit(() -> locator.getApiUploadTargetFolder("", userA, null));
      assertTrue(aEntered.await(5, SECONDS));
      Future<Folder> lookupB =
          executor.submit(() -> locator.getApiUploadTargetFolder("", userB, null));

      assertSame(inboxB, lookupB.get(5, SECONDS));
      releaseA.countDown();
      lookupA.get(10, SECONDS);
    } finally {
      releaseA.countDown();
      executor.shutdownNow();
    }
  }

  // users that share a stripe wait for each other by design
  private static long idOnAnotherStripeThan(long id) {
    Striped<Lock> probe = Striped.lock(ApiUploadTargetFolderLocator.LOCK_STRIPES);
    long other = id + 1;
    while (probe.get(other) == probe.get(id)) {
      other++;
    }
    return other;
  }

  private static User user(String username, Long id) {
    User user = new User(username);
    user.setId(id);
    return user;
  }
}
