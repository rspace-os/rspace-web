package com.researchspace.service.archive.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
