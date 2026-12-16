package com.researchspace.webapp.filter;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriUtils;
import org.tuckey.web.filters.urlrewrite.Conf;
import org.tuckey.web.filters.urlrewrite.RewrittenUrl;
import org.tuckey.web.filters.urlrewrite.UrlRewriter;

/**
 * Rewrites requests with the real WEB-INF/urlrewrite.xml. The container decodes a forward target
 * once more when it dispatches it, so the target must stay encoded: each request should be decoded
 * exactly once in total.
 */
public class UrlRewriteEncodedPathTest {

  private static final Path URLREWRITE_XML =
      Path.of("src", "main", "webapp", "WEB-INF", "urlrewrite.xml");

  private static UrlRewriter rewriter;

  @BeforeAll
  public static void loadConf() throws Exception {
    try (InputStream in = Files.newInputStream(URLREWRITE_XML)) {
      Conf conf =
          new Conf(
              new MockServletContext(), in, "urlrewrite.xml", URLREWRITE_XML.toUri().toString());
      assertTrue(conf.isOk(), "urlrewrite.xml failed to load");
      rewriter = new UrlRewriter(conf);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/scripts/%252e%252e%252fWEB-INF%252fweb.xml",
        "/scripts/%252E%252E%252FWEB-INF%252Fweb.xml",
        "/styles/%252e%252e%252fWEB-INF%252fweb.xml",
        "/images/%252e%252e%252fWEB-INF%252fweb.xml",
        "/resources/%252e%252e%252fWEB-INF%252fweb.xml",
        "/public/%252e%252e%252f%252e%252e%252fWEB-INF%252fweb.xml"
      })
  public void doubleEncodedTraversalCannotReachWebInf(String rawUri) throws Exception {
    assertThat(dispatchedPath(rewrite(rawUri))).doesNotStartWith("/WEB-INF/");
  }

  @Test
  public void staticFileWithPercentInItsName() throws Exception {
    assertEquals("/scripts/100%.js", dispatchedPath(rewrite("/scripts/100%25.js")));
  }

  @Test
  public void encodedSpaceInAForwardStillWorks() throws Exception {
    assertEquals("/app/workspace/a b", dispatchedPath(rewrite("/workspace/a%20b")));
  }

  @Test
  public void redirectKeepsThePathEncoded() throws Exception {
    RewrittenUrl rewritten = rewrite("/app/gallery/a%20b");
    // The rule appends ?%{query-string}, so an empty query string leaves a bare "?".
    assertEquals("/gallery/a%20b?", rewritten.getTarget());
  }

  private static RewrittenUrl rewrite(String rawUri) throws Exception {
    return rewriter.processRequest(
        new MockHttpServletRequest("GET", rawUri), new MockHttpServletResponse());
  }

  /** What the container serves for a forward to this target: one decode, then normalisation. */
  private static String dispatchedPath(RewrittenUrl rewritten) {
    return StringUtils.cleanPath(UriUtils.decode(rewritten.getTarget(), UTF_8));
  }
}
