package com.researchspace.integrations.clustermarket.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.researchspace.integrations.clustermarket.client.ClustermarketClient;
import com.researchspace.model.User;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import com.researchspace.testutils.TestFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;

/**
 * Calls the Spring-managed {@link ClustermarketService} with a latch-controlled client set on its
 * target, so transactions and the shared HTTP executor are the real ones.
 */
class ClustermarketServiceIT extends RealTransactionSpringTestBase {
  private static final String HTTP_THREAD_PREFIX = "clustermarket-http-";

  @Autowired private ClustermarketService clustermarketService;

  @Autowired
  @Qualifier("clustermarketHttpExecutor")
  private ThreadPoolTaskExecutor httpExecutor;

  private final User user = TestFactory.createAnyUser("cmUser");
  private ClustermarketServiceImpl target;
  private ClustermarketClient originalClient;
  private StubClient stub;
  private JdbcTemplate jdbc;
  private ExecutorService callers;

  @BeforeEach
  void injectStub() {
    jdbc = new JdbcTemplate(dataSource);
    jdbc.update("delete from ClustermarketBookings");
    target = AopTestUtils.getUltimateTargetObject(clustermarketService);
    originalClient = (ClustermarketClient) ReflectionTestUtils.getField(target, "client");
    stub = new StubClient();
    ReflectionTestUtils.setField(target, "client", stub);
    target.saveRetries.set(0);
    callers = Executors.newFixedThreadPool(3);
  }

  @AfterEach
  void restoreClient() {
    stub.release();
    callers.shutdownNow();
    ReflectionTestUtils.setField(target, "client", originalClient);
    jdbc.update("delete from ClustermarketBookings");
  }

  @Test
  void noConnectionHeldDuringFetch() throws Exception {
    Set<Thread> beforeWarmUp = httpThreads();
    clustermarketService.getBookingDetails(ids(101, 110), user);
    int coldThreads = newThreads(beforeWarmUp).size();
    int baseline = activeConnections();
    Set<Thread> warm = httpThreads();
    stub.hold(10);
    Future<List<JsonNode>> call =
        callers.submit(() -> clustermarketService.getBookingDetails(ids(1, 10), user));
    try {
      assertTrue(stub.entered.await(10, SECONDS));
      int during = activeConnections();
      int warmThreads = newThreads(warm).size();
      System.out.printf(
          "MEASURE noConnectionHeldDuringFetch: active connections baseline=%d during=%d;"
              + " new %s threads cold=%d warm=%d%n",
          baseline, during, HTTP_THREAD_PREFIX, coldThreads, warmThreads);
      assertEquals(baseline, during);
      assertEquals(0, warmThreads);
    } finally {
      stub.release();
    }
    assertEquals(10, call.get(10, SECONDS).size());
    assertThat(cachedIds()).containsAll(range(1, 10));
  }

  @Test
  void primaryKeyCollisionAtCommitIsRetried() throws Exception {
    String testData = "{\"id\":\"1\",\"source\":\"test\"}";
    Future<List<JsonNode>> call;
    try (Connection connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try {
        try (PreparedStatement insert =
            connection.prepareStatement(
                "insert into ClustermarketBookings (id, data) values (?, ?)")) {
          insert.setLong(1, 1L);
          insert.setString(2, testData);
          insert.executeUpdate();
        }
        call =
            callers.submit(
                () -> clustermarketService.getBookingDetails(new String[] {"1", "5"}, user));
        // the service's insert of row 1 can only finish after this commit; INNODB_TRX would need
        // the PROCESS privilege, but a user sees its own connections in PROCESSLIST
        awaitCondition(
            () ->
                jdbc.queryForObject(
                        "select count(*) from information_schema.PROCESSLIST"
                            + " where INFO like 'insert into ClustermarketBookings%'",
                        Integer.class)
                    > 0);
        connection.commit();
      } finally {
        connection.rollback();
        connection.setAutoCommit(true);
      }
    }
    assertEquals(2, call.get(20, SECONDS).size());
    assertEquals(List.of(1L, 5L), cachedIds());
    assertEquals(
        testData,
        jdbc.queryForObject("select data from ClustermarketBookings where id = 1", String.class));
    assertEquals(1, target.saveRetries.get());
  }

  @Test
  void overlappingBatchesBothSucceed() throws Exception {
    stub.hold(4);
    Future<List<JsonNode>> first =
        callers.submit(() -> clustermarketService.getBookingDetails(new String[] {"1", "2"}, user));
    Future<List<JsonNode>> second =
        callers.submit(() -> clustermarketService.getBookingDetails(new String[] {"2", "1"}, user));
    try {
      assertTrue(stub.entered.await(10, SECONDS));
    } finally {
      stub.release();
    }
    assertEquals(2, first.get(20, SECONDS).size());
    assertEquals(2, second.get(20, SECONDS).size());
    assertEquals(List.of(1L, 2L), cachedIds());
  }

  @Test
  void failedFetchAlongsideCacheHits() {
    jdbc.update("insert into ClustermarketBookings (id, data) values (1, '{\"cached\":1}')");
    jdbc.update("insert into ClustermarketBookings (id, data) values (2, '{\"cached\":2}')");
    stub.failing.add("4");

    RuntimeException thrown =
        assertThrows(
            RuntimeException.class, () -> clustermarketService.getBookingDetails(ids(1, 4), user));

    assertInstanceOf(HttpClientErrorException.class, thrown.getCause());
    assertEquals(List.of(1L, 2L, 3L), cachedIds());
    assertEquals(
        List.of("{\"cached\":1}", "{\"cached\":2}"),
        jdbc.queryForList(
            "select data from ClustermarketBookings where id in (1, 2) order by id", String.class));
  }

  @Test
  void peakConcurrentCallsAtMostTen() throws Exception {
    stub.hold(10);
    List<Future<List<JsonNode>>> calls = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      long first = 1 + 30L * i;
      calls.add(
          callers.submit(
              () -> clustermarketService.getBookingDetails(ids(first, first + 29), user)));
    }
    try {
      assertTrue(stub.entered.await(10, SECONDS));
      // every request has its window of 10 outstanding: 10 running, 20 waiting in the queue
      awaitCondition(() -> httpExecutor.getThreadPoolExecutor().getQueue().size() == 20);
      assertEquals(10, stub.concurrent.get());
    } finally {
      stub.release();
    }
    for (Future<List<JsonNode>> call : calls) {
      assertEquals(30, call.get(30, SECONDS).size());
    }
    assertThat(stub.peak.get()).isLessThanOrEqualTo(ClustermarketServiceImpl.MAX_POOL_SIZE);
    assertEquals(90, cachedIds().size());
  }

  private int activeConnections() {
    return ((BasicDataSource) dataSource).getNumActive();
  }

  private static Set<Thread> httpThreads() {
    return Thread.getAllStackTraces().keySet().stream()
        .filter(t -> t.getName().startsWith(HTTP_THREAD_PREFIX))
        .collect(Collectors.toSet());
  }

  private static Set<Thread> newThreads(Set<Thread> before) {
    Set<Thread> now = new HashSet<>(httpThreads());
    now.removeAll(before);
    return now;
  }

  private List<Long> cachedIds() {
    return jdbc.queryForList("select id from ClustermarketBookings order by id", Long.class);
  }

  private static List<Long> range(long first, long last) {
    return LongStream.rangeClosed(first, last).boxed().collect(Collectors.toList());
  }

  private static String[] ids(long first, long last) {
    return LongStream.rangeClosed(first, last).mapToObj(Long::toString).toArray(String[]::new);
  }

  private static void awaitCondition(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + SECONDS.toNanos(10);
    while (!condition.getAsBoolean()) {
      assertTrue(System.nanoTime() < deadline, "condition not reached within 10 s");
      Thread.sleep(50);
    }
  }

  /** Answers booking calls after {@link #release()}; ids in {@link #failing} answer 404. */
  private static final class StubClient implements ClustermarketClient {
    private volatile CountDownLatch release = new CountDownLatch(0);
    private volatile CountDownLatch entered = new CountDownLatch(0);
    private final Set<String> failing = ConcurrentHashMap.newKeySet();
    private final AtomicInteger concurrent = new AtomicInteger();
    private final AtomicInteger peak = new AtomicInteger();

    void hold(int calls) {
      release = new CountDownLatch(1);
      entered = new CountDownLatch(calls);
    }

    void release() {
      release.countDown();
    }

    @Override
    public JsonNode getBookingDetails(String id, String accessToken) {
      peak.accumulateAndGet(concurrent.incrementAndGet(), Math::max);
      try {
        entered.countDown();
        if (!release.await(10, SECONDS)) {
          throw new IllegalStateException("stub was not released");
        }
        if (failing.contains(id)) {
          throw new HttpClientErrorException(HttpStatus.NOT_FOUND);
        }
        return JsonNodeFactory.instance.objectNode().put("id", id);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      } finally {
        concurrent.decrementAndGet();
      }
    }

    @Override
    public JsonNode getBookings(User user, String accessToken) {
      throw new UnsupportedOperationException();
    }

    @Override
    public JsonNode getEquipmentDetails(String id, String accessToken) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String storedAccessToken(User user) {
      return "token";
    }
  }
}
