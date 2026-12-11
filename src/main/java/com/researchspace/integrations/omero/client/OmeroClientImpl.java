package com.researchspace.integrations.omero.client;

import com.researchspace.integrations.omero.model.DataSetRSpaceView;
import com.researchspace.integrations.omero.model.ImageRSpaceView;
import com.researchspace.integrations.omero.model.OmeroRSpaceView;
import com.researchspace.integrations.omero.model.PlateAcquisitionRSpaceView;
import com.researchspace.integrations.omero.model.PlateRSpaceView;
import com.researchspace.integrations.omero.model.ProjectRSpaceView;
import com.researchspace.integrations.omero.model.ScreenRSpaceView;
import com.researchspace.integrations.omero.model.WellRSpaceView;
import com.researchspace.webapp.integrations.omero.JSONClient;
import com.researchspace.webapp.integrations.omero.OmeroAuthController;
import com.researchspace.webapp.integrations.omero.OmeroUser;
import jakarta.json.JsonObject;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class OmeroClientImpl implements OmeroClient {

  /** How long a cached thumbnail is served before OMERO renders it again. */
  private static final Duration THUMBNAIL_TTL = Duration.ofHours(1);

  /** OMERO.web's get_thumbnails accepts at most this many ids per request. */
  private static final int THUMBNAIL_BATCH_SIZE = 50;

  /**
   * OMERO renders thumbnails with the viewing user's rendering settings, so a thumbnail is cached
   * per OMERO user.
   */
  private record ThumbnailKey(String server, long omeroUserId, long imageId) {}

  /** A thread-safe LRU of thumbnail data URIs, bounded in size and lifetime. */
  private static final class ThumbnailCache {
    private record Entry(String dataUri, Instant fetchedAt) {}

    private final Clock clock;
    private final Map<ThumbnailKey, Entry> entries;

    ThumbnailCache(int maxSize, Clock clock) {
      this.clock = clock;
      this.entries =
          new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<ThumbnailKey, Entry> eldest) {
              return size() > maxSize;
            }
          };
    }

    synchronized String get(ThumbnailKey key) {
      Entry entry = entries.get(key);
      if (entry == null) {
        return null;
      }
      if (clock.instant().isAfter(entry.fetchedAt().plus(THUMBNAIL_TTL))) {
        entries.remove(key);
        return null;
      }
      return entry.dataUri();
    }

    /**
     * Caches a thumbnail as of {@code fetchedAt}, the time its request started, so it expires an
     * hour after OMERO could have rendered it. Keeps an entry fetched later by another request.
     */
    synchronized void put(ThumbnailKey key, String dataUri, Instant fetchedAt) {
      Entry existing = entries.get(key);
      if (existing == null || !existing.fetchedAt().isAfter(fetchedAt)) {
        entries.put(key, new Entry(dataUri, fetchedAt));
      }
    }
  }

  /** A logged-in client and the OMERO user it is logged in as. */
  private record OmeroSession(JSONClient client, long omeroUserId) implements AutoCloseable {
    @Override
    public void close() {
      client.close();
    }
  }

  @Value("${omero.api.url}")
  private String omeroApiUrl;

  @Value("${omero.servername}")
  private String omeroServerName;

  private final int connectTimeoutMs;
  private final int readTimeoutMs;
  private final Clock clock;

  private final ThumbnailCache imageThumbnailsCache;
  // for large thumbnails - fetched through render_thumbnail API, about 80x sower than default
  // thumbnails.
  private final ThumbnailCache largeImageThumbnailsCache;
  private final ThumbnailCache mediumImageThumbnailsCache;

  @Autowired
  public OmeroClientImpl(
      @Value("${omero.small.thumbnail.cache.size}") int smallThumbnailCacheSize,
      @Value("${omero.medium.thumbnail.cache.size}") int mediumThumbnailCacheSize,
      @Value("${omero.large.thumbnail.cache.size}") int largeThumbnailCacheSize,
      @Value("${http.client.connectTimeoutMs:5000}") int connectTimeoutMs,
      @Value("${http.client.readTimeoutMs:60000}") int readTimeoutMs) {
    this(
        smallThumbnailCacheSize,
        mediumThumbnailCacheSize,
        largeThumbnailCacheSize,
        connectTimeoutMs,
        readTimeoutMs,
        Clock.systemUTC());
  }

  public OmeroClientImpl(
      int smallThumbnailCacheSize,
      int mediumThumbnailCacheSize,
      int largeThumbnailCacheSize,
      int connectTimeoutMs,
      int readTimeoutMs,
      Clock clock) {
    this.connectTimeoutMs = connectTimeoutMs;
    this.readTimeoutMs = readTimeoutMs;
    this.clock = clock;
    this.imageThumbnailsCache = new ThumbnailCache(smallThumbnailCacheSize, clock);
    this.mediumImageThumbnailsCache = new ThumbnailCache(mediumThumbnailCacheSize, clock);
    this.largeImageThumbnailsCache = new ThumbnailCache(largeThumbnailCacheSize, clock);
  }

  // overridable seam so tests can observe the client's lifetime
  JSONClient newJsonClient() {
    return new JSONClient(omeroApiUrl, connectTimeoutMs, readTimeoutMs);
  }

  @SneakyThrows
  @Override
  public List<? extends OmeroRSpaceView> getProjectsAndScreens(
      String credentials, String dataType) {
    try (OmeroSession session = loginJsonClient(credentials)) {
      JSONClient jsonClient = session.client();
      boolean skipScreens = false, skipProjects = false;
      if (("Projects").equals(dataType)) {
        skipScreens = true;
      } else if (("Screens").equals(dataType)) {
        skipProjects = true;
      }
      List<OmeroRSpaceView> projectsForView = new ArrayList<>();
      if (!skipProjects) {
        Collection<JsonObject> projects = jsonClient.listProjects();
        for (JsonObject jsonProject : projects) {
          projectsForView.add(new ProjectRSpaceView(jsonProject, jsonClient));
        }
      }
      if (!skipScreens) {
        Collection<JsonObject> screens = jsonClient.listScreens();
        for (JsonObject jsonScreen : screens) {
          projectsForView.add(new ScreenRSpaceView(jsonScreen, jsonClient));
        }
      }
      return projectsForView;
    }
  }

  /**
   * Returns the thumbnails of the given images, from the cache where present. Each fetched
   * thumbnail is cached as soon as its request returns. Images OMERO gives no valid thumbnail for
   * are left out and nothing is cached for them.
   */
  private Map<Long, String> getImageThumbnails(
      OmeroSession session, List<Long> imageIdsInitial, boolean fetchLarge, boolean isDetails)
      throws Exception {
    ThumbnailCache cache =
        fetchLarge
            ? largeImageThumbnailsCache
            : isDetails ? mediumImageThumbnailsCache : imageThumbnailsCache;
    Map<Long, String> results = new HashMap<>();
    Set<Long> imageIds = new LinkedHashSet<>();
    for (Long imageID : imageIdsInitial) {
      String cached = cache.get(thumbnailKey(session, imageID));
      if (cached != null) {
        results.put(imageID, cached);
      } else {
        imageIds.add(imageID);
      }
    }
    if (imageIds.isEmpty()) {
      return results;
    }
    JSONClient jsonClient = session.client();
    if (fetchLarge || isDetails) {
      // for large thumbnails - fetched through render_thumbnail API, about 80x sower than default
      // thumbnails.
      int size = fetchLarge ? 800 : 400;
      for (long imageID : imageIds) {
        Instant fetchedAt = clock.instant();
        byte[] data =
            jsonClient.getRenderedThumbnail(
                omeroApiUrl + "/webgateway/render_thumbnail/", imageID, size);
        if (data != null) {
          String dataUri =
              JSONClient.JPEG_DATA_URI_PREFIX + Base64.getEncoder().encodeToString(data);
          cache.put(thumbnailKey(session, imageID), dataUri, fetchedAt);
          results.put(imageID, dataUri);
        }
      }
    } else {
      long tStart = System.currentTimeMillis();
      List<String> params = new ArrayList<>();
      for (long imageID : imageIds) {
        params.add("id=" + imageID);
        if (params.size() == THUMBNAIL_BATCH_SIZE) {
          fetchThumbnailBatch(session, cache, params, results);
          params.clear();
        }
      }
      if (!params.isEmpty()) {
        fetchThumbnailBatch(session, cache, params, results);
      }
      log.debug("Get thumbnails took " + (System.currentTimeMillis() - tStart));
    }
    return results;
  }

  private void fetchThumbnailBatch(
      OmeroSession session, ThumbnailCache cache, List<String> params, Map<Long, String> results)
      throws Exception {
    Instant fetchedAt = clock.instant();
    Map<Long, String> fetched =
        session.client().getThumbnails(omeroApiUrl + "webclient/get_thumbnails/", params);
    for (Map.Entry<Long, String> thumbnail : fetched.entrySet()) {
      cache.put(thumbnailKey(session, thumbnail.getKey()), thumbnail.getValue(), fetchedAt);
    }
    results.putAll(fetched);
  }

  private ThumbnailKey thumbnailKey(OmeroSession session, long imageId) {
    return new ThumbnailKey(omeroServerName, session.omeroUserId(), imageId);
  }

  /** Logs in to OMERO. Throws when the server is unknown or the login fails, closing the client. */
  private OmeroSession loginJsonClient(String credentials) throws Exception {
    OmeroUser loginData =
        OmeroAuthController.OmeroAccessTokenReader.createOmeroUserCredentialsFromDelimitedString(
            credentials);
    JSONClient jsonClient = newJsonClient();
    try {
      Map<String, Integer> servers = jsonClient.getServers();
      Integer serverId = servers.get(omeroServerName);
      if (serverId == null) {
        throw new IllegalStateException("OMERO server not found: " + omeroServerName);
      }
      JsonObject eventContext =
          jsonClient.login(
              loginData.getWebClientUserName(), loginData.getWebClientPassword(), serverId);
      // login() returns null unless OMERO accepted the login and gave an integral user id
      if (eventContext == null) {
        throw new IllegalStateException("OMERO login failed or returned no user id");
      }
      return new OmeroSession(jsonClient, eventContext.getJsonNumber("userId").longValueExact());
    } catch (Throwable t) {
      jsonClient.close();
      throw t;
    }
  }

  @SneakyThrows
  @Override
  public List<DataSetRSpaceView> getDataSets(String cred, long projectid) {
    List<DataSetRSpaceView> datasets = new ArrayList<>();
    try (OmeroSession session = loginJsonClient(cred)) {
      JSONClient jsonClient = session.client();
      JsonObject jsonProject = jsonClient.getProjectWithId(projectid);
      Collection<JsonObject> datasetsJson = jsonClient.listDatasetsForProject(jsonProject);
      for (JsonObject jsonDataSet : datasetsJson) {
        datasets.add(new DataSetRSpaceView(jsonDataSet, jsonClient, projectid));
      }
    }
    return datasets;
  }

  @SneakyThrows
  @Override
  public List<PlateRSpaceView> getPlates(String cred, long screenid) {
    List<PlateRSpaceView> plates = new ArrayList<>();
    try (OmeroSession session = loginJsonClient(cred)) {
      JSONClient jsonClient = session.client();
      JsonObject jsonScreen = jsonClient.getScreenWithId(screenid);
      Collection<JsonObject> platesJson = jsonClient.listPlatesForScreen(jsonScreen);
      for (JsonObject jsonDataSet : platesJson) {
        plates.add(new PlateRSpaceView(jsonDataSet, jsonClient, screenid));
      }
    }
    return plates;
  }

  @SneakyThrows
  @Override
  public List<String> getAnnotations(String cred, long id, String type) {
    try (OmeroSession session = loginJsonClient(cred)) {
      JSONClient jsonClient = session.client();
      return jsonClient.getAnnotations(jsonClient.getRootUrl(), type, id);
    }
  }

  @SneakyThrows
  @Override
  public List<ImageRSpaceView> getImages(String credentials, long datasetID, boolean fetchLarge) {
    List<ImageRSpaceView> imagesForDisplay = new ArrayList<>();
    try (OmeroSession session = loginJsonClient(credentials)) {
      JSONClient jsonClient = session.client();
      JsonObject jsonDataset = jsonClient.getDataSetWithId("" + datasetID);
      long getStart = System.currentTimeMillis();
      Collection<JsonObject> jsonImages = jsonClient.listImagesForDataset(jsonDataset);
      long getEnd = System.currentTimeMillis();
      log.debug("List images for dataset took: " + (getEnd - getStart));
      List<Long> imageIds = new ArrayList<>();
      if (jsonImages != null) {
        for (JsonObject imageJson : jsonImages) {
          imageIds.add(imageJson.getJsonNumber("@id").longValueExact());
        }
        Map<Long, String> imageThumbnails =
            getImageThumbnails(session, imageIds, fetchLarge, false);
        for (JsonObject imageJson : jsonImages) {
          long imageID = imageJson.getJsonNumber("@id").longValueExact();
          String base64Thumbnail = imageThumbnails.get(imageID);
          ImageRSpaceView imageRSpaceView =
              new ImageRSpaceView(imageJson, datasetID, base64Thumbnail, Collections.EMPTY_LIST);
          imagesForDisplay.add(imageRSpaceView);
        }
      }
    }
    return imagesForDisplay;
  }

  @SneakyThrows
  @Override
  public ImageRSpaceView getImage(String cred, long imageID, long dataSetID, boolean fetchLarge) {
    try (OmeroSession session = loginJsonClient(cred)) {
      // checked before the cache, so a user who has lost access gets no cached thumbnail
      JsonObject imageJson = session.client().getSingleImage(imageID);
      if (imageJson == null) {
        throw new IllegalArgumentException("OMERO image not found or not readable: " + imageID);
      }
      Map<Long, String> imageThumbnails =
          getImageThumbnails(session, List.of(imageID), fetchLarge, true);
      String base64Thumbnail = imageThumbnails.get(imageID);
      return new ImageRSpaceView(imageJson, dataSetID, base64Thumbnail, Collections.EMPTY_LIST);
    }
  }

  @Override
  @SneakyThrows
  public List<PlateAcquisitionRSpaceView> getPlateAcquisitions(String credentials, long plateID) {
    List<PlateAcquisitionRSpaceView> pav = new ArrayList<>();
    try (OmeroSession session = loginJsonClient(credentials)) {
      JSONClient jsonClient = session.client();
      JsonObject jsonPlate = jsonClient.getPlateWithId("" + plateID);
      Collection<JsonObject> jpas = jsonClient.listAcquisitionsForPlate(jsonPlate);
      for (JsonObject jpa : jpas) {
        pav.add(new PlateAcquisitionRSpaceView(jpa, jsonPlate, plateID));
      }
      if (jpas.size() == 0) {
        pav.add(new PlateAcquisitionRSpaceView(jsonPlate, plateID));
      }
    }
    return pav;
  }

  @Override
  @SneakyThrows
  public List<WellRSpaceView> getWells(
      String credentials,
      long plateID,
      long plateAcquisitionID,
      boolean fetchLarge,
      int wellIndex) {
    List<WellRSpaceView> wellsForDisplay = new ArrayList<>();
    long start = System.currentTimeMillis();
    try (OmeroSession session = loginJsonClient(credentials)) {
      JSONClient jsonClient = session.client();
      JsonObject jsonPlate = jsonClient.getPlateWithId("" + plateID);
      Collection<JsonObject> jsonWells =
          jsonClient.listWellsForPlateAcquisition(jsonPlate, plateAcquisitionID, wellIndex);
      List<Long> wellSampleImageIDs = new ArrayList<>();
      if (jsonWells != null) {
        for (JsonObject jsonWell : jsonWells) {
          List<JsonObject> wellSamples = WellRSpaceView.getWellSamples(jsonWell);
          for (JsonObject jws : wellSamples) {
            wellSampleImageIDs.add(
                jws.getJsonObject("Image").getJsonNumber("@id").longValueExact());
          }
        }
        Map<Long, String> imageThumbnails =
            getImageThumbnails(session, wellSampleImageIDs, fetchLarge, false);
        for (JsonObject jsonWell : jsonWells) {
          WellRSpaceView wellRSpaceView =
              new WellRSpaceView(jsonWell, plateID, imageThumbnails, Collections.EMPTY_LIST);
          wellsForDisplay.add(wellRSpaceView);
        }
      }
    }
    long end = System.currentTimeMillis();
    log.debug("getWells took: " + (end - start));
    return wellsForDisplay;
  }
}
