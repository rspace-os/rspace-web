package com.researchspace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ibm.icu.text.MessageFormat;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.WeakHashMap;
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
 */
public class JsonMessageSource extends AbstractMessageSource {

  private static final Logger log = LoggerFactory.getLogger(JsonMessageSource.class);

  private static final String RESOURCE_PATTERN = "classpath*:i18n/locales/**/*.json";

  private static final Locale DEFAULT_LOCALE = Locale.forLanguageTag("en-US");

  // Phrases parsed once per class loader: the files are classpath resources, so every instance
  // built with the same loader would read the same keys. Spring contexts, the validator and many
  // unit tests each create their own instance.
  private static final Map<ClassLoader, Map<String, Map<String, String>>> PHRASES_BY_LOADER =
      Collections.synchronizedMap(new WeakHashMap<>());

  private final Map<String, Map<String, String>> messagesByLocale =
      phrasesFor(new PathMatchingResourcePatternResolver());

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
      Object[] resolved = plainIntegersAsText(pattern, resolveArguments(args, localeToUse));
      return new MessageFormat(pattern, localeToUse).format(resolved);
    }
    return getMessageFromParent(code, args, localeToUse);
  }

  /**
   * ICU formats a number with locale grouping and locale decimal separators, so a bare {@code {0}}
   * turns a record id like 73662 into "73,662" and a bound like 0.5 into "0,5" in a comma-decimal
   * locale. Pass plain numbers through as text, leaving those the message types itself ({@code {0,
   * plural, ...}}, {@code {0, number}}) as numbers so they are formatted deliberately.
   */
  private Object[] plainIntegersAsText(String pattern, Object[] args) {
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
      if (plainNumber && Pattern.compile("\\{\\s*" + i + "\\s*\\}").matcher(pattern).find()) {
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
    return messagesByLocale.getOrDefault(locale.toLanguageTag(), Map.of());
  }

  // Only a complete read is cached, so a later instance retries after a failed one.
  static Map<String, Map<String, String>> phrasesFor(ResourcePatternResolver resolver) {
    ClassLoader loader = resolver.getClassLoader();
    Map<String, Map<String, String>> cached = PHRASES_BY_LOADER.get(loader);
    if (cached != null) {
      return cached;
    }
    Phrases loaded = load(resolver);
    if (!loaded.complete()) {
      return loaded.byLocale();
    }
    Map<String, Map<String, String>> existing =
        PHRASES_BY_LOADER.putIfAbsent(loader, loaded.byLocale());
    return existing != null ? existing : loaded.byLocale();
  }

  private record Phrases(Map<String, Map<String, String>> byLocale, boolean complete) {}

  private static Phrases load(ResourcePatternResolver resolver) {
    ObjectMapper objectMapper = new ObjectMapper();
    Map<String, Map<String, String>> result = new HashMap<>();
    boolean complete = true;
    try {
      Resource[] resources = resolver.getResources(RESOURCE_PATTERN);
      for (Resource resource : resources) {
        String locale = localeOf(resource);
        if (locale == null) {
          continue;
        }
        try (InputStream in = resource.getInputStream()) {
          JsonNode root = objectMapper.readTree(in);
          Map<String, String> target = result.computeIfAbsent(locale, k -> new HashMap<>());
          flatten(prefixFor(resource), root, target);
        } catch (IOException e) {
          complete = false;
          log.error("Could not read phrase file {}", resource.getDescription(), e);
        }
      }
    } catch (IOException e) {
      complete = false;
      log.error("Could not scan phrase files matching {}", RESOURCE_PATTERN, e);
    }
    log.info(
        "Loaded JSON phrases for locales {} ({} keys total)",
        result.keySet(),
        result.values().stream().mapToInt(Map::size).sum());
    result.replaceAll((locale, phrases) -> Collections.unmodifiableMap(phrases));
    return new Phrases(Collections.unmodifiableMap(result), complete);
  }

  private static String localeOf(Resource resource) {
    try {
      String path = resource.getURL().getPath();
      String[] segments = path.split("/");
      if (segments.length < 2) {
        return null;
      }
      return segments[segments.length - 2];
    } catch (IOException e) {
      log.warn("Could not determine locale for resource {}", resource.getDescription(), e);
      return null;
    }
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
