package com.researchspace.export.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfFontFilesTest {

  @Test
  void resolvesFontsOnTheClasspathToReadableFiles() throws IOException {
    PdfFontFiles fontFiles = new PdfFontFiles(getClass().getClassLoader());

    Path font = Path.of(fontFiles.location(PdfFontFiles.NOTO_SANS));

    assertTrue(font.isAbsolute());
    assertTrue(Files.isReadable(font));
    assertEquals(classpathResourceSize("fonts/" + PdfFontFiles.NOTO_SANS), Files.size(font));
  }

  @Test
  void keepsTheClasspathNameForFontsInsideAJar(@TempDir Path tempDir) throws IOException {
    Path jar = tempDir.resolve("fonts.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar));
        InputStream font = classpathResource("fonts/" + PdfFontFiles.NOTO_SANS)) {
      out.putNextEntry(new JarEntry("fonts/" + PdfFontFiles.NOTO_SANS));
      font.transferTo(out);
      out.closeEntry();
    }

    // no parent loader, so the font is found only inside the jar
    try (URLClassLoader jarOnly = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
      PdfFontFiles fontFiles = new PdfFontFiles(jarOnly);

      assertEquals("fonts/" + PdfFontFiles.NOTO_SANS, fontFiles.location(PdfFontFiles.NOTO_SANS));
    }
  }

  private long classpathResourceSize(String name) throws IOException {
    try (InputStream in = classpathResource(name)) {
      return in.transferTo(OutputStream.nullOutputStream());
    }
  }

  private InputStream classpathResource(String name) {
    return getClass().getClassLoader().getResourceAsStream(name);
  }
}
