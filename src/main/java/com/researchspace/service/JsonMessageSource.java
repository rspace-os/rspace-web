package com.researchspace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ibm.icu.text.MessageFormat;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.AbstractMessageSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.util.ObjectUtils;

/**
 * Message source backed by the i18next JSON files shared with the frontend.
 *
 * <p>Server keys are flattened with dots. Frontend keys retain their i18next namespace, such as
 * {@code common:actions.add}. ICU {@link MessageFormat} supports plural and select patterns that
 * Java's {@link java.text.MessageFormat} cannot parse.
 *
 * <p>All instances created with the public constructor share one catalog per class loader: the JSON
 * files are scanned once, by the first instance, and a Spring context refresh in the same class
 * loader reuses that snapshot, so catalog edits still need a restart. A scan that fails part way
 * (the scan itself, reading a file, or resolving a file's URL) is never shared: the instance that
 * ran it keeps the partial result and the next instance scans again.
 *
 * <p>Parsed formats are cached per catalog locale and message code, so each message is parsed once
 * per locale. A requested locale with no catalog of its own is formatted with a format parsed for
 * that call and not retained.
 */
public class JsonMessageSource extends AbstractMessageSource {

  private static final Logger log = LoggerFactory.getLogger(JsonMessageSource.class);

  private static final String RESOURCE_PATTERN = "classpath*:i18n/locales/**/*.json";

  private static final Locale DEFAULT_LOCALE = Locale.forLanguageTag("en-US");

  private static final Pattern BARE_PLACEHOLDER = Pattern.compile("\\{\\s*(\\d+)\\s*\\}");

  private static final CatalogHolder SHARED =
      new CatalogHolder(
          new PathMatchingResourcePatternResolver(JsonMessageSource.class.getClassLoader()));

  private static final AtomicLong FORMAT_COMPILATIONS = new AtomicLong();

  private final Catalog catalog;

  public JsonMessageSource() {
    this(SHARED);
  }

  JsonMessageSource(CatalogHolder holder) {
    this.catalog = holder.get();
  }

  /** Number of message patterns parsed into a format so far, across all instances. */
  static long formatCompilations() {
    return FORMAT_COMPILATIONS.get();
  }

  @Override
  protected java.text.MessageFormat resolveCode(String code, Locale locale) {
    return null;
  }

  @Override
  protected String getMessageInternal(String code, Object[] args, Locale locale) {
    if (code == null) {
      return null;
    }
    Locale localeToUse = locale != null ? locale : Locale.getDefault();

    String pattern = lookup(code, localeToUse);
    if (pattern != null) {
      if (!isAlwaysUseMessageFormat() && ObjectUtils.isEmpty(args)) {
        // Preserve literal single quotes when no formatting is needed.
        return pattern;
      }
      Object[] resolvedArgs = resolveArguments(args, localeToUse);
      ConcurrentMap<String, CompiledMessage> perLocale = catalog.formats().get(localeToUse);
      if (perLocale == null) {
        CompiledMessage compiled = compile(pattern, localeToUse);
        return compiled.format().format(plainIntegersAsText(compiled, resolvedArgs));
      }
      CompiledMessage compiled =
          perLocale.computeIfAbsent(code, c -> compile(pattern, localeToUse));
      Object[] formatArgs = plainIntegersAsText(compiled, resolvedArgs);
      // ICU MessageFormat is not thread-safe.
      synchronized (compiled.format()) {
        return compiled.format().format(formatArgs);
      }
    }
    return getMessageFromParent(code, args, localeToUse);
  }

  private static CompiledMessage compile(String pattern, Locale locale) {
    FORMAT_COMPILATIONS.incrementAndGet();
    Set<Integer> bareIndexes = new HashSet<>();
    Matcher matcher = BARE_PLACEHOLDER.matcher(pattern);
    while (matcher.find()) {
      String digits = matcher.group(1);
      // "{01}" is not a bare placeholder for argument 1; ten or more digits is no argument index.
      if (digits.length() < 10 && digits.equals(String.valueOf(Integer.parseInt(digits)))) {
        bareIndexes.add(Integer.parseInt(digits));
      }
    }
    return new CompiledMessage(new MessageFormat(pattern, locale), Set.copyOf(bareIndexes));
  }

  /**
   * ICU formats a number with locale grouping and locale decimal separators, so a bare {@code {0}}
   * turns a record id like 73662 into "73,662" and a bound like 0.5 into "0,5" in a comma-decimal
   * locale. Pass plain numbers through as text, leaving those the message types itself ({@code {0,
   * plural, ...}}, {@code {0, number}}) as numbers so they are formatted deliberately.
   */
  private static Object[] plainIntegersAsText(CompiledMessage compiled, Object[] args) {
    if (ObjectUtils.isEmpty(args)) {
      return args;
    }
    Object[] copy = args.clone();
    for (int i = 0; i < copy.length; i++) {
      boolean plainNumber =
          copy[i] instanceof Integer
              || copy[i] instanceof Long
              || copy[i] instanceof Short
              || copy[i] instanceof java.math.BigInteger
              || copy[i] instanceof java.math.BigDecimal;
      if (plainNumber && compiled.bareIndexes().contains(i)) {
        copy[i] = copy[i].toString();
      }
    }
    return copy;
  }

  private String lookup(String code, Locale locale) {
    String exact = byLocale(locale).get(code);
    if (exact != null) {
      return exact;
    }
    String language = byLocale(Locale.forLanguageTag(locale.getLanguage())).get(code);
    if (language != null) {
      return language;
    }
    return byLocale(DEFAULT_LOCALE).get(code);
  }

  private Map<String, String> byLocale(Locale locale) {
    return catalog.messages().getOrDefault(locale.toLanguageTag(), Map.of());
  }

  /** A parsed message format and the argument indexes it uses as bare {@code {n}} placeholders. */
  record CompiledMessage(MessageFormat format, Set<Integer> bareIndexes) {}

  /**
   * Messages keyed by locale tag then code, and the parsed formats of each catalog locale keyed by
   * code. The key set of {@code formats} is fixed at load, so only catalog locales are cached.
   */
  record Catalog(
      Map<String, Map<String, String>> messages,
      Map<Locale, ConcurrentMap<String, CompiledMessage>> formats) {

    static Catalog of(Map<String, Map<String, String>> loaded) {
      Map<String, Map<String, String>> messages = new HashMap<>();
      Map<Locale, ConcurrentMap<String, CompiledMessage>> formats = new HashMap<>();
      loaded.forEach(
          (tag, byCode) -> {
            messages.put(tag, Map.copyOf(byCode));
            formats.putIfAbsent(Locale.forLanguageTag(tag), new ConcurrentHashMap<>());
          });
      return new Catalog(Map.copyOf(messages), Map.copyOf(formats));
    }
  }

  /** Loads the catalog once and keeps it if the load was complete. */
  static final class CatalogHolder {

    private final ResourcePatternResolver resolver;
    private Catalog catalog;
    private int completedLoads;

    CatalogHolder(ResourcePatternResolver resolver) {
      this.resolver = resolver;
    }

    synchronized Catalog get() {
      if (catalog != null) {
        return catalog;
      }
      Map<String, Map<String, String>> loaded = new HashMap<>();
      boolean complete = load(resolver, loaded);
      Catalog result = Catalog.of(loaded);
      if (complete) {
        catalog = result;
        completedLoads++;
      }
      return result;
    }

    synchronized int completedLoads() {
      return completedLoads;
    }

    /** Number of cached formats per catalog locale of the stored catalog. */
    synchronized Map<Locale, Integer> formatEntryCounts() {
      Map<Locale, Integer> counts = new LinkedHashMap<>();
      if (catalog != null) {
        catalog.formats().forEach((locale, byCode) -> counts.put(locale, byCode.size()));
      }
      return counts;
    }
  }

  /** Fills {@code result} from the JSON files and returns whether every file was read. */
  private static boolean load(
      ResourcePatternResolver resolver, Map<String, Map<String, String>> result) {
    ObjectMapper objectMapper = new ObjectMapper();
    boolean complete = true;
    try {
      Resource[] resources = resolver.getResources(RESOURCE_PATTERN);
      for (Resource resource : resources) {
        try {
          String locale = localeOf(resource);
          if (locale == null) {
            continue;
          }
          try (InputStream in = resource.getInputStream()) {
            JsonNode root = objectMapper.readTree(in);
            Map<String, String> target = result.computeIfAbsent(locale, k -> new HashMap<>());
            flatten(prefixFor(resource), root, target);
          }
        } catch (IOException e) {
          log.error("Could not read phrase file {}", resource.getDescription(), e);
          complete = false;
        }
      }
    } catch (IOException e) {
      log.error("Could not scan phrase files matching {}", RESOURCE_PATTERN, e);
      complete = false;
    }
    log.info(
        "Loaded JSON phrases for locales {} ({} keys total)",
        result.keySet(),
        result.values().stream().mapToInt(Map::size).sum());
    return complete;
  }

  /** The locale tag of a phrase file, or null for a path too short to have one. */
  private static String localeOf(Resource resource) throws IOException {
    String path = resource.getURL().getPath();
    String[] segments = path.split("/");
    if (segments.length < 2) {
      return null;
    }
    return segments[segments.length - 2];
  }

  private static String prefixFor(Resource resource) {
    String filename = resource.getFilename();
    if (filename == null || filename.startsWith("server.")) {
      return "";
    }
    int extension = filename.lastIndexOf('.');
    return (extension == -1 ? filename : filename.substring(0, extension)) + ":";
  }

  private static void flatten(String prefix, JsonNode node, Map<String, String> target) {
    if (node.isObject()) {
      Iterator<Entry<String, JsonNode>> fields = node.fields();
      while (fields.hasNext()) {
        Entry<String, JsonNode> field = fields.next();
        String separator = prefix.endsWith(":") ? "" : ".";
        String key = prefix.isEmpty() ? field.getKey() : prefix + separator + field.getKey();
        flatten(key, field.getValue(), target);
      }
    } else if (node.isValueNode() && !prefix.isEmpty()) {
      target.put(prefix, node.asText());
    }
  }
}
