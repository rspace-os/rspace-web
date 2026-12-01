package com.researchspace.service.archive.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.repository.PlanReference;
import edu.kit.datamanager.ro_crate.RoCrate;
import edu.kit.datamanager.ro_crate.writer.Writers;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RoCrateHandlerTest {

  @TempDir Path assemblyFolder;

  private ExportContext contextFor(Path folder) {
    ExportContext context = new ExportContext();
    context.setArchiveAssmblyFlder(folder.toFile());
    return context;
  }

  private JsonNode readCrate(Path folder) throws IOException {
    return new ObjectMapper().readTree(new File(folder.toFile(), "ro-crate-metadata.json"));
  }

  @Test
  void tagRewriteLeavesLinesThatOnlyMentionKeywordsAlone() throws IOException {
    String crate =
        "{\n"
            + "  \"@graph\" : [ {\n"
            + "    \"@id\" : \"./\",\n"
            + "    \"name\" : \"Plan for keywords and metadata\",\n"
            + "    \"keywords\" : \"one tag\",\n"
            + "    \"description\" : \"x\"\n"
            + "  } ]\n"
            + "}\n";
    Files.writeString(
        assemblyFolder.resolve("ro-crate-metadata.json"), crate, StandardCharsets.UTF_8);

    RoCrateHandler.replaceSingleKeyWordsInRoCrate(contextFor(assemblyFolder));

    JsonNode root = readCrate(assemblyFolder).path("@graph").get(0);
    assertEquals("Plan for keywords and metadata", root.path("name").asText());
    assertTrue(root.path("keywords").isArray());
    assertEquals("one tag", root.path("keywords").get(0).asText());
  }

  @Test
  void plansFromTwoPlatformsGetTwoPlanEntitiesTwoPublishersAndRootLinks() throws IOException {
    Map<String, JsonNode> graph =
        writtenGraph(
            List.of(
                new PlanReference(
                    "Soil sampling plan",
                    DMPSource.DMP_TOOL,
                    "DMPTool",
                    "https://doi.org/10.48321/D1X"),
                new PlanReference("Unpublished plan", DMPSource.ARGOS, "Argos", null)));

    JsonNode first = graph.get("#dmp-1");
    assertEquals("CreativeWork", first.path("@type").asText());
    assertEquals("OutputManagementPlan", first.path("additionalType").asText());
    assertEquals("Soil sampling plan", first.path("name").asText());
    assertEquals("https://doi.org/10.48321/D1X", first.path("identifier").asText());
    assertEquals("https://doi.org/10.48321/D1X", first.path("url").asText());
    assertEquals("#dmp-platform-DMP_TOOL", first.path("publisher").path("@id").asText());
    JsonNode second = graph.get("#dmp-2");
    assertFalse(second.has("identifier"));
    assertFalse(second.has("url"));
    assertEquals("#dmp-platform-ARGOS", second.path("publisher").path("@id").asText());
    assertEquals("Organization", graph.get("#dmp-platform-DMP_TOOL").path("@type").asText());
    assertEquals("DMPTool", graph.get("#dmp-platform-DMP_TOOL").path("name").asText());
    assertEquals("Argos", graph.get("#dmp-platform-ARGOS").path("name").asText());
    assertEquals(List.of("#dmp-1", "#dmp-2"), ids(graph.get("./").path("subjectOf")));
  }

  @Test
  void plansFromOnePlatformShareOnePublisher() throws IOException {
    Map<String, JsonNode> graph =
        writtenGraph(
            List.of(
                new PlanReference("One", DMPSource.DSW, "DSW", "https://a.org/1"),
                new PlanReference("Two", DMPSource.DSW, "DSW", "https://a.org/2")));

    assertEquals(1, graph.keySet().stream().filter(id -> id.startsWith("#dmp-platform-")).count());
    assertEquals("#dmp-platform-DSW", graph.get("#dmp-2").path("publisher").path("@id").asText());
  }

  @Test
  void planOfUnknownPlatformHasNoPublisher() throws IOException {
    Map<String, JsonNode> graph =
        writtenGraph(
            List.of(new PlanReference("A plan", DMPSource.UNKNOWN, "", "https://a.org/1")));

    assertFalse(graph.get("#dmp-1").has("publisher"));
    assertEquals(List.of("#dmp-1"), ids(graph.get("./").path("subjectOf")));
  }

  @Test
  void noPlansLeaveTheRootWithoutSubjectOf() throws IOException {
    Map<String, JsonNode> graph = writtenGraph(List.of());

    assertFalse(graph.get("./").has("subjectOf"));
  }

  @Test
  void planTitleContainingKeywordsSurvivesTheWrite() throws IOException {
    Map<String, JsonNode> graph =
        writtenGraph(
            List.of(
                new PlanReference("Plan for keywords and metadata", DMPSource.DSW, "DSW", null)));

    assertEquals("Plan for keywords and metadata", graph.get("#dmp-1").path("name").asText());
  }

  private Map<String, JsonNode> writtenGraph(List<PlanReference> plans) throws IOException {
    RoCrate crate =
        new RoCrate.RoCrateBuilder("name", "description", "2026", "https://l.org").build();
    RoCrateHandler.addLinkedPlans(crate, plans);
    Writers.newFolderWriter().save(crate, assemblyFolder.toString());
    RoCrateHandler.replaceSingleKeyWordsInRoCrate(contextFor(assemblyFolder));
    Map<String, JsonNode> graph = new HashMap<>();
    readCrate(assemblyFolder)
        .path("@graph")
        .forEach(node -> graph.put(node.path("@id").asText(), node));
    return graph;
  }

  // the library writes a one-item list as a single object
  private List<String> ids(JsonNode idOrIds) {
    List<String> ids = new ArrayList<>();
    if (idOrIds.isArray()) {
      idOrIds.forEach(node -> ids.add(node.path("@id").asText()));
    } else {
      ids.add(idOrIds.path("@id").asText());
    }
    return ids;
  }
}
