package com.axiope.webapp.taglib;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Legacy rules prefer the "Roboto Variable" family that the React bundle already loads, so a page
 * with a bundle downloads one Roboto family. The static Roboto faces stay as the fallback for pages
 * without a bundle.
 */
public class LegacyRobotoFamilyTest {

  private static final Path STYLES = Path.of("src/main/webapp/styles");
  private static final Pattern FONT_FACE = Pattern.compile("@font-face\\s*\\{[^}]*}");
  private static final Pattern FONT_FAMILY =
      Pattern.compile("font-family\\s*:([^;}]*)", Pattern.CASE_INSENSITIVE);

  @Test
  public void robotoDeclarationsPreferVariableFamily() throws IOException {
    List<String> offenders = new ArrayList<>();
    try (Stream<Path> files = Files.walk(STYLES)) {
      for (Path file :
          files
              .filter(p -> p.toString().endsWith(".css") && !p.toString().endsWith(".min.css"))
              .toList()) {
        String css = FONT_FACE.matcher(Files.readString(file)).replaceAll("");
        Matcher m = FONT_FAMILY.matcher(css);
        while (m.find()) {
          if (!variableBeforeStatic(m.group(1))) {
            offenders.add(STYLES.relativize(file) + ": " + m.group(1).trim());
          }
        }
      }
    }

    assertEquals(List.of(), offenders);
  }

  private static boolean variableBeforeStatic(String value) {
    for (String family : value.split(",")) {
      String name = family.trim().replaceAll("^['\"]|['\"]$", "").toLowerCase(Locale.ROOT);
      if (name.equals("roboto variable")) {
        return true;
      }
      if (name.equals("roboto")) {
        return false;
      }
    }
    return true;
  }
}
