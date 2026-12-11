package com.researchspace.core.util.imageutils;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.researchspace.model.field.LocalizedIllegalArgumentException;
import com.researchspace.model.field.LocalizedNullPointerException;
import java.awt.image.BufferedImage;

public class BarcodeUtils {

  /** Maximum width or height for generated barcode images. */
  public static final int MAX_IMAGE_DIMENSION = 2000;

  private static final int DEFAULT_BARCODE_HEIGHT = 150;

  /** Generates one-dimentional barcode image in CODE_128 format. */
  public static BufferedImage generateBarcodeImage(
      String barcodeText, Integer width, Integer height) throws WriterException {
    validateText(barcodeText, "validation.barcode.textRequired");
    validateDimensions(width, height);

    int minimalWidth = width != null ? width : 0;
    int minimalHeight = height != null ? height : DEFAULT_BARCODE_HEIGHT;

    Code128Writer barcodeWriter = new Code128Writer();
    if (!barcodeFitsWithinMaximumWidth(barcodeText)) {
      throw new LocalizedIllegalArgumentException(
          "validation.barcode.contentTooLong", MAX_IMAGE_DIMENSION);
    }
    BitMatrix bitMatrix =
        barcodeWriter.encode(barcodeText, BarcodeFormat.CODE_128, minimalWidth, minimalHeight);

    return MatrixToImageWriter.toBufferedImage(bitMatrix);
  }

  /** Generates two-dimensional QR barcode. */
  public static BufferedImage generateQRCodeImage(String barcodeText, Integer width, Integer height)
      throws WriterException {
    validateText(barcodeText, "validation.barcode.qrTextRequired");
    validateDimensions(width, height);

    int minimalWidth = width != null ? width : DEFAULT_BARCODE_HEIGHT;
    int minimalHeight = height != null ? height : DEFAULT_BARCODE_HEIGHT;

    QRCodeWriter barcodeWriter = new QRCodeWriter();
    BitMatrix bitMatrix =
        barcodeWriter.encode(barcodeText, BarcodeFormat.QR_CODE, minimalWidth, minimalHeight);

    return MatrixToImageWriter.toBufferedImage(bitMatrix);
  }

  private static void validateDimensions(Integer width, Integer height) {
    if (width != null && width > MAX_IMAGE_DIMENSION) {
      throw new LocalizedIllegalArgumentException(
          "validation.barcode.widthAboveMaximum", MAX_IMAGE_DIMENSION);
    }
    if (height != null && height > MAX_IMAGE_DIMENSION) {
      throw new LocalizedIllegalArgumentException(
          "validation.barcode.heightAboveMaximum", MAX_IMAGE_DIMENSION);
    }
  }

  /** Returns whether CODE_128 can encode the text without exceeding the image-width limit. */
  public static boolean barcodeFitsWithinMaximumWidth(String barcodeText) {
    validateText(barcodeText, "validation.barcode.textRequired");
    Code128Writer barcodeWriter = new Code128Writer();
    int encodedWidth = barcodeWriter.encode(barcodeText).length + barcodeWriter.getDefaultMargin();
    return encodedWidth <= MAX_IMAGE_DIMENSION;
  }

  private static void validateText(String barcodeText, String messageCode) {
    if (barcodeText == null) {
      throw new LocalizedNullPointerException(messageCode);
    }
    if (barcodeText.isEmpty()) {
      throw new LocalizedIllegalArgumentException(messageCode);
    }
  }
}
