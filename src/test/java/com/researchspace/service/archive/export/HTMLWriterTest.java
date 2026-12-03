package com.researchspace.service.archive.export;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.archive.ArchivalDocument;
import com.researchspace.export.stoichiometry.StoichiometryHtmlGenerator;
import com.researchspace.model.User;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.Record;
import java.io.Writer;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.context.Context;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HTMLWriterTest {

  private static final String STOICHIOMETRY_HTML =
      "<div data-stoichiometry-table=\"{&quot;id&quot;:1}\"></div>";

  @Mock private VelocityEngine velocity;
  @Mock private StoichiometryHtmlGenerator stoichiometryHtmlGenerator;
  @Mock private Record record;
  @InjectMocks private HTMLWriter writer;

  @TempDir Path outFolder;

  @Test
  void stoichiometryTablesUseTheArchiveLanguageAndReadAsTheOwner() throws Exception {
    User owner = new User("owner");
    Folder parent = new Folder();
    parent.setName("parent");
    when(record.getOwner()).thenReturn(owner);
    when(record.getOwnerParent()).thenReturn(Optional.of(parent));
    when(velocity.mergeTemplate(eq("documentView.vm"), eq("UTF-8"), any(Context.class), any()))
        .thenAnswer(
            invocation -> {
              invocation.getArgument(3, Writer.class).write(STOICHIOMETRY_HTML);
              return true;
            });
    when(stoichiometryHtmlGenerator.addStoichiometryLinks(anyString(), eq(owner), any()))
        .thenReturn("<html></html>");

    writer.writeExportObject(
        outFolder.resolve("doc.html").toFile(),
        new ExportedRecord(record, new ArchivalDocument()),
        Locale.GERMANY);

    verify(stoichiometryHtmlGenerator)
        .addStoichiometryLinks(anyString(), eq(owner), eq(Locale.GERMANY));
  }
}
