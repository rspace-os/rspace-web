// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.netfiles.NfsAuthException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The calls RSpace makes to an iRODS HTTP API server, and the only place that knows its wire
 * format. Holds the password and the current token, so it is never serialised.
 */
@Slf4j
public class IrodsHttpApi {

  public static final String SUPPORTED_VERSION = "0.7.0";

  private static final ObjectMapper JSON = new ObjectMapper();

  private final String baseUrl;
  private final String username;
  private final String password;
  private final RestTemplate restTemplate;

  private volatile ServerInfo serverInfo;
  private volatile String token;

  /**
   * Builds its own RestTemplate over java.net.http: HTTP/1.1, no redirects, 10 s to connect, 60 s
   * to read.
   */
  public IrodsHttpApi(String baseUrl, String username, String password) {
    this(baseUrl, username, password, newRestTemplate());
  }

  /** For tests: the caller binds a MockRestServiceServer to the template. */
  IrodsHttpApi(String baseUrl, String username, String password, RestTemplate restTemplate) {
    this.baseUrl = StringUtils.removeEnd(baseUrl, "/");
    this.username = username;
    this.password = password;
    this.restTemplate = restTemplate;
  }

  // Not SimpleClientHttpRequestFactory: it follows redirects on a GET, and a URL that redirects
  // must not be taken for the HTTP API server.
  private static RestTemplate newRestTemplate() {
    HttpClient httpClient =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(Duration.ofSeconds(60));
    return new RestTemplate(requestFactory);
  }

  /**
   * Whether a file system may use this URL for its HTTP API server: a full https URL, or http when
   * the deployment allows it. Endpoint paths are appended to it, so it may carry no query or
   * fragment, and users log in with their own credentials, so it may carry no user-info. Request
   * building would encode a percent escape in it a second time, so it may carry none.
   */
  public static boolean isAcceptableUrl(String url, boolean allowHttp) {
    if (StringUtils.isBlank(url)) {
      return false;
    }
    URI uri;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      return false;
    }
    String scheme = uri.getScheme();
    return StringUtils.isNotBlank(uri.getHost())
        && uri.getRawUserInfo() == null
        && !url.contains("%")
        && uri.getRawQuery() == null
        && uri.getRawFragment() == null
        && ("https".equalsIgnoreCase(scheme) || (allowHttp && "http".equalsIgnoreCase(scheme)));
  }

  /** The server's URL spelled one way, whatever spelling its file system was saved with. */
  public String serverKey() {
    URI uri = URI.create(baseUrl);
    if (uri.getScheme() == null || uri.getHost() == null) {
      return baseUrl;
    }
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    int port = uri.getPort();
    boolean defaultPort =
        port == -1 || port == ("https".equals(scheme) ? 443 : "http".equals(scheme) ? 80 : -1);
    return scheme
        + "://"
        + uri.getHost().toLowerCase(Locale.ROOT)
        + (defaultPort ? "" : ":" + port)
        + StringUtils.stripEnd(uri.getRawPath().replaceAll("/+", "/"), "/");
  }

  /** What the server says about itself in /info. */
  public record ServerInfo(String apiVersion, long maxRequestBodyBytes) {}

  /** Reads /info without a login and refuses a server that is not {@link #SUPPORTED_VERSION}. */
  public ServerInfo info() throws IOException {
    ServerInfo known = serverInfo;
    if (known != null) {
      return known;
    }
    JsonNode body = readInfo();
    String apiVersion = body == null ? null : body.path("api_version").textValue();
    if (apiVersion == null) {
      log.warn("No iRODS HTTP API answered at {}", baseUrl);
      throw new LocalizedIOException("netFileStores.irods.httpApi.notFound");
    }
    if (!SUPPORTED_VERSION.equals(apiVersion)) {
      log.warn("The iRODS HTTP API at {} is version {}", baseUrl, apiVersion);
      throw new LocalizedIOException("netFileStores.irods.httpApi.unsupportedVersion");
    }
    known = new ServerInfo(apiVersion, body.path("max_size_of_request_body_in_bytes").asLong());
    serverInfo = known;
    return known;
  }

  private JsonNode readInfo() {
    try {
      ResponseEntity<byte[]> response =
          restTemplate.exchange(uri("/info"), HttpMethod.GET, null, byte[].class);
      if (response.getStatusCode().value() != 200 || response.getBody() == null) {
        return null;
      }
      return JSON.readTree(response.getBody());
    } catch (RestClientException | IOException e) {
      log.warn("Could not read /info of the iRODS HTTP API at {}: {}", baseUrl, e.toString());
      return null;
    }
  }

  /**
   * Checks the version, then logs in. A later call logs in by itself; this is for the connection
   * test.
   */
  public synchronized void login() throws IOException {
    info();
    HttpHeaders headers = new HttpHeaders();
    headers.setBasicAuth(username, password, StandardCharsets.UTF_8);
    ResponseEntity<byte[]> response;
    try {
      response =
          restTemplate.exchange(
              uri("/authenticate"), HttpMethod.POST, new HttpEntity<>(headers), byte[].class);
    } catch (HttpClientErrorException.Unauthorized e) {
      throw new NfsAuthException("iRODS HTTP API login refused", e);
    } catch (RestClientException e) {
      throw failure("login", e);
    }
    if (response.getStatusCode().value() != 200 || response.getBody() == null) {
      throw new IOException("iRODS HTTP API login answered HTTP " + response.getStatusCode());
    }
    token = new String(response.getBody(), StandardCharsets.UTF_8).trim();
  }

  static final int QUERY_PAGE_ROWS = 500;

  /** A data object, its replicas merged: the largest size and the latest modification. */
  public record DataObject(
      long id, String name, String collection, long size, long modifiedAtMillis) {
    public String path() {
      return collection + "/" + name;
    }
  }

  public record Collection(long id, String path, String parentPath, long modifiedAtMillis) {}

  private static final String DATA_OBJECT_COLUMNS =
      "SELECT DATA_ID, DATA_NAME, COLL_NAME, DATA_SIZE, DATA_MODIFY_TIME WHERE ";
  private static final String COLLECTION_COLUMNS =
      "SELECT COLL_ID, COLL_NAME, COLL_PARENT_NAME, COLL_MODIFY_TIME WHERE ";

  private static final int NOT_A_DATA_OBJECT = -171000;
  private static final int NO_GOOD_REPLICA = -166000;
  private static final int CAT_NAME_EXISTS_AS_DATAOBJ = -834000;
  private static final int CATALOG_ALREADY_HAS_ITEM_BY_THAT_NAME = -809000;

  // Every path argument below is absolute, without a trailing slash or a doubled slash.

  /** Whether the path is a collection the user can read; false when it is anything else. */
  public boolean isCollection(String path) throws IOException {
    int status = statusCode(getJson("stat", uri("/collections", "op", "stat", "lpath", path)));
    if (status == 0) {
      return true;
    }
    // missing, not a collection and no permission are the same answer
    if (status == -170000) {
      return false;
    }
    throw new IOException("iRODS refused a collection stat: status " + status);
  }

  /**
   * Whether the user will own a data object they create in the collection, which a rename needs.
   * With inheritance on, iRODS gives a new data object the collection's permissions and no own of
   * its own to its creator, so the user owns it only through an own entry for them or for a group
   * they are in. False when that is not shown; an exception only when iRODS gives no answer.
   */
  public boolean ownsWhatItCreatesIn(String collectionPath) throws IOException {
    JsonNode answer = getJson("stat", uri("/collections", "op", "stat", "lpath", collectionPath));
    if (statusCode(answer) != 0) {
      return false;
    }
    JsonNode inheritance = answer.path("inheritance_enabled");
    JsonNode permissions = answer.path("permissions");
    if (!inheritance.isBoolean() || !permissions.isArray()) {
      return false;
    }
    if (!inheritance.booleanValue()) {
      return true;
    }
    String[] segments = collectionPath.split("/");
    if (segments.length < 2) {
      return false;
    }
    String zone = segments[1];
    List<String> ownGroups = new ArrayList<>();
    for (JsonNode entry : permissions) {
      if (!"own".equals(entry.path("perm").asText())) {
        continue;
      }
      if ("rodsgroup".equals(entry.path("type").asText())) {
        ownGroups.add(entry.path("name").asText());
      } else if (username.equals(entry.path("name").asText())
          && zone.equals(entry.path("zone").asText())) {
        return true;
      }
    }
    for (String group : ownGroups) {
      JsonNode membership =
          getJson(
              "group membership",
              uri(
                  "/users-groups",
                  "op",
                  "is_member_of_group",
                  "group",
                  group,
                  "user",
                  username,
                  "zone",
                  zone));
      if (statusCode(membership) == 0 && membership.path("is_member").booleanValue()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether no data object is at the path, as the iRODS API says, which unlike the catalog queries
   * honours permissions given through a group. An answer that is neither is an error.
   */
  public boolean isFreeForNewDataObject(String path) throws IOException {
    int status = statusCode(getJson("stat", uri("/data-objects", "op", "stat", "lpath", path)));
    if (status == NOT_A_DATA_OBJECT) {
      return true;
    }
    // no good replica: an object is there, the server only failed to read its size
    if (status == 0 || status == NO_GOOD_REPLICA) {
      return false;
    }
    throw new IOException("iRODS refused a data object stat: status " + status);
  }

  public Optional<DataObject> dataObjectByPath(String path) throws IOException {
    int slash = path.lastIndexOf('/');
    String parent = slash <= 0 ? "/" : path.substring(0, slash);
    return dataObject(
        "COLL_NAME = " + quoted(parent) + " AND DATA_NAME = " + quoted(path.substring(slash + 1)));
  }

  public Optional<DataObject> dataObjectById(long id) throws IOException {
    return dataObject("DATA_ID = " + quoted(String.valueOf(id)));
  }

  private Optional<DataObject> dataObject(String condition) throws IOException {
    return rows(DATA_OBJECT_COLUMNS + condition + " LIMIT 50").stream()
        .map(
            row ->
                new DataObject(
                    Long.parseLong(row.get(0)),
                    row.get(1),
                    row.get(2),
                    Long.parseLong(row.get(3)),
                    millis(row.get(4))))
        .reduce(
            (one, other) ->
                new DataObject(
                    one.id(),
                    one.name(),
                    one.collection(),
                    Math.max(one.size(), other.size()),
                    Math.max(one.modifiedAtMillis(), other.modifiedAtMillis())));
  }

  public Optional<Collection> collectionByPath(String path) throws IOException {
    return collection("COLL_NAME = " + quoted(path));
  }

  public Optional<Collection> collectionById(long id) throws IOException {
    return collection("COLL_ID = " + quoted(String.valueOf(id)));
  }

  private Optional<Collection> collection(String condition) throws IOException {
    return rows(COLLECTION_COLUMNS + condition + " LIMIT 1").stream()
        .findFirst()
        .map(IrodsHttpApi::toCollection);
  }

  public List<Collection> subCollections(String path) throws IOException {
    return allRows(
            COLLECTION_COLUMNS + "COLL_PARENT_NAME = " + quoted(path) + " ORDER BY COLL_ID",
            IrodsHttpApi::toCollection)
        .stream()
        // the zone root is its own parent
        .filter(collection -> !collection.path().equals(path))
        // GenQuery2 repeats a row once per route of access (irods/irods issue 8880)
        .distinct()
        .toList();
  }

  public List<DataObject> dataObjects(String path) throws IOException {
    // MAX and GROUP BY collapse the replicas of each object into one row
    return allRows(
        "SELECT DATA_ID, DATA_NAME, MAX(DATA_SIZE), MAX(DATA_MODIFY_TIME) WHERE COLL_NAME = "
            + quoted(path)
            + " GROUP BY DATA_ID, DATA_NAME ORDER BY DATA_ID",
        row ->
            new DataObject(
                Long.parseLong(row.get(0)),
                row.get(1),
                path,
                Long.parseLong(row.get(2)),
                millis(row.get(3))));
  }

  private static Collection toCollection(List<String> row) {
    return new Collection(Long.parseLong(row.get(0)), row.get(1), row.get(2), millis(row.get(3)));
  }

  // modify times are epoch seconds with leading zeros
  private static long millis(String epochSeconds) {
    return Long.parseLong(epochSeconds) * 1000;
  }

  /**
   * The only way a value enters a query: GenQuery2 reads a value with its quotes doubled as a
   * literal, and reads {@code \xNN} in it as one byte, so a backslash is sent as {@code \x5c}.
   */
  private static String quoted(String value) {
    return "'" + value.replace("\\", "\\x5c").replace("'", "''") + "'";
  }

  /**
   * Reads page after page until a page has no rows. A short page is not taken as the end, so that a
   * row cap of the server cannot silently shorten a listing.
   */
  private <T> List<T> allRows(String query, Function<List<String>, T> toItem) throws IOException {
    List<T> items = new ArrayList<>();
    int read = 0;
    while (true) {
      List<List<String>> page = rows(query + " LIMIT " + QUERY_PAGE_ROWS + " OFFSET " + read);
      if (page.isEmpty()) {
        return items;
      }
      read += page.size();
      page.forEach(row -> items.add(toItem.apply(row)));
    }
  }

  private List<List<String>> rows(String genQuery2) throws IOException {
    JsonNode answer =
        getJson(
            "query",
            uri("/query", "op", "execute_genquery", "parser", "genquery2", "query", genQuery2));
    int status = statusCode(answer);
    if (status != 0) {
      throw new IOException("iRODS refused a catalog query: status " + status);
    }
    List<List<String>> rows = new ArrayList<>();
    for (JsonNode row : answer.path("rows")) {
      List<String> values = new ArrayList<>();
      row.forEach(value -> values.add(value.asText()));
      rows.add(values);
    }
    return rows;
  }

  static final String QUOTE_IN_PATH = "netFileStores.irods.httpApi.quoteInPath";
  static final int TRANSFER_BYTES = 4 * 1024 * 1024;
  static final int MULTIPART_OVERHEAD_BYTES = 64 * 1024;

  /** The object's bytes, fetched range by range as the stream is read. */
  public InputStream read(DataObject object) {
    return new RangedInputStream(object);
  }

  /**
   * Stores the file at the path in chunks under the server's body limit (over it, the server closes
   * the connection without an answer). The first chunk truncates, the rest append, so the path must
   * be a name nothing else uses: the caller passes a partial file's name. Returns the object as
   * found after the last chunk.
   */
  public DataObject write(File source, String path) throws IOException {
    try (InputStream in = new FileInputStream(source)) {
      return write(in, source.length(), path);
    }
  }

  DataObject write(InputStream in, long length, String path) throws IOException {
    long room = info().maxRequestBodyBytes() - MULTIPART_OVERHEAD_BYTES;
    if (room <= 0) {
      throw new IOException("iRODS HTTP API body limit leaves no room for file bytes");
    }
    int chunkSize = (int) Math.min(TRANSFER_BYTES, room);
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    long offset = 0;
    byte[] chunk;
    DataObject confirmed = null;
    do {
      DataObject stored;
      boolean accepted = false;
      try {
        chunk = in.readNBytes(chunkSize);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("op", "write");
        form.add("lpath", path);
        form.add("offset", String.valueOf(offset));
        form.add("truncate", offset == 0 ? "1" : "0");
        form.add("bytes", chunk);
        sendChunk(headers, form);
        accepted = true;
        // the server answers success without testing its last block or the close, and the next
        // chunk at its own offset would hide a lost tail behind the right final size
        stored =
            dataObjectByPath(path)
                .orElseThrow(() -> new IOException("No iRODS object after a write"));
      } catch (IOException e) {
        if (confirmed != null) {
          throw new PartlyWrittenException(confirmed.id(), e);
        }
        if (accepted) {
          throw new UnconfirmedWriteException(e);
        }
        throw e;
      }
      if (confirmed != null && stored.id() != confirmed.id()) {
        throw new PartlyWrittenException(
            confirmed.id(), new IOException("Another iRODS object has the path of the write"));
      }
      offset += chunk.length;
      if (stored.size() != offset) {
        throw new IncompleteWriteException(offset, stored.size(), stored.id());
      }
      confirmed = stored;
      // an empty file is one request with no bytes
    } while (offset < length && chunk.length > 0);
    return confirmed;
  }

  // a lost or unreadable answer says nothing about what iRODS stored; only a refusal does
  private void sendChunk(HttpHeaders headers, Object form) throws IOException {
    try {
      expectSuccess("write", post("write", headers, form));
    } catch (RefusedException | NfsAuthException e) {
      throw e;
    } catch (IOException e) {
      throw new UnconfirmedWriteException(e);
    }
  }

  /** The server or iRODS answered that it did not do what was asked. */
  private static final class RefusedException extends IOException {
    private RefusedException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  /** A write whose outcome is unknown: some or all of the bytes may be at the path. */
  public static class UnconfirmedWriteException extends IOException {
    public UnconfirmedWriteException(IOException cause) {
      this("The result of an iRODS write could not be confirmed", cause);
    }

    UnconfirmedWriteException(String message, Throwable cause) {
      super(message, cause);
    }

    UnconfirmedWriteException(String message) {
      super(message);
    }
  }

  /** A write stopped after iRODS had confirmed part of it, as the object with this id. */
  public static class PartlyWrittenException extends UnconfirmedWriteException {
    private final long id;

    public PartlyWrittenException(long id, IOException cause) {
      super("iRODS stopped a write after part of it was stored", cause);
      this.id = id;
    }

    PartlyWrittenException(String message, long id) {
      super(message);
      this.id = id;
    }

    /** The iRODS id of the object written so far. */
    public long id() {
      return id;
    }
  }

  /** After a write, iRODS holds another number of bytes than were sent so far. */
  public static final class IncompleteWriteException extends PartlyWrittenException {
    public IncompleteWriteException(long sent, long stored, long id) {
      super("iRODS holds " + stored + " bytes of the " + sent + " sent", id);
    }
  }

  /** Deletes the data object for good (no trash). */
  public void remove(String path) throws IOException {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("op", "remove");
    form.add("lpath", path);
    form.add("catalog-only", "0");
    form.add("no-trash", "1");
    expectSuccess("remove", post("remove", headers, form));
  }

  /**
   * Gives the data object a new path; its id stays. iRODS refuses a new path that a data object
   * already has, whatever the user's permissions on it, and replaces nothing.
   *
   * @throws NameTakenException when a data object already has the new path
   */
  public void rename(String oldPath, String newPath) throws IOException {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("op", "rename");
    form.add("old-lpath", oldPath);
    form.add("new-lpath", newPath);
    int status = statusCode(post("rename", headers, form));
    if (status == CAT_NAME_EXISTS_AS_DATAOBJ || status == CATALOG_ALREADY_HAS_ITEM_BY_THAT_NAME) {
      throw new NameTakenException();
    }
    if (status != 0) {
      throw new IOException("iRODS refused a rename: status " + status);
    }
  }

  /** A rename was refused because a data object already has the new path. */
  public static final class NameTakenException extends IOException {
    public NameTakenException() {
      super("iRODS already has a data object of that name");
    }
  }

  private JsonNode post(String operation, HttpHeaders headers, Object form) throws IOException {
    byte[] body =
        exchange(operation, HttpMethod.POST, uri("/data-objects"), headers, form).getBody();
    return body == null || body.length == 0 ? JSON.createObjectNode() : JSON.readTree(body);
  }

  private static void expectSuccess(String operation, JsonNode answer) throws IOException {
    int status = statusCode(answer);
    if (status != 0) {
      throw new RefusedException("iRODS refused a " + operation + ": status " + status, null);
    }
  }

  /** Reads one range per request, each exactly as long as asked, and never past the end. */
  private final class RangedInputStream extends InputStream {

    private final DataObject object;
    private long position;
    private byte[] range = new byte[0];
    private int next;

    private RangedInputStream(DataObject object) {
      this.object = object;
    }

    private boolean fill() throws IOException {
      if (next < range.length) {
        return true;
      }
      if (position >= object.size()) {
        return false;
      }
      int count = (int) Math.min(TRANSFER_BYTES, object.size() - position);
      URI uri =
          uri(
              "/data-objects",
              "op",
              "read",
              "lpath",
              object.path(),
              "offset",
              String.valueOf(position),
              "count",
              String.valueOf(count));
      byte[] answer;
      try {
        answer = exchange("read", HttpMethod.GET, uri, null, null).getBody();
      } catch (NfsAuthException e) {
        throw e;
      } catch (IOException e) {
        // HTTP API 0.7.0 built on iRODS 4.3.x cannot read a path with a single quote; a later range
        // failing proves this server can, so only the first one is put down to the quote
        if (position == 0 && object.path().contains("'")) {
          log.warn("iRODS HTTP API read of a path with a single quote failed: {}", e.toString());
          throw (IOException) new LocalizedIOException(QUOTE_IN_PATH).initCause(e);
        }
        throw e;
      }
      int received = answer == null ? 0 : answer.length;
      if (received != count) {
        throw new IOException(
            "iRODS HTTP API read returned " + received + " bytes where " + count + " were asked");
      }
      range = answer;
      next = 0;
      position += count;
      return true;
    }

    @Override
    public int read() throws IOException {
      return fill() ? range[next++] & 0xff : -1;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      Objects.checkFromIndexSize(offset, length, buffer.length);
      if (length == 0) {
        return 0;
      }
      if (!fill()) {
        return -1;
      }
      int copied = Math.min(length, range.length - next);
      System.arraycopy(range, next, buffer, offset, copied);
      next += copied;
      return copied;
    }
  }

  // logs in again unless another thread already replaced the refused token
  private synchronized void renewToken(String refused) throws IOException {
    if (Objects.equals(token, refused)) {
      login();
    }
  }

  /**
   * Sends one authenticated request. On a 401 the token is renewed and the request repeated once; a
   * second 401 is an authentication failure.
   */
  private ResponseEntity<byte[]> exchange(
      String operation, HttpMethod method, URI uri, HttpHeaders headers, Object body)
      throws IOException {
    if (token == null) {
      renewToken(null);
    }
    String used = token;
    ResponseEntity<byte[]> response;
    try {
      response = send(method, uri, headers, body, used);
    } catch (HttpClientErrorException.Unauthorized first) {
      renewToken(used);
      try {
        response = send(method, uri, headers, body, token);
      } catch (HttpClientErrorException.Unauthorized second) {
        throw new NfsAuthException("iRODS HTTP API refused the renewed token", second);
      } catch (RestClientException e) {
        throw failure(operation, e);
      }
    } catch (RestClientException e) {
      throw failure(operation, e);
    }
    if (response.getStatusCode().value() != 200) {
      throw new IOException(
          "iRODS HTTP API " + operation + " answered HTTP " + response.getStatusCode().value());
    }
    return response;
  }

  private ResponseEntity<byte[]> send(
      HttpMethod method, URI uri, HttpHeaders headers, Object body, String bearer) {
    HttpHeaders withToken = new HttpHeaders();
    if (headers != null) {
      withToken.addAll(headers);
    }
    withToken.setBearerAuth(bearer);
    return restTemplate.exchange(uri, method, new HttpEntity<>(body, withToken), byte[].class);
  }

  /**
   * The URL with its parameters, given as name and value pairs. Every reserved character of a value
   * is percent-encoded, a space as %20.
   */
  private URI uri(String path, String... namesAndValues) {
    UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + path);
    Map<String, String> values = new HashMap<>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      builder.queryParam(namesAndValues[i], "{" + namesAndValues[i] + "}");
      values.put(namesAndValues[i], namesAndValues[i + 1]);
    }
    return builder.encode().buildAndExpand(values).toUri();
  }

  private JsonNode getJson(String operation, URI uri) throws IOException {
    byte[] body = exchange(operation, HttpMethod.GET, uri, null, null).getBody();
    return body == null || body.length == 0 ? JSON.createObjectNode() : JSON.readTree(body);
  }

  // an answer without a status code says nothing about what iRODS did: a failure, never a success
  private static int statusCode(JsonNode answer) throws IOException {
    JsonNode code = answer.path("irods_response").path("status_code");
    if (!code.isInt()) {
      throw new IOException("iRODS HTTP API answer without a status code");
    }
    return code.intValue();
  }

  // the message names the operation and the status only, never the URL, the token or the password
  private static IOException failure(String operation, RestClientException e) {
    String status =
        e instanceof HttpStatusCodeException http ? ": HTTP " + http.getStatusCode().value() : "";
    String message = "iRODS HTTP API " + operation + " failed" + status;
    return e instanceof HttpClientErrorException
        ? new RefusedException(message, e.getRootCause())
        : new IOException(message, e.getRootCause());
  }
}
