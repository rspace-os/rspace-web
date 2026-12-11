package com.researchspace.integrations.omero.client;

import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.datasetJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.datasetsForProjectJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.fakeLoginResponseJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.fakeLoginResponseNoUserIdJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.imagesForDatasetJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.imagesThumbNailsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.imagesThumbNailsRun422Part1Json;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.imagesThumbNailsRun422Part2Json;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.jpegDataUri;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.plateAcquisitionsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.plateJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.platesForScreenJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.projectJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.projectsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.screenAnnotationsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.screenJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.screensJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.serversJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.singleImageJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.tinyJpeg;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.tokenJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.urlsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.versionJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.wellsForPlateJson;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.integrations.omero.model.DataSetRSpaceView;
import com.researchspace.integrations.omero.model.ImageRSpaceView;
import com.researchspace.integrations.omero.model.OmeroRSpaceView;
import com.researchspace.integrations.omero.model.PlateAcquisitionRSpaceView;
import com.researchspace.integrations.omero.model.PlateRSpaceView;
import com.researchspace.integrations.omero.model.ProjectRSpaceView;
import com.researchspace.integrations.omero.model.ScreenRSpaceView;
import com.researchspace.integrations.omero.model.WellRSpaceView;
import com.researchspace.testutils.StubHttpServer;
import com.researchspace.webapp.integrations.omero.JSONClient;
import jakarta.json.Json;
import jakarta.json.JsonReader;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.io.IOException;
import java.io.StringReader;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import lombok.SneakyThrows;
import org.apache.http.HttpException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

public class OmeroClientImplTest {
  private static final String CREDENTIALS = "public_,_public";
  private static final String RENDER_LARGE_1884838 = "/webgateway/render_thumbnail/1884838/800/";
  private static final byte[] RED_JPEG = tinyJpeg(0xff0000);
  private static final byte[] BLUE_JPEG = tinyJpeg(0x0000ff);
  private static final String JPEG_URI = jpegDataUri(RED_JPEG);
  private static final String BLUE_JPEG_URI = jpegDataUri(BLUE_JPEG);
  // 1 and 2^32 + 1 have the same low 32 bits, so they collide if an id is narrowed to int
  private static final long COLLIDING_IMAGE_ID = (1L << 32) + 1;

  private static StubHttpServer mockServer;
  private static String baseUrl;
  private final MutableClock clock = new MutableClock();
  private final AtomicInteger clientsClosed = new AtomicInteger();
  private OmeroClientImpl omeroClient = newOmeroClient(10_000);

  /** A clock tests can move forward. */
  private static class MutableClock extends Clock {
    private volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  // counts close() on every JSONClient the client under test creates
  private OmeroClientImpl newOmeroClient(int cacheSize) {
    return new OmeroClientImpl(cacheSize, cacheSize, cacheSize, 5000, 60000, clock) {
      @Override
      JSONClient newJsonClient() {
        return new JSONClient(baseUrl) {
          @Override
          public void close() {
            clientsClosed.incrementAndGet();
            super.close();
          }
        };
      }
    };
  }

  @BeforeAll
  public static void startServer() throws IOException {
    mockServer = new StubHttpServer();
    baseUrl = "http://localhost:" + mockServer.getPort() + "/";
  }

  // canned fixtures embed this placeholder in place of a real port; substitute this run's port
  private static String withPort(String json) {
    return json.replace("__MOCKSERVER_PORT__", String.valueOf(mockServer.getPort()));
  }

  @AfterAll
  public static void stopServer() {
    mockServer.stop();
    mockServer = null;
  }

  // These tests do not require a real login to Omero as we use canned responses from the stub
  // server and
  // no authentication is required.
  // Token requests and login POST request are mocked just to prevent null pointers in JsonClient
  // code.
  @SneakyThrows
  @BeforeEach
  public void setUp() {
    configure(omeroClient);
    stubDiscovery();
    mockServer.post("/api/v0/login/").respond(fakeLoginResponseJson);
  }

  private void configure(OmeroClientImpl client) {
    ReflectionTestUtils.setField(client, "omeroApiUrl", baseUrl);
    ReflectionTestUtils.setField(client, "omeroServerName", "omero");
  }

  /** Drops every stub, then stubs the calls made before login. */
  private void stubDiscovery() {
    mockServer.reset();
    mockServer.get("/api").respond(withPort(versionJson));
    mockServer.get("/api/v0").respond(withPort(urlsJson));
    mockServer.get("/api/v0/servers/").respond(serversJson);
    mockServer.get("/api/v0/token/").respond(tokenJson);
  }

  private void stubDataset51() {
    mockServer.get("/api/v0/m/datasets/51").respond(withPort(datasetJson));
    mockServer
        .get("/api/v0/m/datasets/51/images/")
        .query("offset", "0")
        .respond(imagesForDatasetJson);
  }

  private static Map<Long, String> expectedThumbnails() {
    Map<Long, String> expected = new HashMap<>();
    try (JsonReader reader = Json.createReader(new StringReader(imagesThumbNailsJson))) {
      for (Map.Entry<String, JsonValue> entry : reader.readObject().entrySet()) {
        if (entry.getValue() instanceof JsonString) {
          expected.put(Long.parseLong(entry.getKey()), ((JsonString) entry.getValue()).getString());
        }
      }
    }
    return expected;
  }

  @SneakyThrows
  @Test
  public void testListProjects() {
    mockServer
        .get("/api/v0/m/projects/")
        .query("childCount", "true")
        .query("offset", "0")
        .respond(projectsJson);
    List<? extends OmeroRSpaceView> projects =
        omeroClient.getProjectsAndScreens(CREDENTIALS, "Projects");
    assertEquals(113, projects.size());
    ProjectRSpaceView aProject = (ProjectRSpaceView) projects.get(0);
    assertEquals("idr0018-neff-histopathology/experimentA", aProject.getName());
    assertEquals(
        "Experiment Description\n"
            + "Histopathology raw images and annotated tiff files of tissues from mice with 10"
            + " different single gene knockouts.",
        aProject.getDescription());
    assertEquals(101L, aProject.getId().longValue());
  }

  @SneakyThrows
  @Test
  public void testListScreens() {
    mockServer
        .get("/api/v0/m/screens/")
        .query("childCount", "true")
        .query("offset", "0")
        .respond(screensJson);
    List<? extends OmeroRSpaceView> screens =
        omeroClient.getProjectsAndScreens(CREDENTIALS, "Screens");
    assertEquals(97, screens.size());
    ScreenRSpaceView aScreen = (ScreenRSpaceView) screens.get(0);
    assertEquals("idr0001-graml-sysgro/screenA", aScreen.getName());
    assertEquals(
        "Publication Title\n"
            + "A genomic Multiprocess survey of machineries that control and link cell shape,"
            + " microtubule organization, and cell-cycle progression.\n"
            + "\n"
            + "Screen Description\n"
            + "Primary screen of fission yeast knock out mutants looking for genes controlling cell"
            + " shape, microtubules, and cell-cycle progression. 262 genes controlling specific"
            + " aspects of those processes are identifed, validated, and functionally annotated.",
        aScreen.getDescription());
    assertEquals(3L, aScreen.getId().longValue());
  }

  @SneakyThrows
  @Test
  public void testListDatasetsForProject() {
    mockServer.get("/api/v0/m/projects/51").respond(projectJson);
    mockServer
        .get("/webclient/api/datasets/")
        .query("id", "51")
        .query("page", "0")
        .respond(datasetsForProjectJson);
    List<DataSetRSpaceView> datasets = omeroClient.getDataSets(CREDENTIALS, 51L);
    DataSetRSpaceView aDataSet = datasets.get(0);
    assertEquals("CDK5RAP2-C", aDataSet.getName());
    assertEquals("", aDataSet.getDescription());
    assertEquals(51L, aDataSet.getId().longValue());
  }

  @SneakyThrows
  @Test
  public void testListPlatesForScreen() {
    mockServer.get("/api/v0/m/screens/51").respond(screenJson);
    mockServer
        .get("/webclient/api/plates/")
        .query("id", "51")
        .query("page", "0")
        .respond(platesForScreenJson);
    List<PlateRSpaceView> plates = omeroClient.getPlates(CREDENTIALS, 51L);
    PlateRSpaceView aPlate = plates.get(0);
    assertEquals("DTT p1", aPlate.getName());
    assertEquals("", aPlate.getDescription());
    assertEquals(101L, aPlate.getId().longValue());
    assertEquals(1, aPlate.getChildCounts());
    assertEquals(51L, aPlate.getParentId().longValue());
  }

  @SneakyThrows
  @Test
  public void testGetPlateAcquisitions() {
    mockServer.get("/api/v0/m/plates/422").query("childCount", "true").respond(withPort(plateJson));
    mockServer
        .get("/api/v0/m/plates/422/plateacquisitions/")
        .query("offset", "0")
        .respond(plateAcquisitionsJson);

    List<PlateAcquisitionRSpaceView> plates = omeroClient.getPlateAcquisitions(CREDENTIALS, 422L);
    PlateAcquisitionRSpaceView aPlateAcquisition = plates.get(0);
    assertEquals("Run 422", aPlateAcquisition.getName());
    assertEquals("", aPlateAcquisition.getDescription());
    assertEquals(12, aPlateAcquisition.getColumns());
    assertEquals(8, aPlateAcquisition.getRows());
    assertEquals(false, aPlateAcquisition.isFake());
    assertEquals(422L, aPlateAcquisition.getId().longValue());
    assertEquals(96, aPlateAcquisition.getChildCounts());
    assertEquals(422L, aPlateAcquisition.getParentId().longValue());
    assertEquals(
        "https://idr.openmicroscopy.org/api/v0/m/plateacquisitions/422/wellsampleindex/0/wells/",
        aPlateAcquisition.getSamplesUrls().get(0));
  }

  @SneakyThrows
  @Test
  public void testGetAnnotations() {
    mockServer
        .get("/webclient/api/annotations/")
        .query("screen", "102")
        .respond(screenAnnotationsJson);
    List<String> annotations = omeroClient.getAnnotations(CREDENTIALS, 102L, "screen");
    assertEquals(18, annotations.size());
    List<String> expected =
        List.of(
            "Sample Type = cell",
            "Organism = Homo sapiens",
            "Study Title = Focused mitotic chromsome condensaton screen using HeLa cells",
            "Study Type = high content screen",
            "Screen Type = primary screen",
            "Screen Technology Type = RNAi screen",
            "Imaging Method = fluorescence microscopy",
            "Publication Title = Integration of biological data by kernels on graph nodes allows"
                + " prediction of new genes involved in mitotic chromosome condensation.",
            "Publication Authors = Hériché JK, Lees JG, Morilla I, Walter T, Petrova B, Roberti MJ,"
                + " Hossain MJ, Adler P, Fernández JM, Krallinger M, Haering CH, Vilo J, Valencia"
                + " A, Ranea JA, Orengo C, Ellenberg J",
            "PubMed ID = 24943848 https://www.ncbi.nlm.nih.gov/pubmed/24943848",
            "PMC ID = PMC4142622 https://www.ncbi.nlm.nih.gov/pmc/articles/PMC4142622",
            "Publication DOI = 10.1091/mbc.E13-04-0221 https://doi.org/10.1091/mbc.E13-04-0221",
            "Release Date = 2016-05-26",
            "License = CC BY 4.0 https://creativecommons.org/licenses/by/4.0/",
            "Copyright = Heriche et al",
            "Annotation File = idr0002-screenA-annotation.csv"
                + " https://github.com/IDR/idr0002-heriche-condensation/blob/HEAD/screenA/idr0002-screenA-annotation.csv",
            "File = \"bulk_annotations\"",
            "File = \"/uod/idr/features/idr0002-heriche-condensation/screenA/tables\"");
    assertEquals(expected, annotations);
  }

  @SneakyThrows
  @Test
  public void testListImagesForDataset() {
    mockServer.get("/api/v0/m/datasets/51").respond(withPort(datasetJson));
    mockServer
        .get("/api/v0/m/datasets/51/images/")
        .query("offset", "0")
        .respond(imagesForDatasetJson);
    mockServer
        .get("/webclient/get_thumbnails/")
        .query(
            "id", "1884807", "1884808", "1884809", "1884810", "1884811", "1884812", "1884813",
            "1884814", "1884815", "1884816", "1884817", "1884818", "1884819", "1884820", "1884821",
            "1884822", "1884823", "1884824", "1884825", "1884826", "1884827", "1884828", "1884829",
            "1884830", "1884831", "1884832", "1884833", "1884834", "1884835", "1884836", "1884837",
            "1884838", "1884839")
        .respond(imagesThumbNailsJson);
    List<ImageRSpaceView> images = omeroClient.getImages(CREDENTIALS, 51L, false);
    ImageRSpaceView anImage = images.get(0);
    assertEquals("Centrin_PCNT_Cep215_20110506_Fri-1545_0_SIR_PRJ.dv", anImage.getName());
    assertEquals(
        "data:image/jpeg;base64,/9j/4AAQSkZJRgABAgAAAQABAAD/2wBDAAUDBAQEAwUEBAQFBQUGBwwIBwcHBw8KCwkMEQ8SEhEPERATFhwXExQaFRARGCEYGhwdHx8fExciJCIeJBweHx7/2wBDAQUFBQcGBw4ICA4eFBEUHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh7/wAARCABgAGADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD4yooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAoopwbCFdoOcc9xQNDaKKKBBRRRQAUUUUAFFFWry0FtGCZ43k3AMqnOAVDA56dyPwpOSTsaQpTnFzS0W5VoooHWmZhRUlxC8LlWVgM/KSpGR1B59iD+NR0k76obVnZhRRRTEFFFFABRRRQAVIGjEQ+VvNDdexGKjopNCauFAoopjLmp30l9M0sjzMWYuQ77uSADjgeg/IVTooqYxUVZCSsFFFFUMKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKAP/Z",
        anImage.getBase64ThumbnailData());
    assertEquals(1884807L, anImage.getId().longValue());
    assertEquals(51L, anImage.getParentId().longValue());
    assertEquals(33, images.size());
  }

  @SneakyThrows
  @Test
  public void testGetImage() {
    mockServer.get("/api/v0/m/images/1884838").respond(singleImageJson);
    mockServer
        .get("/webgateway/render_thumbnail/1884838/400/")
        .contentType("image/jpeg")
        .respond(RED_JPEG);
    ImageRSpaceView anImage = omeroClient.getImage(CREDENTIALS, 1884838L, 51L, false);
    assertEquals("siControl_N20_Cep215_I_20110411_Mon-1503_0_SIR_PRJ.dv", anImage.getName());
    assertEquals(1884838, anImage.getId().longValue());
    assertEquals(JPEG_URI, anImage.getBase64ThumbnailData());
  }

  @SneakyThrows
  @Test
  public void testGetWells() {
    mockServer.get("/api/v0/m/plates/422").query("childCount", "true").respond(withPort(plateJson));
    mockServer
        .get("/api/v0/m/plates/422/wellsampleindex/0/wells/")
        .query("offset", "0")
        .respond(wellsForPlateJson);
    mockServer
        .get("/webclient/get_thumbnails/")
        .query("id", "179713")
        .respond(imagesThumbNailsRun422Part1Json);
    mockServer
        .get("/webclient/get_thumbnails/")
        .query("id", "179712")
        .respond(imagesThumbNailsRun422Part2Json);
    List<WellRSpaceView> wells = omeroClient.getWells(CREDENTIALS, 422L, 422L, false, 0);
    WellRSpaceView aWell = wells.get(0);
    ImageRSpaceView wellImage = (ImageRSpaceView) aWell.getChildren().get(0).getChildren().get(0);
    assertEquals("plate1_1_013 [Well 1, Field 1 (Spot 1)]", wellImage.getName());
    assertEquals("0", aWell.getColumn());
    assertEquals("0", aWell.getRow());
    assertEquals(67070, aWell.getId().longValue());
    assertEquals(96, wells.size());
  }

  private void stubImage1884838AndRender(byte[] renderBody) {
    mockServer.get("/api/v0/m/images/1884838").respond(singleImageJson);
    mockServer.get(RENDER_LARGE_1884838).once().contentType("image/jpeg").respond(renderBody);
  }

  @Test
  public void repeatLargeImageViewIsServedFromCache() {
    stubImage1884838AndRender(RED_JPEG);
    ImageRSpaceView first = omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true);
    ImageRSpaceView second = omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true);
    assertEquals(JPEG_URI, first.getBase64ThumbnailData());
    assertEquals(JPEG_URI, second.getBase64ThumbnailData());
    assertEquals(1, mockServer.requestCount(RENDER_LARGE_1884838));
  }

  @Test
  public void cachedThumbnailExpiresAfterOneHour() {
    stubImage1884838AndRender(RED_JPEG);
    omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true);
    clock.advance(Duration.ofMinutes(61));
    mockServer.get(RENDER_LARGE_1884838).contentType("image/jpeg").respond(BLUE_JPEG);
    ImageRSpaceView afterExpiry = omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true);
    assertEquals(2, mockServer.requestCount(RENDER_LARGE_1884838));
    assertEquals(BLUE_JPEG_URI, afterExpiry.getBase64ThumbnailData());
  }

  @Test
  public void anEntryIsNeverReplacedByAnOlderFetch() {
    // while the first render (red) is in flight, a later request renders and caches blue
    AtomicReference<OmeroClientImpl> client = new AtomicReference<>();
    AtomicBoolean firstRender = new AtomicBoolean(true);
    client.set(
        new OmeroClientImpl(100, 100, 100, 5000, 60000, clock) {
          @Override
          JSONClient newJsonClient() {
            return new JSONClient(baseUrl) {
              @Override
              public byte[] getRenderedThumbnail(String urlString, long imageID, int size) {
                byte[] data = super.getRenderedThumbnail(urlString, imageID, size);
                if (imageID == 1884838L && firstRender.getAndSet(false)) {
                  clock.advance(Duration.ofMinutes(1));
                  client.get().getImage(CREDENTIALS, 1884838L, 51L, true);
                }
                return data;
              }
            };
          }
        });
    configure(client.get());
    stubImage1884838AndRender(RED_JPEG);
    mockServer.get(RENDER_LARGE_1884838).once().contentType("image/jpeg").respond(BLUE_JPEG);

    client.get().getImage(CREDENTIALS, 1884838L, 51L, true);
    ImageRSpaceView cached = client.get().getImage(CREDENTIALS, 1884838L, 51L, true);

    assertEquals(BLUE_JPEG_URI, cached.getBase64ThumbnailData());
    assertEquals(2, mockServer.requestCount(RENDER_LARGE_1884838));
  }

  @Test
  public void usersWithDifferentRenderingGetTheirOwnThumbnail() {
    stubDiscovery();
    // the stub cannot match on the POST body, so the logins are served in call order
    mockServer.post("/api/v0/login/").once().respond(loginAs(2));
    mockServer.post("/api/v0/login/").once().respond(loginAs(3));
    mockServer.post("/api/v0/login/").once().respond(loginAs(2));
    mockServer.post("/api/v0/login/").once().respond(loginAs(3));
    stubImage1884838AndRender(RED_JPEG);
    mockServer.get(RENDER_LARGE_1884838).once().contentType("image/jpeg").respond(BLUE_JPEG);

    assertEquals(JPEG_URI, getLargeImageThumbnail("user2_,_pw"));
    assertEquals(BLUE_JPEG_URI, getLargeImageThumbnail("user3_,_pw"));
    // both now come from the cache
    assertEquals(JPEG_URI, getLargeImageThumbnail("user2_,_pw"));
    assertEquals(BLUE_JPEG_URI, getLargeImageThumbnail("user3_,_pw"));
    assertEquals(2, mockServer.requestCount(RENDER_LARGE_1884838));
  }

  private static String loginAs(long omeroUserId) {
    return "{\"success\": true, \"eventContext\": {\"userId\": " + omeroUserId + "}}";
  }

  private String getLargeImageThumbnail(String credentials) {
    return omeroClient.getImage(credentials, 1884838L, 51L, true).getBase64ThumbnailData();
  }

  @Test
  public void revokedAccessAfterCacheHitThrowsWithoutThumbnailFetch() {
    mockServer.get("/api/v0/m/images/1884838").once().respond(singleImageJson);
    mockServer.get(RENDER_LARGE_1884838).once().contentType("image/jpeg").respond(RED_JPEG);
    omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true);
    mockServer
        .get("/api/v0/m/images/1884838")
        .status(404)
        .respond("{\"message\": \"Image 1884838 not found\"}");

    assertThrows(
        IllegalArgumentException.class,
        () -> omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true));
    assertEquals(1, mockServer.requestCount(RENDER_LARGE_1884838));
  }

  @Test
  public void imageWithoutDataThrows() {
    mockServer.get("/api/v0/m/images/1884838").respond("{}");
    assertThrows(
        IllegalArgumentException.class,
        () -> omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true));
    assertEquals(0, mockServer.requestCount(RENDER_LARGE_1884838));
  }

  @ParameterizedTest
  @CsvSource({
    "500,image/jpeg,<html>login</html>",
    "200,text/html,<html>login</html>",
    "200,application/json,{}",
    "200,image/jpeg,not a jpeg",
    "200,image/jpeg,''"
  })
  public void unusableRenderIsNotCached(int status, String contentType, String body) {
    mockServer.get("/api/v0/m/images/1884838").respond(singleImageJson);
    mockServer
        .get(RENDER_LARGE_1884838)
        .once()
        .status(status)
        .contentType(contentType)
        .respond(body);
    mockServer.get(RENDER_LARGE_1884838).contentType("image/jpeg").respond(RED_JPEG);

    assertNull(getLargeImageThumbnail(CREDENTIALS));
    assertEquals(JPEG_URI, getLargeImageThumbnail(CREDENTIALS));
  }

  @ParameterizedTest
  @CsvSource({"500,application/json", "200,text/html"})
  public void failedOrHtmlBatchIsNotCached(int status, String contentType) {
    stubDataset51();
    mockServer
        .get("/webclient/get_thumbnails/")
        .once()
        .status(status)
        .contentType(contentType)
        .respond("<html>login</html>");
    mockServer.get("/webclient/get_thumbnails/").respond(imagesThumbNailsJson);

    assertNull(omeroClient.getImages(CREDENTIALS, 51L, false).get(0).getBase64ThumbnailData());
    assertEquals(
        expectedThumbnails().get(1884807L),
        omeroClient.getImages(CREDENTIALS, 51L, false).get(0).getBase64ThumbnailData());
  }

  @Test
  public void nonJpegBatchValuesAreNotCached() {
    stubDataset51();
    mockServer
        .get("/webclient/get_thumbnails/")
        .once()
        .respond(
            "{\"1884807\": \"data:image/jpeg;base64,YWJuYm5ibg==\","
                + " \"1884808\": \"data:image/png;base64,"
                + JPEG_URI.substring(JPEG_URI.indexOf(',') + 1)
                + "\", \"1884809\": \"data:image/jpeg;base64,not base64!\"}");
    mockServer.get("/webclient/get_thumbnails/").respond(imagesThumbNailsJson);

    List<ImageRSpaceView> first = omeroClient.getImages(CREDENTIALS, 51L, false);
    for (int i = 0; i < 3; i++) {
      assertNull(first.get(i).getBase64ThumbnailData());
    }
    Map<Long, String> expected = expectedThumbnails();
    for (ImageRSpaceView image : omeroClient.getImages(CREDENTIALS, 51L, false)) {
      assertEquals(expected.get(image.getId()), image.getBase64ThumbnailData());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  public void datasetImagesWithCollidingLowBitsGetTheirOwnThumbnails(boolean fetchLarge) {
    mockServer.get("/api/v0/m/datasets/51").respond(withPort(datasetJson));
    mockServer
        .get("/api/v0/m/datasets/51/images/")
        .respond(
            "{\"data\": [{\"@id\": 1}, {\"@id\": "
                + COLLIDING_IMAGE_ID
                + "}], \"meta\": {\"totalCount\": 2}}");
    stubThumbnailsForCollidingIds();

    // twice: the second listing is served from the cache
    for (int view = 0; view < 2; view++) {
      List<ImageRSpaceView> images = omeroClient.getImages(CREDENTIALS, 51L, fetchLarge);
      assertEquals(1L, images.get(0).getId());
      assertEquals(JPEG_URI, images.get(0).getBase64ThumbnailData());
      assertEquals(COLLIDING_IMAGE_ID, images.get(1).getId());
      assertEquals(BLUE_JPEG_URI, images.get(1).getBase64ThumbnailData());
    }
  }

  @Test
  public void wellImagesWithCollidingLowBitsGetTheirOwnThumbnails() {
    mockServer.get("/api/v0/m/plates/422").query("childCount", "true").respond(withPort(plateJson));
    mockServer
        .get("/api/v0/m/plates/422/wellsampleindex/0/wells/")
        .respond(
            "{\"data\": ["
                + "{\"@id\": 1, \"Column\": 0, \"Row\": 0,"
                + " \"WellSamples\": [{\"@id\": 11, \"Image\": {\"@id\": 1}}]},"
                + "{\"@id\": 2, \"Column\": 1, \"Row\": 0,"
                + " \"WellSamples\": [{\"@id\": 12, \"Image\": {\"@id\": "
                + COLLIDING_IMAGE_ID
                + "}}]}], \"meta\": {\"totalCount\": 2}}");
    stubThumbnailsForCollidingIds();

    for (int view = 0; view < 2; view++) {
      List<WellRSpaceView> wells = omeroClient.getWells(CREDENTIALS, 422L, 422L, false, 0);
      ImageRSpaceView first =
          (ImageRSpaceView) wells.get(0).getChildren().get(0).getChildren().get(0);
      ImageRSpaceView second =
          (ImageRSpaceView) wells.get(1).getChildren().get(0).getChildren().get(0);
      assertEquals(1L, first.getId());
      assertEquals(JPEG_URI, first.getBase64ThumbnailData());
      assertEquals(COLLIDING_IMAGE_ID, second.getId());
      assertEquals(BLUE_JPEG_URI, second.getBase64ThumbnailData());
    }
  }

  /** Image 1 is red and {@link #COLLIDING_IMAGE_ID} is blue, as a batch and as large renders. */
  private void stubThumbnailsForCollidingIds() {
    mockServer
        .get("/webclient/get_thumbnails/")
        .once()
        .respond(
            "{\"1\": \""
                + JPEG_URI
                + "\", \""
                + COLLIDING_IMAGE_ID
                + "\": \""
                + BLUE_JPEG_URI
                + "\"}");
    mockServer
        .get("/webgateway/render_thumbnail/1/800/")
        .once()
        .contentType("image/jpeg")
        .respond(RED_JPEG);
    mockServer
        .get("/webgateway/render_thumbnail/" + COLLIDING_IMAGE_ID + "/800/")
        .once()
        .contentType("image/jpeg")
        .respond(BLUE_JPEG);
  }

  @Test
  public void eachThumbnailExpiresAnHourAfterItsOwnFetch() {
    // rendering image 1 takes 59 minutes, so image 2 is fetched 59 minutes after image 1
    OmeroClientImpl slowFirstRender =
        new OmeroClientImpl(100, 100, 100, 5000, 60000, clock) {
          @Override
          JSONClient newJsonClient() {
            return new JSONClient(baseUrl) {
              @Override
              public byte[] getRenderedThumbnail(String urlString, long imageID, int size) {
                byte[] data = super.getRenderedThumbnail(urlString, imageID, size);
                if (imageID == 1) {
                  clock.advance(Duration.ofMinutes(59));
                }
                return data;
              }
            };
          }
        };
    configure(slowFirstRender);
    List<String> paths = stubSixtyImageDataset();

    slowFirstRender.getImages(CREDENTIALS, 51L, true);
    clock.advance(Duration.ofMinutes(2));
    slowFirstRender.getImages(CREDENTIALS, 51L, true);

    assertEquals(2, mockServer.requestCount("/webgateway/render_thumbnail/1/800/"));
    assertEquals(1, mockServer.requestCount("/webgateway/render_thumbnail/2/800/"));
    assertEquals(67 + 7 + 1, totalRequests(paths));
  }

  @Test
  public void failedLoginThrowsAndCachesNothing() {
    stubDiscovery();
    mockServer.post("/api/v0/login/").status(403).respond("{}");
    mockServer.get("/api/v0/m/images/1884838").respond(singleImageJson);
    assertThrows(
        IllegalStateException.class, () -> omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true));
    assertEquals(0, mockServer.requestCount("/api/v0/m/images/1884838"));
    assertEquals(1, clientsClosed.get());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"success\": false, \"eventContext\": {\"userId\": 2}}",
        "{\"success\": \"true\", \"eventContext\": {\"userId\": 2}}",
        "{\"success\": true, \"eventContext\": {\"userId\": \"2\"}}",
        "{\"success\": true, \"eventContext\": {\"userId\": 2.5}}"
      })
  public void unsuccessfulOrMalformedLoginThrows(String loginResponse) {
    stubDiscovery();
    mockServer.post("/api/v0/login/").respond(loginResponse);
    assertThrows(
        IllegalStateException.class, () -> omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true));
    assertEquals(1, clientsClosed.get());
  }

  @Test
  public void loginWithoutUserIdThrows() {
    stubDiscovery();
    mockServer.post("/api/v0/login/").respond(fakeLoginResponseNoUserIdJson);
    assertThrows(
        IllegalStateException.class, () -> omeroClient.getImage(CREDENTIALS, 1884838L, 51L, true));
    assertEquals(1, clientsClosed.get());
  }

  @Test
  public void clientClosedForUnknownServer() {
    ReflectionTestUtils.setField(omeroClient, "omeroServerName", "not-configured");
    assertThrows(
        IllegalStateException.class,
        () -> omeroClient.getProjectsAndScreens(CREDENTIALS, "Projects"));
    assertEquals(1, clientsClosed.get());
  }

  @Test
  public void clientClosedWhenACallFails() {
    mockServer.get("/api/v0/m/projects/51").respond(projectJson);
    mockServer.get("/webclient/api/datasets/").status(500).respond("{}");
    assertThrows(HttpException.class, () -> omeroClient.getDataSets(CREDENTIALS, 51L));
    assertEquals(1, clientsClosed.get());
  }

  @Test
  public void clientClosedAfterNormalCall() {
    mockServer
        .get("/webclient/api/annotations/")
        .query("screen", "102")
        .respond(screenAnnotationsJson);
    omeroClient.getAnnotations(CREDENTIALS, 102L, "screen");
    assertEquals(1, clientsClosed.get());
  }

  @Test
  public void concurrentListingsFillCacheWithoutErrors() throws Exception {
    // smaller than the dataset, so threads evict each other's entries as they fill the cache
    OmeroClientImpl smallCacheClient = newOmeroClient(20);
    configure(smallCacheClient);
    stubDataset51();
    mockServer.get("/webclient/get_thumbnails/").respond(imagesThumbNailsJson);
    Map<Long, String> expected = expectedThumbnails();

    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<?>> results = new ArrayList<>();
      for (int thread = 0; thread < 8; thread++) {
        Callable<Void> listTwentyTimes =
            () -> {
              for (int i = 0; i < 20; i++) {
                for (ImageRSpaceView image : smallCacheClient.getImages(CREDENTIALS, 51L, false)) {
                  assertEquals(expected.get(image.getId()), image.getBase64ThumbnailData());
                }
              }
              return null;
            };
        results.add(pool.submit(listTwentyTimes));
      }
      for (Future<?> result : results) {
        result.get(2, TimeUnit.MINUTES);
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals(160, clientsClosed.get());
  }

  @Test
  public void loginMakesFiveCallsBeforeWork() {
    mockServer
        .get("/api/v0/m/projects/")
        .query("childCount", "true")
        .query("offset", "0")
        .respond(projectsJson);
    omeroClient.getProjectsAndScreens(CREDENTIALS, "Projects");
    assertEquals(1, mockServer.requestCount("/api"));
    assertEquals(1, mockServer.requestCount("/api/v0"));
    assertEquals(1, mockServer.requestCount("/api/v0/servers/"));
    assertEquals(1, mockServer.requestCount("/api/v0/token/"));
    assertEquals(1, mockServer.requestCount("/api/v0/login/"));
  }

  @Test
  public void repeatLargeDatasetViewMakesNoRenderCalls() {
    List<String> paths = stubSixtyImageDataset();
    omeroClient.getImages(CREDENTIALS, 51L, true);
    assertEquals(67, totalRequests(paths)); // 5 discovery and login, dataset, listing, 60 renders
    omeroClient.getImages(CREDENTIALS, 51L, true);
    assertEquals(67 + 7, totalRequests(paths));
  }

  /** Dataset 51 listing 60 images, each with a large render; returns every path requested. */
  private List<String> stubSixtyImageDataset() {
    List<String> paths =
        new ArrayList<>(
            List.of(
                "/api",
                "/api/v0",
                "/api/v0/servers/",
                "/api/v0/token/",
                "/api/v0/login/",
                "/api/v0/m/datasets/51",
                "/api/v0/m/datasets/51/images/"));
    StringBuilder images = new StringBuilder();
    for (int id = 1; id <= 60; id++) {
      images.append(id == 1 ? "" : ",").append("{\"@id\": ").append(id).append("}");
      String render = "/webgateway/render_thumbnail/" + id + "/800/";
      mockServer.get(render).contentType("image/jpeg").respond(tinyJpeg(id));
      paths.add(render);
    }
    mockServer.get("/api/v0/m/datasets/51").respond(withPort(datasetJson));
    mockServer
        .get("/api/v0/m/datasets/51/images/")
        .respond("{\"data\": [" + images + "], \"meta\": {\"totalCount\": 60}}");
    return paths;
  }

  private static int totalRequests(List<String> paths) {
    return paths.stream().mapToInt(mockServer::requestCount).sum();
  }
}
