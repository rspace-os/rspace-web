package com.researchspace.api.v1.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.api.v1.service.ApiFieldsHelper;
import com.researchspace.api.v1.service.RecordApiManager;
import com.researchspace.model.User;
import com.researchspace.model.record.FormType;
import com.researchspace.model.record.RSForm;
import com.researchspace.service.FormManager;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.validation.BeanPropertyBindingResult;

@ExtendWith(MockitoExtension.class)
class DocumentsApiControllerLockTest {

  @Mock private FormManager formMgr;
  @Mock private ApiFieldsHelper apiFieldsHelper;
  @Mock private RecordApiManager recordApiMgr;
  @InjectMocks private DocumentsApiController controller;

  @Test
  void createForOneUserDoesNotWaitForAnotherUsersCreate() throws Exception {
    User userA = user("userA", 1L);
    User userB = user("userB", 2L);
    CountDownLatch aEntered = new CountDownLatch(1);
    CountDownLatch releaseA = new CountDownLatch(1);
    CountDownLatch bEntered = new CountDownLatch(1);
    when(formMgr.retrieveFormForApiForm(any(), any(), eq(FormType.NORMAL)))
        .thenReturn(new RSForm());
    when(recordApiMgr.createNewDocument(any(), any(), eq(userA)))
        .thenAnswer(
            invocation -> {
              aEntered.countDown();
              releaseA.await(10, SECONDS);
              return 10L;
            });
    when(recordApiMgr.createNewDocument(any(), any(), eq(userB)))
        .thenAnswer(
            invocation -> {
              bEntered.countDown();
              return 20L;
            });

    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> createA = executor.submit(() -> createIgnoringLookupFailure(userA));
      assertTrue(aEntered.await(5, SECONDS), "user A never reached the manager");
      Future<?> createB = executor.submit(() -> createIgnoringLookupFailure(userB));

      boolean bReachedManager = bEntered.await(5, SECONDS);

      releaseA.countDown();
      createA.get(10, SECONDS);
      createB.get(10, SECONDS);
      assertTrue(bReachedManager, "user B's create waited for user A's create");
    } finally {
      releaseA.countDown();
      executor.shutdownNow();
    }
  }

  // only reaching the manager matters: reading the created document back hits unmocked services
  private void createIgnoringLookupFailure(User user) {
    ApiDocument document = new ApiDocument();
    try {
      controller.createNewDocument(
          document, new BeanPropertyBindingResult(document, "apiDocument"), user);
    } catch (Exception ignored) {
      // expected: the read-back after the create is not stubbed
    }
  }

  private static User user(String username, Long id) {
    User user = new User(username);
    user.setId(id);
    return user;
  }
}
