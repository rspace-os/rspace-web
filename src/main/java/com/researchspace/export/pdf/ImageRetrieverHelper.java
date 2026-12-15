package com.researchspace.export.pdf;

import java.io.IOException;

public interface ImageRetrieverHelper {

  /**
   * Bytes retrieved for an img src.
   *
   * @param bytes the image, or a placeholder image if it could not be read
   * @param originalOfExcludedAnnotation true only when the src is an image annotation, the export
   *     excludes annotations, and the bytes are the annotated image's original rather than a
   *     placeholder
   */
  record RetrievedImage(byte[] bytes, boolean originalOfExcludedAnnotation) {}

  /**
   * Given an img src tag from an RSpace document, will retrieve it as a byte [].
   *
   * @param imgSrcValue
   * @param exportConfig
   * @return
   */
  default byte[] getImageBytesFromImgSrc(String imgSrcValue, ExportToFileConfig exportConfig)
      throws IOException {
    return retrieveImage(imgSrcValue, exportConfig).bytes();
  }

  /**
   * Given an img src tag from an RSpace document, retrieves its bytes and says whether they are the
   * original of an annotation the export excludes.
   */
  RetrievedImage retrieveImage(String imgSrcValue, ExportToFileConfig exportConfig)
      throws IOException;
}
