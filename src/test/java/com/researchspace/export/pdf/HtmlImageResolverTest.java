package com.researchspace.export.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.researchspace.export.pdf.ImageRetrieverHelper.RetrievedImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Element;
import org.xhtmlrenderer.extend.ReplacedElement;
import org.xhtmlrenderer.layout.LayoutContext;
import org.xhtmlrenderer.render.BlockBox;

@ExtendWith(MockitoExtension.class)
class HtmlImageResolverTest {

  private static final String SRC = "/image/getImage/1-2/3";
  private static final int DOTS_PER_PIXEL = 20;

  @Mock private ImageRetrieverHelper imageRetrieverHelper;
  @Mock private LayoutContext layoutContext;
  @Mock private BlockBox blockBox;

  @InjectMocks private HtmlImageResolver resolver;

  // RSDEV-1014: chemistry images exported with width="90%" overflowed the PDF page
  @Test
  void scalesRetrievedImageToCssWidthKeepingAspectRatio() throws Exception {
    ExportToFileConfig config = new ExportToFileConfig();
    resolver.setExportConfig(config);
    resolver.setDotsPerPixel(1);
    when(blockBox.getElement()).thenReturn(img(SRC));
    when(imageRetrieverHelper.retrieveImage(SRC, config))
        .thenReturn(new RetrievedImage(png(400, 200), false));

    ReplacedElement replaced =
        resolver.createReplacedElement(layoutContext, blockBox, null, 100, -1);

    assertEquals(100, replaced.getIntrinsicWidth());
    assertEquals(50, replaced.getIntrinsicHeight());
  }

  @ParameterizedTest(name = "originalOfExcludedAnnotation={0}")
  @CsvSource({
    // the square original of an excluded annotation keeps its proportions inside the canvas box
    "true, 350, 350, 350, 350",
    // annotations, sketches and placeholders for unreadable images keep filling the box
    "false, 400, 400, 525, 350",
  })
  void fitsOnlyARetrievedOriginalOfAnExcludedAnnotationInsideItsCanvasBox(
      boolean originalOfExcludedAnnotation,
      int retrievedWidth,
      int retrievedHeight,
      int expectedWidth,
      int expectedHeight)
      throws IOException, ParserConfigurationException {
    String src = "/image/getAnnotation/5/1";
    ExportToFileConfig config = new ExportToFileConfig();
    resolver.setExportConfig(config);
    resolver.setDotsPerPixel(DOTS_PER_PIXEL);
    when(blockBox.getElement()).thenReturn(img(src));
    when(imageRetrieverHelper.retrieveImage(src, config))
        .thenReturn(
            new RetrievedImage(png(retrievedWidth, retrievedHeight), originalOfExcludedAnnotation));

    ReplacedElement element =
        resolver.createReplacedElement(
            layoutContext, blockBox, null, 525 * DOTS_PER_PIXEL, 350 * DOTS_PER_PIXEL);

    assertEquals(expectedWidth * DOTS_PER_PIXEL, element.getIntrinsicWidth());
    assertEquals(expectedHeight * DOTS_PER_PIXEL, element.getIntrinsicHeight());
  }

  private static Element img(String src) throws ParserConfigurationException {
    Element img =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .newDocument()
            .createElement("img");
    img.setAttribute("src", src);
    return img;
  }

  private static byte[] png(int width, int height) throws IOException {
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
      return out.toByteArray();
    }
  }
}
