package com.researchspace.document.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.documentconversion.spi.ConversionFailedException;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.model.User;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.FolderManager;
import com.researchspace.testutils.TestFactory;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MSWordImporterTest {

  @Mock DocumentConversionService converter;
  @Mock RSpaceDocumentCreator creator;
  @Mock FolderManager folderMgr;

  private MSWordImporter importer;
  private User user;
  private Folder target;
  private File conversionFolder;
  private File inputFile;

  @BeforeEach
  void setUp() {
    importer = new MSWordImporter(converter);
    importer.setCreator(creator);
    importer.setFolderMgr(folderMgr);
    user = TestFactory.createAnyUser("any");
    target = TestFactory.createAFolder("target", user);
  }

  @Test
  void createDeletesConversionFolderAfterSuccess() throws Exception {
    converterWritesHtml();
    StructuredDocument doc = TestFactory.createAnySD();
    when(creator.create(any(), eq(target), isNull(), eq("my doc"), eq(user))).thenReturn(doc);

    BaseRecord created = importer.create(wordFile(), user, target, null, "my doc.docx");

    assertSame(doc, created);
    assertEquals(conversionFolder, inputFile.getParentFile());
    assertFalse(conversionFolder.exists());
  }

  @Test
  void createDeletesConversionFolderWhenCreatorThrows() throws Exception {
    converterWritesHtml();
    when(creator.create(any(), eq(target), isNull(), eq("my doc"), eq(user)))
        .thenThrow(new IOException("creation failed"));

    assertThrows(
        IOException.class, () -> importer.create(wordFile(), user, target, null, "my doc.docx"));

    assertFalse(conversionFolder.exists());
  }

  @Test
  void keepsConversionFolderWhenConversionFails() throws Exception {
    when(converter.convert(any(), eq("html"), any(File.class)))
        .thenAnswer(
            inv -> {
              recordPaths(inv.getArgument(0), inv.getArgument(2));
              return new ConversionResult("conversion failed");
            });

    assertThrows(
        IllegalStateException.class,
        () -> importer.create(wordFile(), user, target, null, "my doc.docx"));

    // a timed-out async conversion can return a failed result while its worker still runs
    assertTrue(inputFile.exists());
    FileUtils.deleteDirectory(conversionFolder);
    verifyNoInteractions(creator);
  }

  @Test
  void deletesConversionFolderWhenNoConverterSupportsFile() throws Exception {
    UnsupportedOperationException unsupported = new UnsupportedOperationException("no converter");
    when(converter.convert(any(), eq("html"), any(File.class)))
        .thenAnswer(
            inv -> {
              recordPaths(inv.getArgument(0), inv.getArgument(2));
              throw unsupported;
            });

    UnsupportedOperationException thrown =
        assertThrows(
            UnsupportedOperationException.class,
            () -> importer.create(wordFile(), user, target, null, "my doc.docx"));

    assertSame(unsupported, thrown);
    assertFalse(conversionFolder.exists());
  }

  @Test
  void deletesConversionFolderWhenInputCopyFails() throws Exception {
    String docName = "copyFails" + UUID.randomUUID().toString().replace("-", "");
    InputStream unreadable =
        new InputStream() {
          @Override
          public int read() throws IOException {
            throw new IOException("read failed");
          }
        };

    assertThrows(
        IOException.class,
        () -> importer.create(unreadable, user, target, null, docName + ".docx"));

    verifyNoInteractions(converter);
    Path tmpDir = Path.of(System.getProperty("java.io.tmpdir"));
    try (Stream<Path> secureDirs = Files.list(tmpDir)) {
      for (Path secureDir :
          secureDirs.filter(p -> p.getFileName().toString().startsWith("rspaceTmp")).toList()) {
        try (Stream<Path> leftovers = Files.list(secureDir)) {
          assertTrue(
              leftovers.noneMatch(p -> p.getFileName().toString().startsWith(docName)),
              "conversion folder left in " + secureDir);
        }
      }
    }
  }

  @Test
  void keepsConversionFolderWhenConverterThrows() throws Exception {
    when(converter.convert(any(), eq("html"), any(File.class)))
        .thenAnswer(
            inv -> {
              recordPaths(inv.getArgument(0), inv.getArgument(2));
              throw new ConversionFailedException("timed out", new Exception());
            });

    assertThrows(
        ConversionFailedException.class,
        () -> importer.create(wordFile(), user, target, null, "my doc.docx"));

    // an abandoned async conversion may still use the folder, so it is left in place
    assertTrue(inputFile.exists());
    FileUtils.deleteDirectory(conversionFolder);
  }

  @Test
  void replaceDeletesConversionFolder() throws Exception {
    converterWritesHtml();
    StructuredDocument doc = TestFactory.createAnySD();
    when(creator.replace(eq(5L), any(), eq("my doc"), eq(user))).thenReturn(doc);

    BaseRecord replaced = importer.replace(wordFile(), user, 5L, "my doc.docx");

    assertSame(doc, replaced);
    assertFalse(conversionFolder.exists());
  }

  private void converterWritesHtml() {
    when(converter.convert(any(), eq("html"), any(File.class)))
        .thenAnswer(
            inv -> {
              File outfile = inv.getArgument(2);
              recordPaths(inv.getArgument(0), outfile);
              FileUtils.write(outfile, "<p>converted</p>", StandardCharsets.UTF_8);
              return new ConversionResult(outfile, "text/html");
            });
  }

  private void recordPaths(Convertible input, File outfile) {
    inputFile = new File(URI.create(input.getFileUri()));
    conversionFolder = outfile.getParentFile();
    assertTrue(inputFile.exists());
  }

  private InputStream wordFile() {
    return new ByteArrayInputStream("word content".getBytes(StandardCharsets.UTF_8));
  }
}
