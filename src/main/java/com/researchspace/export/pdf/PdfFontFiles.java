package com.researchspace.export.pdf;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Locations of the fonts registered for PDF export, resolved once at startup.
 *
 * <p>OpenPDF reads a font's underline and strikeout metrics every time the font is registered.
 * Given a file path it reads only the tables it needs; given a classpath name it reads the whole
 * resource into memory, about 13 MB per exported document for these fonts. So each font is passed
 * as an absolute file path when it is a plain file (an exploded webapp or {@code target/classes}),
 * and as its classpath name otherwise. OpenPDF caches the font by that path, so the file must stay
 * in place for the life of the JVM.
 */
@Component
@Slf4j
class PdfFontFiles {

  static final String NOTO_SANS = "NotoSans-Regular.ttf";
  static final String NOTO_SANS_MATH = "NotoSansMath-Regular.ttf";
  static final String UNIFONT = "unifont.ttf";

  private static final List<String> FONTS = List.of(NOTO_SANS, NOTO_SANS_MATH, UNIFONT);
  private static final String FONT_DIR = "fonts/";

  private final Map<String, String> locations;

  PdfFontFiles() {
    this(PdfFontFiles.class.getClassLoader());
  }

  PdfFontFiles(ClassLoader classLoader) {
    Map<String, String> resolved = new HashMap<>();
    for (String font : FONTS) {
      resolved.put(font, resolve(FONT_DIR + font, classLoader));
    }
    this.locations = Map.copyOf(resolved);
  }

  /**
   * @param fontFileName one of the font file names declared in this class
   * @return the absolute path of the font file, or its classpath name if it is not a plain file
   */
  String location(String fontFileName) {
    String location = locations.get(fontFileName);
    if (location == null) {
      throw new IllegalArgumentException("Unknown PDF export font: " + fontFileName);
    }
    return location;
  }

  private static String resolve(String resourceName, ClassLoader classLoader) {
    try {
      File file = new ClassPathResource(resourceName, classLoader).getFile();
      if (file.isFile() && file.canRead()) {
        return file.getAbsolutePath();
      }
      log.warn(
          "PDF export font {} is not a readable file; every PDF export will re-read it from the"
              + " classpath",
          resourceName);
    } catch (IOException e) {
      log.warn(
          "PDF export font {} is not a plain file ({}); every PDF export will re-read it from the"
              + " classpath",
          resourceName,
          e.getMessage());
    }
    return resourceName;
  }
}
