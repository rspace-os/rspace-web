package com.axiope.webapp.taglib;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Legacy rules prefer the "Roboto Variable" family that the React bundle already loads, so a page
 * with a bundle downloads one Roboto family. The static Roboto faces stay as the fallback for pages
 * without a bundle.
 */
public class LegacyRobotoFamilyTest {

  private static final Path STYLES = Path.of("src/main/webapp/styles");
  private static final Path TINYMCE_OVERRIDES = STYLES.resolve("tinymce_rs.css");
  private static final List<Path> TINYMCE_SKINS =
      List.of(
          Path.of("src/main/webapp/scripts/tinymce/tinymce5109/skins/ui/oxide/skin.css"),
          Path.of("src/main/webapp/scripts/tinymce/tinymce5109/skins/ui/oxide-dark/skin.css"));

  private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
  private static final Pattern FONT_FACE =
      Pattern.compile("@font-face\\s*\\{[^}]*}", Pattern.CASE_INSENSITIVE);
  private static final Pattern FONT_FAMILY =
      Pattern.compile("(?:^|[{;\\s])font-family\\s*:([^;}]*)", Pattern.CASE_INSENSITIVE);
  private static final Pattern IMPORTANT =
      Pattern.compile("!\\s*important\\s*$", Pattern.CASE_INSENSITIVE);
  private static final Pattern RULE = Pattern.compile("([^{}]+)\\{([^{}]*)}");

  @Test
  public void robotoDeclarationsPreferVariableFamily() throws IOException {
    List<String> offenders = new ArrayList<>();
    try (Stream<Path> files = Files.walk(STYLES)) {
      for (Path file :
          files
              .filter(p -> p.toString().endsWith(".css") && !p.toString().endsWith(".min.css"))
              .toList()) {
        Matcher m = FONT_FAMILY.matcher(withoutCommentsAndFontFaces(Files.readString(file)));
        while (m.find()) {
          if (namesStaticRobotoFirst(m.group(1))) {
            offenders.add(STYLES.relativize(file) + ": " + m.group(1).trim());
          }
        }
      }
    }

    assertEquals(List.of(), offenders);
  }

  /** The skin loads after RSpace CSS, so each of its Roboto rules needs a "body" override. */
  @Test
  public void everyTinyMceSkinRobotoRuleHasABodyOverride() throws IOException {
    Set<String> overridden = new LinkedHashSet<>();
    for (Rule rule : rules(Files.readString(TINYMCE_OVERRIDES))) {
      if (rule.fontFamilies().stream().anyMatch(LegacyRobotoFamilyTest::namesVariableFirst)) {
        overridden.addAll(rule.selectors());
      }
    }

    Set<String> missing = new LinkedHashSet<>();
    for (Path skin : TINYMCE_SKINS) {
      for (Rule rule : rules(Files.readString(skin))) {
        if (rule.fontFamilies().stream().anyMatch(LegacyRobotoFamilyTest::namesStaticRobotoFirst)) {
          for (String selector : rule.selectors()) {
            if (!overridden.contains("body " + selector)) {
              missing.add("body " + selector);
            }
          }
        }
      }
    }

    assertEquals(Set.of(), missing);
  }

  @Test
  public void declarationScanIgnoresCommentsAndPriority() {
    assertFalse(namesStaticRobotoFirst("\"Roboto Variable\", Roboto, sans-serif !important"));
    assertTrue(namesStaticRobotoFirst("Roboto !important"));
    assertTrue(namesStaticRobotoFirst("'Roboto'!IMPORTANT"));

    String css = ".a { /* font-family: Roboto; */ color: red; } .b{font-family:Roboto !important}";
    List<String> found = new ArrayList<>();
    Matcher m = FONT_FAMILY.matcher(withoutCommentsAndFontFaces(css));
    while (m.find()) {
      found.add(m.group(1).trim());
    }
    assertEquals(List.of("Roboto !important"), found);
  }

  private static String withoutCommentsAndFontFaces(String css) {
    return FONT_FACE.matcher(COMMENT.matcher(css).replaceAll("")).replaceAll("");
  }

  /** True when the value names static Roboto, and not "Roboto Variable" before it. */
  private static boolean namesStaticRobotoFirst(String value) {
    return "roboto".equals(firstRobotoFamily(value));
  }

  private static boolean namesVariableFirst(String value) {
    return "roboto variable".equals(firstRobotoFamily(value));
  }

  private static String firstRobotoFamily(String value) {
    String families = IMPORTANT.matcher(value.trim()).replaceAll("");
    for (String family : families.split(",")) {
      String name = family.trim().replaceAll("^['\"]|['\"]$", "").toLowerCase(Locale.ROOT);
      if (name.equals("roboto variable") || name.equals("roboto")) {
        return name;
      }
    }
    return null;
  }

  private record Rule(List<String> selectors, List<String> fontFamilies) {}

  private static List<Rule> rules(String css) {
    List<Rule> rules = new ArrayList<>();
    Matcher rule = RULE.matcher(withoutCommentsAndFontFaces(css));
    while (rule.find()) {
      List<String> selectors = new ArrayList<>();
      for (String selector : rule.group(1).split(",")) {
        selectors.add(selector.trim().replaceAll("\\s+", " "));
      }
      List<String> families = new ArrayList<>();
      Matcher declaration = FONT_FAMILY.matcher(rule.group(2));
      while (declaration.find()) {
        families.add(declaration.group(1));
      }
      rules.add(new Rule(selectors, families));
    }
    return rules;
  }
}
