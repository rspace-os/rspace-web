package com.researchspace.service.archive.export;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import com.researchspace.archive.ArchivalDocument;
import com.researchspace.service.UserLocaleService;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.util.Locale;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HTMLWriterTest {

  @Mock private UserLocaleService userLocaleService;
  @InjectMocks private HTMLWriter writer;

  @TempDir File folder;

  @Test
  void renderingFailureFailsTheRecordExport() {
    // a document without a parent folder cannot get its parent link
    ExportedRecord exported = new ExportedRecord(TestFactory.createAnySD(), new ArchivalDocument());
    when(userLocaleService.getLocale()).thenReturn(Locale.UK);
    File outputFile = new File(folder, "doc.html");

    ExportFailureException failure =
        assertThrows(
            ExportFailureException.class, () -> writer.writeExportObject(outputFile, exported));
    assertInstanceOf(NoSuchElementException.class, failure.getCause());
    assertFalse(outputFile.exists());
  }
}
