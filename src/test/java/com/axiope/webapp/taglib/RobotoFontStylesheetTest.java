package com.axiope.webapp.taglib;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The Roboto font CSS is linked from each page through rst:assetUrl so it gets the ?v= cache token;
 * an @import from another stylesheet would bypass that token and delay the font request.
 */
public class RobotoFontStylesheetTest {

  private static final Path STYLES = Path.of("src/main/webapp/styles");

  @Test
  public void everyFontFaceDeclaresFontDisplay() throws IOException {
    String css = Files.readString(STYLES.resolve("google-roboto-font/Roboto_300_400_500_700.css"));

    assertEquals(count(css, "@font-face"), count(css, "font-display:"));
  }

  @Test
  public void stylesheetsDoNotImportRobotoFont() throws IOException {
    for (String file :
        new String[] {
          "bootstrap-custom-flat.css", "simplicity/theme.css", "simplicity/header.css"
        }) {
      assertFalse(
          Files.readString(STYLES.resolve(file)).contains("google-roboto-font"),
          file + " should not reference the Roboto font CSS");
    }
  }

  private static long count(String text, String token) {
    return Pattern.compile(Pattern.quote(token)).matcher(text).results().count();
  }
}
