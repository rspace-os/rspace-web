package com.researchspace.core.util.imageutils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.zxing.WriterException;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

public class BarcodeUtilsTest {

  @Test
  public void testBarcodeGeneration() throws WriterException, IOException {
    // short content barcode, default size
    BufferedImage shortContentBarcode = BarcodeUtils.generateBarcodeImage("SA1", null, null);
    assertNotNull(shortContentBarcode);
    assertEquals(78, shortContentBarcode.getWidth());
    assertEquals(150, shortContentBarcode.getHeight());

    File outputfile = Files.createTempFile("shortContentBarcode", ".png").toFile();
    ImageIO.write(shortContentBarcode, "png", outputfile);
    assertEquals(91, outputfile.length());

    // custom size
    shortContentBarcode = BarcodeUtils.generateBarcodeImage("SA1", 100, 200);
    assertNotNull(shortContentBarcode);
    assertEquals(100, shortContentBarcode.getWidth());
    assertEquals(200, shortContentBarcode.getHeight());

    outputfile = Files.createTempFile("shortContentBarcode2", ".png").toFile();
    ImageIO.write(shortContentBarcode, "png", outputfile);
    assertEquals(102, outputfile.length());

    // long barcode, default size
    BufferedImage longContentBarcode =
        BarcodeUtils.generateBarcodeImage("SS123456789012345678901234567890", null, null);
    assertNotNull(longContentBarcode);
    assertEquals(243, longContentBarcode.getWidth());
    assertEquals(150, longContentBarcode.getHeight());

    outputfile = Files.createTempFile("longContentBarcode", ".png").toFile();
    ImageIO.write(longContentBarcode, "png", outputfile);
    assertEquals(138, outputfile.length());

    IllegalArgumentException emptyBarcode =
        assertThrows(
            IllegalArgumentException.class,
            () -> BarcodeUtils.generateBarcodeImage("", null, null));
    assertEquals("validation.barcode.textRequired", emptyBarcode.getMessage());

    assertThrows(
        NullPointerException.class, () -> BarcodeUtils.generateBarcodeImage(null, null, null));
  }
}
