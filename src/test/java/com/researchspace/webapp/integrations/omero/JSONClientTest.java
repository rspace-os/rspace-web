package com.researchspace.webapp.integrations.omero;

import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.datasetJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.datasetsForProjectJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.imagesForDatasetJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.jpegDataUri;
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
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.tinyJpeg;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.urlsJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.versionJson;
import static com.researchspace.webapp.integrations.omero.OmeroJsonTestMother.wellsForPlateJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import com.researchspace.testutils.StubHttpServer;
import jakarta.json.JsonObject;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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

  @AfterEach
  public void closeClient() {
    jsonClient.close();
  }

  @Test
  public void readTimesOut() throws Exception {
    mockServer.get("/api").once().respond(withPort(versionJson));
    try (JSONClient shortReadTimeout = new JSONClient(baseUrl, 5000, 500)) {
      mockServer.get("/api/v0/m/projects/51").delay(Duration.ofSeconds(3)).respond(projectJson);
      assertThrows(SocketTimeoutException.class, () -> shortReadTimeout.getProjectWithId(51L));
    }
  }

  @Test
  public void discoveryFailureClosesHttpClient() throws Exception {
    mockServer.get("/api").status(500).respond("{}");
    CloseableHttpClient http = spy(HttpClients.custom().build());
    assertThrows(Exception.class, () -> new JSONClient(baseUrl, http));
    verify(http).close();
  }

  @Test
  public void thumbnailBatchKeepsOnlyRequestedJpegDataUris() throws Exception {
    String red = jpegDataUri(tinyJpeg(0xff0000));
    String blue = jpegDataUri(tinyJpeg(0x0000ff));
    mockServer
        .get("/webclient/get_thumbnails/")
        .respond(
            "{\"1\": \""
                + red
                + "\", \"2\": \""
                + blue
                + "\", \"3\": null, \"4\": \"\", \"5\": \"data:image/jpeg;base64,\","
                + " \"6\": \"data:image/jpeg;base64,QQ==\", \"7\": \""
                + red.replace("image/jpeg", "image/png")
                + "\"}");
    Map<Long, String> thumbnails =
        jsonClient.getThumbnails(
            baseUrl + "/webclient/get_thumbnails/",
            List.of("id=1", "id=3", "id=4", "id=5", "id=6", "id=7"));
    assertEquals(Map.of(1L, red), thumbnails);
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
