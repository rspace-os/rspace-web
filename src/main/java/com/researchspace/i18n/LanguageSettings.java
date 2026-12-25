package com.researchspace.i18n;

import static com.researchspace.i18n.ShippedLanguages.FALLBACK_TAG;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;

/**
 * The effective UI language settings, normalised against the shipped catalogs.
 *
 * @param enabled the languages people may use, as canonical tags, held in {@link
 *     ShippedLanguages#LIST_ORDER} whatever order they are given in, so neither the stored order
 *     nor how the settings were last written changes which language a request resolves to; always
 *     includes en-US
 * @param defaultLanguage the institution's default language; always one of {@code enabled}
 * @param userChoice whether people may choose their own language
 * @param browserDetection whether Automatic follows the browser's language; never on without {@code
 *     userChoice}
 */
@Slf4j
public record LanguageSettings(
    List<String> enabled,
    @JsonProperty("default") String defaultLanguage,
    boolean userChoice,
    boolean browserDetection) {

  /**
   * The settings a new installation starts with, also used when the stored value is unusable:
   * English only, people may choose, no browser detection.
   */
  public static final LanguageSettings SEED =
      new LanguageSettings(List.of(FALLBACK_TAG), FALLBACK_TAG, true, false);

  private static final ObjectMapper MAPPER = new ObjectMapper();

  public LanguageSettings {
    enabled = List.copyOf(enabled).stream().sorted(ShippedLanguages.LIST_ORDER).toList();
  }

  /**
   * Reads stored settings, keeping what is valid: unknown or unshipped tags are dropped, en-US is
   * always enabled, a default that is not enabled falls back to en-US, browser detection without
   * user choice reads as off, and a missing or malformed value gives {@link #SEED}. Each correction
   * is logged at WARN.
   */
  public static LanguageSettings from(String json, ShippedLanguages shipped) {
    if (json == null || json.isBlank()) {
      log.warn("ui.languages is empty; using the default language settings");
      return SEED;
    }
    JsonNode root;
    try {
      root = MAPPER.readTree(json);
    } catch (JsonProcessingException e) {
      log.warn("ui.languages is not valid JSON; using the default language settings", e);
      return SEED;
    }
    if (root == null || !root.isObject()) {
      log.warn("ui.languages is not a JSON object; using the default language settings");
      return SEED;
    }

    Set<String> enabled = new LinkedHashSet<>();
    JsonNode enabledNode = root.path("enabled");
    if (enabledNode.isArray()) {
      for (JsonNode tagNode : enabledNode) {
        Optional<ShippedLanguage> language =
            tagNode.isTextual() ? shipped.find(tagNode.asText()) : Optional.empty();
        if (language.isPresent()) {
          enabled.add(language.get().tag());
        } else {
          log.warn(
              "ui.languages enables [{}], which is not a shipped language; ignoring it", tagNode);
        }
      }
    } else {
      log.warn("ui.languages has no 'enabled' list; enabling only {}", FALLBACK_TAG);
    }
    if (!enabled.contains(FALLBACK_TAG)) {
      log.warn("ui.languages does not enable {}; enabling it", FALLBACK_TAG);
      List<String> withFallback = new ArrayList<>();
      withFallback.add(FALLBACK_TAG);
      withFallback.addAll(enabled);
      enabled = new LinkedHashSet<>(withFallback);
    }

    JsonNode defaultNode = root.path("default");
    String defaultLanguage =
        defaultNode.isTextual()
            ? ShippedLanguages.canonicalTag(defaultNode.asText()).orElse(null)
            : null;
    if (defaultLanguage == null || !enabled.contains(defaultLanguage)) {
      log.warn(
          "ui.languages default [{}] is not an enabled language; using {}",
          defaultNode,
          FALLBACK_TAG);
      defaultLanguage = FALLBACK_TAG;
    }

    boolean userChoice = readBoolean(root, "userChoice", SEED.userChoice());
    boolean browserDetection = readBoolean(root, "browserDetection", SEED.browserDetection());
    if (browserDetection && !userChoice) {
      log.warn("ui.languages turns on browser detection without user choice; reading it as off");
      browserDetection = false;
    }
    return new LanguageSettings(
        List.copyOf(enabled), defaultLanguage, userChoice, browserDetection);
  }

  /** The stored form of these settings, as {@link #from(String, ShippedLanguages)} reads it. */
  public String toJson() {
    try {
      return MAPPER.writeValueAsString(this);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not write the UI language settings", e);
    }
  }

  public boolean isEnabled(String canonicalTag) {
    return enabled.contains(canonicalTag);
  }

  private static boolean readBoolean(JsonNode root, String field, boolean fallback) {
    JsonNode node = root.path(field);
    if (node.isBoolean()) {
      return node.booleanValue();
    }
    log.warn("ui.languages '{}' is not true or false; using {}", field, fallback);
    return fallback;
  }
}
