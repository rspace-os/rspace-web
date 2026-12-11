package com.researchspace.service.impl;

import static com.researchspace.core.util.MediaUtils.APPLICATION_PDF;
import static com.researchspace.core.util.MediaUtils.IMAGE_X_PNG;

import com.researchspace.core.util.IoUtils;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;

public class DummyConversionService implements DocumentConversionService {
  Logger logger = LoggerFactory.getLogger(DummyConversionService.class);

  private static final String DOCX_MEDIA_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  private static final String[][] MINIMAL_DOCX_ENTRIES = {
    {
      "[Content_Types].xml",
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
          + "<Default Extension=\"rels\""
          + " ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
          + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
          + "<Override PartName=\"/word/document.xml\" ContentType=\""
          + "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
          + "</Types>"
    },
    {
      "_rels/.rels",
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<Relationships"
          + " xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
          + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/"
          + "2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
          + "</Relationships>"
    },
    {
      "word/document.xml",
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<w:document"
          + " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
          + "<w:body><w:p><w:r><w:t>Exported by the dummy document converter.</w:t></w:r></w:p>"
          + "</w:body></w:document>"
    }
  };

  @Value("${sample.pdf:}")
  private String pdfPath;

  @Value("${sample.png:}")
  private String imagePath;

  /**
   * True if both sample.* paths are set and readable; logs a warning for each that isn't. Word
   * export needs no sample: the dummy writes a minimal DOCX itself.
   */
  public boolean hasReadableSamples() {
    boolean pdfOk = isReadableSample(pdfPath, "sample.pdf");
    boolean pngOk = isReadableSample(imagePath, "sample.png");
    return pdfOk && pngOk;
  }

  private boolean isReadableSample(String path, String propertyName) {
    if (StringUtils.isBlank(path)) {
      logger.warn("Dummy converter enabled but property '{}' is not set", propertyName);
      return false;
    }
    if (!Files.isReadable(Path.of(path))) {
      logger.warn("Dummy converter sample '{}' at [{}] is not readable", propertyName, path);
      return false;
    }
    return true;
  }

  @Override
  public ConversionResult convert(Convertible toConvert, String outputExtension) {
    return convert(toConvert, outputExtension, null);
  }

  @Override
  public ConversionResult convert(Convertible toConvert, String outputExtension, File outfile) {
    if (isToDocConversion(outputExtension)) {
      return returnExampleFile(pdfPath, "pdf", APPLICATION_PDF, outfile);
    } else if (isImageConversion(outputExtension)) {
      return returnExampleFile(imagePath, "png", IMAGE_X_PNG, outfile);
    } else if (isToWord(outputExtension)) {
      return writeMinimalDocx(outfile);
    }
    throw new UnsupportedOperationException("invalid extension:" + outputExtension);
  }

  private boolean isToWord(String outputExtension) {
    return outputExtension.equalsIgnoreCase("docx");
  }

  private ConversionResult writeMinimalDocx(File outfile) {
    try {
      if (outfile == null) {
        File secureTmpDir = IoUtils.createOrGetSecureTempDirectory().toFile();
        outfile = File.createTempFile("dummy-export", ".docx", secureTmpDir);
      }
      try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(outfile))) {
        for (String[] entry : MINIMAL_DOCX_ENTRIES) {
          zip.putNextEntry(new ZipEntry(entry[0]));
          zip.write(entry[1].getBytes(StandardCharsets.UTF_8));
          zip.closeEntry();
        }
      }
      return new ConversionResult(outfile, DOCX_MEDIA_TYPE);
    } catch (IOException e) {
      logger.warn("Error creating the dummy DOCX file.", e);
      return new ConversionResult(e.getMessage());
    }
  }

  private ConversionResult returnExampleFile(
      String path, String outputExtension, String mimeType, File outfile) {

    try (FileInputStream fis = new FileInputStream(path)) {
      if (outfile == null) {
        File secureTmpDir = IoUtils.createOrGetSecureTempDirectory().toFile();
        outfile =
            File.createTempFile(
                FilenameUtils.getBaseName(path), "." + outputExtension, secureTmpDir);
      }

      try (FileOutputStream fos = new FileOutputStream(outfile)) {
        IOUtils.copy(fis, fos);
      }
      return new ConversionResult(outfile, mimeType);
    } catch (IOException e) {
      logger.warn("Error creating temp file.", e);
      return new ConversionResult(e.getMessage());
    }
  }

  public void setPdfPath(String path) {
    this.pdfPath = path;
  }

  public void setImagePath(String imagePath) {
    this.imagePath = imagePath;
  }

  private boolean isImageConversion(String outputExtension) {
    return outputExtension.equalsIgnoreCase("png");
  }

  private boolean isToDocConversion(String outputExtension) {
    return outputExtension.equalsIgnoreCase("pdf") || outputExtension.equalsIgnoreCase("html");
  }

  @Override
  public boolean supportsConversion(Convertible from, String to) {
    String fromExtension = FilenameUtils.getExtension(from.getName());
    return (isImageConversion(to) || isToDocConversion(to) || isToWord(to))
        && (fromExtension.equalsIgnoreCase("doc")
            || fromExtension.equalsIgnoreCase("docx")
            || fromExtension.equalsIgnoreCase("odt")
            || fromExtension.equalsIgnoreCase("pdf")
            || fromExtension.equalsIgnoreCase("rtf")
            || fromExtension.equalsIgnoreCase("txt")
            || fromExtension.equalsIgnoreCase("html"));
  }
}
