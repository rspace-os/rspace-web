package com.axiope.webapp.jsp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * {@link EscapeXmlELResolver} escapes XML markup characters only, which does not make a value safe
 * in JavaScript. Written bare, {@code var x = ${param.x};} runs whatever the URL carries. Quoting
 * does not help either: backslashes and line breaks pass through, so a value can end a string
 * literal early or break it. Request values (query parameters, headers, cookies) must therefore
 * never be written as they are inside a script block. Reduce them to a fixed value first, for
 * example {@code ${param.x eq 'true'}}, or pass string data through a serializer made for
 * JavaScript inside HTML.
 *
 * <p>A second scan rejects EL method results and {@code escapeXml="false"} in script blocks, since
 * both can write data with no escaping (see {@link #noScriptBlockWritesUnescapedOutput()}).
 *
 * <p>Both scans only see the direct form inside {@code <script>} bodies. A value copied first with
 * {@code <c:set>}, or written into an event-handler attribute or a {@code javascript:} URL, gets
 * past them, as do forms such as {@code escapeXml="${false}"} or {@code ${x['toJson']()}}.
 */
class JspScriptRequestValueScanTest {

  private static final Path WEBAPP_DIR = Path.of("src", "main", "webapp");
  private static final Pattern SCRIPT_BLOCK =
      Pattern.compile(
          "<script\\b[^>]*>(.*?)</script\\s*>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
  private static final Pattern BARE_REQUEST_VALUE =
      Pattern.compile(
          "\\$\\{\\s*(param|paramValues|header|headerValues|cookie)(\\s*(\\.\\s*\\w+|\\[[^\\]]+\\]))+\\s*\\}");
  private static final Pattern UNESCAPED_OUTPUT =
      Pattern.compile(
          "escapeXml\\s*=\\s*[\"']false[\"']|\\$\\{[^}]*\\w\\s*\\(", Pattern.CASE_INSENSITIVE);
  private static final Pattern COMMENTS = Pattern.compile("<%--.*?--%>", Pattern.DOTALL);

  @Test
  void noScriptBlockWritesARequestValueAsItIs() throws IOException {
    assertThat(scriptMatchesInWebapp(BARE_REQUEST_VALUE))
        .as("Request values written as they are into script blocks")
        .isEmpty();
  }

  /**
   * {@link EscapeXmlELResolver} escapes resolved String values only, not method results, so {@code
   * ${cfg.toJson()}} is written raw. {@code escapeXml="false"} removes the only escaping such a
   * result would get. A {@code </script>} inside the data ends the block.
   */
  @Test
  void noScriptBlockWritesUnescapedOutput() throws IOException {
    assertThat(scriptMatchesInWebapp(UNESCAPED_OUTPUT))
        .as("Script blocks writing method results or output with escaping turned off")
        .isEmpty();
  }

  @Test
  void scanCatchesUnescapedOutput() {
    String jsp =
        "<script>var a = <c:out value=\"${x.y}\" escapeXml='false'/>; var b = ${cfg.toJson()};"
            + " var ok = ${cfg.name}; var ok2 = ${param.x eq 'true'};</script>"
            + "<c:out value=\"${html}\" escapeXml=\"false\"/>";
    assertThat(matchesInScripts(jsp, UNESCAPED_OUTPUT))
        .containsExactly("escapeXml='false'", "${cfg.toJson(");
  }

  @Test
  void scanCatchesChainedAndIndexedRequestValues() {
    String jsp =
        "<script>var a = ${cookie.foo.value}; var b = ${paramValues.foo[0]};"
            + " var c = ${param.x}; var d = ${paramValues.foo [0]}; var e = ${param . x};"
            + " var ok = ${param.x eq 'true'};</script>";
    assertThat(matchesInScripts(jsp, BARE_REQUEST_VALUE))
        .containsExactly(
            "${cookie.foo.value}",
            "${paramValues.foo[0]}",
            "${param.x}",
            "${paramValues.foo [0]}",
            "${param . x}");
  }

  private static List<String> scriptMatchesInWebapp(Pattern pattern) throws IOException {
    List<String> found = new ArrayList<>();
    try (Stream<Path> files = Files.walk(WEBAPP_DIR)) {
      files
          .filter(p -> p.toString().matches(".*\\.(jsp|jspf|tag)$"))
          .forEach(
              file ->
                  matchesInScripts(read(file), pattern).forEach(v -> found.add(file + ": " + v)));
    }
    return found;
  }

  private static List<String> matchesInScripts(String jsp, Pattern pattern) {
    List<String> found = new ArrayList<>();
    Matcher script = SCRIPT_BLOCK.matcher(COMMENTS.matcher(jsp).replaceAll(""));
    while (script.find()) {
      Matcher value = pattern.matcher(script.group(1));
      while (value.find()) {
        found.add(value.group());
      }
    }
    return found;
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new RuntimeException("Could not read " + file, e);
    }
  }
}
