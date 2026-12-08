package com.researchspace.export.pdf;

import static com.researchspace.testutils.RSpaceTestUtils.setupVelocityWithTextFieldTemplates;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.Convertible;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.export.stoichiometry.StoichiometryHtmlGenerator;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.EcatImage;
import com.researchspace.model.User;
import com.researchspace.model.core.IRSpaceDoc;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserLocaleService;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.util.Collections;
import org.apache.commons.io.FileUtils;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.jetbrains.annotations.NotNull;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class MSWordProcessorTest {

  public static final String STOICHIOMETRY_HTML =
      "<html><div data-stoichiometry-table=\"{\"id\":1, \"revision\":null}\"></div></html>";
  public static final String EXTERNAL_WORKFLOW_HTML =
      "<html><body><div class='external-workflow-data'><table"
          + " class='external-workflow-table'><tbody><tr><td>Galaxy data</td></tr></tbody></table>"
          + "</div></body></html>";
  MSWordProcessor mswordExporter;
  @Mock DocumentConversionService converter;
  @Mock ImageRetrieverHelper imageRetriever;
  @Mock IRSpaceDoc rspaceDoc;
  @Mock private VelocityEngine velocityEngine;
  @Mock private StoichiometryHtmlGenerator stoichiometryHtmlGenerator;
  private RichTextUpdater rtupdater;
  private ExportToFileConfig cfg;
  @Mock private User exporter;
  private String htmlProcessed;
  private File outfile;
  private ExportProcessorInput input;
  private ConversionResult success;

  @BeforeEach
  public void setUp() throws Exception {
    cfg = getConfig();
    outfile = File.createTempFile("any", ".doc");
    success = new ConversionResult(outfile, "ms/word");
    input = getAnyHTML();
    mswordExporter = new MSWordProcessor();
    mswordExporter.setDocConverter(converter);
    mswordExporter.setImageHelper(imageRetriever);
    ReflectionTestUtils.setField(mswordExporter, "velocityEngine", velocityEngine);
    ReflectionTestUtils.setField(
        mswordExporter, "stoichiometryHtmlGenerator", stoichiometryHtmlGenerator);
    PdfHtmlGenerator pdfHtmlGenerator = new PdfHtmlGenerator(velocityEngine, null);
    ReflectionTestUtils.setField(
        pdfHtmlGenerator, "messages", new MessageSourceUtils(new JsonMessageSource()));
    ReflectionTestUtils.setField(mswordExporter, "pdfHtmlGenerator", pdfHtmlGenerator);
    ReflectionTestUtils.setField(mswordExporter, "userLocaleService", new UserLocaleService());
    ReflectionTestUtils.setField(
        mswordExporter, "messages", new MessageSourceUtils(new JsonMessageSource()));
    rtupdater = new RichTextUpdater();
    rtupdater.setVelocity(setupVelocityWithTextFieldTemplates());
    htmlProcessed = Jsoup.parse(STOICHIOMETRY_HTML).html();
  }

  @Test
  public void testSupportsFormat() {
    assertTrue(mswordExporter.supportsFormat(ExportFormat.WORD));
    assertFalse(mswordExporter.supportsFormat(ExportFormat.PDF));
  }

  @Test
  public void testMakeExportThrowsIAEIfExportFormatisPdf() throws IOException {
    cfg.setExportFormat("PDF");
    assertThrows(
        IllegalArgumentException.class,
        () -> mswordExporter.makeExport(outfile, input, rspaceDoc, cfg));
    verify(imageRetriever, Mockito.never())
        .getImageBytesFromImgSrc(Mockito.anyString(), any(ExportToFileConfig.class));
    verify(converter, never()).convert(any(Convertible.class), eq("doc"), eq(outfile));
  }

  @NotNull
  private ExportProcessorInput getAnyHTML() {
    return createAnyHTML();
  }

  @Test
  public void testMakeExportSimpleHappyCaseNoImages() throws IOException {
    returnSuccesfullExport(outfile, success);
    mswordExporter.makeExport(outfile, input, rspaceDoc, cfg);
    Mockito.verify(imageRetriever, never())
        .getImageBytesFromImgSrc(Mockito.anyString(), any(ExportToFileConfig.class));
    verify(converter, atMost(1)).convert(any(Convertible.class), eq("doc"), eq(outfile));
  }

  @Test
  public void testMakeExportAddsStyling() throws IOException {
    returnSuccesfullExport(outfile, success);
    mswordExporter.makeExport(outfile, input, rspaceDoc, cfg);
    verify(velocityEngine)
        .mergeTemplate(
            eq("doc/styles.vm"), eq("UTF-8"), any(VelocityContext.class), any(Writer.class));
  }

  private void returnSuccesfullExport(File outfile, ConversionResult success) {
    Mockito.when(converter.convert(any(Convertible.class), eq("doc"), eq(outfile)))
        .thenReturn(success);
  }

  @Test
  public void testStoichiometryExportIsAdded() throws IOException {
    when(stoichiometryHtmlGenerator.addStoichiometryLinks(eq(htmlProcessed), eq(exporter)))
        .thenReturn(htmlProcessed);
    returnSuccesfullExport(outfile, success);
    mswordExporter.makeExport(outfile, input, rspaceDoc, cfg);
    verify(stoichiometryHtmlGenerator, never())
        .addStoichiometryLinks(STOICHIOMETRY_HTML, cfg.getExporter());
    input = createStoichiometryHTML();
    success = new ConversionResult(outfile, "ms/word");
    returnSuccesfullExport(outfile, success);
    mswordExporter.makeExport(outfile, input, rspaceDoc, cfg);
    verify(stoichiometryHtmlGenerator).addStoichiometryLinks(htmlProcessed, cfg.getExporter());
  }

  @Test
  public void testExternalWorkflowExportIsPreparedForWordConversion() throws IOException {
    input = createExternalWorkflowHTML();
    returnSuccesfullExport(outfile, success);

    mswordExporter.makeExport(outfile, input, rspaceDoc, cfg);

    File htmlInput = new File(outfile.getParentFile(), outfile.getName().replace(".doc", ".html"));
    String wordInputHtml = FileUtils.readFileToString(htmlInput, "UTF-8");
    assertThat(wordInputHtml).contains("external-workflow-data");
    assertThat(wordInputHtml).contains("external-workflow-table");
    assertThat(wordInputHtml).contains("border=\"1\"");
    assertThat(wordInputHtml).contains("cellpadding=\"4\"");
    assertThat(wordInputHtml).contains("Galaxy data");
  }

  @Test
  public void testMakeExportWithImages() throws IOException {
    input = createAnyHTMLWithImage();
    when(converter.convert(any(Convertible.class), eq("doc"), eq(outfile))).thenReturn(success);
    when(imageRetriever.getImageBytesFromImgSrc(Mockito.anyString(), eq(cfg)))
        .thenReturn(new byte[] {1, 2, 3, 4});
    mswordExporter.makeExport(outfile, input, rspaceDoc, cfg);
    verify(imageRetriever, atMost(1))
        .getImageBytesFromImgSrc(Mockito.anyString(), any(ExportToFileConfig.class));
    verify(converter, atMost(1)).convert(any(Convertible.class), eq("doc"), eq(outfile));
  }

  @Test
  public void failedConversionThrowsCatalogMessageWithoutConverterDiagnostics() {
    returnSuccesfullExport(
        outfile, new ConversionResult("I/O error on POST http://converter.internal:8060/convert"));
    IOException thrown =
        assertThrows(
            IOException.class, () -> mswordExporter.makeExport(outfile, input, rspaceDoc, cfg));
    assertEquals("Document conversion failed.", thrown.getMessage());
    assertThat(thrown.getMessage()).doesNotContain("converter.internal");
  }

  @Test
  public void busyConverterKeepsItsLocalizedRetryMessage() {
    String busy = "The document converter is busy. Please try again in a moment.";
    returnSuccesfullExport(outfile, ConversionResult.busy(busy));
    IOException thrown =
        assertThrows(
            IOException.class, () -> mswordExporter.makeExport(outfile, input, rspaceDoc, cfg));
    assertEquals(busy, thrown.getMessage());
  }

  private ExportProcessorInput createAnyHTMLWithImage() {
    EcatImage image = TestFactory.createEcatImage(1L);
    String imgHtml = rtupdater.generateURLStringForEcatImageLink(image, 2 + "");
    return new ExportProcessorInput(imgHtml, Collections.emptyList(), null, null, null);
  }

  private ExportProcessorInput createAnyHTML() {
    return new ExportProcessorInput("<html/>", Collections.emptyList(), null, null, null);
  }

  private ExportProcessorInput createStoichiometryHTML() {
    return new ExportProcessorInput(STOICHIOMETRY_HTML, Collections.emptyList(), null, null, null);
  }

  private ExportProcessorInput createExternalWorkflowHTML() {
    return new ExportProcessorInput(
        EXTERNAL_WORKFLOW_HTML, Collections.emptyList(), null, null, null);
  }

  private ExportToFileConfig getConfig() {
    ExportToFileConfig cfg = new ExportToFileConfig();
    cfg.setExportFormat("WORD");
    cfg.setExporter(exporter);
    return cfg;
  }
}
