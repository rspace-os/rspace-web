package com.researchspace.repository.spi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.IOUtils;

/**
 * Subjects and licenses for repositories that offer the research domain list in {@code
 * research-domains.json} as subjects and CC-0 as their only license (Zenodo and Dryad).
 */
@Slf4j
public class ResearchDomainDefaults {

  private ResearchDomainDefaults() {}

  private static final ObjectMapper mapper = new ObjectMapper();

  /**
   * @return the research domains as subjects, or an empty list if the file cannot be read
   */
  public static List<Subject> getSubjects() {
    List<Subject> result = new ArrayList<>();
    try {
      String json = IOUtils.resourceToString("/research-domains.json", StandardCharsets.UTF_8);
      mapper.readTree(json).withArray("domains").forEach(node -> addSubject(result, node));
    } catch (IOException e) {
      log.error("Error reading research domains json file", e);
    }
    return result;
  }

  private static void addSubject(List<Subject> subjects, JsonNode node) {
    subjects.add(new Subject(node.asText()));
  }

  public static List<License> getLicenses() throws MalformedURLException {
    License license = new License();
    license.setLicenseDefinition(
        new LicenseDef(new URL("https://creativecommons.org/publicdomain/zero/1.0/"), "CC-0"));
    return List.of(license);
  }
}
