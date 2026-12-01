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
 * <p>The scan only sees the direct form inside {@code <script>} bodies. A value copied first with
 * {@code <c:set>}, or written into an event-handler attribute or a {@code javascript:} URL, gets
 * past it.
 */
class JspScriptRequestValueScanTest {

  private static final Path WEBAPP_DIR = Path.of("src", "main", "webapp");
  private static final Pattern SCRIPT_BLOCK =
      Pattern.compile(
          "<script\\b[^>]*>(.*?)</script\\s*>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
  private static final Pattern BARE_REQUEST_VALUE =
      Pattern.compile(
          "\\$\\{\\s*(param|paramValues|header|headerValues|cookie)(\\s*(\\.\\s*\\w+|\\[[^\\]]+\\]))+\\s*\\}");
  private static final Pattern COMMENTS = Pattern.compile("<%--.*?--%>", Pattern.DOTALL);

  @Test
  void noScriptBlockWritesARequestValueAsItIs() throws IOException {
    List<String> offenders = new ArrayList<>();
    try (Stream<Path> files = Files.walk(WEBAPP_DIR)) {
      files
          .filter(p -> p.toString().matches(".*\\.(jsp|jspf|tag)$"))
          .forEach(
              file ->
                  bareRequestValuesInScripts(read(file))
                      .forEach(v -> offenders.add(file + ": " + v)));
    }
    assertThat(offenders).as("Request values written as they are into script blocks").isEmpty();
  }

  @Test
  void scanCatchesChainedAndIndexedRequestValues() {
    String jsp =
        "<script>var a = ${cookie.foo.value}; var b = ${paramValues.foo[0]};"
            + " var c = ${param.x}; var d = ${paramValues.foo [0]}; var e = ${param . x};"
            + " var ok = ${param.x eq 'true'};</script>";
    assertThat(bareRequestValuesInScripts(jsp))
        .containsExactly(
            "${cookie.foo.value}",
            "${paramValues.foo[0]}",
            "${param.x}",
            "${paramValues.foo [0]}",
            "${param . x}");
  }

  private static List<String> bareRequestValuesInScripts(String jsp) {
    List<String> found = new ArrayList<>();
    Matcher script = SCRIPT_BLOCK.matcher(COMMENTS.matcher(jsp).replaceAll(""));
    while (script.find()) {
      Matcher value = BARE_REQUEST_VALUE.matcher(script.group(1));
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
