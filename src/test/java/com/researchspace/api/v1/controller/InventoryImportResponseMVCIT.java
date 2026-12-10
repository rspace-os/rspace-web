package com.researchspace.api.v1.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiSampleTemplatePost;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.dao.DigitalObjectIdentifierDao;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container.ContainerType;
import com.researchspace.model.inventory.DigitalObjectIdentifier;
import com.researchspace.service.ApiAvailabilityHandler;
import com.researchspace.service.impl.AbstractContentInitializer;
import com.researchspace.service.inventory.csvimport.CsvSampleImporter;
import com.researchspace.service.inventory.csvimport.CsvSubSampleImporter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * Pins the serialised CSV import response (RSDEV-2049): ids, global ids, user names and times are
 * replaced by stable tokens, everything else must match the golden files in
 * TestResources/inventory/import-golden, which were recorded before the change. Location ids are
 * compared as set or null only, since their values depend on the run.
 *
 * <p>Run with {@code -Dinventory.import.golden.record=<dir>} to write the normalised responses
 * instead of comparing them.
 */
@WebAppConfiguration
public class InventoryImportResponseMVCIT extends API_MVC_InventoryTestBase {

  private static final String GOLDEN_DIR = "inventory/import-golden/";
  private static final String RECORD_PROPERTY = "inventory.import.golden.record";

  private static final String CONTAINER_MAPPINGS =
      "{ \"fieldMappings\": { \"Name\": \"name\", \"Import id\": \"import identifier\","
          + " \"Parent import id\": \"parent container import id\","
          + " \"Parent global id\": \"parent container global id\" } }";
  private static final String SUBSAMPLE_MAPPINGS =
      "{ \"fieldMappings\": { \"Name\": \"name\", \"Sample import id\": \"parent sample import"
          + " id\", \"Sample global id\": \"parent sample global id\", \"Parent import id\":"
          + " \"parent container import id\", \"Parent global id\": \"parent container global"
          + " id\", \"Identifier\": \"identifier\", \"Tags\": \"tags\" } }";

  private static final String SAMPLES = "samples";
  private static final String SAMPLES_INTO_CONTAINERS = "samplesIntoContainers";
  private static final String WITH_SUBSAMPLES = "withSubSamples";

  private User user;
  private String apiKey;

  @Autowired private DigitalObjectIdentifierDao doiDao;
  @Autowired private CsvSampleImporter csvSampleImporter;
  @Autowired private CsvSubSampleImporter csvSubSampleImporter;
  @Autowired private ApiAvailabilityHandler realApiHandler;
  @Mock private ApiAvailabilityHandler apiHandler;

  @BeforeEach
  public void setupUserAndImporters() throws Exception {
    MockitoAnnotations.openMocks(this);
    user = createInitAndLoginAnyUser();
    apiKey = createNewApiKeyForUser(user);
    csvSampleImporter.setApiHandler(apiHandler);
    csvSubSampleImporter.setApiHandler(apiHandler);
    when(apiHandler.isInventoryAndDataciteEnabled(user)).thenReturn(true);
    when(apiHandler.isInventoryAvailable(user)).thenReturn(true);
    when(apiHandler.isDataCiteConnectorEnabled()).thenReturn(true);
  }

  @AfterEach
  public void restoreImporters() {
    csvSampleImporter.setApiHandler(realApiHandler);
    csvSubSampleImporter.setApiHandler(realApiHandler);
  }

  @Test
  public void importIntoImportedAndExistingContainersKeepsTheResponse() throws Exception {
    ApiContainer existing = createBasicContainerForUser(user, "existingList");
    ApiSampleWithFullSubSamples existingSample = createBasicSampleForUser(user, "existingSample");
    List<String> dois = saveDraftDois("golden", 4);

    String containers =
        "Name,Import id,Parent import id,Parent global id\n"
            + "ContA,cA,,\n"
            + "ContB,cB,cA,\n"
            + "ContC,cC,,"
            + existing.getGlobalId()
            + "\n";
    String samples =
        "Name,Description,Import id,Parent import id,Parent global id,Identifier\n"
            + "S1,explicit subsamples,s1,cA,,\n"
            + "S2,default into cB,s2,cB,,"
            + dois.get(0)
            + "\n"
            + "S3,default into existing,s3,,"
            + existing.getGlobalId()
            + ",\n"
            + "S4,default into default container,s4,,,\n"
            + "S5,explicit without container,s5,cA,,\n"
            + "S6,default into cA,s6,cA,,\n";
    String subSamples =
        "Name,Sample import id,Sample global id,Parent import id,Parent global id,Identifier,Tags\n"
            + "Sub1,s1,,cA,,"
            + dois.get(1)
            + ",frozen\n"
            + "Sub2,s1,,cB,,,\n"
            + "Sub3,s5,,,,"
            + dois.get(2)
            + ",\n"
            + "Sub4,,"
            + existingSample.getGlobalId()
            + ",cC,,,\n"
            + "Sub5,s1,,,"
            + existing.getGlobalId()
            + ","
            + dois.get(3)
            + ",\n"
            + "Sub6,,"
            + existingSample.getGlobalId()
            + ",,,,\n"
            + "Sub7,s5,,cA,,,\n";

    MvcResult result =
        postImport(
            containers,
            samplesWithIdentifierSettings(),
            samples,
            subSamples,
            CONTAINER_MAPPINGS,
            SUBSAMPLE_MAPPINGS);
    assertNull(result.getResolvedException());
    assertMatchesGolden("multi-file", result);
  }

  @Test
  public void samplesOnlyImportKeepsTheResponse() throws Exception {
    ApiContainer existing = createBasicContainerForUser(user, "existingList");
    String samples =
        "Name,Description,Import id,Parent import id,Parent global id,Identifier\n"
            + "S1,first,s1,,,\n"
            + "S2,second,s2,,"
            + existing.getGlobalId()
            + ",\n"
            + "S3,third,s3,,,\n";
    MvcResult result = postImport(null, samplesWithIdentifierSettings(), samples, null, null, null);
    assertNull(result.getResolvedException());
    assertMatchesGolden("samples-only", result);
  }

  /** The moves into the workbench are no-ops, so the response shows the creation locations. */
  @Test
  public void importIntoWorkbenchKeepsTheResponse() throws Exception {
    String workbench = getWorkbenchForUser(user).getGlobalId();
    String samples =
        "Name,Description,Import id,Parent import id,Parent global id\n"
            + "S1,first,s1,,"
            + workbench
            + "\n"
            + "S2,second,s2,,"
            + workbench
            + "\n";
    MvcResult result = postImport(null, ownTemplateSettings(), samples, null, null, null);
    assertNull(result.getResolvedException());
    assertMatchesGolden("workbench-destination", result);
  }

  /** The importer also accepts the workbench under its IC global id. */
  @Test
  public void importIntoWorkbenchByContainerGlobalIdKeepsTheResponse() throws Exception {
    String workbench = "IC" + getWorkbenchForUser(user).getId();
    String samples =
        "Name,Description,Import id,Parent import id,Parent global id\n"
            + "S1,first,s1,,"
            + workbench
            + "\n"
            + "S2,second,s2,,"
            + workbench
            + "\n";
    MvcResult result = postImport(null, ownTemplateSettings(), samples, null, null, null);
    assertNull(result.getResolvedException());
    assertMatchesGolden("workbench-ic-destination", result);
  }

  @Test
  public void importSubSamplesIntoWorkbenchKeepsTheResponse() throws Exception {
    String workbench = getWorkbenchForUser(user).getGlobalId();
    String samples =
        "Name,Description,Import id,Parent import id,Parent global id\n"
            + "S1,first,s1,,\n"
            + "S2,second,s2,,\n";
    String subSamples =
        "Name,Sample import id,Sample global id,Parent import id,Parent global id,Identifier,Tags\n"
            + "Sub1,s1,,,"
            + workbench
            + ",,\n"
            + "Sub2,s2,,,"
            + workbench
            + ",,\n";
    MvcResult result =
        postImport(null, ownTemplateSettings(), samples, subSamples, null, SUBSAMPLE_MAPPINGS);
    assertNull(result.getResolvedException());
    assertMatchesGolden("workbench-subsample-destination", result);
  }

  /** Subsample moves to A, B, A where the move into B, which refuses samples, fails. */
  @Test
  public void interleavedSubSampleMoveFailureKeepsTheResponseAndRollsBack() throws Exception {
    ApiContainer containerA = createBasicContainerForUser(user, "listA");
    ApiContainer containerB = createListContainerRefusingSamples();
    int workbenchCountBefore = getWorkbenchForUser(user).getContentSummary().getTotalCount();

    String samples =
        "Name,Description,Import id,Parent import id,Parent global id,Identifier\n"
            + "S1,with subsamples,s1,,,\n";
    String subSamples =
        "Name,Sample import id,Sample global id,Parent import id,Parent global id,Identifier,Tags\n"
            + "Sub1,s1,,,"
            + containerA.getGlobalId()
            + ",,\n"
            + "Sub2,s1,,,"
            + containerB.getGlobalId()
            + ",,\n"
            + "Sub3,s1,,,"
            + containerA.getGlobalId()
            + ",,\n";
    MvcResult result =
        postImport(
            null, samplesWithIdentifierSettings(), samples, subSamples, null, SUBSAMPLE_MAPPINGS);
    assertMatchesGolden("subsample-move-failure", result);
    assertNothingPersisted(containerA, containerB, workbenchCountBefore);
  }

  /** Default subsample moves to A, B, A where the move into B, which refuses samples, fails. */
  @Test
  public void interleavedDefaultSubSampleMoveFailureKeepsTheResponseAndRollsBack()
      throws Exception {
    ApiContainer containerA = createBasicContainerForUser(user, "listA");
    ApiContainer containerB = createListContainerRefusingSamples();
    int workbenchCountBefore = getWorkbenchForUser(user).getContentSummary().getTotalCount();

    String samples =
        "Name,Description,Import id,Parent import id,Parent global id,Identifier\n"
            + "S1,into A,s1,,"
            + containerA.getGlobalId()
            + ",\n"
            + "S2,into B,s2,,"
            + containerB.getGlobalId()
            + ",\n"
            + "S3,into A again,s3,,"
            + containerA.getGlobalId()
            + ",\n";
    MvcResult result = postImport(null, samplesWithIdentifierSettings(), samples, null, null, null);
    assertMatchesGolden("default-subsample-move-failure", result);
    assertNothingPersisted(containerA, containerB, workbenchCountBefore);
  }

  /** Each sample row used to look the workbench up with a query that flushed the session. */
  @Test
  public void sampleImportDoesNotFlushOncePerRow() throws Exception {
    int rows = 30;
    StringBuilder samples =
        new StringBuilder("Name,Description,Import id,Parent import id,Parent global id\n");
    for (int i = 0; i < rows; i++) {
      samples.append("S").append(i).append(",row,s").append(i).append(",,\n");
    }
    MvcResult result =
        postImportWithStatistics(null, samplesSettings(false), samples.toString(), null);
    assertNull(result.getResolvedException());
    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = new ObjectMapper().readTree(result.getResponse().getContentAsString());
    assertEquals("COMPLETED", body.get("status").asText());
    assertEquals(rows, body.get("sampleResults").get("successCount").asInt());
    assertThat(sessionFactory.getStatistics().getFlushCount()).isLessThan(rows / 3);
  }

  private ApiContainer createListContainerRefusingSamples() {
    ApiContainer container = new ApiContainer("listB", ContainerType.LIST);
    container.setCanStoreContainers(true);
    container.setCanStoreSamples(false);
    return containerApiMgr.createNewApiContainer(container, user);
  }

  private void assertNothingPersisted(
      ApiContainer containerA, ApiContainer containerB, int workbenchCountBefore) {
    assertEquals(
        0,
        containerApiMgr
            .getApiContainerById(containerA.getId(), user)
            .getContentSummary()
            .getTotalCount());
    assertEquals(
        0,
        containerApiMgr
            .getApiContainerById(containerB.getId(), user)
            .getContentSummary()
            .getTotalCount());
    assertEquals(
        workbenchCountBefore, getWorkbenchForUser(user).getContentSummary().getTotalCount());
  }

  /**
   * Prints statement counts and elapsed time for imports of 100 and 500 sample rows in each
   * scenario, after one unrecorded 20-row import that warms up the JVM and caches. Not a regression
   * check: run with {@code -Dinventory.import.measure=true}. With {@code
   * -Dinventory.import.measure.only=<scenario>:<rows>} it runs that single import, without the
   * warm-up.
   */
  @Test
  @EnabledIfSystemProperty(named = "inventory.import.measure", matches = "true")
  public void measureImport() throws Exception {
    StringBuilder report = new StringBuilder();
    String only = System.getProperty("inventory.import.measure.only");
    if (only != null) {
      String[] scenarioAndRows = only.split(":");
      measure(scenarioAndRows[0], Integer.parseInt(scenarioAndRows[1]), report);
    } else {
      measure(WITH_SUBSAMPLES, 20, new StringBuilder());
      for (int rows : new int[] {100, 500}) {
        measure(SAMPLES, rows, report);
        measure(SAMPLES_INTO_CONTAINERS, rows, report);
        measure(WITH_SUBSAMPLES, rows, report);
      }
    }
    String csv =
        "scenario,rows,statements,perRow,entityLoads,collectionLoads,queries,inserts,updates,"
            + "flushes,ms\n"
            + report;
    System.out.println("IMPORT-MEASURE\n" + csv);
    Files.writeString(
        Path.of("target", "import-measure.csv"),
        csv,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);
  }

  private void measure(String scenario, int rows, StringBuilder report) throws Exception {
    boolean intoContainers = !SAMPLES.equals(scenario);
    boolean withSubSamples = WITH_SUBSAMPLES.equals(scenario);

    StringBuilder containers = null;
    if (intoContainers) {
      containers = new StringBuilder("Name,Import id,Parent import id,Parent global id\n");
      for (int c = 0; c < 5; c++) {
        containers.append("C").append(c).append(",c").append(c).append(",,\n");
      }
    }
    StringBuilder samples =
        new StringBuilder("Name,Description,Import id,Parent import id,Parent global id\n");
    StringBuilder subSamples =
        new StringBuilder(
            "Name,Sample import id,Sample global id,Parent import id,Parent global id,"
                + "Identifier,Tags\n");
    for (int i = 0; i < rows; i++) {
      String parent = intoContainers ? "c" + (i % 5) : "";
      samples.append("S").append(i).append(",row ").append(i).append(",s").append(i);
      samples.append(',').append(parent).append(",\n");
      if (withSubSamples) {
        subSamples.append("Sub").append(i).append(",s").append(i).append(",,c");
        subSamples.append((i + 1) % 5).append(",,,\n");
      }
    }

    String samplesSettings = samplesSettings(false);
    long start = System.nanoTime();
    MvcResult result =
        postImportWithStatistics(
            containers == null ? null : containers.toString(),
            samplesSettings,
            samples.toString(),
            withSubSamples ? subSamples.toString() : null);
    long ms = (System.nanoTime() - start) / 1_000_000;
    assertNull(result.getResolvedException());
    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = new ObjectMapper().readTree(result.getResponse().getContentAsString());
    assertEquals("COMPLETED", body.get("status").asText());
    assertEquals(rows, body.get("sampleResults").get("successCount").asInt());
    if (intoContainers) {
      assertEquals(5, body.get("containerResults").get("successCount").asInt());
    }
    if (withSubSamples) {
      assertEquals(rows, body.get("subSampleResults").get("successCount").asInt());
    }

    Statistics stats = sessionFactory.getStatistics();
    long statements = stats.getPrepareStatementCount();
    report
        .append(scenario)
        .append(',')
        .append(rows)
        .append(',')
        .append(statements)
        .append(',')
        .append(String.format("%.1f", (double) statements / rows))
        .append(',')
        .append(stats.getEntityLoadCount())
        .append(',')
        .append(stats.getCollectionLoadCount())
        .append(',')
        .append(stats.getQueryExecutionCount())
        .append(',')
        .append(stats.getEntityInsertCount())
        .append(',')
        .append(stats.getEntityUpdateCount())
        .append(',')
        .append(stats.getFlushCount())
        .append(',')
        .append(ms)
        .append('\n');
    if (rows == 500) {
      List<Entry<String, Long>> top = new ArrayList<>();
      for (String query : stats.getQueries()) {
        top.add(Map.entry(query, stats.getQueryStatistics(query).getExecutionCount()));
      }
      top.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
      report.append("# top queries ").append(scenario).append('\n');
      for (Entry<String, Long> e : top.subList(0, Math.min(12, top.size()))) {
        String q = e.getKey().replaceAll("\\s+", " ");
        report
            .append("#   ")
            .append(e.getValue())
            .append("  ")
            .append(q, 0, Math.min(160, q.length()))
            .append('\n');
      }
      report.append("# top entity loads ").append(scenario).append('\n');
      List<Entry<String, Long>> entities = new ArrayList<>();
      for (String entity : stats.getEntityNames()) {
        entities.add(Map.entry(entity, stats.getEntityStatistics(entity).getLoadCount()));
      }
      entities.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
      for (Entry<String, Long> e : entities.subList(0, Math.min(8, entities.size()))) {
        report.append("#   ").append(e.getValue()).append("  ").append(e.getKey()).append('\n');
      }
    }
  }

  /** Hibernate Statistics are enabled only for the request and read afterwards. */
  private MvcResult postImportWithStatistics(
      String containersCsv, String samplesSettings, String samplesCsv, String subSamplesCsv)
      throws Exception {
    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.clear();
    stats.setStatisticsEnabled(true);
    try {
      return postImport(
          containersCsv,
          samplesSettings,
          samplesCsv,
          subSamplesCsv,
          CONTAINER_MAPPINGS,
          SUBSAMPLE_MAPPINGS);
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
    }
  }

  private String samplesWithIdentifierSettings() {
    return samplesSettings(true);
  }

  /**
   * Settings with the user's own copy of the default template, which has no fields. The shared
   * default template's owner depends on which test created it, so golden files recorded with it
   * depend on the test order.
   */
  private String ownTemplateSettings() {
    ApiSampleTemplatePost template = new ApiSampleTemplatePost();
    template.setName(AbstractContentInitializer.DEFAULT_SAMPLE_TEMPLATE_NAME);
    return samplesSettings(false, sampleApiMgr.createSampleTemplate(template, user).getId());
  }

  private String samplesSettings(boolean withIdentifier) {
    return samplesSettings(withIdentifier, findBasicSampleTemplate(user).getId());
  }

  private String samplesSettings(boolean withIdentifier, Long templateId) {
    return "{ \"fieldMappings\": { \"Name\": \"name\", \"Description\": \"description\","
        + " \"Import id\": \"import identifier\", \"Parent import id\": \"parent container import"
        + " id\", \"Parent global id\": \"parent container global id\""
        + (withIdentifier ? ", \"Identifier\": \"identifier\"" : "")
        + " }, \"templateInfo\": { \"id\": "
        + templateId
        + " } }";
  }

  private MvcResult postImport(
      String containersCsv,
      String samplesSettings,
      String samplesCsv,
      String subSamplesCsv,
      String containerSettings,
      String subSampleSettings)
      throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(createUrl(API_VERSION.ONE, "/import/importFiles"));
    List<String> settings = new ArrayList<>();
    if (containersCsv != null) {
      request.file(csvFile("containersFile", "containers.csv", containersCsv));
      settings.add("\"containerSettings\": " + containerSettings);
    }
    if (samplesCsv != null) {
      request.file(csvFile("samplesFile", "samples.csv", samplesCsv));
      settings.add("\"sampleSettings\": " + samplesSettings);
    }
    if (subSamplesCsv != null) {
      request.file(csvFile("subSamplesFile", "subsamples.csv", subSamplesCsv));
      settings.add("\"subSampleSettings\": " + subSampleSettings);
    }
    return mockMvc
        .perform(
            request
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .param("importSettings", "{ " + String.join(", ", settings) + " }")
                .header("apiKey", apiKey))
        .andReturn();
  }

  private static MockMultipartFile csvFile(String param, String name, String content) {
    return new MockMultipartFile(param, name, "text/csv", content.getBytes(StandardCharsets.UTF_8));
  }

  private List<String> saveDraftDois(String prefix, int count) {
    List<String> dois = new ArrayList<>();
    openTransaction();
    for (int i = 0; i < count; i++) {
      String doi = "10.82316/" + prefix + "-" + user.getId() + "-" + i;
      DigitalObjectIdentifier identifier = new DigitalObjectIdentifier(doi, null);
      identifier.setOwner(user);
      identifier.setState("draft");
      doiDao.save(identifier);
      dois.add(doi);
    }
    commitTransaction();
    return dois;
  }

  private void assertMatchesGolden(String name, MvcResult result) throws Exception {
    String normalised = new ResponseNormaliser(user).normalise(result.getResponse());
    String recordDir = System.getProperty(RECORD_PROPERTY);
    if (recordDir != null) {
      Path out = Path.of(recordDir, name + ".json");
      Files.createDirectories(out.getParent());
      Files.writeString(out, normalised);
      return;
    }
    String golden;
    try (var in = getTestResourceFileStream(GOLDEN_DIR + name + ".json")) {
      golden = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    String[] expected = golden.split("\n", 2);
    String[] actual = normalised.split("\n", 2);
    assertEquals(expected[0], actual[0]);
    ObjectMapper mapper = new ObjectMapper();
    List<String> differences = new ArrayList<>();
    compare("$", mapper.readTree(expected[1]), mapper.readTree(actual[1]), differences);
    assertEquals(List.of(), differences, () -> "response differs from golden " + name);
  }

  /** Exact comparison that lists every differing path. */
  private static void compare(
      String path, JsonNode expected, JsonNode actual, List<String> differences) {
    if (expected.isObject() && actual.isObject()) {
      List<String> expectedFields = new ArrayList<>();
      expected.fieldNames().forEachRemaining(expectedFields::add);
      List<String> actualFields = new ArrayList<>();
      actual.fieldNames().forEachRemaining(actualFields::add);
      if (!expectedFields.equals(actualFields)) {
        differences.add(path + ": fields " + expectedFields + " != " + actualFields);
        return;
      }
      for (String field : expectedFields) {
        compare(path + "." + field, expected.get(field), actual.get(field), differences);
      }
    } else if (expected.isArray() && actual.isArray()) {
      if (expected.size() != actual.size()) {
        differences.add(path + ": size " + expected.size() + " != " + actual.size());
        return;
      }
      for (int i = 0; i < expected.size(); i++) {
        compare(path + "[" + i + "]", expected.get(i), actual.get(i), differences);
      }
    } else if (!expected.equals(actual)) {
      differences.add(path + ": " + expected + " != " + actual);
    }
  }

  /** Replaces run-specific values with tokens numbered in order of first appearance. */
  static class ResponseNormaliser {
    private static final Pattern GLOBAL_ID = Pattern.compile("\\b([A-Z]{2})(\\d+)(v\\d+)?\\b");
    private static final Pattern URL_ID = Pattern.compile("/([a-zA-Z]+)/(\\d+)(?=[/?\"]|$)");
    private static final Pattern TIMESTAMP =
        Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(Z|[+-]\\d{2}:?\\d{2})?");
    private static final Pattern DOI_SUFFIX = Pattern.compile("(10\\.82316/[a-z]+-)\\d+(-\\d+)");

    private static final String LOCATION_ID = "<location id>";
    private static final Set<String> USER_KEYS = Set.of("username", "createdBy", "modifiedBy");

    private final Map<String, Integer> tokens = new HashMap<>();
    private final Map<String, String> literals = new LinkedHashMap<>();
    private final ObjectMapper mapper =
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    ResponseNormaliser(User user) {
      literals.put(user.getFullName(), "<fullName>");
      literals.put(user.getUsername(), "<username>");
      literals.put(user.getEmail(), "<email>");
    }

    String normalise(org.springframework.mock.web.MockHttpServletResponse response)
        throws IOException {
      String body = response.getContentAsString();
      JsonNode root = mapper.readTree(body);
      JsonNode normalised = normaliseNode(null, root, null, null);
      return "HTTP " + response.getStatus() + "\n" + mapper.writeValueAsString(normalised) + "\n";
    }

    private JsonNode normaliseNode(String key, JsonNode node, ObjectNode parent, String parentKey) {
      if (node.isObject()) {
        ObjectNode obj = (ObjectNode) node;
        Iterator<Entry<String, JsonNode>> fields = obj.fields();
        List<Entry<String, JsonNode>> copy = new ArrayList<>();
        fields.forEachRemaining(copy::add);
        for (Entry<String, JsonNode> e : copy) {
          obj.set(e.getKey(), normaliseNode(e.getKey(), e.getValue(), obj, key));
        }
        return obj;
      }
      if (node.isArray()) {
        ArrayNode arr = (ArrayNode) node;
        for (int i = 0; i < arr.size(); i++) {
          arr.set(i, normaliseNode(key, arr.get(i), parent, parentKey));
        }
        return arr;
      }
      if (node.isNumber() && key != null && isTimeKey(key)) {
        return new TextNode("<time>");
      }
      if (node.isIntegralNumber() && "id".equals(key) && parent != null && parent.has("coordX")) {
        return new TextNode(LOCATION_ID);
      }
      if (node.isIntegralNumber() && "id".equals(key)) {
        String type =
            parent != null && parent.hasNonNull("globalId")
                ? parent.get("globalId").asText().replaceAll("[^A-Z].*", "")
                : "id-" + parentKey;
        return new TextNode(token(type, node.asText()));
      }
      if (node.isIntegralNumber() && key != null && isEntityIdKey(key)) {
        return new TextNode(token(key, node.asText()));
      }
      if (node.isTextual() && key != null && USER_KEYS.contains(key)) {
        String name = node.asText();
        return new TextNode(literals.getOrDefault(name, token("user", name)));
      }
      if (node.isTextual() && "email".equals(key)) {
        String[] parts = node.asText().split("@", 2);
        String local = literals.getOrDefault(parts[0], token("user", parts[0]));
        return new TextNode(local + (parts.length > 1 ? "@" + parts[1] : ""));
      }
      if (node.isTextual() && "rsPublicId".equals(key)) {
        return new TextNode(token("publicId", node.asText()));
      }
      if (node.isTextual()) {
        return new TextNode(normaliseText(node.asText()));
      }
      return node;
    }

    private static boolean isTimeKey(String key) {
      return key.endsWith("Date")
          || key.endsWith("Millis")
          || key.endsWith("Timestamp")
          || key.equals("created")
          || key.equals("lastModified");
    }

    private static boolean isEntityIdKey(String key) {
      return key.endsWith("Id")
          && !key.equals("unitId")
          && !key.endsWith("UnitId")
          && !key.equals("iconId");
    }

    private String normaliseText(String text) {
      String out = text;
      for (Entry<String, String> e : literals.entrySet()) {
        if (e.getKey() != null && !e.getKey().isEmpty()) {
          out = out.replace(e.getKey(), e.getValue());
        }
      }
      out = TIMESTAMP.matcher(out).replaceAll("<time>");
      out = DOI_SUFFIX.matcher(out).replaceAll("$1<user>$2");
      out =
          GLOBAL_ID
              .matcher(out)
              .replaceAll(
                  m ->
                      Matcher.quoteReplacement(
                          m.group(1)
                              + token(m.group(1), m.group(2))
                              + (m.group(3) == null ? "" : m.group(3))));
      return URL_ID
          .matcher(out)
          .replaceAll(
              m ->
                  Matcher.quoteReplacement(
                      "/" + m.group(1) + "/" + token("url-" + m.group(1), m.group(2))));
    }

    private String token(String type, String value) {
      String key = type + ":" + value;
      Integer n = tokens.get(key);
      if (n == null) {
        n = (int) tokens.keySet().stream().filter(k -> k.startsWith(type + ":")).count() + 1;
        tokens.put(key, n);
      }
      return "#" + type + n;
    }
  }
}
