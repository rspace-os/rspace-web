package com.researchspace.api.v2.resource;

import com.ibm.icu.lang.UCharacter;
import com.ibm.icu.text.Normalizer2;
import com.researchspace.api.v2.model.ApiV2AuditEvent;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditData;
import com.researchspace.model.audittrail.AuditDomain;
import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.model.collection.FieldSelection;
import com.researchspace.service.audit.search.AuditLogLineFormat;
import com.researchspace.service.audit.search.AuditTrailActorVisibility;
import com.researchspace.service.audit.search.AuditTrailSearchElement;
import com.researchspace.service.audit.search.AuditTrailSearchResult;
import com.researchspace.service.audit.search.IAuditTrailSearchConfig;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.Getter;
import org.apache.commons.io.input.BoundedInputStream;
import org.apache.commons.lang3.ArrayUtils;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Performs a strict, bounded and retryable scan of the audit log for REST API v2. */
@Component
public final class ApiV2AuditStrictSearch {

  private static final String OPERATE_AS_DELIMITER = "->";
  private static final Pattern AUDIT_PREFIX = Pattern.compile("^.*?-\\s+domain:");
  private static final Pattern LOG_LINE_TIMESTAMP = Pattern.compile("^(.*?)-");
  // The log writer names months in the JVM's default locale, which may have changed since a file
  // was written.
  private final List<DateTimeFormatter> timestampFormats =
      Stream.of(Locale.ENGLISH, Locale.getDefault(Locale.Category.FORMAT))
          .distinct()
          .map(ApiV2AuditStrictSearch::timestampFormat)
          .toList();
  private static final Set<OpenOption> READ_OPTIONS =
      Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
  private static final int TAIL_READ_BLOCK_SIZE = 8192;

  private final Path logDirectory;
  private final String filePrefix;
  private final ZoneId logZone;
  private final AuditTrailActorVisibility actorVisibility;
  private final ReadObserver observer;
  private final Semaphore scanSlots;
  private Semaphore cacheSlots = new Semaphore(4);

  @Value("${api.v2.audit.scansPerUser:1}")
  private int scansPerUser = 1;

  private final Map<Long, Integer> userScans = new HashMap<>();
  private final int cacheEntries;
  private final long cacheNanos;
  private final Map<CacheKey, CachedScan> cache = new LinkedHashMap<>(16, 0.75f, true);

  @Value("${api.v2.audit.concurrentCacheChecks:4}")
  void configureCacheChecks(int limit) {
    if (limit < 1) throw new IllegalArgumentException("Audit cache check limit must be positive");
    cacheSlots = new Semaphore(limit);
  }

  public ApiV2AuditStrictSearch(
      @Value("${logging.dir:.}") String loggingDirectory,
      AuditTrailActorVisibility actorVisibility) {
    this(
        Path.of(loggingDirectory),
        "RSLogs",
        ZoneId.systemDefault(),
        actorVisibility,
        ReadObserver.NONE);
  }

  @Autowired
  public ApiV2AuditStrictSearch(
      @Value("${logging.dir:.}") String loggingDirectory,
      AuditTrailActorVisibility actorVisibility,
      @Value("${api.v2.audit.concurrentScans:2}") int concurrentScans,
      @Value("${api.v2.audit.cacheEntries:32}") int cacheEntries,
      @Value("${api.v2.audit.cacheSeconds:10}") int cacheSeconds) {
    this(
        Path.of(loggingDirectory),
        "RSLogs",
        ZoneId.systemDefault(),
        actorVisibility,
        ReadObserver.NONE,
        concurrentScans,
        cacheEntries,
        cacheSeconds);
  }

  ApiV2AuditStrictSearch(
      Path logDirectory,
      String filePrefix,
      ZoneId logZone,
      AuditTrailActorVisibility actorVisibility,
      ReadObserver observer) {
    this(logDirectory, filePrefix, logZone, actorVisibility, observer, 2, 32, 10);
  }

  ApiV2AuditStrictSearch(
      Path logDirectory,
      String filePrefix,
      ZoneId logZone,
      AuditTrailActorVisibility actorVisibility,
      ReadObserver observer,
      int concurrentScans,
      int cacheEntries,
      int cacheSeconds) {
    if (concurrentScans < 1 || cacheEntries < 0 || cacheSeconds < 0) {
      throw new IllegalArgumentException("Invalid audit scan or cache limits");
    }
    this.scanSlots = new Semaphore(concurrentScans);
    this.cacheEntries = cacheEntries;
    this.cacheNanos = TimeUnit.SECONDS.toNanos(cacheSeconds);
    this.logDirectory = logDirectory;
    this.filePrefix = filePrefix;
    this.logZone = logZone;
    this.actorVisibility = actorVisibility;
    this.observer = observer;
  }

  /**
   * Returns at most {@code ceiling} projected authorized events from one consistent file-manifest
   * attempt. A second inconsistent attempt fails without returning accumulated results.
   */
  public ScanResult search(
      Request request,
      FieldSelection readableFields,
      Function<AuditTrailSearchResult, ApiV2AuditEvent> projection) {
    Objects.requireNonNull(request, "Audit search request");
    AuditTrailSearchElement restricted =
        request.bypassActorDirectory()
            ? new AuditTrailSearchElement(new VisibilityConfig(request))
            : actorVisibility.restrict(new VisibilityConfig(request), request.actor());
    if (!request.bypassActorDirectory()
        && restricted.getUsernames().isEmpty()
        && !actorVisibility.isSysAdmin(request.actor())) {
      return new ScanResult(List.of(), false);
    }

    if (!cacheSlots.tryAcquire()) {
      throw capacityFailure();
    }
    boolean cacheHeld = true;
    boolean userHeld = false;
    boolean scanHeld = false;
    Long userId = request.actor().getId();
    try {
      StrictReadException firstFailure;
      try {
        var manifest = enumerate();
        CacheKey key =
            new CacheKey(
                request.fromInclusive(),
                request.toExclusive(),
                Set.copyOf(restricted.getDomains()),
                Set.copyOf(restricted.getActions()),
                request.oid(),
                request.actor().getId(),
                request.actor().getUsername(),
                Set.copyOf(restricted.getUsernames()),
                request.bypassActorDirectory(),
                request.ceiling(),
                request.search(),
                request.searchableFields(),
                readableFields,
                request.relatedIdentifierFields(),
                request.requiredFields(),
                request.relatedFallbackFrom());
        CachedScan hit;
        synchronized (cache) {
          cache
              .entrySet()
              .removeIf(entry -> System.nanoTime() - entry.getValue().created() >= cacheNanos);
          hit = cache.get(key);
        }
        if (hit != null) {
          try {
            // SEARCH auditing appends to today's log. Reuse only after certifying that every
            // appended event is outside this completed-day snapshot, regardless of its filters.
            certify(hit.manifest(), request);
            return hit.results();
          } catch (StrictReadException ex) {
            LoggerFactory.getLogger(ApiV2AuditStrictSearch.class)
                .warn("Invalidating audit cache after a file change", ex);
            synchronized (cache) {
              cache.remove(key);
            }
          }
        }
        cacheSlots.release();
        cacheHeld = false;
        synchronized (userScans) {
          if (userScans.getOrDefault(userId, 0) >= scansPerUser) throw capacityFailure();
          userScans.merge(userId, 1, Integer::sum);
          userHeld = true;
        }
        if (!scanSlots.tryAcquire()) throw capacityFailure();
        scanHeld = true;
        return attempt(request, restricted, 1, key, manifest, projection);
      } catch (StrictReadException ex) {
        firstFailure = ex;
      }
      if (!scanHeld) {
        if (cacheHeld) {
          cacheSlots.release();
          cacheHeld = false;
        }
        synchronized (userScans) {
          if (userScans.getOrDefault(userId, 0) >= scansPerUser) throw capacityFailure();
          userScans.merge(userId, 1, Integer::sum);
          userHeld = true;
        }
        if (!scanSlots.tryAcquire()) throw capacityFailure();
        scanHeld = true;
      }
      try {
        // A retried scan may have a different manifest. Do not cache it under the original key.
        return attempt(request, restricted, 2, null, null, projection);
      } catch (StrictReadException ex) {
        throw new StrictReadException(ex.getSafeFile(), ex.getLineNumber(), firstFailure);
      }
    } finally {
      if (cacheHeld) cacheSlots.release();
      if (scanHeld) scanSlots.release();
      if (userHeld)
        synchronized (userScans) {
          int remaining = userScans.get(userId) - 1;
          if (remaining == 0) userScans.remove(userId);
          else userScans.put(userId, remaining);
        }
    }
  }

  private static ResponseStatusException capacityFailure() {
    LoggerFactory.getLogger(ApiV2AuditStrictSearch.class).warn("Audit scan capacity exhausted");
    return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE) {
      @Override
      public HttpHeaders getHeaders() {
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "1");
        return headers;
      }
    };
  }

  private ScanResult attempt(
      Request request,
      AuditTrailSearchElement restricted,
      int attemptNumber,
      CacheKey key,
      Map<Path, FileManifest> originalManifest,
      Function<AuditTrailSearchResult, ApiV2AuditEvent> projection) {
    Map<Path, FileManifest> manifest = enumerate();
    observer.afterManifest(attemptNumber, List.copyOf(manifest.values()));
    Comparator<RankedEvent> order =
        Comparator.comparing(RankedEvent::event, NEWEST_FIRST.reversed())
            .thenComparing(Comparator.comparingLong(RankedEvent::occurrence).reversed());
    PriorityQueue<RankedEvent> results = new PriorityQueue<>(order);
    long[] matches = {0};
    Consumer<AuditTrailSearchResult> retain =
        raw -> {
          results.offer(new RankedEvent(projection.apply(raw), matches[0]++));
          if (results.size() > request.ceiling()) results.poll();
        };
    for (FileManifest file : manifest.values()) {
      if (!overlaps(file, request)) {
        continue;
      }
      observer.beforeOpen(attemptNumber, file);
      scan(file, request, restricted, retain);
    }
    observer.afterRead(attemptNumber, List.copyOf(manifest.values()));
    certify(manifest, request);
    ScanResult completed =
        new ScanResult(
            results.stream().sorted(order.reversed()).map(RankedEvent::event).toList(),
            matches[0] > request.ceiling());
    if (key != null
        && originalManifest.equals(manifest)
        && manifest.equals(enumerate())
        && cacheEntries > 0
        && cacheNanos > 0) {
      synchronized (cache) {
        cache.put(key, new CachedScan(System.nanoTime(), completed, Map.copyOf(manifest)));
        while (cache.size() > cacheEntries) {
          cache.remove(cache.keySet().iterator().next());
        }
      }
    }
    return completed;
  }

  static final Comparator<ApiV2AuditEvent> NEWEST_FIRST =
      Comparator.comparing((ApiV2AuditEvent event) -> Instant.parse(event.timestamp()))
          .reversed()
          .thenComparing(ApiV2AuditEvent::eventId, Comparator.reverseOrder());

  private record RankedEvent(ApiV2AuditEvent event, long occurrence) {}

  public record ScanResult(List<ApiV2AuditEvent> docs, boolean truncated) {}

  private record CacheKey(
      Instant from,
      Instant to,
      Set<AuditDomain> domains,
      Set<AuditAction> actions,
      String oid,
      Long actorId,
      String actorName,
      Set<String> visibleActors,
      boolean bypassDirectory,
      int ceiling,
      String text,
      Set<String> searchableFields,
      FieldSelection readableFields,
      Set<String> relatedFields,
      Map<String, String> requiredFields,
      Instant relatedFallbackFrom) {}

  private record CachedScan(long created, ScanResult results, Map<Path, FileManifest> manifest) {}

  private Map<Path, FileManifest> enumerate() {
    Map<Path, FileManifest> manifests = new LinkedHashMap<>();
    Set<Path> canonicalPaths = new HashSet<>();
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(logDirectory)) {
      List<Path> matches = new ArrayList<>();
      for (Path entry : entries) {
        if (entry.getFileName().toString().startsWith(filePrefix)) {
          matches.add(entry);
        }
      }
      matches.sort(Comparator.comparing(path -> path.getFileName().toString()));
      for (Path path : matches) {
        BasicFileAttributes attributes = attributes(path);
        if (!attributes.isRegularFile()) {
          throw failure(path.getFileName().toString(), 0, null);
        }
        Path canonical = path.toRealPath(LinkOption.NOFOLLOW_LINKS);
        if (!canonicalPaths.add(canonical)) {
          throw failure(path.getFileName().toString(), 0, null);
        }
        manifests.put(
            canonical,
            new FileManifest(
                canonical,
                canonical.getFileName().toString(),
                attributes.fileKey(),
                attributes.size(),
                attributes.lastModifiedTime()));
      }
      return manifests;
    } catch (StrictReadException ex) {
      throw ex;
    } catch (IOException | SecurityException ex) {
      throw new StrictReadException(logDirectory.getFileName().toString(), 0, ex);
    }
  }

  private boolean overlaps(FileManifest file, Request request) {
    Optional<BoundaryLine> firstBoundary = firstBoundaryLine(file);
    if (firstBoundary.isEmpty()) {
      return false;
    }
    Instant first = parseBoundaryTimestamp(firstBoundary.get(), file, false);
    Instant last = parseBoundaryTimestamp(lastBoundaryLine(file), file, true);
    return last.compareTo(request.fromInclusive()) >= 0
        && first.compareTo(request.toExclusive()) < 0;
  }

  private Optional<BoundaryLine> firstBoundaryLine(FileManifest file) {
    return withChannel(
        file,
        channel -> {
          try (BufferedReader reader = lineReader(channel, file.size())) {
            int lineNumber = 0;
            boolean continuation = false;
            String line;
            while ((line = reader.readLine()) != null) {
              lineNumber++;
              if (line.isBlank()) {
                continue;
              }
              if (!isContinuation(line)) {
                return Optional.of(new BoundaryLine(line, lineNumber));
              }
              continuation = true;
            }
            if (continuation) {
              throw failure(file.safeName(), lineNumber, null);
            }
            return Optional.empty();
          }
        });
  }

  private BoundaryLine lastBoundaryLine(FileManifest file) {
    if (file.size() == 0) {
      throw failure(file.safeName(), 1, null);
    }
    return withChannel(
        file,
        channel -> {
          long position = file.size();
          ByteBuffer block = ByteBuffer.allocate(TAIL_READ_BLOCK_SIZE);
          ByteArrayOutputStream reversed = new ByteArrayOutputStream();
          boolean firstBlock = true;
          while (position > 0) {
            int blockSize = (int) Math.min(TAIL_READ_BLOCK_SIZE, position);
            position -= blockSize;
            readBlock(channel, block, position, blockSize);
            if (firstBlock && block.get(blockSize - 1) != '\n') {
              throw failure(file.safeName(), 0, null);
            }
            firstBlock = false;
            for (int index = blockSize - 1; index >= 0; index--) {
              byte value = block.get(index);
              if (value == '\n') {
                String candidate = reverseUtf8(reversed);
                if (!candidate.isBlank() && !isContinuation(candidate)) {
                  // Line 0 means unknown; counting a tail line would scan excluded files in full.
                  return new BoundaryLine(candidate, 0);
                }
                reversed.reset();
              } else if (value != '\r') {
                reversed.write(value);
              }
            }
          }
          String candidate = reverseUtf8(reversed);
          if (!candidate.isBlank()) {
            return new BoundaryLine(candidate, 1);
          }
          throw failure(file.safeName(), 1, null);
        });
  }

  /** Whether the line is only the rest of an event that a line break inside a value cut off. */
  private boolean isContinuation(String line) {
    if (AUDIT_PREFIX.matcher(line).find()) {
      return false;
    }
    Matcher matcher = LOG_LINE_TIMESTAMP.matcher(line);
    if (!matcher.find()) {
      return true;
    }
    try {
      parseTimestamp(matcher.group(1).trim());
      return false;
    } catch (DateTimeParseException ex) {
      return true;
    }
  }

  private static void readBlock(FileChannel channel, ByteBuffer block, long position, int size)
      throws IOException {
    block.clear();
    block.limit(size);
    while (block.hasRemaining()) {
      int read = channel.read(block, position + block.position());
      if (read <= 0) {
        throw new IOException("Audit file changed during read");
      }
    }
  }

  private static String reverseUtf8(ByteArrayOutputStream reversed) {
    byte[] bytes = reversed.toByteArray();
    ArrayUtils.reverse(bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static byte readByte(FileChannel channel, long position) throws IOException {
    ByteBuffer one = ByteBuffer.allocate(1);
    int read = channel.read(one, position);
    if (read != 1) {
      throw new IOException("Audit file changed during read");
    }
    return one.array()[0];
  }

  private Instant parseBoundaryTimestamp(BoundaryLine boundary, FileManifest file, boolean latest) {
    Matcher matcher = LOG_LINE_TIMESTAMP.matcher(boundary.content());
    if (!matcher.find()) {
      throw failure(file.safeName(), boundary.lineNumber(), null);
    }
    try {
      List<Instant> candidates = timestamps(matcher.group(1));
      return candidates.get(latest ? candidates.size() - 1 : 0);
    } catch (DateTimeException ex) {
      throw failure(file.safeName(), boundary.lineNumber(), ex);
    }
  }

  private void scan(
      FileManifest file,
      Request request,
      AuditTrailSearchElement restricted,
      Consumer<AuditTrailSearchResult> retain) {
    withChannel(
        file,
        channel -> {
          try (BufferedReader reader = lineReader(channel, file.size())) {
            int lineNumber = 0;
            String line;
            while ((line = reader.readLine()) != null) {
              lineNumber++;
              if (line.isBlank()) {
                continue;
              }
              Optional<ParsedLine> parsed = parseAuditLine(line, file, lineNumber);
              if (parsed.isPresent()
                  && matches(parsed.get(), request, restricted, file, lineNumber)) {
                retain.accept(parsed.get().result());
              }
            }
          }
          return null;
        });
  }

  private Optional<ParsedLine> parseAuditLine(String line, FileManifest file, int lineNumber) {
    var complete = AuditLogLineFormat.parse(line, malformed -> {});
    var fields = complete.or(() -> AuditLogLineFormat.parseCutOff(line));
    if (fields.isEmpty()) {
      if (AUDIT_PREFIX.matcher(line).find()) {
        throw failure(file.safeName(), lineNumber, null);
      }
      return Optional.empty();
    }
    var parsed = fields.get();
    try {
      List<Instant> candidates = timestamps(parsed.timestamp());
      Instant timestamp = candidates.get(0);
      AuditDomain domain = AuditDomain.valueOf(parsed.domain());
      AuditAction action = AuditAction.valueOf(parsed.action());
      AuditData data = AuditData.fromJson(parsed.data());
      if (data == null) {
        throw failure(file.safeName(), lineNumber, null);
      }
      HistoricData event =
          new HistoricData(domain, action, parsed.fullName(), data, parsed.username());
      event.setTimestamp(Date.from(timestamp));
      if (parsed.description() != null) {
        event.setDescription(parsed.description());
      }
      return Optional.of(
          new ParsedLine(
              timestamp,
              candidates,
              domain,
              action,
              parsed.username(),
              complete.isPresent(),
              new AuditTrailSearchResult(event, timestamp.toEpochMilli())));
    } catch (DateTimeException | IllegalArgumentException ex) {
      throw failure(file.safeName(), lineNumber, ex);
    }
  }

  private static DateTimeFormatter timestampFormat(Locale locale) {
    return new DateTimeFormatterBuilder()
        .parseCaseSensitive()
        .appendPattern("dd MMM uuuu HH:mm:ss,SSS")
        .toFormatter(locale)
        .withResolverStyle(ResolverStyle.STRICT);
  }

  private LocalDateTime parseTimestamp(String value) {
    DateTimeParseException failure = null;
    for (DateTimeFormatter format : timestampFormats) {
      try {
        return LocalDateTime.parse(value, format);
      } catch (DateTimeParseException ex) {
        failure = ex;
      }
    }
    throw failure;
  }

  private List<Instant> timestamps(String value) {
    LocalDateTime localTimestamp = parseTimestamp(value.trim());
    List<ZoneOffset> validOffsets = logZone.getRules().getValidOffsets(localTimestamp);
    if (validOffsets.isEmpty()) {
      throw new DateTimeException("Audit timestamp falls in a clock gap");
    }
    return validOffsets.stream().map(localTimestamp::toInstant).sorted().toList();
  }

  private static boolean matches(
      ParsedLine line,
      Request request,
      AuditTrailSearchElement restricted,
      FileManifest file,
      int lineNumber) {
    if (!restricted.getDomains().contains(line.domain())
        || !restricted.getActions().contains(line.action())
        || !requiredFieldsMatch(line, request)
        || !identifierMatches(line, request)
        || !actorMatches(restricted, line.username())
        || (line.complete() && !textMatches(line, request))) {
      return false;
    }
    boolean included = inWindow(line.timestamp(), request);
    if (line.candidates().stream()
        .anyMatch(candidate -> inWindow(candidate, request) != included)) {
      throw failure(
          file.safeName(),
          lineNumber,
          new DateTimeException("Ambiguous audit timestamp affects inclusion"));
    }
    // A cut-off event fails only the searches it belongs to.
    if (included && !line.complete()) {
      throw failure(file.safeName(), lineNumber, null);
    }
    return included;
  }

  private static boolean inWindow(Instant timestamp, Request request) {
    return !timestamp.isBefore(request.fromInclusive())
        && timestamp.isBefore(request.toExclusive());
  }

  private static boolean requiredFieldsMatch(ParsedLine line, Request request) {
    Map<String, Object> data = line.result().getEvent().getData().getData();
    boolean related = request.oid() != null && !request.oid().equals(data.get("id"));
    if (related
        && !request.requiredFields().isEmpty()
        && request.requiredFields().keySet().stream()
            .noneMatch(field -> data.get(field.split("\\.")[0]) != null)) {
      return request.relatedFallbackFrom() != null
          && !line.timestamp().isBefore(request.relatedFallbackFrom());
    }
    for (var required : request.requiredFields().entrySet()) {
      Object value = line.result().getEvent().getData().getData();
      for (String part : required.getKey().split("\\.")) {
        value = value instanceof Map<?, ?> fields ? fields.get(part) : null;
      }
      if (value == null || !required.getValue().equals(value.toString())) {
        return false;
      }
    }
    return true;
  }

  private static boolean identifierMatches(ParsedLine line, Request request) {
    if (request.oid() == null) {
      return true;
    }
    Map<String, Object> data = line.result().getEvent().getData().getData();
    return request.oid().equals(data.get("id"))
        || request.relatedIdentifierFields().stream()
            .anyMatch(field -> request.oid().equals(data.get(field)));
  }

  private static boolean textMatches(ParsedLine line, Request request) {
    String search = request.search();
    if (search == null) {
      return true;
    }
    HistoricData event = line.result().getEvent();
    return containsIgnoreCase(line.username(), search)
        || containsIgnoreCase(event.getFullName(), search)
        || containsIgnoreCase(line.action().name(), search)
        || containsData(event.getData().getData(), request.searchableFields(), search);
  }

  private static boolean containsIgnoreCase(String value, String search) {
    return value != null && foldForSearch(value).contains(search);
  }

  /**
   * Text in a form where case-insensitive matching works in every script: NFC-normalized, then
   * Unicode full case folding (so {@code ß} matches {@code SS}) without the Turkish dotless-i rule,
   * then normalized again because folding can denormalize.
   */
  static String foldForSearch(String value) {
    Normalizer2 nfc = Normalizer2.getNFCInstance();
    return nfc.normalize(UCharacter.foldCase(nfc.normalize(value), true));
  }

  private static boolean containsData(Map<String, Object> data, Set<String> fields, String search) {
    return data.entrySet().stream()
        .filter(entry -> fields.contains(entry.getKey()))
        .anyMatch(
            entry ->
                containsIgnoreCase(entry.getKey(), search)
                    || containsValue(entry.getValue(), search));
  }

  private static boolean containsValue(Object value, String search) {
    if (value == null) {
      return false;
    }
    if (value instanceof Map<?, ?> map) {
      return map.entrySet().stream()
          .anyMatch(
              entry ->
                  containsIgnoreCase(String.valueOf(entry.getKey()), search)
                      || containsValue(entry.getValue(), search));
    }
    if (value instanceof Iterable<?> iterable) {
      for (Object item : iterable) {
        if (containsValue(item, search)) {
          return true;
        }
      }
      return false;
    }
    return containsIgnoreCase(value.toString(), search);
  }

  private static boolean actorMatches(AuditTrailSearchElement restricted, String username) {
    if (restricted.getUsernames().isEmpty()) {
      return true;
    }
    if (restricted.getUsernames().contains(username)) {
      return true;
    }
    if (username.contains(OPERATE_AS_DELIMITER)) {
      String[] operatedAs = username.split(OPERATE_AS_DELIMITER, 2);
      return restricted.getUsernames().contains(operatedAs[0])
          || restricted.getUsernames().contains(operatedAs[1]);
    }
    return false;
  }

  private void certify(Map<Path, FileManifest> original, Request request) {
    // The scan reads original sizes only. Files must keep their keys and never shrink; unchanged
    // sizes require unchanged mtimes. Appends must end in a newline, with every audit event at or
    // after toExclusive regardless of other filters. After append validation, size, mtime and key
    // must still match the certification manifest.
    Map<Path, FileManifest> current = enumerate();
    if (!original.keySet().equals(current.keySet())) {
      throw new StrictReadException("audit-manifest", 0, null);
    }
    for (Map.Entry<Path, FileManifest> entry : original.entrySet()) {
      FileManifest before = entry.getValue();
      FileManifest after = current.get(entry.getKey());
      if (!sameIdentity(before, after) || after.size() < before.size()) {
        throw failure(before.safeName(), 0, null);
      }
      if (after.size() == before.size()) {
        if (!after.modifiedTime().equals(before.modifiedTime())) {
          throw failure(before.safeName(), 0, null);
        }
        continue;
      }
      validateAppend(before, after, request);
    }
  }

  private void validateAppend(FileManifest before, FileManifest after, Request request) {
    withChannel(
        after,
        channel -> {
          channel.position(before.size());
          long appendedSize = after.size() - before.size();
          try (BufferedReader reader = lineReader(channel, appendedSize)) {
            int lineNumber = 0;
            String line;
            while ((line = reader.readLine()) != null) {
              lineNumber++;
              if (line.isBlank()) {
                continue;
              }
              Optional<ParsedLine> parsed = parseAuditLine(line, after, lineNumber);
              if (parsed.isPresent() && parsed.get().timestamp().isBefore(request.toExclusive())) {
                throw failure(after.safeName(), lineNumber, null);
              }
            }
          }
          BasicFileAttributes finalAttributes = attributes(after.path());
          if (finalAttributes.size() != after.size()
              || !finalAttributes.lastModifiedTime().equals(after.modifiedTime())
              || !Objects.equals(finalAttributes.fileKey(), after.fileKey())) {
            throw failure(after.safeName(), 0, null);
          }
          if (appendedSize > 0 && readByte(channel, after.size() - 1) != '\n') {
            throw failure(after.safeName(), 0, null);
          }
          return null;
        });
  }

  private static boolean sameIdentity(FileManifest before, FileManifest after) {
    return before.fileKey() != null
        && after.fileKey() != null
        && Objects.equals(before.fileKey(), after.fileKey());
  }

  private static BasicFileAttributes attributes(Path path) throws IOException {
    return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
  }

  private static FileChannel open(FileManifest file) throws IOException {
    try {
      Set<PosixFilePermission> permissions =
          Files.getPosixFilePermissions(file.path(), LinkOption.NOFOLLOW_LINKS);
      if (!permissions.contains(PosixFilePermission.OWNER_READ)
          && !permissions.contains(PosixFilePermission.GROUP_READ)
          && !permissions.contains(PosixFilePermission.OTHERS_READ)) {
        throw new IOException("Audit file has no POSIX read permissions");
      }
    } catch (UnsupportedOperationException ignored) {
      // The provider does not expose POSIX permissions; FileChannel.open remains authoritative.
    }
    return FileChannel.open(file.path(), READ_OPTIONS);
  }

  /** Opens the file, runs the read and reports any I/O or access failure against the file. */
  private static <T> T withChannel(FileManifest file, ChannelRead<T> read) {
    try (FileChannel channel = open(file)) {
      return read.apply(channel);
    } catch (IOException | SecurityException ex) {
      throw failure(file.safeName(), 0, ex);
    }
  }

  @FunctionalInterface
  private interface ChannelRead<T> {
    T apply(FileChannel channel) throws IOException;
  }

  /** Reads at most {@code maxCount} bytes as UTF-8 lines; closing it leaves the channel open. */
  private static BufferedReader lineReader(FileChannel channel, long maxCount) throws IOException {
    // validateAppend checks the channel's final byte after the reader closes.
    InputStream input =
        BoundedInputStream.builder()
            .setInputStream(Channels.newInputStream(channel))
            .setMaxCount(maxCount)
            .setPropagateClose(false)
            .get();
    return new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
  }

  private static StrictReadException failure(String safeName, int lineNumber, Throwable cause) {
    return new StrictReadException(safeName, lineNumber, cause);
  }

  /** Exact filters for one bounded scan. */
  public record Request(
      Instant fromInclusive,
      Instant toExclusive,
      Set<AuditDomain> domains,
      Set<AuditAction> actions,
      String oid,
      Set<String> requestedUsernames,
      User actor,
      int ceiling,
      boolean bypassActorDirectory,
      String search,
      Set<String> searchableFields,
      Set<String> relatedIdentifierFields,
      Map<String, String> requiredFields,
      Instant relatedFallbackFrom) {

    public Request(
        Instant fromInclusive,
        Instant toExclusive,
        Set<AuditDomain> domains,
        Set<AuditAction> actions,
        String oid,
        Set<String> requestedUsernames,
        User actor,
        int ceiling,
        boolean bypassActorDirectory,
        String search,
        Set<String> searchableFields,
        Set<String> relatedIdentifierFields,
        Map<String, String> requiredFields) {
      this(
          fromInclusive,
          toExclusive,
          domains,
          actions,
          oid,
          requestedUsernames,
          actor,
          ceiling,
          bypassActorDirectory,
          search,
          searchableFields,
          relatedIdentifierFields,
          requiredFields,
          null);
    }

    public Request(
        Instant fromInclusive,
        Instant toExclusive,
        Set<AuditDomain> domains,
        Set<AuditAction> actions,
        String oid,
        Set<String> requestedUsernames,
        User actor,
        int ceiling) {
      this(
          fromInclusive,
          toExclusive,
          domains,
          actions,
          oid,
          requestedUsernames,
          actor,
          ceiling,
          false,
          null,
          Set.of(),
          Set.of(),
          Map.of());
    }

    public Request(
        Instant fromInclusive,
        Instant toExclusive,
        Set<AuditDomain> domains,
        Set<AuditAction> actions,
        String oid,
        Set<String> requestedUsernames,
        User actor,
        int ceiling,
        boolean bypassActorDirectory) {
      this(
          fromInclusive,
          toExclusive,
          domains,
          actions,
          oid,
          requestedUsernames,
          actor,
          ceiling,
          bypassActorDirectory,
          null,
          Set.of(),
          Set.of(),
          Map.of());
    }

    public Request(
        Instant fromInclusive,
        Instant toExclusive,
        Set<AuditDomain> domains,
        Set<AuditAction> actions,
        String oid,
        Set<String> requestedUsernames,
        User actor,
        int ceiling,
        boolean bypassActorDirectory,
        String search) {
      this(
          fromInclusive,
          toExclusive,
          domains,
          actions,
          oid,
          requestedUsernames,
          actor,
          ceiling,
          bypassActorDirectory,
          search,
          Set.of(),
          Set.of(),
          Map.of());
    }

    public Request {
      Objects.requireNonNull(fromInclusive, "Audit start");
      Objects.requireNonNull(toExclusive, "Audit end");
      Objects.requireNonNull(domains, "Audit domains");
      Objects.requireNonNull(actions, "Audit actions");
      Objects.requireNonNull(requestedUsernames, "Audit usernames");
      Objects.requireNonNull(actor, "Audit actor");
      if (!fromInclusive.isBefore(toExclusive)) {
        throw new IllegalArgumentException("Audit interval must be non-empty");
      }
      if (ceiling < 1) {
        throw new IllegalArgumentException("Audit result ceiling must be positive");
      }
      domains = Set.copyOf(domains);
      actions = Set.copyOf(actions);
      requestedUsernames = Set.copyOf(requestedUsernames);
      search = search == null ? null : foldForSearch(search.trim());
      search = search == null || search.isBlank() ? null : search;
      requiredFields = Map.copyOf(requiredFields);
      searchableFields = Set.copyOf(searchableFields);
      relatedIdentifierFields = Set.copyOf(relatedIdentifierFields);
    }
  }

  record FileManifest(
      Path path, String safeName, Object fileKey, long size, FileTime modifiedTime) {}

  interface ReadObserver {
    ReadObserver NONE = new ReadObserver() {};

    default void afterManifest(int attempt, List<FileManifest> manifest) {}

    default void beforeOpen(int attempt, FileManifest file) {}

    default void afterRead(int attempt, List<FileManifest> manifest) {}
  }

  static final class StrictReadException extends RuntimeException {
    @Getter private final String safeFile;
    @Getter private final int lineNumber;

    StrictReadException(String safeFile, int lineNumber, Throwable cause) {
      super("Cannot consistently read audit file " + safeFile + " at line " + lineNumber, cause);
      this.safeFile = safeFile;
      this.lineNumber = lineNumber;
    }
  }

  private record BoundaryLine(String content, int lineNumber) {}

  private record ParsedLine(
      Instant timestamp,
      List<Instant> candidates,
      AuditDomain domain,
      AuditAction action,
      String username,
      boolean complete,
      AuditTrailSearchResult result) {}

  private static final class VisibilityConfig implements IAuditTrailSearchConfig {
    private final Request request;

    private VisibilityConfig(Request request) {
      this.request = request;
    }

    @Override
    public Date getDateFrom() {
      return null;
    }

    @Override
    public void setDateFrom(Date ignored) {}

    @Override
    public Date getDateTo() {
      return null;
    }

    @Override
    public void setDateTo(Date ignored) {}

    @Override
    public Set<String> getUsernames() {
      return request.requestedUsernames();
    }

    @Override
    public Set<AuditDomain> getDomains() {
      return request.domains();
    }

    @Override
    public Set<AuditAction> getActions() {
      return request.actions();
    }

    @Override
    public String getOid() {
      return request.oid();
    }
  }
}
