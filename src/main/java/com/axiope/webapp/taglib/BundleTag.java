package com.axiope.webapp.taglib;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.webapp.filter.LocaleFilter;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.jsp.JspException;
import jakarta.servlet.jsp.JspWriter;
import jakarta.servlet.jsp.tagext.TagSupport;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.Setter;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Setter
public class BundleTag extends TagSupport {

  private static final Logger log = LoggerFactory.getLogger(BundleTag.class);
  private static final long serialVersionUID = 821688607387514092L;
  static final String VITE_MANIFEST_PATH = "/ui/dist/.vite/manifest.json";
  static final String VITE_ENTRYPOINTS_PATH = "/ui/bundleEntries.json";
  static final String DIST_PUBLIC_PATH = "/ui/dist/";
  static final String VITE_CLIENT_PATH = "@vite/client";
  static final String REACT_REFRESH_PATH = "@react-refresh";
  static final String MANIFEST_CACHE_ATTR = BundleTag.class.getName() + ".MANIFEST_CACHE";
  static final String ENTRYPOINTS_CACHE_ATTR = BundleTag.class.getName() + ".ENTRYPOINTS_CACHE";
  static final String REQUEST_MANIFEST_CACHE_ATTR =
      BundleTag.class.getName() + ".REQUEST_MANIFEST_CACHE";
  static final String RENDERED_ASSETS_ATTR = BundleTag.class.getName() + ".RENDERED_ASSETS";
  static final String REACT_PREAMBLE_DEDUPE_KEY = "script:module:inline:react-refresh-preamble";
  static final String TRANSLATION_SOURCE_PREFIX = "src/modules/common/i18n/locales/";
  static final String FALLBACK_LOCALE = "en-US";
  static final String DEFAULT_NAMESPACE = "common";

  private static final ObjectMapper objectMapper = new ObjectMapper();

  private String bundle;

  /**
   * Comma-separated i18next namespaces that the bundle suspends on before its first render. Their
   * catalog chunks are preloaded for the request's locale and the {@value #FALLBACK_LOCALE}
   * fallback, together with {@value #DEFAULT_NAMESPACE}.
   */
  private String namespaces;

  @Override
  public int doStartTag() throws JspException {
    if (StringUtils.isBlank(bundle)) {
      throw new IllegalStateException("bundle attribute must be provided");
    }

    renderBundle();

    return TagSupport.SKIP_BODY;
  }

  void renderBundle() throws JspException {
    if (isHmrEnabled()) {
      renderHmrBundle();
      return;
    }

    ChunkManifest manifest = getManifestCache();
    ChunkManifest.BundleAssets assets = manifest.getBundleAssets(bundle);
    if (assets == null) {
      manifest = refreshManifestCache();
      assets = manifest.getBundleAssets(bundle);
    }

    if (assets == null) {
      throw new JspException("No bundle manifest entry found for bundle: " + bundle);
    }

    if (assets.getScripts().isEmpty()) {
      throw new JspException("Bundle manifest entry contains no scripts for bundle: " + bundle);
    }

    for (String styleUrl : assets.getStyles()) {
      renderLinkTag("stylesheet", styleUrl);
    }

    for (String preloadUrl : assets.getPreloads()) {
      renderLinkTag("modulepreload", preloadUrl);
    }

    for (String translationUrl : translationPreloads(manifest)) {
      renderLinkTag("modulepreload", translationUrl);
    }

    for (String scriptUrl : assets.getScripts()) {
      renderScriptTag(scriptUrl);
    }
  }

  List<String> translationPreloads(ChunkManifest manifest) {
    if (StringUtils.isBlank(namespaces)) {
      return Collections.emptyList();
    }

    Set<String> namespaceNames = new LinkedHashSet<>();
    namespaceNames.add(DEFAULT_NAMESPACE);
    for (String namespace : StringUtils.split(namespaces, ',')) {
      if (StringUtils.isNotBlank(namespace)) {
        namespaceNames.add(namespace.trim());
      }
    }

    Set<String> locales = new LinkedHashSet<>();
    locales.add(resolvedLocaleTag());
    locales.add(FALLBACK_LOCALE);

    List<String> urls = new ArrayList<>();
    for (String locale : locales) {
      for (String namespace : namespaceNames) {
        String url = manifest.getTranslationChunk(locale, namespace);
        if (url != null) {
          urls.add(url);
        }
      }
    }
    return urls;
  }

  /** The locale the page's {@code <html lang>} declares, which i18next reads as its language. */
  String resolvedLocaleTag() {
    Object localeTag =
        getRequest().getAttribute(LocaleFilter.RESOLVED_LOCALE_TAG_REQUEST_ATTRIBUTE);
    return localeTag instanceof String tag && StringUtils.isNotBlank(tag) ? tag : FALLBACK_LOCALE;
  }

  void renderHmrBundle() throws JspException {
    String entryPath = getEntrypoints().get(bundle);
    if (StringUtils.isBlank(entryPath)) {
      throw new JspException("No Vite entrypoint found for bundle: " + bundle);
    }

    renderModuleScriptTag(toDevServerUrl(VITE_CLIENT_PATH));
    renderScriptTag(toDevServerUrl(entryPath));
  }

  boolean usesModuleScripts() {
    return true;
  }

  void renderScriptTag(String src) throws JspException {
    if (usesModuleScripts()) {
      renderModuleScriptTag(src);
    } else {
      renderClassicScriptTag(src);
    }
  }

  boolean isHmrEnabled() {
    return isReactDevMode();
  }

  /**
   * Builds a same-origin asset URL under {@link #DIST_PUBLIC_PATH}. In development the request is
   * transparently reverse-proxied by {@code ViteDevServerProxyServlet} to the local Vite dev
   * server, so JSPs emit identical URLs in dev and production.
   */
  String toDevServerUrl(String relativePath) {
    return toDevServerUrlStatic(relativePath);
  }

  // This tag is the only writer of ENTRYPOINTS_CACHE_ATTR, so the cached map is always
  // Map<String, String>. Copying it instead would defeat the servlet-context cache.
  @SuppressWarnings("unchecked")
  Map<String, String> getEntrypoints() {
    ServletContext servletContext = pageContext.getServletContext();
    Object existing = servletContext.getAttribute(ENTRYPOINTS_CACHE_ATTR);
    if (existing instanceof Map) {
      return (Map<String, String>) existing;
    }

    Map<String, String> loaded = loadEntrypoints(servletContext);
    servletContext.setAttribute(ENTRYPOINTS_CACHE_ATTR, loaded);
    return loaded;
  }

  static Map<String, String> loadEntrypoints(ServletContext servletContext) {
    try (InputStream inputStream = servletContext.getResourceAsStream(VITE_ENTRYPOINTS_PATH)) {
      if (inputStream == null) {
        return Collections.emptyMap();
      }

      JsonNode root = objectMapper.readTree(inputStream);
      Map<String, String> entrypoints = new LinkedHashMap<>();
      root.fieldNames()
          .forEachRemaining(
              bundleName -> {
                JsonNode entryNode = root.path(bundleName);
                if (entryNode.isTextual()) {
                  entrypoints.put(bundleName, entryNode.asText());
                }
              });
      return entrypoints;
    } catch (IOException e) {
      log.warn("Failed to read Vite entrypoints from {}", VITE_ENTRYPOINTS_PATH, e);
      return Collections.emptyMap();
    }
  }

  // BundleTag and ViteClientTag are the only writers of RENDERED_ASSETS_ATTR, and both must mutate
  // the same Set<String> for per-request dedupe to work, so a defensive copy is not an option.
  @SuppressWarnings("unchecked")
  Set<String> getRenderedAssetKeys() {
    Object existing = getRequest().getAttribute(RENDERED_ASSETS_ATTR);
    if (existing instanceof Set) {
      return (Set<String>) existing;
    }

    Set<String> renderedAssets = new LinkedHashSet<>();
    getRequest().setAttribute(RENDERED_ASSETS_ATTR, renderedAssets);
    return renderedAssets;
  }

  void renderLinkTag(String rel, String href) throws JspException {
    String dedupeKey = "link:" + rel + ":" + href;
    if (!getRenderedAssetKeys().add(dedupeKey)) {
      return;
    }

    writeTag("<link rel=\"" + escapeHtml(rel) + "\" href=\"" + escapeHtml(href) + "\" />");
  }

  void renderModuleScriptTag(String src) throws JspException {
    String dedupeKey = "script:module:" + src;
    if (!getRenderedAssetKeys().add(dedupeKey)) {
      return;
    }

    writeTag("<script type=\"module\" src=\"" + escapeHtml(src) + "\"></script>");
  }

  void renderClassicScriptTag(String src) throws JspException {
    String dedupeKey = "script:classic:" + src;
    if (!getRenderedAssetKeys().add(dedupeKey)) {
      return;
    }

    writeTag("<script src=\"" + escapeHtml(src) + "\"></script>");
  }

  void writeTag(String html) throws JspException {
    try {
      getWriter().write(html);
    } catch (IOException e) {
      throw new JspException("Failed to render bundle tags", e);
    }
  }

  public static void preWarmManifestCache(ServletContext servletContext, boolean isDevMode) {
    FrontendCacheVersion.rememberDevMode(servletContext, isDevMode);

    if (isDevMode) {
      servletContext.removeAttribute(MANIFEST_CACHE_ATTR);
      return;
    }

    ChunkManifest manifest = ChunkManifest.load(servletContext);
    if (manifest.isEmpty()) {
      servletContext.removeAttribute(MANIFEST_CACHE_ATTR);
    } else {
      servletContext.setAttribute(MANIFEST_CACHE_ATTR, manifest);
    }
  }

  /**
   * Returns the Vite manifest, using a three-tier caching strategy:
   *
   * <ul>
   *   <li><b>Production:</b> manifest is pre-warmed once at startup and cached in the {@link
   *       ServletContext} for the lifetime of the application.
   *   <li><b>Dev ({@code frontendDevMode} or the legacy {@code run} profile, no HMR):</b> manifest
   *       is cached per-request so that a rebuild between page loads is picked up without a Jetty
   *       restart.
   *   <li><b>HMR ({@code reactDevMode=true}):</b> manifest is not used at all — {@link
   *       #renderHmrBundle()} serves modules directly from the Vite dev server.
   * </ul>
   */
  ChunkManifest getManifestCache() {
    if (isDevMode()) {
      Object existingRequestManifest = getRequest().getAttribute(REQUEST_MANIFEST_CACHE_ATTR);
      if (existingRequestManifest instanceof ChunkManifest) {
        return (ChunkManifest) existingRequestManifest;
      }

      ChunkManifest refreshedManifest = refreshManifestCache();
      if (!refreshedManifest.isEmpty()) {
        getRequest().setAttribute(REQUEST_MANIFEST_CACHE_ATTR, refreshedManifest);
      }
      return refreshedManifest;
    }

    ServletContext servletContext = pageContext.getServletContext();
    Object existing = servletContext.getAttribute(MANIFEST_CACHE_ATTR);
    if (existing instanceof ChunkManifest) {
      ChunkManifest manifest = (ChunkManifest) existing;
      if (!manifest.isEmpty()) {
        return manifest;
      }
    }

    return refreshManifestCache();
  }

  ChunkManifest refreshManifestCache() {
    ServletContext servletContext = pageContext.getServletContext();
    ChunkManifest manifest = ChunkManifest.load(servletContext);
    getRequest().removeAttribute(REQUEST_MANIFEST_CACHE_ATTR);
    if (manifest.isEmpty()) {
      servletContext.removeAttribute(MANIFEST_CACHE_ATTR);
    } else {
      servletContext.setAttribute(MANIFEST_CACHE_ATTR, manifest);
    }
    return manifest;
  }

  boolean isDevMode() {
    return FrontendCacheVersion.isDevMode(pageContext.getServletContext());
  }

  boolean isReactDevMode() {
    return FrontendCacheVersion.isReactDevMode(pageContext.getServletContext());
  }

  HttpServletRequest getRequest() {
    return (HttpServletRequest) pageContext.getRequest();
  }

  JspWriter getWriter() {
    return pageContext.getOut();
  }

  static String escapeHtml(String value) {
    return StringEscapeUtils.escapeHtml4(value);
  }

  static String reactRefreshPreambleHtml() {
    return "<script type=\"module\">"
        + "import RefreshRuntime from \""
        + toDevServerUrlStatic(REACT_REFRESH_PATH)
        + "\";"
        + "RefreshRuntime.injectIntoGlobalHook(window);"
        + "window.$RefreshReg$ = () => {};"
        + "window.$RefreshSig$ = () => (type) => type;"
        + "window.__vite_plugin_react_preamble_installed__ = true;"
        + "</script>";
  }

  static String toDevServerUrlStatic(String relativePath) {
    String normalizedPath = relativePath.startsWith("/") ? relativePath.substring(1) : relativePath;
    return DIST_PUBLIC_PATH + normalizedPath;
  }

  static final class ChunkManifest {
    private final Map<String, BundleAssets> bundles;

    /** Catalog chunk URLs keyed by {@code <locale>/<namespace>}, for every locale in the build. */
    private final Map<String, String> translationChunks;

    private ChunkManifest(
        Map<String, BundleAssets> bundles, Map<String, String> translationChunks) {
      this.bundles = bundles;
      this.translationChunks = translationChunks;
    }

    static ChunkManifest fromBundles(Map<String, BundleAssets> bundles) {
      return new ChunkManifest(bundles, Collections.emptyMap());
    }

    static ChunkManifest load(ServletContext servletContext) {
      try (InputStream inputStream = servletContext.getResourceAsStream(VITE_MANIFEST_PATH)) {
        if (inputStream == null) {
          return new ChunkManifest(Collections.emptyMap(), Collections.emptyMap());
        }

        JsonNode root = objectMapper.readTree(inputStream);
        Map<String, ViteManifestEntry> manifestEntries = new LinkedHashMap<>();
        root.fieldNames()
            .forEachRemaining(
                manifestKey ->
                    manifestEntries.put(
                        manifestKey, ViteManifestEntry.fromJson(root.path(manifestKey))));

        Map<String, BundleAssets> parsedBundles = new LinkedHashMap<>();
        manifestEntries.forEach(
            (manifestKey, manifestEntry) -> {
              if (!manifestEntry.isEntry()) {
                return;
              }

              String bundleName = manifestEntry.getName();
              if (StringUtils.isBlank(bundleName)) {
                log.warn("Skipping Vite manifest entry without name: {}", manifestKey);
                return;
              }

              parsedBundles.put(
                  bundleName, toBundleAssets(bundleName, manifestEntries, manifestEntry));
            });
        return new ChunkManifest(parsedBundles, toTranslationChunks(manifestEntries));
      } catch (IOException e) {
        log.warn("Failed to read Vite manifest from {}", VITE_MANIFEST_PATH, e);
        return new ChunkManifest(Collections.emptyMap(), Collections.emptyMap());
      }
    }

    private static Map<String, String> toTranslationChunks(
        Map<String, ViteManifestEntry> manifestEntries) {
      Map<String, String> chunks = new LinkedHashMap<>();
      manifestEntries.forEach(
          (manifestKey, manifestEntry) -> {
            if (!manifestKey.startsWith(TRANSLATION_SOURCE_PREFIX)
                || !manifestKey.endsWith(".json")
                || StringUtils.isBlank(manifestEntry.getFile())) {
              return;
            }
            String localeAndNamespace =
                StringUtils.removeEnd(
                    manifestKey.substring(TRANSLATION_SOURCE_PREFIX.length()), ".json");
            chunks.put(localeAndNamespace, toPublicAssetUrl(manifestEntry.getFile()));
          });
      return chunks;
    }

    private static BundleAssets toBundleAssets(
        String bundleName,
        Map<String, ViteManifestEntry> manifestEntries,
        ViteManifestEntry manifestEntry) {
      LinkedHashSet<String> styles = new LinkedHashSet<>();
      LinkedHashSet<String> preloads = new LinkedHashSet<>();
      collectStyles(styles, manifestEntry);
      collectPreloadsAndStyles(
          bundleName, manifestEntries, manifestEntry, preloads, styles, new LinkedHashSet<>());

      List<String> scripts =
          StringUtils.isBlank(manifestEntry.getFile())
              ? Collections.emptyList()
              : Collections.singletonList(toPublicAssetUrl(manifestEntry.getFile()));
      return new BundleAssets(new ArrayList<>(styles), new ArrayList<>(preloads), scripts);
    }

    private static void collectPreloadsAndStyles(
        String bundleName,
        Map<String, ViteManifestEntry> manifestEntries,
        ViteManifestEntry manifestEntry,
        Set<String> preloads,
        Set<String> styles,
        Set<String> visitedImportKeys) {
      for (String importKey : manifestEntry.getImports()) {
        if (!visitedImportKeys.add(importKey)) {
          continue;
        }

        ViteManifestEntry importedEntry = manifestEntries.get(importKey);
        if (importedEntry == null) {
          log.warn("Bundle {} references missing Vite manifest import: {}", bundleName, importKey);
          continue;
        }

        if (StringUtils.isNotBlank(importedEntry.getFile())) {
          preloads.add(toPublicAssetUrl(importedEntry.getFile()));
        }
        collectStyles(styles, importedEntry);
        collectPreloadsAndStyles(
            bundleName, manifestEntries, importedEntry, preloads, styles, visitedImportKeys);
      }
    }

    private static void collectStyles(Set<String> styles, ViteManifestEntry manifestEntry) {
      for (String cssPath : manifestEntry.getCss()) {
        styles.add(toPublicAssetUrl(cssPath));
      }
    }

    private static String toPublicAssetUrl(String assetPath) {
      if (StringUtils.isBlank(assetPath)) {
        return assetPath;
      }
      if (assetPath.startsWith("/")
          || assetPath.startsWith("http://")
          || assetPath.startsWith("https://")
          || assetPath.startsWith("//")) {
        return assetPath;
      }
      return toDevServerUrlStatic(assetPath);
    }

    BundleAssets getBundleAssets(String bundleName) {
      return bundles.get(bundleName);
    }

    /**
     * Returns the chunk URL for a namespace's catalog in a locale, or null if the build has none.
     */
    String getTranslationChunk(String locale, String namespace) {
      return translationChunks.get(locale + "/" + namespace);
    }

    boolean isEmpty() {
      return bundles.isEmpty();
    }

    private static List<String> readStringArray(JsonNode arrayNode) {
      if (!arrayNode.isArray()) {
        return Collections.emptyList();
      }

      List<String> values = new ArrayList<>();
      for (JsonNode item : arrayNode) {
        if (item.isTextual()) {
          values.add(item.asText());
        }
      }
      return values;
    }

    static final class ViteManifestEntry {
      private final String file;
      private final String name;
      private final boolean entry;
      private final List<String> imports;
      private final List<String> css;

      private ViteManifestEntry(
          String file, String name, boolean entry, List<String> imports, List<String> css) {
        this.file = file;
        this.name = name;
        this.entry = entry;
        this.imports = imports;
        this.css = css;
      }

      static ViteManifestEntry fromJson(JsonNode node) {
        return new ViteManifestEntry(
            node.path("file").asText(null),
            node.path("name").asText(null),
            node.path("isEntry").asBoolean(false),
            readStringArray(node.path("imports")),
            readStringArray(node.path("css")));
      }

      String getFile() {
        return file;
      }

      String getName() {
        return name;
      }

      boolean isEntry() {
        return entry;
      }

      List<String> getImports() {
        return imports;
      }

      List<String> getCss() {
        return css;
      }
    }

    static final class BundleAssets {
      private final List<String> styles;
      private final List<String> preloads;
      private final List<String> scripts;

      BundleAssets(List<String> styles, List<String> preloads, List<String> scripts) {
        this.styles = styles;
        this.preloads = preloads;
        this.scripts = scripts;
      }

      List<String> getStyles() {
        return styles;
      }

      List<String> getPreloads() {
        return preloads;
      }

      List<String> getScripts() {
        return scripts;
      }
    }
  }
}
