package com.researchspace.export.pdf;

import static com.researchspace.testutils.RSpaceTestUtils.loadTextResourceFromPdfDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lowagie.text.pdf.PRStream;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.researchspace.export.pdf.ImageRetrieverHelper.RetrievedImage;
import com.researchspace.model.User;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.UserExternalIdResolver;
import com.researchspace.testutils.TestRunnerController;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class PdfProcessorTest {

  @Mock private UserExternalIdResolver externalIdResolver;

  @Mock private HTMLUnicodeFontProcesser htmlUnicodeFontProcesser;

  @Mock private ImageRetrieverHelper imageRetrieverHelper;

  @Mock private PdfHtmlGenerator pdfHtmlGenerator;

  @Mock private HTMLUnicodeFontProcesser fontProcesser;

  // a spy, not a mock: @InjectMocks then passes the real PdfFontFiles, whose file paths the
  // font tests rely on
  @Spy private PdfFontFiles pdfFontFiles = new PdfFontFiles();

  @InjectMocks private PdfProcessor pdfProcessor;

  File outputFile;

  StructuredDocument document;

  ExportToFileConfig config;

  ExportProcessorInput exportProcessorInput;

  @BeforeAll
  public static void setup() throws Exception {
    TestRunnerController.ignoreIfFastRun();
  }

  @BeforeEach
  public void init() throws Exception {
    outputFile = createTempPdfFile();
    User user = new User();
    user.setFirstName("Some");
    user.setLastName("User");
    config = new ExportToFileConfig();
    config.setExporter(user);
  }

  /*
  The characters in these strings require unifont (for chinese), noto sans (for greek)
  and noto sans math fonts to be registered with the pdf processor, so we test that when these
  strings are present in the input, they also appear in the output pdf, and that each of the three
  fonts is embedded as a subset with its font file, so a silent fallback to a standard font fails
   */
  @Test
  public void outputNonAsciiCharactersTest() throws Exception {
    String htmlWithNonAsciiAlphabet = loadTextResourceFromPdfDir("DocWithNonStandardChars.html");
    exportProcessorInput =
        new ExportProcessorInput(
            htmlWithNonAsciiAlphabet,
            Collections.emptyList(),
            new RevisionInfo(),
            Collections.emptyList(),
            Collections.emptySet());

    when(pdfHtmlGenerator.prepareHtml(any(), any(), any())).thenReturn(htmlWithNonAsciiAlphabet);

    pdfProcessor.makeExport(outputFile, exportProcessorInput, document, config);
    String output = readPdfContent(outputFile);

    assertThat(output).contains("一些测试文本", "κάποιο δοκιμαστικό κείμενο", "∑∆∏πφ");
    Map<String, Integer> fontFileSizes = embeddedTrueTypeFontFileSizes(outputFile);
    for (String font : List.of("UnifontMedium", "NotoSans", "NotoSansMath-Regular")) {
      assertThat(fontFileSizes)
          .as("embedded font file for %s", font)
          .anySatisfy(
              (name, size) -> {
                assertThat(name).endsWith("+" + font);
                assertThat(size).isPositive();
              });
    }
  }

  // RSDEV-2066: fonts are registered by file path, so OpenPDF does not re-read them per document
  @Test
  public void fontsAreNotReadFromTheClasspathPerDocument() throws Exception {
    String html = loadTextResourceFromPdfDir("DocWithNonStandardChars.html");
    when(pdfHtmlGenerator.prepareHtml(any(), any(), any())).thenReturn(html);
    Thread thread = Thread.currentThread();
    ClassLoader original = thread.getContextClassLoader();
    FontReadCountingClassLoader countingLoader = new FontReadCountingClassLoader(original);
    thread.setContextClassLoader(countingLoader);
    try {
      pdfProcessor.makeExport(createTempPdfFile(), inputFor(html), document, config);
      countingLoader.fontReads.set(0);

      pdfProcessor.makeExport(createTempPdfFile(), inputFor(html), document, config);

      assertEquals(0, countingLoader.fontReads.get());
    } finally {
      thread.setContextClassLoader(original);
    }
  }

  private static class FontReadCountingClassLoader extends ClassLoader {
    private final AtomicInteger fontReads = new AtomicInteger();

    FontReadCountingClassLoader(ClassLoader parent) {
      super(parent);
    }

    @Override
    public InputStream getResourceAsStream(String name) {
      if (name.endsWith(".ttf")) {
        fontReads.incrementAndGet();
      }
      return super.getResourceAsStream(name);
    }
  }

  @Test
  public void concatenatesFiles() throws Exception {
    String output = concatTwoDocuments();
    assertThat(output).contains("This is document 1.");
    assertThat(output).contains("This is document 2.");
  }

  private String concatTwoDocuments() throws Exception {
    // create 2 pdf docs then concatenate and verify the output doc contains the 2 inputs
    String doc1Html = loadTextResourceFromPdfDir("doc1.html");
    ExportProcessorInput exportProcessorInput1 =
        new ExportProcessorInput(
            doc1Html,
            Collections.emptyList(),
            new RevisionInfo(),
            Collections.emptyList(),
            Collections.emptySet());

    File pdfDoc1 = createTempPdfFile();
    when(pdfHtmlGenerator.prepareHtml(any(), any(), any())).thenReturn(doc1Html);
    pdfProcessor.makeExport(pdfDoc1, exportProcessorInput1, document, config);

    String doc2Html = loadTextResourceFromPdfDir("doc2.html");
    ExportProcessorInput exportProcessorInput2 =
        new ExportProcessorInput(
            doc2Html,
            Collections.emptyList(),
            new RevisionInfo(),
            Collections.emptyList(),
            Collections.emptySet());
    File pdfDoc2 = createTempPdfFile();
    when(pdfHtmlGenerator.prepareHtml(any(), any(), any())).thenReturn(doc2Html);
    pdfProcessor.makeExport(pdfDoc2, exportProcessorInput2, document, config);

    List<File> filesToConcatenate = List.of(pdfDoc1, pdfDoc2);
    pdfProcessor.concatenateExportedFilesIntoOne(outputFile, filesToConcatenate, config);
    return readPdfContent(outputFile);
  }

  @Test
  public void testPageNumbersRestartedEachDoc() throws Exception {
    concatTwoDocuments();

    // config has start page reset to 0 i.e. next doc would begin at page 1, which is the default
    assertEquals(0, config.getStartPage());
  }

  @Test
  public void testPageNumbersContiguous() throws Exception {
    config.setRestartPageNumberPerDoc(false);
    concatTwoDocuments();

    // config has start page as page 3 i.e. next doc would begin at page 4, since the config
    // property to restart the page number on each doc is set to false
    assertEquals(3, config.getStartPage());
  }

  // RSDEV-2089: export A must keep its own config even when export B renders while A is mid-way
  @Test
  public void concurrentExportsEachUseTheirOwnConfig() throws Exception {
    String srcA1 = "/image/getImage/1-1/1";
    String srcA2 = "/image/getImage/1-2/1";
    String htmlA = htmlWithImages(srcA1, srcA2);
    String htmlB = htmlWithImages("/image/getImage/1-3/1", "/image/getImage/1-4/1");
    ExportToFileConfig configA = configNamed("export A");
    ExportToFileConfig configB = configNamed("export B");
    ExportProcessorInput inputA = inputFor(htmlA);
    ExportProcessorInput inputB = inputFor(htmlB);
    when(pdfHtmlGenerator.prepareHtml(any(), any(), same(configA))).thenReturn(htmlA);
    when(pdfHtmlGenerator.prepareHtml(any(), any(), same(configB))).thenReturn(htmlB);

    byte[] png = png();
    CountDownLatch aEntered = new CountDownLatch(1);
    CountDownLatch bDone = new CountDownLatch(1);
    AtomicBoolean firstLookupOfA = new AtomicBoolean(true);
    when(imageRetrieverHelper.retrieveImage(anyString(), any()))
        .thenAnswer(
            inv -> {
              if (srcA1.equals(inv.getArgument(0)) && firstLookupOfA.getAndSet(false)) {
                aEntered.countDown();
                assertTrue(bDone.await(10, TimeUnit.SECONDS), "export B did not finish");
              }
              return new RetrievedImage(png, false);
            });

    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> exportA =
          executor.submit(
              () -> {
                pdfProcessor.makeExport(createTempPdfFile(), inputA, document, configA);
                return null;
              });
      assertTrue(aEntered.await(10, TimeUnit.SECONDS), "export A did not reach its first image");
      Future<?> exportB =
          executor.submit(
              () -> {
                try {
                  pdfProcessor.makeExport(createTempPdfFile(), inputB, document, configB);
                } finally {
                  bDone.countDown();
                }
                return null;
              });
      exportB.get(30, TimeUnit.SECONDS);
      exportA.get(30, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }

    verify(imageRetrieverHelper).retrieveImage(eq(srcA2), same(configA));
    verify(imageRetrieverHelper, never()).retrieveImage(eq(srcA2), same(configB));
  }

  private ExportToFileConfig configNamed(String exportName) {
    ExportToFileConfig exportConfig = new ExportToFileConfig();
    exportConfig.setExporter(config.getExporter());
    exportConfig.setExportName(exportName);
    return exportConfig;
  }

  private static ExportProcessorInput inputFor(String html) {
    return new ExportProcessorInput(
        html,
        Collections.emptyList(),
        new RevisionInfo(),
        Collections.emptyList(),
        Collections.emptySet());
  }

  private static String htmlWithImages(String src1, String src2) {
    return "<html><head></head><body><p>Images</p><img src=\""
        + src1
        + "\" /><img src=\""
        + src2
        + "\" /></body></html>";
  }

  private static byte[] png() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", out);
    return out.toByteArray();
  }

  private String readPdfContent(File outFile) throws IOException {
    PdfReader reader = new PdfReader(outFile.getAbsolutePath());
    PdfTextExtractor textExtractor = new PdfTextExtractor(reader);
    StringBuilder content = new StringBuilder();
    for (int i = 1; i <= reader.getNumberOfPages(); i++) {
      content.append(textExtractor.getTextFromPage(i));
    }
    return content.toString();
  }

  // base font name -> length of the /FontFile2 stream in its descriptor, per TrueType CID font
  private static Map<String, Integer> embeddedTrueTypeFontFileSizes(File pdf) throws IOException {
    PdfReader reader = new PdfReader(pdf.getAbsolutePath());
    try {
      Map<String, Integer> sizes = new HashMap<>();
      for (int i = 1; i < reader.getXrefSize(); i++) {
        if (reader.getPdfObject(i) instanceof PdfDictionary dict
            && PdfName.FONT.equals(dict.getAsName(PdfName.TYPE))
            && PdfName.CIDFONTTYPE2.equals(dict.getAsName(PdfName.SUBTYPE))) {
          PdfDictionary descriptor = dict.getAsDict(PdfName.FONTDESCRIPTOR);
          int size =
              descriptor != null
                      && PdfReader.getPdfObject(descriptor.get(PdfName.FONTFILE2))
                          instanceof PRStream stream
                  ? PdfReader.getStreamBytesRaw(stream).length
                  : 0;
          sizes.put(PdfName.decodeName(dict.getAsName(PdfName.BASEFONT).toString()), size);
        }
      }
      return sizes;
    } finally {
      reader.close();
    }
  }

  private File createTempPdfFile() throws IOException {
    return File.createTempFile("pdftesst", ".pdf");
  }
}
