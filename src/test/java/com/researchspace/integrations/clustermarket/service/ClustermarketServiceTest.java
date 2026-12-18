package com.researchspace.integrations.clustermarket.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.integrations.clustermarket.client.ClustermarketClient;
import com.researchspace.integrations.clustermarket.model.ClustermarketBooking;
import com.researchspace.integrations.clustermarket.model.ClustermarketEquipment;
import com.researchspace.model.User;
import com.researchspace.testutils.TestFactory;
import java.net.SocketTimeoutException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLTransactionRollbackException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

@ExtendWith(MockitoExtension.class)
class ClustermarketServiceTest {
  private static final String TOKEN = "token";
  private static final Executor DIRECT = Runnable::run;

  @Mock private ClustermarketCacheManager cacheManager;
  @Mock private ClustermarketClient client;
  private final ObjectMapper mapper = new ObjectMapper();
  private final User user = TestFactory.createAnyUser("cmUser");
  private ClustermarketServiceImpl service;

  @BeforeEach
  void setUp() {
    service = new ClustermarketServiceImpl(client, cacheManager, DIRECT);
  }

  private JsonNode node(long id) {
    try {
      return mapper.readTree(json(id));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String json(long id) {
    return "{\"id\":\"" + id + "\"}";
  }

  private static ClustermarketBooking booking(long id) {
    return new ClustermarketBooking(id, json(id));
  }

  private static ClustermarketEquipment equipment(long id) {
    return new ClustermarketEquipment(id, json(id));
  }

  private static String[] ids(long... ids) {
    return LongStream.of(ids).mapToObj(Long::toString).toArray(String[]::new);
  }

  private static DataIntegrityViolationException duplicateKey() {
    return new DataIntegrityViolationException(
        "duplicate",
        new SQLIntegrityConstraintViolationException(
            "Duplicate entry '4' for key 'PRIMARY'", "23000", 1062));
  }

  private void stubBookingFetch(long id) {
    when(client.getBookingDetails(Long.toString(id), TOKEN)).thenReturn(node(id));
  }

  @SuppressWarnings("unchecked")
  private List<List<ClustermarketBooking>> savedBookings(int calls) {
    ArgumentCaptor<List<ClustermarketBooking>> saved = ArgumentCaptor.forClass(List.class);
    verify(cacheManager, times(calls)).saveBookings(saved.capture());
    return saved.getAllValues();
  }

  @Test
  void getBookingDetailsShouldFetchFromDBAndNotCallClustermarketIfAllDataInDB() {
    when(cacheManager.findBookings(List.of(1L, 2L, 3L)))
        .thenReturn(List.of(booking(1), booking(2), booking(3)));

    List<JsonNode> results = service.getBookingDetails(ids(1, 2, 3), user);

    verify(client, never()).storedAccessToken(any());
    verify(client, never()).getBookingDetails(anyString(), any());
    verify(cacheManager, never()).saveBookings(any());
    assertEquals(List.of(node(1), node(2), node(3)), results);
  }

  @Test
  void getBookingDetailsShouldFetchMissingRowsAndSaveThem() {
    when(cacheManager.findBookings(List.of(1L, 2L, 3L, 4L)))
        .thenReturn(List.of(booking(1), booking(2), booking(3)));
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);

    List<JsonNode> results = service.getBookingDetails(ids(1, 2, 3, 4), user);

    assertEquals(List.of(node(1), node(2), node(3), node(4)), results);
    assertEquals(List.of(List.of(booking(4))), savedBookings(1));
  }

  @Test
  void getEquipmentDetailsShouldFetchFromDBAndNotCallClustermarketIfAllDataInDB() {
    when(cacheManager.findEquipment(List.of(1L, 2L, 3L)))
        .thenReturn(List.of(equipment(1), equipment(2), equipment(3)));

    List<JsonNode> results = service.getEquipmentDetails(ids(1, 2, 3), user);

    verify(client, never()).getEquipmentDetails(anyString(), any());
    verify(cacheManager, never()).saveEquipment(any());
    assertEquals(List.of(node(1), node(2), node(3)), results);
  }

  @Test
  void getEquipmentDetailsShouldFetchMissingRowsAndSaveThem() {
    when(cacheManager.findEquipment(List.of(1L, 2L, 3L, 4L)))
        .thenReturn(List.of(equipment(1), equipment(2), equipment(3)));
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    when(client.getEquipmentDetails("4", TOKEN)).thenReturn(node(4));

    List<JsonNode> results = service.getEquipmentDetails(ids(1, 2, 3, 4), user);

    assertEquals(List.of(node(1), node(2), node(3), node(4)), results);
    verify(cacheManager).saveEquipment(List.of(equipment(4)));
  }

  @Test
  void failedFetchStillCachesFetchedRowsThenFails() {
    when(cacheManager.findBookings(List.of(4L, 5L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    HttpClientErrorException notFound = new HttpClientErrorException(HttpStatus.NOT_FOUND);
    when(client.getBookingDetails("5", TOKEN)).thenThrow(notFound);

    RuntimeException thrown =
        assertThrows(RuntimeException.class, () -> service.getBookingDetails(ids(4, 5), user));

    assertSame(notFound, thrown.getCause());
    assertEquals(List.of(List.of(booking(4))), savedBookings(1));
  }

  @Test
  void fetchedRowsSavedInOneCall() {
    when(cacheManager.findBookings(List.of(4L, 5L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    stubBookingFetch(5);

    service.getBookingDetails(ids(4, 5), user);

    assertEquals(List.of(List.of(booking(4), booking(5))), savedBookings(1));
    verify(client, times(1)).storedAccessToken(user);
  }

  @Test
  void savesInIdOrder() {
    when(cacheManager.findBookings(List.of(5L, 2L, 9L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(5);
    stubBookingFetch(2);
    stubBookingFetch(9);

    List<JsonNode> results = service.getBookingDetails(ids(5, 2, 9), user);

    assertEquals(List.of(List.of(booking(2), booking(5), booking(9))), savedBookings(1));
    assertEquals(List.of(node(5), node(2), node(9)), results);
  }

  @Test
  void primaryKeyCollisionRetriesMissingRowsOnly() {
    when(cacheManager.findBookings(List.of(4L, 5L)))
        .thenReturn(List.of())
        .thenReturn(List.of(booking(4)));
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    stubBookingFetch(5);
    doThrow(duplicateKey()).doNothing().when(cacheManager).saveBookings(any());

    List<JsonNode> results = service.getBookingDetails(ids(4, 5), user);

    assertEquals(List.of(node(4), node(5)), results);
    assertEquals(List.of(List.of(booking(4), booking(5)), List.of(booking(5))), savedBookings(2));
    assertEquals(1, service.saveRetries.get());
  }

  @Test
  void deadlockRetriesMissingRowsOnce() {
    when(cacheManager.findBookings(List.of(4L, 5L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    stubBookingFetch(5);
    CannotAcquireLockException deadlock =
        new CannotAcquireLockException(
            "deadlock", new SQLTransactionRollbackException("Deadlock found", "40001", 1213));
    doThrow(deadlock).doNothing().when(cacheManager).saveBookings(any());

    service.getBookingDetails(ids(4, 5), user);

    assertEquals(
        List.of(List.of(booking(4), booking(5)), List.of(booking(4), booking(5))),
        savedBookings(2));
  }

  @Test
  void secondCollisionPropagates() {
    when(cacheManager.findBookings(List.of(4L, 5L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    stubBookingFetch(5);
    DataIntegrityViolationException second = duplicateKey();
    doThrow(duplicateKey()).doThrow(second).when(cacheManager).saveBookings(any());

    DataIntegrityViolationException thrown =
        assertThrows(
            DataIntegrityViolationException.class,
            () -> service.getBookingDetails(ids(4, 5), user));

    assertSame(second, thrown);
    savedBookings(2);
  }

  @Test
  void otherSaveFailurePropagates() {
    when(cacheManager.findBookings(List.of(4L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    DataIntegrityViolationException other =
        new DataIntegrityViolationException(
            "too long",
            new SQLIntegrityConstraintViolationException("Data too long", "22001", 1406));
    doThrow(other).when(cacheManager).saveBookings(any());

    DataIntegrityViolationException thrown =
        assertThrows(
            DataIntegrityViolationException.class, () -> service.getBookingDetails(ids(4), user));

    assertSame(other, thrown);
    verify(cacheManager, times(1)).saveBookings(any());
    verify(cacheManager, times(1)).findBookings(any());
  }

  @Test
  void rejectedSubmissionFailsBusyWithoutCallerRuns() throws Exception {
    ThreadPoolTaskExecutor executor = executor(1, 1);
    CountDownLatch otherRequestBlocked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try {
      executor.execute(
          () -> {
            otherRequestBlocked.countDown();
            awaitQuietly(release);
          });
      assertTrue(otherRequestBlocked.await(10, TimeUnit.SECONDS));
      service = new ClustermarketServiceImpl(client, cacheManager, executor);
      when(cacheManager.findBookings(List.of(1L, 2L, 3L))).thenReturn(List.of());
      when(client.storedAccessToken(user)).thenReturn(TOKEN);

      ClustermarketBusyException thrown =
          assertThrows(
              ClustermarketBusyException.class,
              () -> service.getBookingDetails(ids(1, 2, 3), user));

      assertInstanceOf(RejectedExecutionException.class, thrown.getCause());
      verify(cacheManager, never()).saveBookings(any());
      // the cancelled call for id 1 left the queue while the other task still holds the thread
      assertTrue(executor.getThreadPoolExecutor().getQueue().isEmpty());
    } finally {
      release.countDown();
      executor.getThreadPoolExecutor().shutdown();
    }
    assertTrue(executor.getThreadPoolExecutor().awaitTermination(10, TimeUnit.SECONDS));
    verify(client, never()).getBookingDetails(anyString(), any());
  }

  @Test
  void rejectionAfterSomeFetchesSavesThem() {
    AtomicInteger submissions = new AtomicInteger();
    Executor firstThenReject =
        command -> {
          if (submissions.incrementAndGet() > 1) {
            throw new RejectedExecutionException("full");
          }
          command.run();
        };
    service = new ClustermarketServiceImpl(client, cacheManager, firstThenReject);
    when(cacheManager.findBookings(List.of(4L, 5L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);

    assertThrows(
        ClustermarketBusyException.class, () -> service.getBookingDetails(ids(4, 5), user));

    assertEquals(List.of(List.of(booking(4))), savedBookings(1));
    verify(client, never()).getBookingDetails(eq("5"), any());
  }

  @Test
  void executorShutdownWithQueuedCallEndsTheRequest() throws Exception {
    ThreadPoolTaskExecutor executor = executor(1, 10);
    CountDownLatch otherRequestBlocked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService caller = Executors.newSingleThreadExecutor();
    try {
      executor.execute(
          () -> {
            otherRequestBlocked.countDown();
            awaitQuietly(release);
          });
      assertTrue(otherRequestBlocked.await(10, TimeUnit.SECONDS));
      service = new ClustermarketServiceImpl(client, cacheManager, executor);
      when(cacheManager.findBookings(List.of(1L))).thenReturn(List.of());
      when(client.storedAccessToken(user)).thenReturn(TOKEN);
      Future<List<JsonNode>> request = caller.submit(() -> service.getBookingDetails(ids(1), user));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while (executor.getThreadPoolExecutor().getQueue().isEmpty()) {
        assertTrue(System.nanoTime() < deadline, "call for id 1 was never queued");
        Thread.sleep(10);
      }

      executor.shutdown();

      ExecutionException thrown =
          assertThrows(ExecutionException.class, () -> request.get(10, TimeUnit.SECONDS));
      assertInstanceOf(CancellationException.class, thrown.getCause().getCause());
      verify(client, never()).getBookingDetails(anyString(), any());
      verify(cacheManager, never()).saveBookings(any());
    } finally {
      release.countDown();
      executor.shutdown();
      caller.shutdownNow();
    }
  }

  @Test
  void httpErrorForOneIdStillFetchesEveryOtherId() {
    long[] idValues = LongStream.rangeClosed(1, 12).toArray();
    when(cacheManager.findBookings(LongStream.of(idValues).boxed().collect(Collectors.toList())))
        .thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    HttpClientErrorException notFound = new HttpClientErrorException(HttpStatus.NOT_FOUND);
    when(client.getBookingDetails("1", TOKEN)).thenThrow(notFound);
    LongStream.rangeClosed(2, 12).forEach(this::stubBookingFetch);

    RuntimeException thrown =
        assertThrows(RuntimeException.class, () -> service.getBookingDetails(ids(idValues), user));

    assertSame(notFound, thrown.getCause());
    verify(client).getBookingDetails("11", TOKEN);
    verify(client).getBookingDetails("12", TOKEN);
    assertEquals(
        List.of(
            LongStream.rangeClosed(2, 12)
                .mapToObj(ClustermarketServiceTest::booking)
                .collect(Collectors.toList())),
        savedBookings(1));
  }

  @Test
  void transportFailureStopsSubmittingNewIds() {
    long[] idValues = LongStream.rangeClosed(1, 12).toArray();
    when(cacheManager.findBookings(LongStream.of(idValues).boxed().collect(Collectors.toList())))
        .thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    ResourceAccessException timeout =
        new ResourceAccessException("Read timed out", new SocketTimeoutException("Read timed out"));
    when(client.getBookingDetails("1", TOKEN)).thenThrow(timeout);
    LongStream.rangeClosed(2, 10).forEach(this::stubBookingFetch);

    RuntimeException thrown =
        assertThrows(RuntimeException.class, () -> service.getBookingDetails(ids(idValues), user));

    assertSame(timeout, thrown.getCause());
    verify(client, never()).getBookingDetails(eq("11"), any());
    verify(client, never()).getBookingDetails(eq("12"), any());
    assertEquals(
        List.of(
            LongStream.rangeClosed(2, 10)
                .mapToObj(ClustermarketServiceTest::booking)
                .collect(Collectors.toList())),
        savedBookings(1));
  }

  @Test
  void missesReturnInRequestOrderWhateverOrderTheyComplete() {
    List<Runnable> pending = new ArrayList<>();
    Executor completesInReverse =
        command -> {
          pending.add(command);
          if (pending.size() == 3) {
            Collections.reverse(pending);
            pending.forEach(Runnable::run);
          }
        };
    service = new ClustermarketServiceImpl(client, cacheManager, completesInReverse);
    when(cacheManager.findBookings(List.of(3L, 1L, 2L, 1L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(3);
    stubBookingFetch(1);
    stubBookingFetch(2);

    List<JsonNode> results = service.getBookingDetails(ids(3, 1, 2, 1), user);

    assertEquals(List.of(node(3), node(1), node(2), node(1)), results);
    verify(client, times(1)).getBookingDetails("1", TOKEN);
    assertEquals(List.of(List.of(booking(1), booking(2), booking(3))), savedBookings(1));
  }

  @Test
  void emptyResponseFailsOnlyItsOwnId() {
    when(cacheManager.findBookings(List.of(4L, 5L))).thenReturn(List.of());
    when(client.storedAccessToken(user)).thenReturn(TOKEN);
    stubBookingFetch(4);
    when(client.getBookingDetails("5", TOKEN)).thenReturn(null);

    RuntimeException thrown =
        assertThrows(RuntimeException.class, () -> service.getBookingDetails(ids(4, 5), user));

    assertInstanceOf(IllegalStateException.class, thrown.getCause());
    assertEquals(List.of(List.of(booking(4))), savedBookings(1));
  }

  @Test
  void largeRequestIsNotRejectedByItsOwnTasks() {
    // 200 calls submitted at once would overflow this queue; at most 10 of the request's are queued
    ThreadPoolTaskExecutor executor = executor(10, 10);
    try {
      service = new ClustermarketServiceImpl(client, cacheManager, executor);
      long[] idValues = LongStream.rangeClosed(1, 200).toArray();
      List<Long> idList = LongStream.of(idValues).boxed().collect(Collectors.toList());
      when(cacheManager.findBookings(idList)).thenReturn(List.of());
      when(client.storedAccessToken(user)).thenReturn(TOKEN);
      when(client.getBookingDetails(anyString(), eq(TOKEN)))
          .thenAnswer(invocation -> node(Long.parseLong(invocation.getArgument(0))));

      List<JsonNode> results = service.getBookingDetails(ids(idValues), user);

      assertEquals(200, results.size());
      assertEquals(200, savedBookings(1).get(0).size());
    } finally {
      executor.shutdown();
    }
  }

  private static ThreadPoolTaskExecutor executor(int threads, int queueCapacity) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(threads);
    executor.setMaxPoolSize(threads);
    executor.setQueueCapacity(queueCapacity);
    executor.initialize();
    return executor;
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
