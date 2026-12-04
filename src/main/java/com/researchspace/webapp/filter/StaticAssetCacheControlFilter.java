package com.researchspace.webapp.filter;

import com.axiope.webapp.taglib.FrontendCacheVersion;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sets {@code Cache-Control} on Vite build output under {@code /ui/dist/}. Content-hashed files
 * (everything in {@code chunks/} and {@code assets/}, plus the entry files the Vite manifest marks
 * {@code isEntry}, and their source maps) are cached as immutable for a year. The manifest itself
 * is revalidated on every use. Other files, and files that do not exist, are left alone.
 *
 * <p>The header is only added to successful (2xx) and 304 responses. The servlet can still answer
 * an existing file with an error (Tomcat sends 412 for a failed precondition, 416 for a bad range),
 * and container error handling keeps headers already set, so the header is deferred until the
 * status is known: when the servlet sets it, starts the body, flushes, or returns without
 * committing.
 *
 * <p>Mapped for REQUEST and FORWARD: {@code urlrewrite.xml} forwards {@code /ui/**} and {@code
 * /public/ui/**} to {@code /ui/**}, so a request can pass through twice; {@code setHeader} makes
 * that harmless. Inactive in frontend dev mode, where filenames are stable or served by Vite.
 */
public class StaticAssetCacheControlFilter extends HttpFilter {

  private static final long serialVersionUID = 1L;
  private static final Logger log = LoggerFactory.getLogger(StaticAssetCacheControlFilter.class);

  static final String DIST_PATH = "/ui/dist/";
  static final String MANIFEST_RELATIVE_PATH = ".vite/manifest.json";
  static final String IMMUTABLE = "public, max-age=31536000, immutable";
  static final String NO_CACHE = "no-cache";

  private boolean active;
  private Set<String> entryFiles = Collections.emptySet();

  @Override
  public void init() {
    ServletContext servletContext = getServletContext();
    active = !FrontendCacheVersion.isDevMode(servletContext);
    if (active) {
      entryFiles = readEntryFiles(servletContext);
    }
  }

  @Override
  protected void doFilter(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    String cacheControl = active ? cacheControlFor(request) : null;
    if (cacheControl == null) {
      chain.doFilter(request, response);
      return;
    }
    CacheControlOnSuccessResponse wrapper =
        new CacheControlOnSuccessResponse(response, cacheControl);
    chain.doFilter(request, wrapper);
    if (!response.isCommitted()) {
      wrapper.applyIfSuccessful(response.getStatus());
    }
  }

  private String cacheControlFor(HttpServletRequest request) throws IOException {
    String servletPath = request.getServletPath() == null ? "" : request.getServletPath();
    String pathInfo = request.getPathInfo() == null ? "" : request.getPathInfo();
    String path = servletPath + pathInfo;
    if (!path.startsWith(DIST_PATH)
        || path.endsWith("/")
        || getServletContext().getResource(path) == null) {
      return null;
    }
    String relativePath = path.substring(DIST_PATH.length());
    if (MANIFEST_RELATIVE_PATH.equals(relativePath)) {
      return NO_CACHE;
    }
    String assetPath =
        relativePath.endsWith(".map")
            ? relativePath.substring(0, relativePath.length() - ".map".length())
            : relativePath;
    if (assetPath.startsWith("chunks/")
        || assetPath.startsWith("assets/")
        || entryFiles.contains(assetPath)) {
      return IMMUTABLE;
    }
    return null;
  }

  private static Set<String> readEntryFiles(ServletContext servletContext) {
    String manifestPath = DIST_PATH + MANIFEST_RELATIVE_PATH;
    try (InputStream inputStream = servletContext.getResourceAsStream(manifestPath)) {
      if (inputStream == null) {
        log.warn("Vite manifest {} not found; entry files will not be cached", manifestPath);
        return Collections.emptySet();
      }
      Set<String> files = new HashSet<>();
      for (JsonNode record : new ObjectMapper().readTree(inputStream)) {
        String file = record.path("file").asText(null);
        if (record.path("isEntry").asBoolean(false) && file != null) {
          files.add(file);
        }
      }
      return files;
    } catch (IOException e) {
      log.warn("Failed to read Vite manifest {}", manifestPath, e);
      return Collections.emptySet();
    }
  }

  /** Adds {@code Cache-Control} once the response is known to be a 2xx or a 304. */
  private static final class CacheControlOnSuccessResponse extends HttpServletResponseWrapper {

    private final String cacheControl;
    private boolean applied;
    private boolean error;

    CacheControlOnSuccessResponse(HttpServletResponse response, String cacheControl) {
      super(response);
      this.cacheControl = cacheControl;
    }

    void applyIfSuccessful(int status) {
      boolean cacheable = (status >= 200 && status < 300) || status == SC_NOT_MODIFIED;
      if (applied || error || !cacheable) {
        return;
      }
      super.setHeader("Cache-Control", cacheControl);
      applied = true;
    }

    private void markError() {
      error = true;
      if (applied) {
        super.setHeader("Cache-Control", "no-store");
      }
    }

    @Override
    public void setStatus(int sc) {
      super.setStatus(sc);
      if ((sc >= 200 && sc < 300) || sc == SC_NOT_MODIFIED) {
        applyIfSuccessful(sc);
      } else {
        markError();
      }
    }

    @Override
    public void sendError(int sc, String msg) throws IOException {
      markError();
      super.sendError(sc, msg);
    }

    @Override
    public void sendError(int sc) throws IOException {
      markError();
      super.sendError(sc);
    }

    @Override
    public void sendRedirect(String location) throws IOException {
      markError();
      super.sendRedirect(location);
    }

    @Override
    public ServletOutputStream getOutputStream() throws IOException {
      applyIfSuccessful(getStatus());
      return super.getOutputStream();
    }

    @Override
    public PrintWriter getWriter() throws IOException {
      applyIfSuccessful(getStatus());
      return super.getWriter();
    }

    @Override
    public void flushBuffer() throws IOException {
      applyIfSuccessful(getStatus());
      super.flushBuffer();
    }

    @Override
    public void reset() {
      super.reset();
      applied = false;
      error = false;
    }
  }
}
