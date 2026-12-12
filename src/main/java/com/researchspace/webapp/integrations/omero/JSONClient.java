package com.researchspace.webapp.integrations.omero;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonStructure;
import jakarta.json.JsonValue;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import lombok.SneakyThrows;
import org.apache.http.HttpEntity;
import org.apache.http.HttpException;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.NameValuePair;
import org.apache.http.client.ClientProtocolException;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.methods.RequestBuilder;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.cookie.BasicClientCookie;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

/**
 * An example for using the OMERO JSON API with Java
 *
 * <p>Run it with command line parameters: --omero.webhost=http://[OMERO.Web URL]
 * --omero.servername=[SERVER_NAME] --omero.user=[USERNAME] --omero.pass=[PASSWORD]
 *
 * <p>This example client needs additional dependencies: Java API for JSON Processing
 * (https://javaee.github.io/jsonp/): <dependency org="org.glassfish" name="jakarta.json"
 * rev="1.0.4"/> Apache HTTPComponents (https://hc.apache.org/index.html): <dependency
 * org="org.apache.httpcomponents" name="httpcore" rev="4.4.6"> <dependency
 * org="org.apache.httpcomponents" name="httpclient" rev="4.5.3"/> <dependency
 * org="org.apache.httpcomponents" name="httpmime" rev="4.5.3">
 *
 * <p>Each instance owns one HTTP connection pool, so close it when done. An instance is not thread
 * safe: it holds one session's cookies and CSRF token, so use it from one thread only.
 *
 * @author Dominik Lindner &nbsp;&nbsp;&nbsp;&nbsp; <a
 *     href="mailto:d.lindner@dundee.ac.uk">d.lindner@dundee.ac.uk</a>
 */
public class JSONClient implements AutoCloseable {

  static final int DEFAULT_CONNECT_TIMEOUT_MS = 5000;
  static final int DEFAULT_READ_TIMEOUT_MS = 60000;

  /** The only thumbnail form OMERO sends, and the only one RSpace caches. */
  public static final String JPEG_DATA_URI_PREFIX = "data:image/jpeg;base64,";

  /** A response OMERO answered with an unexpected status or content type. */
  public static class UnexpectedResponseException extends HttpException {
    private final int status;

    UnexpectedResponseException(String message, int status) {
      super(message);
      this.status = status;
    }

    public int getStatus() {
      return status;
    }
  }

  private static final Logger LOG = LoggerFactory.getLogger(JsonObject.class);

  /** The base API URL */
  private String baseURL;

  /** The base URL used for requests, including API version */
  private String requestURL;

  /** The URLs the API provides */
  private Map<String, String> serviceURLs;

  /** The OMERO.web root URL, derived from the servers URL during discovery */
  private String rootUrl;

  /** The http client */
  private final CloseableHttpClient httpClient;

  /** The http context, holding the session cookies */
  private final HttpClientContext httpContext;

  /** The CSRF token * */
  private String token;

  /**
   * Creates a new JSON client with the default timeouts
   *
   * @param baseURL The base API URL
   */
  public JSONClient(String baseURL) {
    this(baseURL, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
  }

  /**
   * Creates a new JSON client
   *
   * @param baseURL The base API URL
   * @param connectTimeoutMs connect and connection-pool timeout
   * @param readTimeoutMs socket read timeout
   */
  public JSONClient(String baseURL, int connectTimeoutMs, int readTimeoutMs) {
    this(
        baseURL,
        HttpClients.custom()
            .setDefaultRequestConfig(
                RequestConfig.custom()
                    .setConnectTimeout(connectTimeoutMs)
                    .setConnectionRequestTimeout(connectTimeoutMs)
                    .setSocketTimeout(readTimeoutMs)
                    .build())
            .build());
  }

  /** Runs API discovery on the given client, closing it if discovery fails. */
  @SneakyThrows
  JSONClient(String baseURL, CloseableHttpClient http) {
    this.baseURL = baseURL + "/api";
    this.httpClient = http;
    this.httpContext = HttpClientContext.create();
    this.httpContext.setCookieStore(new BasicCookieStore());
    try {
      getVersion();
      getURLs();
    } catch (Throwable t) {
      try {
        http.close();
      } catch (IOException closeFailure) {
        t.addSuppressed(closeFailure);
      }
      throw t;
    }
  }

  /** Closes the HTTP connection pool. */
  @Override
  public void close() {
    try {
      httpClient.close();
    } catch (IOException e) {
      LOG.warn("Could not close the OMERO HTTP client", e);
    }
  }

  /**
   * Get the available API versions
   *
   * @return See above
   * @throws Exception If something went wrong
   */
  public List<JsonObject> getVersion() throws Exception {
    JsonObject json = (JsonObject) get(baseURL);
    JsonArray jarray = json.getJsonArray("data");
    List<JsonObject> result = new ArrayList<JsonObject>();
    for (JsonValue value : jarray) {
      result.add((JsonObject) value);
    }

    JsonObject server = result.get(result.size() - 1);
    this.requestURL = server.getJsonString("url:base").getString();

    return result;
  }

  @SneakyThrows
  public Map<String, String> getURLs() {
    JsonObject json = (JsonObject) get(requestURL);

    this.serviceURLs = new HashMap<String, String>();

    for (Entry<String, JsonValue> entry : json.entrySet()) {
      this.serviceURLs.put(entry.getKey(), ((JsonString) entry.getValue()).getString());
    }
    this.rootUrl = this.serviceURLs.get("url:servers").replace("/api/v0/servers/", "");

    return this.serviceURLs;
  }

  /**
   * Get the accessible servers
   *
   * @return See above
   * @throws Exception If something went wrong
   */
  public Map<String, Integer> getServers() throws Exception {
    Map<String, Integer> result = new HashMap<String, Integer>();
    String url = serviceURLs.get("url:servers");
    JsonObject json = (JsonObject) get(url);
    JsonArray data = json.getJsonArray("data");
    for (int i = 0; i < data.size(); i++) {
      JsonObject server = data.getJsonObject(i);
      result.put(server.getString("server"), server.getInt("id"));
    }
    return result;
  }

  /**
   * Request a CSRF token
   *
   * @return The CSRF token
   * @throws Exception If something went wrong
   */
  private String getCSRFToken() throws Exception {
    String url = serviceURLs.get("url:token");
    JsonObject json = (JsonObject) get(url);
    return json.getJsonString("data").getString();
  }

  /**
   * Log in a server
   *
   * @param username The username
   * @param password The password
   * @param serverId The server id
   * @return the login's {@code eventContext}, or null unless OMERO answered {@code "success": true}
   *     with an {@code eventContext} holding an integral numeric {@code userId}
   * @throws Exception If something went wrong
   */
  public JsonObject login(String username, String password, int serverId) throws Exception {
    // the constructor has already discovered the service URLs
    this.token = getCSRFToken();
    BasicClientCookie cookie = new BasicClientCookie("csrftoken", this.token);
    cookie.setDomain(getRootUrl().replace("https://", ""));
    cookie.setPath("/");
    this.httpContext.getCookieStore().addCookie(cookie);
    String url = serviceURLs.get("url:login");
    Map<String, String> params = new HashMap<String, String>();
    params.put("server", "" + serverId);
    params.put("username", username);
    params.put("password", password);
    try {
      JsonObject response = (JsonObject) post(url, params);
      JsonValue eventContext = response.get("eventContext");
      if (JsonValue.TRUE.equals(response.get("success"))
          && eventContext instanceof JsonObject context
          && context.get("userId") instanceof JsonNumber userId
          && userId.isIntegral()) {
        return context;
      }
      LOG.error("OMERO login for user {} did not succeed or returned no user id", username);
    } catch (Exception e) {
      LOG.error("Error performing POST for login for user: {}", username, e);
    }
    return null;
  }

  @SneakyThrows(Exception.class)
  public Collection<JsonObject> listDatasetsForProject(JsonObject project) {
    List<JsonObject> result = new ArrayList<JsonObject>();
    String rootUrl = getRootUrl();
    // Gets all datasets, not limited to batch of 200 max, this call is faster than using standard
    // JSON API
    // Note that projects can have thousands of datasets and React performance degrades when that is
    // the case.
    String datasetUrl =
        rootUrl
            + "/webclient/api/datasets/?id="
            + project.getJsonNumber("@id").longValueExact()
            + "&page=0";
    JsonObject json = (JsonObject) get(datasetUrl);
    JsonArray data = json.getJsonArray("datasets");
    for (int i = 0; i < data.size(); i++) {
      result.add(data.getJsonObject(i));
    }
    return result;
  }

  @SneakyThrows(Exception.class)
  public Collection<JsonObject> listPlatesForScreen(JsonObject screen) {
    String plateID = "" + screen.getJsonNumber("@id").longValueExact();
    String root = getRootUrl();
    String url = root + "/webclient/api/plates/?id=" + plateID + "&page=0";
    return getBatchesOfData(url, 0, "plates");
  }

  @SneakyThrows(Exception.class)
  public JsonObject getDataSetWithId(String id) {
    String datasetUrl = serviceURLs.get("url:datasets");
    JsonObject json = (JsonObject) get(datasetUrl + id + "?childCount=true");
    return json.getJsonObject("data");
  }

  @SneakyThrows(Exception.class)
  public JsonObject getPlateWithId(String id) {
    String plateUrl = serviceURLs.get("url:plates");
    JsonObject json = (JsonObject) get(plateUrl + id + "?childCount=true");
    return json.getJsonObject("data");
  }

  @SneakyThrows(Exception.class)
  public JsonObject getPlateAcquisitionWithId(String id) {
    String plateUrl = serviceURLs.get("url:plates");
    JsonObject json = (JsonObject) get(plateUrl + id + "?childCount=true");
    return json.getJsonObject("data");
  }

  public List<String> getAnnotations(String rootUrl, String type, Long id) {
    Map<Long, List<String>> results = getAnnotations(rootUrl, type, List.of(id));
    return results.get(id) != null ? results.get(id) : Collections.EMPTY_LIST;
  }

  @SneakyThrows(Exception.class)
  public Map<Long, List<String>> getAnnotations(String rootUrl, String type, List<Long> ids) {
    Map<Long, List<String>> results = new HashMap<>();
    if (ids.size() > 50) { // 50 appears to be MAX PARAMS value in Omero Python app src code.
      List<Long> subsetParams = new ArrayList<>();
      for (Long id : ids) {
        subsetParams.add(id);
        if (subsetParams.size() == 50) {
          results.putAll(getAnnotations(rootUrl, type, subsetParams));
          subsetParams.clear();
        }
      }
      if (subsetParams.size() > 0) {
        results.putAll(getAnnotations(rootUrl, type, subsetParams));
      }
      return results;
    }
    List<String> params = new ArrayList<>();
    for (long id : ids) {
      params.add(type + "=" + id);
    }
    String annotationsUrl = rootUrl + "/webclient/api/annotations/";
    JsonObject annotations = (JsonObject) get(annotationsUrl, params);
    return getDisplayString(annotations);
  }

  private static Map<Long, List<String>> getDisplayString(JsonObject annotationData) {
    Map<Long, List<String>> results = new HashMap<>();
    JsonArray annotations = annotationData.getJsonArray("annotations");
    for (int i = 0; i < annotations.size(); i++) {
      JsonObject value = (JsonObject) annotations.get(i);
      Long parentID =
          value.getJsonObject("link").getJsonObject("parent").getJsonNumber("id").longValue();
      if (value.get("ns") != null && !value.get("ns").toString().equals("null")) {
        String nameSpace = value.getString("ns").toLowerCase();
        if (nameSpace.contains("rating")) {
          String ratingStr = "Rating = " + value.get("longValue").toString();
          addToMapAndMakeNewEntryIfNeeded(results, parentID, ratingStr);
          continue;
        }
      }
      String jsonClass = value.getString("class").toLowerCase();
      if (jsonClass.contains("mapannotation")) {
        JsonArray data = value.getJsonArray("values");
        for (int j = 0; j < data.size(); j++) {
          JsonArray valuePair = (JsonArray) data.get(j);
          String vPair = valuePair.getString(0) + " = " + valuePair.getString(1);
          addToMapAndMakeNewEntryIfNeeded(results, parentID, vPair);
        }
      } else if (jsonClass.contains("longannotation")) {
        addToMapAndMakeNewEntryIfNeeded(results, parentID, value.get("longValue").toString());
      } else if (jsonClass.contains("doubleannotation")) {
        addToMapAndMakeNewEntryIfNeeded(results, parentID, value.get("doubleValue").toString());
      } else if (jsonClass.contains("booleanannotation")) {
        addToMapAndMakeNewEntryIfNeeded(results, parentID, value.get("boolValue").toString());
      } else if (jsonClass.contains("termannotation")) {
        addToMapAndMakeNewEntryIfNeeded(
            results, parentID, "Term = " + value.get("termValue").toString());
      } else if (jsonClass.contains("comment")) {
        addToMapAndMakeNewEntryIfNeeded(
            results, parentID, "Comment = " + value.get("textValue").toString());
      } else if (jsonClass.contains("tag")) {
        addToMapAndMakeNewEntryIfNeeded(
            results, parentID, "Tag = " + value.get("textValue").toString());
      } else if (jsonClass.contains("XmlAnnotation")) {
        addToMapAndMakeNewEntryIfNeeded(
            results, parentID, "Xml = " + value.get("textValue").toString());
      } else if (jsonClass.contains("file")) {
        addToMapAndMakeNewEntryIfNeeded(
            results, parentID, "File = " + value.getJsonObject("file").get("path").toString());
      } else if (jsonClass.contains("time")) {
        addToMapAndMakeNewEntryIfNeeded(
            results, parentID, "Time = " + value.get("timeValue").toString());
      }
    }
    return results;
  }

  private static void addToMapAndMakeNewEntryIfNeeded(
      Map<Long, List<String>> target, Long key, String value) {
    if (target.get(key) == null) {
      List<String> entryList = new ArrayList<>();
      entryList.add(value);
      target.put(key, entryList);
    } else {
      target.get(key).add(value);
    }
  }

  public Collection<JsonObject> listProjects() throws Exception {
    String url = serviceURLs.get("url:projects") + "?childCount=true";
    return getBatchesOfData(url, 0);
  }

  public JsonObject getProjectWithId(long projectid) throws Exception {
    String url = serviceURLs.get("url:projects");
    JsonObject json = (JsonObject) get(url + "/" + projectid);
    return json.getJsonObject("data");
  }

  public JsonObject getScreenWithId(long screenid) throws Exception {
    String url = serviceURLs.get("url:screens");
    JsonObject json = (JsonObject) get(url + "/" + screenid);
    return json.getJsonObject("data");
  }

  public Collection<JsonObject> listScreens() throws Exception {
    String url = serviceURLs.get("url:screens") + "?childCount=true";
    return getBatchesOfData(url, 0);
  }

  /**
   * Fetches the thumbnails for the given {@code id=} parameters in one request. OMERO.web accepts
   * at most 50 ids per request, so callers batch larger sets.
   *
   * @return the requested ids whose value is a complete JPEG data URI
   */
  @SneakyThrows
  public Map<Long, String> getThumbnails(String urlString, List<String> params) throws Exception {
    HttpGet httpGet = null;
    Map<Long, String> results = new HashMap<>();
    Set<String> requestedIds = new HashSet<>();
    if (params == null || params.isEmpty()) httpGet = new HttpGet(urlString);
    else {
      URIBuilder builder = new URIBuilder(urlString);
      for (String param : params) {
        String[] keyValPair = param.split("=");
        builder.addParameter(keyValPair[0], keyValPair[1]);
        if ("id".equals(keyValPair[0])) {
          requestedIds.add(keyValPair[1]);
        }
      }
      builder.addParameter("_", "" + System.currentTimeMillis());
      httpGet = new HttpGet(builder.build());
    }
    // thumbnails are optional in the view: a failed batch leaves its images without one. The
    // content type is not checked because older OMERO.web releases serve this view as
    // application/javascript; an HTML page fails the JSON parse instead.
    try (CloseableHttpResponse res = httpClient.execute(httpGet, httpContext)) {
      HttpEntity entity = res.getEntity();
      try {
        if (res.getStatusLine().getStatusCode() != 200 || entity == null) {
          LOG.warn(
              "OMERO thumbnails request failed. URL: {} Status: {}",
              urlString,
              res.getStatusLine());
          return results;
        }
        JsonStructure parsed;
        try (JsonReader reader =
            Json.createReader(new BufferedReader(new InputStreamReader(entity.getContent())))) {
          parsed = reader.read();
        } catch (JsonException | ClassCastException e) {
          LOG.warn("OMERO thumbnails response is not JSON. URL: {}", urlString, e);
          return results;
        }
        if (!(parsed instanceof JsonObject)) {
          LOG.warn("OMERO thumbnails response is not a JSON object. URL: {}", urlString);
          return results;
        }
        JsonObject resultsJson = (JsonObject) parsed;
        for (String key : resultsJson.keySet()) {
          JsonValue value = resultsJson.get(key);
          if (requestedIds.contains(key)
              && value instanceof JsonString
              && isJpegDataUri(((JsonString) value).getString())) {
            results.put(Long.parseLong(key), ((JsonString) value).getString());
          }
        }
      } finally {
        EntityUtils.consumeQuietly(entity);
      }
    }
    return results;
  }

  private static boolean isJpegDataUri(String value) {
    if (!value.startsWith(JPEG_DATA_URI_PREFIX)) {
      return false;
    }
    try {
      return isJpeg(Base64.getDecoder().decode(value.substring(JPEG_DATA_URI_PREFIX.length())));
    } catch (IllegalArgumentException notBase64) {
      return false;
    }
  }

  /**
   * True when the bytes are framed as a complete JPEG: an SOI marker first and an EOI marker last.
   */
  static boolean isJpeg(byte[] data) {
    int n = data.length;
    return n >= 4
        && (data[0] & 0xff) == 0xff
        && (data[1] & 0xff) == 0xd8
        && (data[2] & 0xff) == 0xff
        && (data[n - 2] & 0xff) == 0xff
        && (data[n - 1] & 0xff) == 0xd9;
  }

  public String getRootUrl() {
    return rootUrl;
  }

  public Collection<JsonObject> listImagesForDataset(JsonObject jsonDataset) throws Exception {
    String url = jsonDataset.getString("url:images");
    return getBatchesOfData(url, 0);
  }

  private Collection<JsonObject> getBatchesOfData(String url, int offset) throws Exception {
    return getBatchesOfData(url, offset, "");
  }

  private Collection<JsonObject> getBatchesOfData(String url, int offset, String dataName)
      throws Exception {
    List<JsonObject> result = new ArrayList<JsonObject>();
    String toAdd = url.contains("?") ? "&" : "?";
    JsonObject json = (JsonObject) get(url + toAdd + "offset=" + offset);
    String dataKey = StringUtils.hasText(dataName) ? dataName : "data";
    JsonArray data = json.getJsonArray(dataKey);
    for (int i = 0; i < data.size(); i++) {
      result.add(data.getJsonObject(i));
    }
    JsonObject meta = json.getJsonObject("meta");
    if (meta != null) {
      int actualFetched = data.size();
      int actualTotal = meta.getInt("totalCount");
      if (actualTotal > (actualFetched + offset)) {
        int numLeftToFetch = actualTotal - (actualFetched + offset);
        if (numLeftToFetch > 0) {
          result.addAll(getBatchesOfData(url, (actualTotal - numLeftToFetch)));
        }
      }
    }
    return result;
  }

  public Collection<JsonObject> listWellsForPlate(JsonObject jsonPlate) throws Exception {
    String url = jsonPlate.getString("url:wells");
    return getBatchesOfData(url, 0);
  }

  public Collection<JsonObject> listWellsForPlateAcquisition(
      JsonObject jsonPlate, long plateAcquisitionID, int wellIndex) throws Exception {
    String url = jsonPlate.getString("url:plateacquisitions");
    if (plateAcquisitionID
        == jsonPlate
            .getJsonNumber("@id")
            .longValue()) { // fake plateAcquisitionID used when plate links directly to wells
      JsonArray wellsUrlArray = jsonPlate.getJsonArray("url:wellsampleindex_wells");
      String wellsURL = wellsUrlArray.getString(wellIndex);
      return getBatchesOfData(wellsURL, 0);
    } else {
      JsonObject json = (JsonObject) get(url);
      JsonArray data = json.getJsonArray("data");
      for (int i = 0; i < data.size(); i++) {
        JsonObject jsonPlateAcquisition = data.getJsonObject(i);
        if (jsonPlateAcquisition.getJsonNumber("@id").longValueExact() == plateAcquisitionID) {
          JsonArray wellsUrlArray = jsonPlateAcquisition.getJsonArray("url:wellsampleindex_wells");
          String wellsURL = wellsUrlArray.getString(wellIndex);
          return getBatchesOfData(wellsURL, 0);
        }
      }
    }
    return null;
  }

  @SneakyThrows
  public Collection<JsonObject> listAcquisitionsForPlate(JsonObject jsonPlate) throws Exception {
    String url = jsonPlate.getString("url:plateacquisitions");
    return getBatchesOfData(url, 0);
  }

  @SneakyThrows // contains more data than images retrieved in batch
  public JsonObject getSingleImage(JsonObject jsonImage) throws Exception {
    String url = jsonImage.getString("url:image");
    JsonObject json = (JsonObject) get(url);
    return json.getJsonObject("data");
  }

  /**
   * @return the image, or null when OMERO answers 404 (the image does not exist or the user cannot
   *     read it) or the response has no data
   */
  @SneakyThrows // contains more data than images retrieved in batch
  public JsonObject getSingleImage(long imageID) throws Exception {
    String imageUrl = serviceURLs.get("url:images");
    JsonObject json;
    try {
      json = (JsonObject) get(imageUrl + imageID);
    } catch (UnexpectedResponseException e) {
      if (e.getStatus() == 404) {
        return null;
      }
      throw e;
    }
    return json.getJsonObject("data");
  }

  @SneakyThrows
  public Collection<JsonObject> getRoisForImage(JsonObject imageJson) {
    String roisUrl = imageJson.get("url:rois") != null ? imageJson.getString("url:rois") : "";
    if (StringUtils.hasText(roisUrl)) {
      return getBatchesOfData(roisUrl, 0);
    }
    return null;
  }

  /**
   * Update an object
   *
   * @param object The JSON object
   * @return The updated object
   * @throws Exception If something went wrong
   */
  public JsonObject update(JsonObject object) throws Exception {
    String url = serviceURLs.get("url:save");
    JsonObject updatedObject = (JsonObject) put(url, object);
    return updatedObject;
  }

  /**
   * Perform a get request
   *
   * @param urlString The request URL
   * @return The response
   * @throws Exception Exception If something went wrong
   */
  private JsonStructure get(String urlString) throws Exception {
    return get(urlString, Collections.EMPTY_LIST);
  }

  private JsonStructure get(String urlString, List<String> params) throws Exception {
    long currTime = System.currentTimeMillis();
    URIBuilder builder = new URIBuilder(urlString);
    HttpGet httpGet = null;
    if (params != null) {
      for (String param : params) {
        String[] keyValPair = param.split("=");
        builder.addParameter(keyValPair[0], keyValPair[1]);
      }
    }
    builder.addParameter("_", "" + currTime);
    httpGet = new HttpGet(builder.build());

    try (CloseableHttpResponse res = httpClient.execute(httpGet, httpContext)) {
      // a redirect to the login page (expired session) arrives as a 200 HTML page
      if (res.getStatusLine().getStatusCode() != 200 || !hasContentType(res, "application/json")) {
        EntityUtils.consumeQuietly(res.getEntity());
        throw new UnexpectedResponseException(
            "GET failed. URL: "
                + urlString
                + " Status: "
                + res.getStatusLine()
                + " Content-Type: "
                + contentTypeOf(res),
            res.getStatusLine().getStatusCode());
      }
      try (JsonReader reader =
          Json.createReader(
              new BufferedReader(new InputStreamReader(res.getEntity().getContent())))) {
        return reader.read();
      }
    }
  }

  private static String contentTypeOf(HttpResponse res) {
    HttpEntity entity = res.getEntity();
    return entity == null || entity.getContentType() == null
        ? ""
        : entity.getContentType().getValue();
  }

  private static boolean hasContentType(HttpResponse res, String expected) {
    return contentTypeOf(res).toLowerCase(Locale.ROOT).startsWith(expected);
  }

  /**
   * Perform a PUT request
   *
   * @param url The request URL
   * @param data The JSON data
   * @return The response
   * @throws HttpException If something went wrong
   * @throws ClientProtocolException If something went wrong
   * @throws IOException If something went wrong
   */
  private JsonStructure put(String url, JsonObject data)
      throws HttpException, ClientProtocolException, IOException {
    HttpPut httpPut = new HttpPut(url);
    if (data != null) {
      StringEntity requestEntity = new StringEntity(data.toString(), ContentType.APPLICATION_JSON);
      httpPut.setEntity(requestEntity);
    }
    httpPut.addHeader("X-CSRFToken", this.token);
    httpPut.addHeader("Referer", url);
    try (CloseableHttpResponse res = httpClient.execute(httpPut, httpContext)) {
      if (res.getStatusLine().getStatusCode() != 200) {
        EntityUtils.consumeQuietly(res.getEntity());
        throw new HttpException("PUT failed. URL: " + url + " Status:" + res.getStatusLine());
      }
      try (JsonReader reader =
          Json.createReader(
              new BufferedReader(new InputStreamReader(res.getEntity().getContent())))) {
        return reader.read();
      }
    }
  }

  /**
   * Perform a POST request
   *
   * @param url The request URL
   * @param params The paramters
   * @return The response
   * @throws HttpException If something went wrong
   * @throws ClientProtocolException If something went wrong
   * @throws IOException If something went wrong
   */
  private JsonStructure post(String url, Map<String, String> params)
      throws HttpException, ClientProtocolException, IOException {

    List<NameValuePair> nvps = new ArrayList<NameValuePair>();
    if (params != null && !params.isEmpty()) {
      for (Entry<String, String> entry : params.entrySet()) {
        nvps.add(new BasicNameValuePair(entry.getKey(), entry.getValue()));
      }
    }
    HttpUriRequest request =
        RequestBuilder.post()
            .setUri(url)
            .setHeader(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded")
            .setHeader("X-CSRFToken", this.token)
            .setHeader("Referer", url)
            .setEntity(new UrlEncodedFormEntity(nvps))
            .build();
    try (CloseableHttpResponse res = httpClient.execute(request, httpContext)) {
      if (res.getStatusLine().getStatusCode() != 200 || !hasContentType(res, "application/json")) {
        EntityUtils.consumeQuietly(res.getEntity());
        throw new HttpException(
            "POST failed. URL: "
                + url
                + " Status:"
                + res.getStatusLine()
                + " Content-Type: "
                + contentTypeOf(res));
      }
      try (JsonReader reader =
          Json.createReader(
              new BufferedReader(new InputStreamReader(res.getEntity().getContent())))) {
        return reader.read();
      }
    }
  }

  /**
   * @return the JPEG bytes, or null unless OMERO answered 200 with an {@code image/jpeg} body that
   *     is framed as a complete JPEG
   */
  @SneakyThrows
  public byte[] getRenderedThumbnail(String urlString, long imageID, int size) {
    URIBuilder builder = new URIBuilder(urlString + imageID + "/" + size + "/");
    HttpGet httpGet = new HttpGet(builder.build());
    try (CloseableHttpResponse res = httpClient.execute(httpGet, httpContext)) {
      HttpEntity entity = res.getEntity();
      try {
        if (res.getStatusLine().getStatusCode() != 200
            || !hasContentType(res, "image/jpeg")
            || entity == null) {
          LOG.warn(
              "OMERO render_thumbnail failed for image {}. Status: {} Content-Type: {}",
              imageID,
              res.getStatusLine(),
              contentTypeOf(res));
          return null;
        }
        byte[] data = EntityUtils.toByteArray(entity);
        if (!isJpeg(data)) {
          LOG.warn("OMERO render_thumbnail for image {} is not a complete JPEG", imageID);
          return null;
        }
        return data;
      } finally {
        EntityUtils.consumeQuietly(entity);
      }
    }
  }
}
