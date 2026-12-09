package com.researchspace.archive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.version.SemanticVersion;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.repository.PlanReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class ArchivalManifestTest {
  ArchiveManifest manifest;

  @BeforeEach
  public void setUp() throws Exception {
    manifest = new ArchiveManifest();
  }

  @Test
  public void testAddItem() {
    assertThat(manifest.getItems()).isEmpty();
    manifest.addItem("name", "value");
    assertThat(manifest.getItems()).hasSize(1);
  }

  @Test
  public void testGetVersion() {
    // returns constant if not set
    assertEquals(SemanticVersion.UNKNOWN_VERSION, manifest.getDatabaseVersion());
    manifest.addItem(ArchiveManifest.DB_VERSIONKEY, "Not a number");
    assertEquals(SemanticVersion.UNKNOWN_VERSION, manifest.getDatabaseVersion());
    manifest.addItem(ArchiveManifest.DB_VERSIONKEY, "5");
    assertEquals(new SemanticVersion("5"), manifest.getDatabaseVersion());
  }

  @Test
  public void testGetAppVersion() {
    // returns constant if not set
    assertEquals(null, manifest.getRSpaceAppVersion());
    manifest.addItem(ArchiveManifest.RSPACE_APPLICATION_VERSION, "Not a version");
    assertEquals(null, manifest.getRSpaceAppVersion());
    manifest.addItem(ArchiveManifest.RSPACE_APPLICATION_VERSION, "5.3.5-RELEASE");
    assertEquals(new SemanticVersion("5.3.5-RELEASE"), manifest.getRSpaceAppVersion());
  }

  @Test
  public void getSource() {
    manifest.addItem(ArchiveManifest.SOURCE, ArchiveManifest.RSPACE_SOURCE);
    assertTrue(manifest.isRSpaceSource());
    manifest.addItem(ArchiveManifest.SOURCE, "cerf");
    assertFalse(manifest.isRSpaceSource());
  }

  @Test
  public void testStringify() {
    manifest.addItem("name", "value");
    assertEquals("name:value\n", manifest.stringify());
  }

  @Test
  public void testAddAll() {
    Map<String, String> toAdd = new HashMap<String, String>();
    toAdd.put("a", "b");
    toAdd.put("c", "d");
    manifest.addAll(toAdd);
    assertThat(manifest.getItems()).hasSize(2);
  }

  @Test
  public void linkedPlansAreNumberedInListOrder() {
    manifest.addLinkedPlans(
        List.of(
            new PlanReference(
                "Soil sampling plan",
                DMPSource.DMP_TOOL,
                "DMPTool",
                "https://doi.org/10.48321/D1X"),
            new PlanReference("Unpublished plan", DMPSource.ARGOS, "Argos", null)));

    assertEquals(
        "DMP 1 identifier:https://doi.org/10.48321/D1X\n"
            + "DMP 1 platform:DMPTool\n"
            + "DMP 1 title:Soil sampling plan\n"
            + "DMP 2 platform:Argos\n"
            + "DMP 2 title:Unpublished plan\n",
        manifest.stringify());
  }

  @Test
  public void linkedPlanOfUnknownPlatformHasNoPlatformLine() {
    manifest.addLinkedPlans(
        List.of(new PlanReference("A plan", DMPSource.UNKNOWN, "", "https://a.org/1")));

    assertEquals("DMP 1 identifier:https://a.org/1\nDMP 1 title:A plan\n", manifest.stringify());
  }

  @Test
  public void linkedPlanTitleStaysOnOneLine() {
    manifest.addLinkedPlans(
        List.of(
            new PlanReference("Line\nbreak", DMPSource.DSW, "DSW", null),
            new PlanReference("Line\u2028separator", DMPSource.DSW, "DSW", null)));

    assertEquals("Line break", manifest.getKeyToValue().get("DMP 1 title"));
    assertEquals("Line separator", manifest.getKeyToValue().get("DMP 2 title"));
  }

  @Test
  public void linkedPlanLinesParseBackToTheSameNamesAndValues() {
    manifest.addLinkedPlans(
        List.of(
            new PlanReference(
                "Plan: phase 2", DMPSource.DMP_TOOL, "DMPTool", "https://a.org:8443/p?x=1")));

    Map<String, String> parsed = new HashMap<>();
    for (String line : manifest.stringify().split("\n")) {
      Matcher m = ArchiveModel.MANIFEST_PATTERN.matcher(line);
      assertTrue(m.matches(), line);
      parsed.put(m.group(1).trim(), m.group(2).trim());
    }
    assertEquals(manifest.getKeyToValue(), parsed);
  }
}
