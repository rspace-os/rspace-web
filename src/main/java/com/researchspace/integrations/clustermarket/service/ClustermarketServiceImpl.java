package com.researchspace.integrations.clustermarket.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.integrations.clustermarket.client.ClustermarketClient;
import com.researchspace.integrations.clustermarket.model.ClustermarketBooking;
import com.researchspace.integrations.clustermarket.model.ClustermarketData;
import com.researchspace.integrations.clustermarket.model.ClustermarketEquipment;
import com.researchspace.model.User;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Fetches Clustermarket bookings and equipment, caching them in the database.
 *
 * <p>Not transactional: cache reads and writes go through {@link ClustermarketCacheManager} in
 * short transactions on the request thread, and the HTTP calls run on the shared {@code
 * clustermarketHttpExecutor} with no database connection held.
 */
@Slf4j
@Service
public class ClustermarketServiceImpl implements ClustermarketService {
  // Arbitrary number chosen to protect Clustermarket from too many requests
  public static final int MAX_POOL_SIZE = 10;

  private static final int DUPLICATE_KEY = 1062;
  private static final int DEADLOCK = 1213;

  private final ClustermarketClient client;
  private final ClustermarketCacheManager cacheManager;
  private final Executor httpExecutor;
  private final ObjectMapper objectMapper = new ObjectMapper();

  /** Number of saves retried after a duplicate key or deadlock; read by tests. */
  final AtomicInteger saveRetries = new AtomicInteger();

  public ClustermarketServiceImpl(
      ClustermarketClient client,
      ClustermarketCacheManager cacheManager,
      @Qualifier("clustermarketHttpExecutor") Executor httpExecutor) {
    this.client = client;
    this.cacheManager = cacheManager;
    this.httpExecutor = httpExecutor;
  }

  public List<JsonNode> getBookingDetails(String[] ids, User user) {
    return getData(
        ids,
        user,
        cacheManager::findBookings,
        client::getBookingDetails,
        ClustermarketBooking::new,
        cacheManager::saveBookings);
  }

  public List<JsonNode> getEquipmentDetails(String[] ids, User user) {
    return getData(
        ids,
        user,
        cacheManager::findEquipment,
        client::getEquipmentDetails,
        ClustermarketEquipment::new,
        cacheManager::saveEquipment);
  }

  private <T extends ClustermarketData> List<JsonNode> getData(
      String[] ids,
      User user,
      Function<List<Long>, List<T>> find,
      BiFunction<String, String, JsonNode> remoteCall,
      BiFunction<Long, String, T> toRow,
      Consumer<List<T>> save) {
    List<Long> longIDs = Arrays.stream(ids).map(Long::parseLong).collect(Collectors.toList());
    Map<Long, T> dbResults =
        find.apply(longIDs).stream()
            .collect(Collectors.toMap(ClustermarketData::getId, Function.identity()));
    List<JsonNode> resultsJson =
        dbResults.values().stream().map(this::toJsonNode).collect(Collectors.toList());
    Set<Long> unmatchedIDs = new LinkedHashSet<>(longIDs);
    unmatchedIDs.removeAll(dbResults.keySet());
    if (unmatchedIDs.isEmpty()) {
      return resultsJson;
    }
    String accessToken = client.storedAccessToken(user);
    FetchResult fetched = fetchAll(remoteCall, unmatchedIDs, accessToken);
    if (!fetched.rows.isEmpty()) {
      List<T> rows = new ArrayList<>();
      fetched.rows.forEach((id, json) -> rows.add(toRow.apply(id, json.toString())));
      saveWithRetry(rows, find, save);
    }
    if (fetched.rejection != null) {
      throw new ClustermarketBusyException(fetched.rejection);
    }
    if (fetched.failure != null) {
      throw new RuntimeException(fetched.failure);
    }
    resultsJson.addAll(fetched.rows.values());
    return resultsJson;
  }

  private static final class FetchResult {
    /** Fetched rows in request order. */
    private final Map<Long, JsonNode> rows = new LinkedHashMap<>();

    private Throwable failure;
    private RejectedExecutionException rejection;
  }

  private record Fetched(Long id, JsonNode json) {}

  /**
   * Runs at most {@link #MAX_POOL_SIZE} of this request's calls at once, submitting the next id as
   * each one completes, so a large request never fills the shared queue with its own tasks. After
   * the first failure no more ids are submitted; the calls already running are awaited.
   */
  private FetchResult fetchAll(
      BiFunction<String, String, JsonNode> remoteCall, Set<Long> ids, String accessToken) {
    FetchResult result = new FetchResult();
    CompletionService<Fetched> completion = new ExecutorCompletionService<>(httpExecutor);
    Set<Future<Fetched>> outstanding = new HashSet<>();
    Iterator<Long> next = ids.iterator();
    try {
      while (outstanding.size() < MAX_POOL_SIZE && next.hasNext()) {
        outstanding.add(submit(completion, remoteCall, next.next(), accessToken));
      }
      while (!outstanding.isEmpty()) {
        Future<Fetched> done = completion.take();
        outstanding.remove(done);
        collect(done, result);
        if (result.failure == null && next.hasNext()) {
          outstanding.add(submit(completion, remoteCall, next.next(), accessToken));
        }
      }
    } catch (RejectedExecutionException e) {
      log.warn("Clustermarket HTTP executor refused a call: {}", e.getMessage());
      result.rejection = e;
      cancelAndCollect(outstanding, result);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      cancelAndCollect(outstanding, result);
      if (result.failure == null) {
        result.failure = e;
      }
    }
    return result;
  }

  private Future<Fetched> submit(
      CompletionService<Fetched> completion,
      BiFunction<String, String, JsonNode> remoteCall,
      Long id,
      String accessToken) {
    return completion.submit(() -> new Fetched(id, remoteCall.apply("" + id, accessToken)));
  }

  private void collect(Future<Fetched> done, FetchResult result) throws InterruptedException {
    try {
      Fetched fetched = done.get();
      result.rows.put(fetched.id(), fetched.json());
    } catch (ExecutionException e) {
      if (result.failure == null) {
        result.failure = e.getCause();
      }
    }
  }

  /** Cancels unfinished calls and keeps the results of those that already completed. */
  private void cancelAndCollect(Set<Future<Fetched>> outstanding, FetchResult result) {
    for (Future<Fetched> future : outstanding) {
      if (!future.cancel(true) && future.isDone()) {
        try {
          collect(future, result);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
    }
  }

  /**
   * Saves {@code rows} in id order so that overlapping requests insert in the same order. If
   * another request inserted one of the rows first (duplicate key) or the batch lost a deadlock,
   * the whole batch was rolled back: the rows still missing are saved once more in a fresh
   * transaction. A second failure propagates.
   */
  private <T extends ClustermarketData> void saveWithRetry(
      List<T> rows, Function<List<Long>, List<T>> find, Consumer<List<T>> save) {
    List<T> sorted = new ArrayList<>(rows);
    sorted.sort(Comparator.comparing(ClustermarketData::getId));
    try {
      save.accept(sorted);
    } catch (RuntimeException e) {
      if (!isConcurrentInsert(e)) {
        throw e;
      }
      saveRetries.incrementAndGet();
      log.warn(
          "Concurrent Clustermarket cache write, saving missing rows again: {}", e.getMessage());
      List<Long> ids = sorted.stream().map(ClustermarketData::getId).collect(Collectors.toList());
      Set<Long> saved =
          find.apply(ids).stream().map(ClustermarketData::getId).collect(Collectors.toSet());
      List<T> missing =
          sorted.stream().filter(row -> !saved.contains(row.getId())).collect(Collectors.toList());
      if (!missing.isEmpty()) {
        save.accept(missing);
      }
    }
  }

  private static boolean isConcurrentInsert(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SQLException sql) {
        if (sql.getErrorCode() == DEADLOCK) {
          return true;
        }
        if (sql.getErrorCode() == DUPLICATE_KEY
            && sql.getMessage() != null
            && sql.getMessage().contains("PRIMARY")) {
          return true;
        }
      }
    }
    return false;
  }

  @SneakyThrows // anticipate that DB is corrupt if Json is unreadable, so let it cause a 500 error
  private JsonNode toJsonNode(ClustermarketData data) {
    return objectMapper.readTree(data.getData());
  }
}
