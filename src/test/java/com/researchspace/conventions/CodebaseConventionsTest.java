package com.researchspace.conventions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Source-level checks for repository conventions that a compiler or formatter cannot enforce. Each
 * test replaces a rule that used to be prose in AGENTS.md. Pure file scan: no Spring context.
 */
class CodebaseConventionsTest {

  private static final Path MAIN_JAVA = Path.of("src/main/java");
  private static final Path TEST_JAVA = Path.of("src/test/java");
  private static final Path CHANGELOGS = Path.of("src/main/resources/sqlUpdates");

  private static final Pattern TEST_ANNOTATION =
      Pattern.compile(
          "^\\s*@(Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\\b",
          Pattern.MULTILINE);
  private static final Pattern ABSTRACT_TOP_LEVEL_CLASS =
      Pattern.compile("^(public\\s+)?abstract\\s+class\\s", Pattern.MULTILINE);
  // Matches the includes of the default surefire execution and the *IT integration executions.
  private static final Pattern DISCOVERED_TEST_CLASS_NAME =
      Pattern.compile("^Test.*|.*(Test|Tests|TestCase|IT)$");

  // Split so this file does not match its own checks.
  private static final String HAMCREST_ASSERT_IMPORT = "org.hamcrest." + "MatcherAssert";
  private static final String ASSERTJ_THROWN_BY = "assertThat" + "ThrownBy(";
  private static final String MOCKITO_LENIENT = "lenient" + "()";
  private static final String MOCKITO_LENIENT_STRICTNESS = "Strictness." + "LENIENT";
  private static final Pattern LOMBOK_EXPERIMENTAL_ON_X =
      Pattern.compile("\\b(onMethod|onParam|onConstructor)_\\s*=");

  private static final Pattern CHANGESET_TAG = Pattern.compile("<changeSet\\b([^>]*)>");
  private static final Pattern ID_ATTRIBUTE = Pattern.compile("\\bid\\s*=\\s*\"([^\"]*)\"");
  private static final Pattern CONTEXT_ATTRIBUTE =
      Pattern.compile("\\bcontext\\s*=\\s*\"([^\"]*)\"");
  private static final Set<String> KNOWN_CHANGESET_CONTEXTS = Set.of("run", "dev-test", "cloud");
  // Released before this check existed. Never add to this list.
  private static final Set<String> CHANGESETS_RELEASED_WITHOUT_CONTEXT =
      Set.of(
          "changeLog-rsdev-1022.xml#rsdev-1022",
          "changeLog-rsdev-262.xml#2023-12-02",
          "changeLog-rsdev-365.xml#2025-05-21",
          "changeLog-rsdev-435.xml#16-01-2025a",
          "changeLog-rsdev-435.xml#16-01-2025b",
          "changeLog-rsdev-639b.xml#08-08-2025",
          "changeLog-rsdev-639b.xml#08-08-2025b",
          "changeLog-rsdev-874.xml#2026-01-15",
          "recurring-changeLog.xml#1-35-16-4-7b");

  @Test
  void controllersDoNotImportDaos() {
    Set<String> violations = new TreeSet<>();
    for (Path file : javaFiles(MAIN_JAVA)) {
      String source = read(file);
      boolean isController =
          file.toString().replace('\\', '/').matches(".*/controllers?/.*")
              || source.contains("@Controller")
              || source.contains("@RestController");
      if (isController && source.contains("\nimport com.researchspace.dao.")) {
        violations.add(file.toString());
      }
    }
    assertEquals(
        Set.of(),
        violations,
        "Controllers call services (*Manager), never DAOs. Move the DAO call into a service.");
  }

  @Test
  void testClassesHaveNamesSurefireDiscovers() {
    Set<String> violations = new TreeSet<>();
    for (Path file : javaFiles(TEST_JAVA)) {
      String source = read(file);
      String className = file.getFileName().toString().replace(".java", "");
      if (TEST_ANNOTATION.matcher(source).find()
          && !ABSTRACT_TOP_LEVEL_CLASS.matcher(source).find()
          && !DISCOVERED_TEST_CLASS_NAME.matcher(className).matches()) {
        violations.add(file.toString());
      }
    }
    assertEquals(
        Set.of(),
        violations,
        "Surefire silently skips these: rename to Test*, *Test, *Tests, *TestCase or *IT.");
  }

  @Test
  void testsUseJUnitAndAssertJRatherThanHamcrestOrLenientMockito() {
    Set<String> violations = new TreeSet<>();
    for (Path file : javaFiles(TEST_JAVA)) {
      String source = read(file);
      if (source.contains(HAMCREST_ASSERT_IMPORT)) {
        violations.add(file + ": Hamcrest assertThat; use JUnit or AssertJ assertions");
      }
      if (source.contains(ASSERTJ_THROWN_BY)) {
        violations.add(file + ": assertThatThrownBy; use JUnit assertThrows");
      }
      if (source.contains(MOCKITO_LENIENT) || source.contains(MOCKITO_LENIENT_STRICTNESS)) {
        violations.add(file + ": lenient Mockito stubs; remove or move the unused stub");
      }
    }
    assertEquals(Set.of(), violations);
  }

  @Test
  void codeDoesNotUseExperimentalLombokOnX() {
    Set<String> violations = new TreeSet<>();
    for (Path root : List.of(MAIN_JAVA, TEST_JAVA)) {
      for (Path file : javaFiles(root)) {
        if (LOMBOK_EXPERIMENTAL_ON_X.matcher(read(file)).find()) {
          violations.add(file.toString());
        }
      }
    }
    assertEquals(
        Set.of(),
        violations,
        "Lombok's onMethod_/onParam_/onConstructor_ are experimental; write the annotated member by"
            + " hand.");
  }

  @Test
  void liquibaseChangeSetsDeclareAKnownContext() {
    Set<String> violations = new TreeSet<>();
    try (Stream<Path> files = Files.list(CHANGELOGS)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".xml")).toList()) {
        Matcher changeSet = CHANGESET_TAG.matcher(read(file));
        while (changeSet.find()) {
          String attributes = changeSet.group(1);
          Matcher id = ID_ATTRIBUTE.matcher(attributes);
          String key = file.getFileName() + "#" + (id.find() ? id.group(1) : "?");
          Matcher context = CONTEXT_ATTRIBUTE.matcher(attributes);
          if (context.find()) {
            if (!KNOWN_CHANGESET_CONTEXTS.contains(context.group(1).trim())) {
              violations.add(key + " has context \"" + context.group(1) + "\"");
            }
          } else if (!CHANGESETS_RELEASED_WITHOUT_CONTEXT.contains(key)) {
            violations.add(key + " has no context");
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    assertEquals(
        Set.of(),
        violations,
        "Give each changeSet context=\"run\"; use \"dev-test\" or \"cloud\" only for"
            + " environment-specific data.");
  }

  private static List<Path> javaFiles(Path root) {
    assertTrue(Files.isDirectory(root), root + " not found; run from the repository root");
    try (Stream<Path> files = Files.walk(root)) {
      return files.filter(f -> f.toString().endsWith(".java")).toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
