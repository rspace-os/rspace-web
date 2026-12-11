package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.axiope.webapp.taglib.FrontendCacheVersion;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResourceLoader;
// Explicit import: shadows the same-package test MockFilterChain.
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;

class StaticAssetCacheControlFilterTest {

  private static final String IMMUTABLE = "public, max-age=31536000, immutable";
  private static final String MANIFEST =
      "{"
          + "\"src/gallery.tsx\": {\"file\": \"gallery-AbC12xyZ.js\", \"name\": \"gallery\","
          + " \"isEntry\": true},"
          + "\"legacyMessages.en.js\": {\"file\": \"legacyMessages.en.js\"}"
          + "}";

  @TempDir Path webRoot;

  private MockServletContext servletContext;

  @BeforeEach
  void setUp() throws IOException {
    Path dist = webRoot.resolve("ui/dist");
    write(dist.resolve("gallery-AbC12xyZ.js"));
    write(dist.resolve("gallery-AbC12xyZ.js.map"));
    write(dist.resolve("chunks/x-1.js"));
    write(dist.resolve("chunks/x-1.js.map"));
    write(dist.resolve("assets/a-1.css"));
    write(dist.resolve("legacyMessages.en.js"));
    Files.createDirectories(dist.resolve(".vite"));
    Files.writeString(dist.resolve(".vite/manifest.json"), MANIFEST);

    servletContext =
        new MockServletContext("file:" + webRoot.toAbsolutePath(), new FileSystemResourceLoader());
    servletContext.setAttribute(FrontendCacheVersion.DEV_MODE_CACHE_ATTR, Boolean.FALSE);
  }

  @Test
  void hashedChunkGetsImmutable() throws Exception {
    assertEquals(IMMUTABLE, cacheControlFor("/ui/dist/chunks/x-1.js"));
    assertEquals(IMMUTABLE, cacheControlFor("/ui/dist/assets/a-1.css"));
  }

  @Test
  void manifestEntryFileGetsImmutable() throws Exception {
    assertEquals(IMMUTABLE, cacheControlFor("/ui/dist/gallery-AbC12xyZ.js"));
  }

  @Test
  void sourceMapsAreRevalidated() throws Exception {
    assertEquals("no-cache", cacheControlFor("/ui/dist/gallery-AbC12xyZ.js.map"));
    assertEquals("no-cache", cacheControlFor("/ui/dist/chunks/x-1.js.map"));
  }

  @Test
  void forwardedPublicPathUsesForwardedServletPath() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest(servletContext);
    request.setRequestURI("/public/ui/dist/chunks/x-1.js");
    request.setServletPath("/ui/dist/chunks/x-1.js");
    request.setPathInfo(null);

    assertEquals(IMMUTABLE, filter(request).getHeader("Cache-Control"));
  }

  @Test
  void missingFileGetsNoHeader() throws Exception {
    assertNull(cacheControlFor("/ui/dist/chunks/missing.js"));
  }

  @Test
  void unhashedFileGetsNoHeader() throws Exception {
    write(webRoot.resolve("ui/dist/tinymce/tinymce.min.js"));
    assertNull(cacheControlFor("/ui/dist/tinymce/tinymce.min.js"));
  }

  @Test
  void unhashedManifestAssetGetsNoHeader() throws Exception {
    assertNull(cacheControlFor("/ui/dist/legacyMessages.en.js"));
  }

  @Test
  void directoryPathGetsNoHeader() throws Exception {
    assertNull(cacheControlFor("/ui/dist/chunks/"));
  }

  @Test
  void downstreamErrorForExistingFileGetsNoHeader() throws Exception {
    MockHttpServletResponse response =
        filter(
            request("/ui/dist/chunks/x-1.js"),
            (req, res) ->
                ((HttpServletResponse) res).sendError(HttpServletResponse.SC_PRECONDITION_FAILED));

    assertEquals(HttpServletResponse.SC_PRECONDITION_FAILED, response.getStatus());
    assertNull(response.getHeader("Cache-Control"));
  }

  @Test
  void notModifiedRevalidationGetsImmutable() throws Exception {
    MockHttpServletResponse response =
        filter(
            request("/ui/dist/chunks/x-1.js"),
            (req, res) ->
                ((HttpServletResponse) res).setStatus(HttpServletResponse.SC_NOT_MODIFIED));

    assertEquals(IMMUTABLE, response.getHeader("Cache-Control"));
  }

  @Test
  void headerIsSetBeforeBodyCommits() throws Exception {
    MockHttpServletResponse response =
        filter(
            request("/ui/dist/chunks/x-1.js"),
            (req, res) -> {
              res.getOutputStream().write('x');
              res.flushBuffer();
            });

    assertEquals(IMMUTABLE, response.getHeader("Cache-Control"));
  }

  @Test
  void manifestIsNoCache() throws Exception {
    assertEquals("no-cache", cacheControlFor("/ui/dist/.vite/manifest.json"));
  }

  @Test
  void devModeSetsNothing() throws Exception {
    servletContext.setAttribute(FrontendCacheVersion.DEV_MODE_CACHE_ATTR, Boolean.TRUE);
    assertNull(cacheControlFor("/ui/dist/chunks/x-1.js"));
  }

  private String cacheControlFor(String path) throws IOException, ServletException {
    return filter(request(path)).getHeader("Cache-Control");
  }

  private MockHttpServletRequest request(String path) {
    MockHttpServletRequest request = new MockHttpServletRequest(servletContext, "GET", path);
    request.setServletPath(path);
    return request;
  }

  private MockHttpServletResponse filter(MockHttpServletRequest request)
      throws IOException, ServletException {
    MockFilterChain chain = new MockFilterChain();
    MockHttpServletResponse response = filter(request, chain);
    assertNotNull(chain.getRequest(), "chain must continue");
    return response;
  }

  private MockHttpServletResponse filter(MockHttpServletRequest request, FilterChain chain)
      throws IOException, ServletException {
    StaticAssetCacheControlFilter filter = new StaticAssetCacheControlFilter();
    filter.init(new MockFilterConfig(servletContext));
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, chain);
    return response;
  }

  private static void write(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, "x");
  }
}
