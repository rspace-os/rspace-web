package com.researchspace.webapp.integrations.omero;

import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.datasetJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.datasetsForProjectJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.fakeLoginResponseJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.imagesForDatasetJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.large_data_1_json;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.large_data_2_json;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.large_data_3_json;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.plateJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.platesForScreenJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.projectJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.projectsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.screenAnnotationsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.screenJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.screensJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.serversJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.tokenJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.urlsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.versionJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.wellsForPlateJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.testutils.StubHttpServer;
import jakarta.json.JsonObject;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.apache.http.HttpHost;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// an https request to the plain http stub hangs in the TLS handshake instead of failing
@Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class JSONClientTest {
  private static StubHttpServer mockServer;
  private static String baseUrl;
  private JSONClient jsonClient;

  @BeforeAll
  public static void startServer() throws IOException {
    mockServer = new StubHttpServer();
    baseUrl = "http://localhost:" + mockServer.getPort();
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

  @SneakyThrows
  @BeforeEach
  public void setUp() {
    mockServer.reset();
    mockServer.get("/api").once().respond(withPort(versionJson));
    mockServer.get("/api/v0").respond(withPort(urlsJson));
    jsonClient = new JSONClient(baseUrl);
  }

  // https and user info as well as another host, so the tests also pin the scheme and user info
  private static final String ELSEWHERE = "https://user@attacker.invalid:1";

  @Test
  public void requestsStayOnConfiguredServerWhenBaseUrlPointsElsewhere() {
    mockServer.reset();
    mockServer
        .get("/api")
        .respond(
            withPort(versionJson).replace("http://localhost:" + mockServer.getPort(), ELSEWHERE));
    mockServer.get("/api/v0").respond(withPort(urlsJson));
    JSONClient client = new JSONClient(baseUrl);
    assertEquals(baseUrl, client.getRootUrl());
  }

  @SneakyThrows
  @Test
  public void serverListAndRootUrlStayOnConfiguredServerWhenServersUrlPointsElsewhere() {
    mockServer.reset();
    mockServer.get("/api").respond(withPort(versionJson));
    mockServer
        .get("/api/v0")
        .respond(
            withPort(urlsJson)
                .replace(
                    "http://localhost:" + mockServer.getPort() + "/api/v0/servers/",
                    ELSEWHERE + "/api/v0/servers/"));
    mockServer.get("/api/v0/servers/").respond(serversJson);
    JSONClient client = new JSONClient(baseUrl);
    assertEquals(baseUrl, client.getRootUrl());
    assertThat(client.getServers()).isNotEmpty();
  }

  @Test
  public void defaultPortWrittenOrLeftOutIsTheSameServer() {
    assertTrue(
        JSONClient.sameServer(
            new HttpHost("omero.example", -1, "https"),
            new HttpHost("OMERO.example", 443, "https")));
    assertTrue(
        JSONClient.sameServer(
            new HttpHost("omero.example", 80, "http"), new HttpHost("omero.example", -1, "http")));
    assertFalse(
        JSONClient.sameServer(
            new HttpHost("omero.example", -1, "https"),
            new HttpHost("omero.example", 8443, "https")));
    assertFalse(
        JSONClient.sameServer(
            new HttpHost("omero.example", -1, "https"), new HttpHost("omero.example", -1, "http")));
  }

  @Test
  public void thumbnailIsFetchedFromConfiguredServer() {
    mockServer.get("/webgateway/render_thumbnail/5/96/").respond("png".getBytes());
    assertEquals(
        "png",
        new String(
            jsonClient.getRenderedThumbnail(ELSEWHERE + "/webgateway/render_thumbnail/", 5, 96)));
  }

  @Test
  public void thumbnailBatchesAreFetchedFromConfiguredServer() throws Exception {
    mockServer.get("/webclient/get_thumbnails/").respond("{\"5\":\"data\"}");
    String url = ELSEWHERE + "/webclient/get_thumbnails/";
    assertEquals(Map.of(5L, "data"), jsonClient.getThumbnails(url, List.of("id=5")));
    assertEquals(Map.of(5L, "data"), jsonClient.getThumbnails(url, List.of()));
  }

  @Test
  public void redirectOnConfiguredServerIsFollowed() {
    mockServer.get("/moved/5/96/").respond("png".getBytes());
    mockServer.get("/thumb/5/96/").redirect("/moved/5/96/");
    assertEquals("png", new String(jsonClient.getRenderedThumbnail(baseUrl + "/thumb/", 5, 96)));
  }

  @Test
  public void redirectToAnotherServerIsRefused() throws IOException {
    StubHttpServer elsewhere = new StubHttpServer();
    try {
      elsewhere.get("/secret/").respond("secret");
      mockServer.get("/thumb/5/96/").redirect(elsewhere.getBaseUrl() + "/secret/");
      JSONClient.RedirectRefusedException e =
          assertThrows(
              JSONClient.RedirectRefusedException.class,
              () -> jsonClient.getRenderedThumbnail(baseUrl + "/thumb/", 5, 96));
      assertThat(e.getMessage())
          .contains(elsewhere.getBaseUrl(), "omero.api.url")
          .doesNotContain("/secret/");
    } finally {
      elsewhere.stop();
    }
  }

  @Test
  public void redirectWithNoHostIsRefused() {
    mockServer.get("/thumb/5/96/").redirect("file:///x");
    JSONClient.RedirectRefusedException e =
        assertThrows(
            JSONClient.RedirectRefusedException.class,
            () -> jsonClient.getRenderedThumbnail(baseUrl + "/thumb/", 5, 96));
    assertThat(e.getMessage()).contains("no valid host");
  }

  @SneakyThrows
  @Test
  public void loginRedirectToAnotherServerIsRefusedNotTreatedAsBadCredentials() {
    mockServer.reset();
    mockServer.get("/api").respond(withPort(versionJson));
    mockServer.get("/api/v0").respond(withPort(urlsJson));
    mockServer.get("/api/v0/token/").respond(tokenJson);
    mockServer.get("/api/v0/servers/").respond(serversJson);
    mockServer.post("/api/v0/login/").redirect(ELSEWHERE + "/api/v0/login/", 303);
    JSONClient client = new JSONClient(baseUrl);
    assertThrows(
        JSONClient.RedirectRefusedException.class, () -> client.login("user", "password", 1));
  }

  @SneakyThrows
  @Test
  public void loginStaysOnConfiguredServerWhenLoginUrlPointsElsewhere() {
    mockServer.reset();
    mockServer.get("/api").respond(withPort(versionJson));
    mockServer
        .get("/api/v0")
        .respond(
            withPort(urlsJson)
                .replace(
                    "http://localhost:" + mockServer.getPort() + "/api/v0/login/",
                    ELSEWHERE + "/api/v0/login/"));
    mockServer.get("/api/v0/token/").respond(tokenJson);
    mockServer.get("/api/v0/servers/").respond(serversJson);
    mockServer.post("/api/v0/login/").respond(fakeLoginResponseJson);
    assertNotNull(new JSONClient(baseUrl).login("user", "password", 1));
  }

  @Test
  public void testJsonClientCreation() {
    assertEquals(baseUrl, jsonClient.getRootUrl());
  }

  @SneakyThrows
  @Test
  public void testListProjects() {
    mockServer
        .get("/api/v0/m/projects/")
        .query("childCount", "true")
        .query("offset", "0")
        .respond(projectsJson);
    Collection<JsonObject> projects = jsonClient.listProjects();
    assertThat(projects).hasSize(113);
  }

  @SneakyThrows
  @Test
  public void testListScreens() {
    mockServer
        .get("/api/v0/m/screens/")
        .query("childCount", "true")
        .query("offset", "0")
        .respond(screensJson);
    Collection<JsonObject> screens = jsonClient.listScreens();
    assertThat(screens).hasSize(97);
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
    JsonObject project = jsonClient.getProjectWithId(51L);
    Collection<JsonObject> datasets = jsonClient.listDatasetsForProject(project);
    assertThat(datasets).hasSize(10);
  }

  @SneakyThrows
  @Test
  public void testListImagesForDataset() {
    mockServer.get("/api/v0/m/datasets/51").respond(withPort(datasetJson));
    mockServer
        .get("/api/v0/m/datasets/51/images/")
        .query("offset", "0")
        .respond(imagesForDatasetJson);
    JsonObject dataset = jsonClient.getDataSetWithId("51");
    Collection<JsonObject> images = jsonClient.listImagesForDataset(dataset);
    assertThat(images).hasSize(33);
  }

  @SneakyThrows
  @Test // plate has no actual plate acquisition, so we create a fake
  public void testWellsForFakePlateAcquisition() {
    mockServer.get("/api/v0/m/plates/422").query("childCount", "true").respond(withPort(plateJson));
    mockServer
        .get("/api/v0/m/plates/422/wellsampleindex/0/wells/")
        .query("offset", "0")
        .respond(wellsForPlateJson);
    JsonObject plate = jsonClient.getPlateWithId("422");
    Collection<JsonObject> wells = jsonClient.listWellsForPlateAcquisition(plate, 422L, 0);
    assertThat(wells).hasSize(96);
  }

  @SneakyThrows
  @Test
  public void testPlatesForScreen() {
    mockServer.get("/api/v0/m/screens/51").respond(screenJson);
    mockServer
        .get("/webclient/api/plates/")
        .query("id", "51")
        .query("page", "0")
        .respond(platesForScreenJson);
    JsonObject screen = jsonClient.getScreenWithId(51L);
    Collection<JsonObject> plates = jsonClient.listPlatesForScreen(screen);
    assertThat(plates).hasSize(85);
  }

  // All data responses larger than 'limit' (omero sets limit at 200), are handled by common code.
  // Therefore this test covers the 'getBatchesOfData' functionality in JsonClient
  @SneakyThrows
  @Test
  public void testListLargeData() {
    mockServer
        .get("/api/v0/m/projects/")
        .query("childCount", "true")
        .query("offset", "0")
        .respond(large_data_1_json);
    mockServer
        .get("/api/v0/m/projects/")
        .query("childCount", "true")
        .query("offset", "200")
        .respond(large_data_2_json);
    mockServer
        .get("/api/v0/m/projects/")
        .query("childCount", "true")
        .query("offset", "400")
        .respond(large_data_3_json);
    Collection<JsonObject> projects = jsonClient.listProjects();
    assertThat(projects).hasSize(410);
  }

  @SneakyThrows
  @Test
  public void testGetAnnotations() {
    mockServer
        .get("/webclient/api/annotations/")
        .query("screen", "102")
        .respond(screenAnnotationsJson);
    List<String> annotations = jsonClient.getAnnotations(baseUrl, "screen", 102L);
    assertThat(annotations).hasSize(18);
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
}
