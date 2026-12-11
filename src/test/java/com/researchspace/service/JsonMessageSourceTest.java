package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.context.NoSuchMessageException;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

class JsonMessageSourceTest {

  private static final Locale EN_US = Locale.forLanguageTag("en-US");
  private static final JsonMessageSource SOURCE = new JsonMessageSource();
  private static final Object[] NAME = {"Name"};
  private static final Object[] ID = {"Id"};

  @Test
  void fallsBackToDefaultLocaleForUnknownLocale() {
    assertEquals("ResearchSpace", SOURCE.getMessage("webapp.name", null, Locale.FRENCH));
  }

  @Test
  void resolvesFrontendJsonKeysWithNamespace() {
    assertMessage("Add", "common:actions.add");
    assertThrows(NoSuchMessageException.class, () -> SOURCE.getMessage("actions.add", null, EN_US));
  }

  @Test
  void appliesPositionalMessageFormatArguments() {
    assertMessage("Name is a required field.", "test.required", "Name");
  }

  @Test
  void appliesIcuPluralFormatting() {
    assertMessage("1 item", "test.itemCount", 1);
    assertMessage("3 items", "test.itemCount", 3);
  }

  @Test
  void appliesIcuFormattingToBackendMessages() {
    assertMessage(
        "There are insufficient license seats available to create or re-enable a user. Please"
            + " contact your RSpace administrator. Contact support.",
        "license.insufficientSeats.details",
        0,
        1,
        "Contact support.");
    assertMessage(
        "Location (2,2) is outside container grid dimensions (columns: 1, rows: 1).",
        "errors.inventory.location.outsideGridDimensions",
        2,
        2,
        1,
        1);
    assertMessage(
        "'value' cannot be parsed",
        "errors.inventory.field.validation",
        "'value' cannot be parsed");
    assertMessage(
        "Incorrect id format - should be '\\d+-\\d+' but was 'bad-id'",
        "errors.composedId.invalidFormat",
        "bad-id");
    assertMessage(
        "By accepting, you will be removed from the group 'Example Group':",
        "groups.view.removeMe.confirmText",
        "Example Group");
  }

  @Test
  void passesBigDecimalArgumentsThroughWithoutLocaleFormatting() {
    assertEquals(
        "1000.5",
        SOURCE.getMessage(
            "errors.inventory.field.validation",
            new Object[] {new BigDecimal("1000.5")},
            Locale.GERMAN));
  }

  @Test
  void appliesIcuSelectFormatting() {
    assertMessage("Administrator", "test.role", "admin");
    assertMessage("Regular user", "test.role", "pi");
  }

  @Test
  void throwsForUnknownCodeByDefault() {
    assertThrows(
        NoSuchMessageException.class,
        () -> SOURCE.getMessage("no.such.key.exists.anywhere", null, EN_US));
  }

  @Test
  void zeroArgumentMessagesShipTheirApostrophesUnescaped() {
    // getMessageInternal returns the raw pattern when args are empty, so an ICU-escaped '' in a
    // message no call site ever formats reaches the user as two apostrophes.
    assertMessage(
        "'id' property not provided for a field with 'deleteFieldRequest' flag.",
        "errors.inventory.field.deleteRequestIdMissing");
  }

  private static void assertMessage(String expected, String key, Object... arguments) {
    assertEquals(expected, SOURCE.getMessage(key, arguments, EN_US));
  }

  @Test
  void wholeNumbersInBarePlaceholdersKeepTheirDigits() {
    // ICU would otherwise group these, turning a record id into "73,662".
    assertEquals("Id: 73662", SOURCE.getMessage("test.recordId", new Object[] {73662L}, null));
  }

  @Test
  void numbersTypedByTheMessageStillFormat() {
    assertEquals("2 items", SOURCE.getMessage("test.itemCount", new Object[] {2}, null));
  }

  @Test
  void twoInstancesShareOneCatalogLoad() {
    JsonMessageSource.CatalogHolder holder = new JsonMessageSource.CatalogHolder(realResolver());
    JsonMessageSource first = new JsonMessageSource(holder);
    JsonMessageSource second = new JsonMessageSource(holder);

    assertEquals("Name is a required field.", first.getMessage("test.required", NAME, EN_US));
    assertEquals("Id is a required field.", second.getMessage("test.required", ID, EN_US));
    assertEquals(1, holder.completedLoads());
  }

  @Test
  void incompleteScanIsNotPublished() {
    FlakyUrlResource flaky = new FlakyUrlResource();
    ResourcePatternResolver real = realResolver();
    ResourcePatternResolver resolver =
        new ResourcePatternResolver() {
          @Override
          public Resource[] getResources(String locationPattern) throws IOException {
            List<Resource> resources = new ArrayList<>(List.of(real.getResources(locationPattern)));
            resources.add(flaky);
            return resources.toArray(new Resource[0]);
          }

          @Override
          public Resource getResource(String location) {
            return real.getResource(location);
          }

          @Override
          public ClassLoader getClassLoader() {
            return real.getClassLoader();
          }
        };
    JsonMessageSource.CatalogHolder holder = new JsonMessageSource.CatalogHolder(resolver);

    JsonMessageSource partial = new JsonMessageSource(holder);
    assertEquals("Name is a required field.", partial.getMessage("test.required", NAME, EN_US));
    assertThrows(
        NoSuchMessageException.class, () -> partial.getMessage("probe.message", NAME, EN_US));
    assertEquals(0, holder.completedLoads());

    JsonMessageSource complete = new JsonMessageSource(holder);
    assertEquals(1, holder.completedLoads());
    assertEquals("Probe Name", complete.getMessage("probe.message", NAME, EN_US));
  }

  @Test
  void repeatedGetMessageCompilesOnce() {
    long before = JsonMessageSource.formatCompilations();
    assertEquals("Name is a required field.", SOURCE.getMessage("test.required", NAME, EN_US));
    long afterFirst = JsonMessageSource.formatCompilations();
    assertEquals("Id is a required field.", SOURCE.getMessage("test.required", ID, EN_US));

    assertTrue(afterFirst - before <= 1);
    assertEquals(afterFirst, JsonMessageSource.formatCompilations());
  }

  @Test
  void unsupportedLocaleFormatsWithRequestedLocaleAndIsNotRetained() {
    JsonMessageSource.CatalogHolder holder = new JsonMessageSource.CatalogHolder(realResolver());
    JsonMessageSource source = new JsonMessageSource(holder);
    Map<Locale, Integer> countsBefore = holder.formatEntryCounts();
    Object[] args = {1234};

    long before = JsonMessageSource.formatCompilations();
    assertEquals("1.234 items", source.getMessage("test.itemCount", args, Locale.GERMANY));
    assertEquals("1.234 items", source.getMessage("test.itemCount", args, Locale.GERMANY));
    assertEquals(2, JsonMessageSource.formatCompilations() - before);

    source.getMessage("test.itemCount", args, Locale.FRANCE);
    source.getMessage("test.itemCount", args, Locale.JAPAN);
    source.getMessage("no.such.key.exists.anywhere", args, "Fallback {0}", Locale.GERMANY);

    assertEquals(Set.of(EN_US), holder.formatEntryCounts().keySet());
    assertEquals(countsBefore, holder.formatEntryCounts());
  }

  @Test
  void unknownCodeIsNotCached() {
    JsonMessageSource.CatalogHolder holder = new JsonMessageSource.CatalogHolder(realResolver());
    JsonMessageSource source = new JsonMessageSource(holder);
    Map<Locale, Integer> countsBefore = holder.formatEntryCounts();
    long before = JsonMessageSource.formatCompilations();

    assertEquals(
        "Fallback 7",
        source.getMessage("no.such.key.exists.anywhere", new Object[] {7}, "Fallback {0}", EN_US));
    assertThrows(
        NoSuchMessageException.class,
        () -> source.getMessage("no.such.key.exists.anywhere", NAME, EN_US));

    assertEquals(before, JsonMessageSource.formatCompilations());
    assertEquals(countsBefore, holder.formatEntryCounts());
  }

  @Test
  void alwaysUseMessageFormatWithoutArgsStillFormats() {
    String code = "api.errors.authentication.apiKeyMissing";
    JsonMessageSource source = new JsonMessageSource();
    assertEquals(
        "API key is missing - please include your apiKey as a header in format"
            + " ''apiKey:myAPikey''.",
        source.getMessage(code, null, EN_US));

    source.setAlwaysUseMessageFormat(true);
    assertEquals(
        "API key is missing - please include your apiKey as a header in format"
            + " 'apiKey:myAPikey'.",
        source.getMessage(code, null, EN_US));
  }

  @Test
  void concurrentFormattingGivesIdenticalStrings() throws Exception {
    int threads = 16;
    int calls = 2_000;
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Boolean>> results = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        int count = 1_000 * t + 1;
        String name = "Field" + t;
        String expectedCount = SOURCE.getMessage("test.itemCount", new Object[] {count}, EN_US);
        String expectedName = SOURCE.getMessage("test.required", new Object[] {name}, EN_US);
        results.add(
            executor.submit(
                () -> {
                  start.await();
                  for (int i = 0; i < calls; i++) {
                    String actualCount =
                        SOURCE.getMessage("test.itemCount", new Object[] {count}, EN_US);
                    String actualName =
                        SOURCE.getMessage("test.required", new Object[] {name}, EN_US);
                    if (!expectedCount.equals(actualCount) || !expectedName.equals(actualName)) {
                      return false;
                    }
                  }
                  return true;
                }));
      }
      start.countDown();
      for (Future<Boolean> result : results) {
        assertTrue(result.get(60, TimeUnit.SECONDS));
      }
    } finally {
      executor.shutdownNow();
    }
  }

  private static ResourcePatternResolver realResolver() {
    return new PathMatchingResourcePatternResolver(JsonMessageSourceTest.class.getClassLoader());
  }

  /** A phrase file whose URL cannot be resolved on the first scan. */
  private static final class FlakyUrlResource extends ByteArrayResource {
    private final AtomicInteger urlCalls = new AtomicInteger();

    FlakyUrlResource() {
      super("{\"probe\": {\"message\": \"Probe {0}\"}}".getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public URL getURL() throws IOException {
      if (urlCalls.getAndIncrement() == 0) {
        throw new IOException("Simulated unreadable URL");
      }
      return URI.create("file:/probe/i18n/locales/en-US/server.probe.json").toURL();
    }

    @Override
    public String getFilename() {
      return "server.probe.json";
    }
  }
}
