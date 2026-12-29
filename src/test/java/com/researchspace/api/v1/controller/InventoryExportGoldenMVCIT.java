package com.researchspace.api.v1.controller;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.Constants;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiExtraField;
import com.researchspace.api.v1.model.ApiExtraField.ExtraFieldTypeEnum;
import com.researchspace.api.v1.model.ApiField.ApiFieldType;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInstrumentTemplate;
import com.researchspace.api.v1.model.ApiInstrumentTemplatePost;
import com.researchspace.api.v1.model.ApiJob;
import com.researchspace.api.v1.model.ApiLinkItem;
import com.researchspace.api.v1.model.ApiListOfMaterials;
import com.researchspace.api.v1.model.ApiMaterialUsage;
import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.api.v1.model.ApiSampleTemplatePost;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.api.v1.model.ApiSubSampleNote;
import com.researchspace.apiutils.ApiError;
import com.researchspace.model.User;
import com.researchspace.model.inventory.SampleTemplate;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.units.RSUnitDef;
import com.researchspace.properties.IPropertyHolder;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Golden-file characterization of {@code POST /api/inventory/v1/export}: every case goes through
 * the real validator and controller, and the advertised result file (CSV, or ZIP members) is
 * compared with expected files under {@code TestResources/inventoryExport/} after replacing every
 * generated value (global ids, usernames, note times, server URL, version, export time) with a
 * token bound to the fixture object it belongs to.
 *
 * <p>Regenerate the expected files with {@code -DinventoryExportGolden.write=true}.
 */
@WebAppConfiguration
public class InventoryExportGoldenMVCIT extends API_MVC_InventoryTestBase {

  private static final Path EXPECTED_DIR =
      Path.of("src/test/resources/TestResources/inventoryExport");
  private static final boolean WRITE_EXPECTED = Boolean.getBoolean("inventoryExportGolden.write");
  private static final Pattern UNMAPPED_ID = Pattern.compile("[A-Z]{2}\\d+");
  private static final Pattern ZIP_MEMBER_DATE =
      Pattern.compile("rsinventory_export_\\d{4}-\\d{2}-\\d{2}T\\d{2}-\\d{2}-\\d{2}Z_");

  private @Autowired IPropertyHolder exportProperties;

  @Value("${rsversion}")
  private String rsversion;

  private User userA;
  private User userB;
  private String apiKey;

  /** Generated value to fixture token; global ids are replaced on token boundaries only. */
  private final Map<String, String> globalIdTokens = new LinkedHashMap<>();

  private final Map<String, String> textTokens = new LinkedHashMap<>();
  private final Map<String, String> fixtureIds = new LinkedHashMap<>();

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    globalIdTokens.clear();
    textTokens.clear();
    fixtureIds.clear();
    // the first user initialised after the database is cleaned owns the default sample templates;
    // make that a user outside the export so the users export does not depend on test order
    initUsers(createAndSaveUser(getRandomName(10)));
    userA = createAndSaveUser(getRandomName(10), Constants.PI_ROLE);
    userB = createAndSaveUser(getRandomName(10));
    initUsers(userA, userB);
    createGroupForPiAndUsers(userA, new User[] {userA, userB});
    logoutAndLoginAs(userA);
    apiKey = createNewApiKeyForUser(userA);
    mapUser(userA, "USER_A");
    mapUser(userB, "USER_B");
  }

  private void mapUser(User user, String token) {
    // test users can share a full name; the first mapping wins
    textTokens.putIfAbsent(user.getFullName(), token + "_FULLNAME");
    textTokens.put(user.getUsername(), token);
    mapId("BE" + containerApiMgr.getWorkbenchIdForUser(user), "WORKBENCH_" + token.substring(5));
  }

  private void mapId(String globalId, String token) {
    globalIdTokens.put(globalId, token);
    fixtureIds.put(token, globalId);
  }

  private void mapNoteTimes(ApiSubSample subSample, String token) {
    int i = 1;
    for (ApiSubSampleNote note : subSample.getNotes()) {
      textTokens.put(
          Instant.ofEpochMilli(note.getCreationDateMillis()).toString(),
          "NOTE_TIME_" + token + "_" + i++);
    }
  }

  private void createFullFixture() {
    ApiSampleTemplatePost templatePost = new ApiSampleTemplatePost();
    templatePost.setName("Golden reagent template");
    templatePost
        .getFields()
        .add(createBasicApiSampleField("purity", ApiFieldType.TEXT, "high purity"));
    templatePost.getFields().add(createBasicApiSampleField("volume", ApiFieldType.NUMBER, "2.5"));
    ApiSampleTemplate template = sampleApiMgr.createSampleTemplate(templatePost, userA);
    mapId(template.getGlobalId(), "TEMPLATE_A");

    ApiSampleWithFullSubSamples sampleA = new ApiSampleWithFullSubSamples();
    sampleA.setName("Golden buffer");
    sampleA.setTemplateId(template.getId());
    sampleA.setApiTagInfo("buffer");
    sampleA.setDescription("buffer stock 5 µM café");
    sampleA.setExtraFields(List.of(textExtraField("lot", "lot alpha", false)));
    ApiSubSample aliquotOne = subSample("Golden buffer aliquot one", 5);
    aliquotOne.setNotes(List.of(new ApiSubSampleNote("first aliquot checked")));
    aliquotOne.setExtraFields(List.of(textExtraField("position", "shelf left", true)));
    sampleA.setSubSamples(List.of(aliquotOne, subSample("Golden buffer aliquot two", 3)));
    sampleA = sampleApiMgr.createNewApiSample(sampleA, userA);
    mapId(sampleA.getGlobalId(), "SAMPLE_A");
    mapSubSamples(sampleA, "SUBSAMPLE_A");

    ApiSampleWithFullSubSamples sampleB = new ApiSampleWithFullSubSamples();
    sampleB.setName("Golden enzyme");
    sampleB.setSubSamples(List.of(subSample("Golden enzyme aliquot", 1)));
    sampleB = sampleApiMgr.createNewApiSample(sampleB, userA);
    mapId(sampleB.getGlobalId(), "SAMPLE_B");
    mapSubSamples(sampleB, "SUBSAMPLE_B");

    ApiContainer top = createBasicContainerForUser(userA, "Golden freezer");
    mapId(top.getGlobalId(), "CONTAINER_TOP");
    ApiContainer inner = createBasicContainerForUser(userA, "Golden rack");
    mapId(inner.getGlobalId(), "CONTAINER_INNER");
    moveContainerIntoListContainer(inner.getId(), top.getId(), userA);
    moveSubSampleIntoListContainer(sampleA.getSubSamples().get(0).getId(), inner.getId(), userA);

    createInstrumentsWithTemplates();

    StructuredDocument doc = createBasicDocumentInRootFolderWithText(userA, "golden doc");
    ApiListOfMaterials lom =
        createBasicListOfMaterialsForUserAndDocField(
            userA,
            doc.getFields().get(0),
            List.of(
                new ApiMaterialUsage(sampleA, null),
                new ApiMaterialUsage(
                    sampleA.getSubSamples().get(1),
                    new ApiQuantityInfo(BigDecimal.ONE, RSUnitDef.MILLI_LITRE))));
    mapId(lom.getGlobalId(), "LOM_A");

    ApiSampleWithFullSubSamples sampleC = new ApiSampleWithFullSubSamples();
    sampleC.setName("Golden antibody");
    sampleC.setSubSamples(
        List.of(
            subSample("Golden antibody vial one", 2), subSample("Golden antibody vial two", 4)));
    sampleC = sampleApiMgr.createNewApiSample(sampleC, userB);
    mapId(sampleC.getGlobalId(), "SAMPLE_C");
    mapSubSamples(sampleC, "SUBSAMPLE_C");
    mapId(createBasicContainerForUser(userB, "Golden cabinet").getGlobalId(), "CONTAINER_B");
    mapDefaultSampleTemplates();
  }

  /** Default templates a sample without a template id refers to, tokens named after them. */
  private void mapDefaultSampleTemplates() {
    for (SampleTemplate template : sampleApiMgr.getAllTemplates(userA)) {
      String globalId = template.getGlobalIdentifier();
      if (!globalIdTokens.containsKey(globalId)) {
        String token = "TEMPLATE_" + template.getName().toUpperCase().replaceAll("[^A-Z]+", "_");
        while (fixtureIds.containsKey(token)) {
          token += "_X";
        }
        mapId(globalId, token);
      }
    }
  }

  /**
   * Two instrument templates and an instrument from each, where only the second template (and so
   * the second instrument) has the "serial" field.
   */
  private void createInstrumentsWithTemplates() {
    ApiInstrumentTemplatePost readerPost = new ApiInstrumentTemplatePost();
    readerPost.setName("Golden reader template");
    readerPost.getFields().add(createBasicApiSampleField("room", ApiFieldType.TEXT, "west wing"));
    ApiInstrumentTemplate reader = instrumentApiMgr.createInstrumentTemplate(readerPost, userA);
    mapId(reader.getGlobalId(), "INSTRUMENT_TEMPLATE_A");

    ApiInstrumentTemplatePost scannerPost = new ApiInstrumentTemplatePost();
    scannerPost.setName("Golden scanner template");
    scannerPost.getFields().add(createBasicApiSampleField("room", ApiFieldType.TEXT, "east wing"));
    scannerPost
        .getFields()
        .add(createBasicApiSampleField("serial", ApiFieldType.STRING, "scanner serial"));
    ApiInstrumentTemplate scanner = instrumentApiMgr.createInstrumentTemplate(scannerPost, userA);
    mapId(scanner.getGlobalId(), "INSTRUMENT_TEMPLATE_B");

    ApiInstrument readerInstrument = new ApiInstrument();
    readerInstrument.setName("Golden reader");
    readerInstrument.setTemplateId(reader.getId());
    readerInstrument.setExtraFields(List.of(textExtraField("asset", "asset north", false)));
    mapId(
        instrumentApiMgr.createNewApiInstrument(readerInstrument, userA).getGlobalId(),
        "INSTRUMENT_A");

    ApiInstrument scannerInstrument = new ApiInstrument();
    scannerInstrument.setName("Golden scanner");
    scannerInstrument.setTemplateId(scanner.getId());
    mapId(
        instrumentApiMgr.createNewApiInstrument(scannerInstrument, userA).getGlobalId(),
        "INSTRUMENT_B");
  }

  private void mapSubSamples(ApiSampleWithFullSubSamples sample, String tokenPrefix) {
    int i = 1;
    for (ApiSubSample ss : sample.getSubSamples()) {
      String token = tokenPrefix + i++;
      mapId(ss.getGlobalId(), token);
      mapNoteTimes(ss, token);
    }
  }

  private ApiSubSample subSample(String name, int millilitres) {
    ApiSubSample subSample = new ApiSubSample();
    subSample.setName(name);
    subSample.setQuantity(
        new ApiQuantityInfo(BigDecimal.valueOf(millilitres), RSUnitDef.MILLI_LITRE));
    return subSample;
  }

  private ApiExtraField textExtraField(String name, String content, boolean newFieldRequest) {
    ApiExtraField extraField = new ApiExtraField();
    extraField.setName(name);
    extraField.setType(ExtraFieldTypeEnum.TEXT);
    extraField.setContent(content);
    extraField.setNewFieldRequest(newFieldRequest);
    return extraField;
  }

  private String selectionSettings(String mode, boolean withContent, String resultFileType) {
    List<String> ids =
        List.of(
            "CONTAINER_TOP",
            "SAMPLE_A",
            "TEMPLATE_A",
            "INSTRUMENT_A",
            "INSTRUMENT_B",
            "INSTRUMENT_TEMPLATE_A",
            "INSTRUMENT_TEMPLATE_B",
            "LOM_A");
    String globalIds =
        ids.stream().map(t -> "\"" + fixtureIds.get(t) + "\"").collect(Collectors.joining(","));
    return "{ \"globalIds\": ["
        + globalIds
        + "], \"exportMode\": \""
        + mode
        + "\", \"includeContainerContent\": "
        + withContent
        + resultFileTypeJson(resultFileType)
        + " }";
  }

  private String usersSettings(String mode, String resultFileType, User... users) {
    String usernames =
        Arrays.stream(users)
            .map(u -> "\"" + u.getUsername() + "\"")
            .collect(Collectors.joining(","));
    return "{ \"users\": ["
        + usernames
        + "], \"exportMode\": \""
        + mode
        + "\""
        + resultFileTypeJson(resultFileType)
        + " }";
  }

  private String resultFileTypeJson(String resultFileType) {
    return resultFileType == null ? "" : ", \"resultFileType\": \"" + resultFileType + "\"";
  }

  @Test
  public void exportOutputMatchesGoldenFiles() throws Exception {
    createFullFixture();

    assertCsvMatches(
        "selection-full-single", export(selectionSettings("FULL", false, "SINGLE_CSV")));
    assertCsvMatches(
        "selection-content-compact-single",
        export(selectionSettings("COMPACT", true, "SINGLE_CSV")));
    assertZipMatches("selection-full-zip", export(selectionSettings("FULL", false, "ZIP")));
    assertZipMatches(
        "selection-content-full-omitted", export(selectionSettings("FULL", true, null)));
    assertCsvMatches(
        "users-full-single", export(usersSettings("FULL", "SINGLE_CSV", userA, userB)));
    assertCsvMatches(
        "users-compact-single", export(usersSettings("COMPACT", "SINGLE_CSV", userA, userB)));
    assertZipMatches("users-full-omitted", export(usersSettings("FULL", null, userA, userB)));
    assertZipMatches("users-full-zip", export(usersSettings("FULL", "ZIP", userA, userB)));
    // the controller's file type check is case-sensitive: lower case passes validation, gives a ZIP
    assertZipMatches(
        "users-compact-lowercase-single", export(usersSettings("COMPACT", "single_csv", userA)));
  }

  @Test
  public void instrumentColumnsMatchMain() throws Exception {
    createInstrumentsWithTemplates();
    String settings =
        "{ \"globalIds\": [\""
            + String.join(
                "\",\"",
                fixtureIds.get("INSTRUMENT_A"),
                fixtureIds.get("INSTRUMENT_B"),
                fixtureIds.get("INSTRUMENT_TEMPLATE_A"),
                fixtureIds.get("INSTRUMENT_TEMPLATE_B"))
            + "\"], \"exportMode\": \"FULL\", \"resultFileType\": \"SINGLE_CSV\" }";

    String csv = normalise(new String(export(settings), StandardCharsets.UTF_8));

    assertThat(csv).contains("\"serial (STRING, INSTRUMENT_TEMPLATE_B)\"");
    assertThat(csv).contains("INSTRUMENT_B,Golden scanner,");
    assertThat(csv).containsPattern("\nINSTRUMENT_B,Golden scanner,.*,scanner serial(,|\n)");
    assertThat(csv).contains(",serial (STRING)\n");
    assertThat(csv)
        .contains("\nINSTRUMENT_TEMPLATE_A,Golden reader template,,USER_A,,west wing,#N/A\n");
    assertCsvMatches("instruments-full-single", csv);
  }

  @Test
  public void userExportSubsampleOrder() throws Exception {
    createFullFixture();
    String csv =
        normalise(
            new String(
                export(usersSettings("COMPACT", "SINGLE_CSV", userA, userB)),
                StandardCharsets.UTF_8));

    String subSampleSection = csv.substring(csv.indexOf("# Exported content: SUBSAMPLES"));
    subSampleSection = subSampleSection.substring(0, nextSectionStart(subSampleSection));
    List<String> rowIds =
        subSampleSection
            .lines()
            .filter(l -> l.startsWith("SUBSAMPLE_"))
            .map(l -> l.substring(0, l.indexOf(',')))
            .collect(Collectors.toList());
    assertEquals(
        List.of("SUBSAMPLE_B1", "SUBSAMPLE_A1", "SUBSAMPLE_A2", "SUBSAMPLE_C1", "SUBSAMPLE_C2"),
        rowIds);
  }

  private int nextSectionStart(String fromSection) {
    int next = fromSection.indexOf("\n# RSpace Inventory Export", 1);
    return next < 0 ? fromSection.length() : next;
  }

  @Test
  public void normaliserDetectsSwappedIds() throws Exception {
    createFullFixture();
    String raw =
        new String(
            export(usersSettings("FULL", "SINGLE_CSV", userA, userB)), StandardCharsets.UTF_8);
    String normalised = normalise(raw);

    // swap the parent sample and parent container cells of one subsample row
    String sampleId = fixtureIds.get("SAMPLE_A");
    String containerId = fixtureIds.get("CONTAINER_INNER");
    String rowStart = fixtureIds.get("SUBSAMPLE_A1") + ",";
    int rowIndex = raw.indexOf("\n" + rowStart) + 1;
    int rowEnd = raw.indexOf('\n', rowIndex);
    String row = raw.substring(rowIndex, rowEnd);
    String swappedRow =
        row.replace(
            "," + sampleId + "," + containerId + ",", "," + containerId + "," + sampleId + ",");
    assertNotEquals(row, swappedRow, "the subsample row should hold sample then container");
    String swapped = raw.substring(0, rowIndex) + swappedRow + raw.substring(rowEnd);

    assertNotEquals(normalised, normalise(swapped));
  }

  @Test
  public void unknownResultFileTypeFailsValidationAndWritesNoFile() throws Exception {
    Set<String> filesBefore = exportFolderListing();
    String settings =
        "{ \"users\": [\"" + userA.getUsername() + "\"], \"resultFileType\": \"CSV\" }";

    MvcResult result =
        mockMvc
            .perform(
                multipart(createUrl(API_VERSION.ONE, "/export"))
                    .param("exportSettings", settings)
                    .header("apiKey", apiKey))
            .andExpect(status().isBadRequest())
            .andReturn();

    ApiError error = getErrorFromJsonResponseBody(result, ApiError.class);
    assertApiErrorContainsMessage(error, "resultFileType should be either 'ZIP' or 'SINGLE_CSV'");
    assertEquals(filesBefore, exportFolderListing());
  }

  @Test
  public void userWithNoItemsGivesEmptyFiles() throws Exception {
    User emptyUser = createInitAndLoginAnyUser();
    apiKey = createNewApiKeyForUser(emptyUser);

    byte[] csv = export(usersSettings("FULL", "SINGLE_CSV", emptyUser));
    assertEquals(0, csv.length);

    Map<String, String> members = readZip(export(usersSettings("FULL", "ZIP", emptyUser)));
    assertTrue(members.isEmpty(), "no files expected in the ZIP, found " + members.keySet());
  }

  private Set<String> exportFolderListing() {
    String[] names = new File(exportProperties.getExportFolderLocation()).list();
    return names == null ? Set.of() : new TreeSet<>(Arrays.asList(names));
  }

  private byte[] export(String settingsJson) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                multipart(createUrl(API_VERSION.ONE, "/export"))
                    .param("exportSettings", settingsJson)
                    .header("apiKey", apiKey))
            .andReturn();
    assertNull(result.getResolvedException(), settingsJson);
    ApiJob job = getFromJsonResponseBody(result, ApiJob.class);
    assertNotNull(job);
    String link = job.getLinkOfType(ApiLinkItem.ENCLOSURE_REL).get().getLink();
    MvcResult download =
        mockMvc
            .perform(get(link.substring(link.indexOf("/api/"))).header("apiKey", apiKey))
            .andReturn();
    assertNull(download.getResolvedException());
    return download.getResponse().getContentAsByteArray();
  }

  /** ZIP member path relative to the single root folder, after the date prefix, to content. */
  private Map<String, String> readZip(byte[] zip) throws IOException {
    Map<String, String> members = new TreeMap<>();
    Set<String> roots = new TreeSet<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      ZipEntry entry;
      while ((entry = in.getNextEntry()) != null) {
        String name = entry.getName().replace('\\', '/');
        int slash = name.indexOf('/');
        roots.add(slash < 0 ? "" : name.substring(0, slash));
        if (!entry.isDirectory()) {
          String relative =
              ZIP_MEMBER_DATE
                  .matcher(name.substring(slash + 1))
                  .replaceAll("rsinventory_export_DATE_");
          members.put(relative, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
      }
    }
    assertThat(roots).as("ZIP root folders").hasSizeLessThanOrEqualTo(1);
    if (!members.isEmpty()) {
      assertThat(roots).as("ZIP root folders").hasSize(1).doesNotContain("");
    }
    return members;
  }

  private void assertZipMatches(String caseName, byte[] zip) throws IOException {
    Map<String, String> members = readZip(zip);
    String memberList = String.join("\n", members.keySet()) + "\n";
    compareWithExpected(caseName + "/_members.txt", memberList);
    for (Map.Entry<String, String> member : members.entrySet()) {
      compareWithExpected(caseName + "/" + member.getKey(), normalise(member.getValue()));
    }
  }

  private void assertCsvMatches(String caseName, byte[] csv) throws IOException {
    assertCsvMatches(caseName, normalise(new String(csv, StandardCharsets.UTF_8)));
  }

  private void assertCsvMatches(String caseName, String normalisedCsv) throws IOException {
    compareWithExpected(caseName + ".csv", normalisedCsv);
  }

  private void compareWithExpected(String relativePath, String actual) throws IOException {
    Path expectedFile = EXPECTED_DIR.resolve(relativePath);
    if (WRITE_EXPECTED) {
      Files.createDirectories(expectedFile.getParent());
      Files.writeString(expectedFile, actual, StandardCharsets.UTF_8);
      return;
    }
    assertTrue(Files.exists(expectedFile), "missing expected file " + expectedFile);
    assertEquals(Files.readString(expectedFile, StandardCharsets.UTF_8), actual, relativePath);
  }

  private String normalise(String content) {
    String result = content;
    List<Map.Entry<String, String>> texts = new ArrayList<>(textTokens.entrySet());
    texts.sort(
        Comparator.comparing((Map.Entry<String, String> e) -> e.getKey().length()).reversed());
    for (Map.Entry<String, String> text : texts) {
      result = result.replace(text.getKey(), text.getValue());
    }
    for (Map.Entry<String, String> id : globalIdTokens.entrySet()) {
      result =
          Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(id.getKey()) + "(?!\\d)")
              .matcher(result)
              .replaceAll(Matcher.quoteReplacement(id.getValue()));
    }
    if (exportProperties.getServerUrl() != null) {
      result = result.replace(exportProperties.getServerUrl(), "SERVER_URL");
    }
    result = result.replace("# RSpace version: " + rsversion, "# RSpace version: RS_VERSION");
    result = result.replaceAll("# Exported at: \\S+", "# Exported at: EXPORTED_AT");

    Matcher unmapped = UNMAPPED_ID.matcher(result);
    if (unmapped.find()) {
      throw new AssertionError(
          "unmapped generated value " + unmapped.group() + " in export:\n" + result);
    }
    return result;
  }
}
