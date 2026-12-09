package com.researchspace.api.v2.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** Checks that parameterised problem messages in server catalogs have stable sibling titles. */
public final class ProblemCatalogTitleCheck {
  private static final Pattern ARGUMENT = Pattern.compile("\\{\\d+[,}]");

  private ProblemCatalogTitleCheck() {}

  /**
   * Asserts that each parameterised message whose key {@code covered} accepts has an argument-free
   * sibling title ({@code <name>Title}), and returns how many messages it checked.
   */
  public static int assertSiblingTitles(Predicate<String> covered) throws IOException {
    var resources =
        new PathMatchingResourcePatternResolver()
            .getResources("classpath*:i18n/locales/**/server.*.json");
    assertTrue(resources.length > 0);
    int checked = 0;
    for (var resource : resources) {
      try (InputStream input = resource.getInputStream()) {
        checked += check(new ObjectMapper().readTree(input), "", covered);
      }
    }
    return checked;
  }

  private static int check(JsonNode node, String prefix, Predicate<String> covered) {
    int checked = 0;
    Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
    while (fields.hasNext()) {
      var field = fields.next();
      String key = prefix + field.getKey();
      if (field.getValue().isObject()) {
        checked += check(field.getValue(), key + ".", covered);
      } else if (covered.test(key) && ARGUMENT.matcher(field.getValue().asText()).find()) {
        JsonNode title = node.get(field.getKey() + "Title");
        assertNotNull(title, key);
        assertTrue(title.isTextual(), key);
        assertFalse(title.asText().isBlank(), key);
        assertFalse(ARGUMENT.matcher(title.asText()).find(), key);
        checked++;
      }
    }
    return checked;
  }
}
