package com.researchspace.export.pdf;

import com.lowagie.text.BadElementException;
import com.lowagie.text.Image;
import com.researchspace.export.pdf.ImageRetrieverHelper.RetrievedImage;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.Element;
import org.xhtmlrenderer.extend.FSImage;
import org.xhtmlrenderer.extend.ReplacedElement;
import org.xhtmlrenderer.extend.ReplacedElementFactory;
import org.xhtmlrenderer.extend.UserAgentCallback;
import org.xhtmlrenderer.layout.LayoutContext;
import org.xhtmlrenderer.pdf.ITextFSImage;
import org.xhtmlrenderer.pdf.ITextImageElement;
import org.xhtmlrenderer.render.BlockBox;
import org.xhtmlrenderer.simple.extend.FormSubmissionListener;

/**
 * When an img tag such as <img src="a/path/img.png"> is encountered, replace with the bytes of the
 * image at "a/path/img.png"
 */
@Slf4j
public class HtmlImageResolver implements ReplacedElementFactory {

  private final ImageRetrieverHelper imageRetrieverHelper;

  private final ReplacedElementFactory superFactory;

  private final int dotsPerPixel;

  private final ExportToFileConfig exportConfig;

  /**
   * One resolver per rendered document: the export config, the renderer's own factory and its
   * resolution belong to that document, so concurrent exports never share them.
   */
  public HtmlImageResolver(
      ImageRetrieverHelper imageRetrieverHelper,
      ReplacedElementFactory superFactory,
      int dotsPerPixel,
      ExportToFileConfig exportConfig) {
    this.imageRetrieverHelper = imageRetrieverHelper;
    this.superFactory = superFactory;
    this.dotsPerPixel = dotsPerPixel;
    this.exportConfig = exportConfig;
  }

  @Override
  public ReplacedElement createReplacedElement(
      LayoutContext layoutContext,
      BlockBox blockBox,
      UserAgentCallback userAgentCallback,
      int cssWidth,
      int cssHeight) {
    Element element = blockBox.getElement();

    if (element == null) {
      return null;
    }

    String nodeName = element.getNodeName();
    if ("img".equals(nodeName)) {
      if (!element.hasAttribute("src")) {
        log.warn("An img element is missing a `src` attribute so cannot locate image.");
        return null;
      }

      String src = element.getAttribute("src");
      if (src.startsWith("data:image/")) {
        if (src.contains(";base64,")) {
          // tinymce seems to allow encoded images with spaces (which it must strip out) which
          // aren't valid in base64, so remove any spaces.
          element.setAttribute("src", src.replaceAll("\\s", ""));
        }
        // image is already embedded so does not need to be retrieved
        return this.superFactory.createReplacedElement(
            layoutContext, blockBox, userAgentCallback, cssWidth, cssHeight);
      }

      try {
        RetrievedImage retrieved = imageRetrieverHelper.retrieveImage(src, exportConfig);
        if (retrieved.bytes() == null) {
          return null;
        }
        final Image image = Image.getInstance(retrieved.bytes());
        // Decided by the retrieval itself, so a placeholder keeps the stretched sizing and another
        // export changing the shared config meanwhile can't change the decision.
        if (retrieved.originalOfExcludedAnnotation() && cssWidth > 0 && cssHeight > 0) {
          // the CSS box has the annotation canvas's proportions, so fit the original inside it
          image.scaleToFit(cssWidth, cssHeight);
          return new ITextImageElement(new ITextFSImage(image));
        }
        image.scaleAbsolute(
            image.getPlainWidth() * dotsPerPixel, image.getPlainHeight() * dotsPerPixel);
        FSImage fsImage = new ITextFSImage(image);
        if ((cssWidth != -1) || (cssHeight != -1)) {
          // FSImage is immutable: scale() returns a new image rather than resizing this one.
          fsImage = fsImage.scale(cssWidth, cssHeight);
        }
        return new ITextImageElement(fsImage);
      } catch (IOException | BadElementException e) {
        log.warn(String.format("Problem adding image %s to pdf.", src), e);
        return null;
      }
    }
    return this.superFactory.createReplacedElement(
        layoutContext, blockBox, userAgentCallback, cssWidth, cssHeight);
  }

  @Override
  public void reset() {
    this.superFactory.reset();
  }

  @Override
  public void remove(Element e) {
    this.superFactory.remove(e);
  }

  @Override
  public void setFormSubmissionListener(FormSubmissionListener listener) {
    this.superFactory.setFormSubmissionListener(listener);
  }
}
