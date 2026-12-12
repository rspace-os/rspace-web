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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;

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
    List<Long> unmatchedIDs =
        longIDs.stream().filter(id -> !dbResults.containsKey(id)).collect(Collectors.toList());
    if (unmatchedIDs.isEmpty()) {
      return resultsJson;
    }
    String accessToken = client.storedAccessToken(user);
    FetchResult fetched = fetchAll(remoteCall, new LinkedHashSet<>(unmatchedIDs), accessToken);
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
    // misses in request order, a repeated id repeated, as before the fetch ran in parallel
    unmatchedIDs.forEach(id -> resultsJson.add(fetched.rows.get(id)));
    return resultsJson;
  }

  private static final class FetchResult {
    private final Map<Long, JsonNode> rows = new HashMap<>();

    private Throwable failure;
    private boolean stopSubmitting;
    private RejectedExecutionException rejection;
  }

  /**
   * One HTTP call. Whether it completes, fails or is cancelled (also when the executor shuts down
   * with it queued), it puts itself on the request's {@code completed} queue, so the request thread
   * never waits for a call that will not run.
   */
  private static final class Fetch extends FutureTask<JsonNode> {
    private final Long id;
    private final BlockingQueue<Fetch> completed;

    private Fetch(Long id, Callable<JsonNode> call, BlockingQueue<Fetch> completed) {
      super(call);
      this.id = id;
      this.completed = completed;
    }

    @Override
    protected void done() {
      completed.add(this);
    }
  }

  /**
   * Runs at most {@link #MAX_POOL_SIZE} of this request's calls at once, submitting the next id as
   * each one completes, so a large request never fills the shared queue with its own tasks. A call
   * that fails with an HTTP error status does not stop the others: every id is attempted. After a
   * transport failure (connection refused, connect or read timeout) or a cancelled call no more ids
   * are submitted, and the calls already running are awaited.
   */
  private FetchResult fetchAll(
      BiFunction<String, String, JsonNode> remoteCall, Set<Long> ids, String accessToken) {
    FetchResult result = new FetchResult();
    BlockingQueue<Fetch> completed = new LinkedBlockingQueue<>();
    Set<Fetch> outstanding = new HashSet<>();
    Iterator<Long> next = ids.iterator();
    try {
      while (true) {
        while (outstanding.size() < MAX_POOL_SIZE && !result.stopSubmitting && next.hasNext()) {
          Long id = next.next();
          Fetch fetch = new Fetch(id, () -> fetchOne(remoteCall, id, accessToken), completed);
          outstanding.add(fetch);
          try {
            httpExecutor.execute(fetch);
          } catch (RejectedExecutionException e) {
            outstanding.remove(fetch);
            throw e;
          }
        }
        if (outstanding.isEmpty()) {
          break;
        }
        Fetch done = completed.take();
        if (outstanding.remove(done)) {
          collect(done, result);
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

  private static JsonNode fetchOne(
      BiFunction<String, String, JsonNode> remoteCall, Long id, String accessToken) {
    JsonNode json = remoteCall.apply("" + id, accessToken);
    if (json == null) {
      throw new IllegalStateException("Clustermarket returned an empty response for id " + id);
    }
    return json;
  }

  /** Records a completed call; {@code done} must be done, so this never blocks. */
  private static void collect(Fetch done, FetchResult result) {
    try {
      result.rows.put(done.id, done.get());
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof ResourceAccessException) {
        result.stopSubmitting = true;
      }
      if (result.failure == null) {
        result.failure = cause;
      }
    } catch (CancellationException e) {
      result.stopSubmitting = true;
      if (result.failure == null) {
        result.failure = e;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      if (result.failure == null) {
        result.failure = e;
      }
    }
  }

  /**
   * Cancels unfinished calls, removing queued ones from the executor so they free their queue slot
   * at once, and keeps the results of calls that already completed. A call already in a socket read
   * is interrupted, but may run until its response or read timeout.
   */
  private void cancelAndCollect(Set<Fetch> outstanding, FetchResult result) {
    for (Fetch fetch : outstanding) {
      if (fetch.cancel(true)) {
        if (httpExecutor instanceof ThreadPoolTaskExecutor pool) {
          pool.getThreadPoolExecutor().remove(fetch);
        }
      } else {
        collect(fetch, result);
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
