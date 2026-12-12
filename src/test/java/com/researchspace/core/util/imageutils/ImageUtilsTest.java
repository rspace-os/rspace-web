package com.researchspace.core.util.imageutils;

import static com.researchspace.core.util.imageutils.ImageUtils.canScaleBySampling;
import static com.researchspace.core.util.imageutils.ImageUtils.convertTiffToPng;
import static com.researchspace.core.util.imageutils.ImageUtils.createThumbnail;
import static com.researchspace.core.util.imageutils.ImageUtils.getBufferedImageFromInputImageStream;
import static com.researchspace.core.util.imageutils.ImageUtils.getBufferedImageFromTiffFile;
import static com.researchspace.core.util.imageutils.ImageUtils.getBufferedImageFromUploadedFile;
import static com.researchspace.core.util.imageutils.ImageUtils.isTiff;
import static com.researchspace.core.util.imageutils.ImageUtils.scaleBySampling;
import static java.io.File.createTempFile;
import static org.apache.commons.io.FileUtils.getTempDirectory;
import static org.apache.commons.io.FileUtils.openInputStream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

import com.researchspace.core.util.RSpaceCoreTestUtils;
import com.researchspace.model.field.LocalizedIOException;
import ij.io.FileSaver;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockedConstruction;

public class ImageUtilsTest {

  @Mock IMultipartFile multipartFile;
  String tiffFile = "src/test/resources/Picture1.tiff";
  String pngfile = "src/test/resources/Picture1.png";

  @BeforeEach
  public void setUp() throws Exception {
    openMocks(this);
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void getImageFromTiff() throws IOException {
    final FileInputStream is = FileUtils.openInputStream(new File(tiffFile));
    assertNotNull(getBufferedImageFromUploadedFile("tiff", is));
  }

  @Test
  public void nullHandlingOfInputStreamsThrowsIAE() throws IOException {
    assertThrows(IllegalArgumentException.class, () -> ImageIO.createImageInputStream(null));
    assertThrows(IllegalArgumentException.class, () -> ImageIO.getImageReaders(null));
  }

  @Test
  public void getImageFromMultipartFile() throws IOException {
    final FileInputStream is = openInputStream(new File(pngfile));
    when(multipartFile.getInputStream()).thenReturn(is);
    when(multipartFile.getOriginalFilename()).thenReturn("Picture1.png");
    assertNotNull(getBufferedImageFromUploadedFile(multipartFile));
    verify(multipartFile, atLeastOnce()).getInputStream();
    verify(multipartFile, atLeastOnce()).getOriginalFilename();
  }

  @Test
  public void scale() throws IOException {
    final InputStream is = getInputStreamToResource("Picture1.png");
    final InputStream is2 = getInputStreamToResource("Picture1.png");

    BufferedImage original = getBufferedImageFromInputImageStream(is).get();
    final int MAX_WIDTH = 120;
    assertThat(original.getWidth()).isGreaterThan(MAX_WIDTH);
    BufferedImage scaled = ImageUtils.scale(is2, MAX_WIDTH, "png").get();
    assertThat(scaled.getWidth()).isLessThanOrEqualTo(MAX_WIDTH);
    is.close();
    is2.close();
  }

  private InputStream getInputStreamToResource(String string) throws IOException {
    String file = "src/test/resources/Picture1.png";
    final FileInputStream is = FileUtils.openInputStream(new File(file));
    return is;
  }

  @Test
  public void thumbnailThrowsIAEIfDimensionsNotValid() throws IOException {
    final InputStream is = getInputStreamToResource("Picture1.png");
    BufferedImage original = getBufferedImageFromInputImageStream(is).get();
    is.close();
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    assertThrows(
        IllegalArgumentException.class, () -> createThumbnail(original, 0, 0, output, "png"));
  }

  @Test
  public void creatThumbnail() throws IOException {
    final InputStream is = getInputStreamToResource("Picture1.png");
    BufferedImage original = getBufferedImageFromInputImageStream(is).get();
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    createThumbnail(original, 24, 24, baos, "png");
    is.close();
    assertThat(baos.toByteArray()).hasSizeGreaterThan(0);
  }

  @Test
  public void isTiffByName() {
    assertTrue(isTiff("tiff"));
    assertTrue(isTiff("tif"));
    assertTrue(isTiff("tIff")); // case insensitive
  }

  @Test
  public void convertTiffToPngArgValidation() throws Exception {
    final File outFolder = getTempDirectory();
    IllegalArgumentException nullFile =
        assertThrows(IllegalArgumentException.class, () -> convertTiffToPng(null, outFolder, null));
    assertEquals("validation.imageConversion.filesRequired", nullFile.getMessage());

    IllegalArgumentException unreadableFile =
        assertThrows(
            IllegalArgumentException.class,
            () -> convertTiffToPng(new File(tiffFile + ".missing"), outFolder, null));
    assertEquals("validation.imageConversion.sourceUnreadable", unreadableFile.getMessage());

    // is not a tiff!
    File png = new File(pngfile);
    IllegalArgumentException notTiff =
        assertThrows(IllegalArgumentException.class, () -> convertTiffToPng(png, outFolder, null));
    assertEquals("validation.imageConversion.sourceNotTiff", notTiff.getMessage());
    // outfolder is not a folder
    File tiff = new File(tiffFile);
    File nonFolder = createTempFile("any", "any");
    IllegalArgumentException invalidDestination =
        assertThrows(IllegalArgumentException.class, () -> convertTiffToPng(tiff, nonFolder, null));
    assertEquals("validation.imageConversion.destinationInvalid", invalidDestination.getMessage());
  }

  @Test
  public void convertTiffToPngReportsSaveFailure(@TempDir Path tempDirectory) throws Exception {
    try (MockedConstruction<FileSaver> savers = mockConstruction(FileSaver.class)) {
      LocalizedIOException conversionFailure =
          assertThrows(
              LocalizedIOException.class,
              () -> convertTiffToPng(new File(tiffFile), tempDirectory.toFile(), "blocked"));
      assertEquals("validation.imageConversion.conversionFailed", conversionFailure.getMessage());
      verify(savers.constructed().get(0))
          .saveAsPng(tempDirectory.resolve("blocked.png").toString());
    }
  }

  @Test
  public void convertTffToPng() throws Exception {
    final File outFolder = FileUtils.getTempDirectory();
    // default name
    File newpngFile = convertTiffToPng(new File(tiffFile), outFolder, null);
    assertThat(newpngFile).exists();
    assertTrue(newpngFile.getName().equals("Picture1.png"));
    // specified name
    newpngFile = convertTiffToPng(new File(tiffFile), outFolder, "xyz");
    assertThat(newpngFile).exists();
    assertTrue(newpngFile.getName().equals("xyz.png"));
    // specified name wth spaces is ok
    newpngFile = convertTiffToPng(new File(tiffFile), outFolder, "xyz 123 abc");
    assertThat(newpngFile).exists();
    assertTrue(newpngFile.getName().equals("xyz 123 abc.png"));
  }

  @Test
  @DisplayName("Invalid tiff returns empty optional")
  public void badTiff() throws IOException {
    File f = RSpaceCoreTestUtils.getResource("testImages/ImageJError.tiff");
    assertThat(getBufferedImageFromTiffFile(f)).isNotPresent();
  }

  @Test
  @DisplayName("Rescale image by sampling")
  public void sampledScale() throws Exception {
    FileInputStream fin = new FileInputStream(RSpaceCoreTestUtils.getResource("Picture1.png"));
    assertTrue(canScaleBySampling(fin));
    fin.close();
    fin = new FileInputStream(RSpaceCoreTestUtils.getResource("Picture1.png"));
    BufferedImage img = scaleBySampling(fin, ImageUtils.MAX_PAGE_DISPLAY_WIDTH, "Picture1.jpg");
    assertNotNull(img);
    assertThat(img.getWidth()).isLessThanOrEqualTo(ImageUtils.MAX_PAGE_DISPLAY_WIDTH);

    // try sampled scale of tiff file, that seems to work after recent addition of zxing lib
    fin = new FileInputStream(RSpaceCoreTestUtils.getResource("Picture1.tiff"));
    assertTrue(canScaleBySampling(fin));
    fin.close();
    fin = new FileInputStream(RSpaceCoreTestUtils.getResource("Picture1.tiff"));
    BufferedImage tiffImg =
        scaleBySampling(fin, ImageUtils.MAX_PAGE_DISPLAY_WIDTH, "Picture1.tiff");
    assertNotNull(tiffImg);
    assertThat(tiffImg.getWidth()).isLessThanOrEqualTo(ImageUtils.MAX_PAGE_DISPLAY_WIDTH);

    // random non-image file just returns false
    fin = new FileInputStream(RSpaceCoreTestUtils.getResource("xml-with-dtd.xml"));
    assertFalse(canScaleBySampling(fin));
  }

  @Test
  @DisplayName("Rotate invalid tiff file fails gracefully")
  public void rotateBadTiff() throws IOException {
    File notATiff = RSpaceCoreTestUtils.getResource("mathEquation.svg");
    File r1 = File.createTempFile("ro1", ".tif");
    assertFalse(ImageUtils.rotateTiff(notATiff, 1, r1));
  }

  @Test
  @DisplayName("Rotate tiff by multiples of Pi/2")
  public void rotateTiff() throws IOException {
    File tiff = RSpaceCoreTestUtils.getResource("Picture2.tif");

    File r1 = File.createTempFile("ro1", ".tif");
    assertTrue(ImageUtils.rotateTiff(tiff, 1, r1));
    File r2 = File.createTempFile("ro2", ".tif");
    assertTrue(ImageUtils.rotateTiff(tiff, 2, r2));
    File r3 = File.createTempFile("ro3", ".tif");
    assertTrue(ImageUtils.rotateTiff(tiff, 3, r3));
    // its > 3 are reduced mod 4
    assertTrue(ImageUtils.rotateTiff(tiff, 7, r3));
    assertFalse(ImageUtils.rotateTiff(tiff, 0, r3));

    // now assert Rotations
    BufferedImage originalTiff = getBufferedImageFromTiffFile(tiff).get();
    int randomX = 193;
    int randomY = 140;
    int originalRGB = originalTiff.getRGB(randomX, randomY);
    // 90
    BufferedImage r90 = getBufferedImageFromTiffFile(r1).get();
    assertWidthAndHeightSwapped(originalTiff, r90);
    assert90DegreePixelSwap(originalTiff, randomX, randomY, originalRGB, r90);
    // 180
    BufferedImage r180 = getBufferedImageFromTiffFile(r2).get();
    assertWidthAndHeightUnchanged(originalTiff, r180);
    assert180DegreePixelSwap(originalTiff, randomX, randomY, originalRGB, r180);
    // 270
    BufferedImage r270 = getBufferedImageFromTiffFile(r3).get();
    assertWidthAndHeightSwapped(originalTiff, r270);
    assert270DegreePixelSwap(originalTiff, randomX, randomY, originalRGB, r270);
  }

  @Test
  @DisplayName("Rotate image by multiples of pi/2")
  public void rotateImage() throws IOException {
    InputStream is = RSpaceCoreTestUtils.getInputStreamOnFromTestResourcesFolder("Picture1.png");
    BufferedImage originalImage = getBufferedImageFromInputImageStream(is).get();
    int randomX = 193;
    int randomY = 140;
    int originalRGB = originalImage.getRGB(randomX, randomY);

    // rotate 90
    BufferedImage rotated = ImageUtils.rotateImage(originalImage, Math.PI / 2); // 90 degrees
    assertWidthAndHeightSwapped(originalImage, rotated);
    assert90DegreePixelSwap(originalImage, randomX, randomY, originalRGB, rotated);

    // 180 degrees
    BufferedImage rotatedBy180 = ImageUtils.rotateImage(originalImage, Math.PI); // 180 degrees
    assertWidthAndHeightUnchanged(originalImage, rotatedBy180);
    assert180DegreePixelSwap(originalImage, randomX, randomY, originalRGB, rotatedBy180);

    // 270 degrees
    BufferedImage rotatedBy270 =
        ImageUtils.rotateImage(originalImage, Math.PI * 3 / 2); // 180 degrees
    assertWidthAndHeightSwapped(originalImage, rotatedBy270);
    assert270DegreePixelSwap(originalImage, randomX, randomY, originalRGB, rotatedBy270);
  }

  private void assert270DegreePixelSwap(
      BufferedImage originalImage,
      int randomX,
      int randomY,
      int originalRGB,
      BufferedImage rotatedBy270) {
    assertEquals(
        originalRGB, rotatedBy270.getRGB(randomY - 1, originalImage.getWidth() - randomX - 1));
  }

  private void assert180DegreePixelSwap(
      BufferedImage originalImage,
      int randomX,
      int randomY,
      int originalRGB,
      BufferedImage rotatedBy180) {
    assertEquals(
        originalRGB,
        rotatedBy180.getRGB(
            originalImage.getWidth() - randomX - 1, originalImage.getHeight() - randomY - 1));
  }

  private void assertWidthAndHeightUnchanged(
      BufferedImage originalImage, BufferedImage rotatedBy180) {
    assertEquals(originalImage.getWidth(), rotatedBy180.getWidth());
    assertEquals(originalImage.getHeight(), rotatedBy180.getHeight());
  }

  private void assert90DegreePixelSwap(
      BufferedImage originalImage,
      int randomX,
      int randomY,
      int originalRGB,
      BufferedImage rotated) {
    assertEquals(originalRGB, rotated.getRGB(originalImage.getHeight() - randomY - 1, randomX - 1));
  }

  private void assertWidthAndHeightSwapped(BufferedImage originalImage, BufferedImage rotated) {
    assertEquals(originalImage.getWidth(), rotated.getHeight());
    assertEquals(originalImage.getHeight(), rotated.getWidth());
  }

  @Test
  @DisplayName("Parse web base64 png/jpeg image with helper methods")
  public void checkBase64HelperMethods() throws IOException {

    NullPointerException nullArgNpe =
        Assertions.assertThrows(
            NullPointerException.class, () -> ImageUtils.getExtensionFromBase64DataImage(null));
    assertEquals("validation.imageData.required", nullArgNpe.getMessage());
    IllegalArgumentException emptyArgIae =
        Assertions.assertThrows(
            IllegalArgumentException.class, () -> ImageUtils.getExtensionFromBase64DataImage(""));
    assertEquals("validation.imageData.required", emptyArgIae.getMessage());
    IllegalArgumentException notBase64Iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> ImageUtils.getImageBytesFromBase64DataImage("data:image/png;base64,»Þõûã"));
    assertEquals("validation.imageData.invalidEncoding", notBase64Iae.getMessage());
    IllegalArgumentException notBase64Iae2 =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> ImageUtils.getImageBytesFromBase64DataImage("asdf"));
    assertEquals("validation.imageData.separatorRequired", notBase64Iae2.getMessage());
    IllegalArgumentException emptyPayload =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> ImageUtils.getImageBytesFromBase64DataImage("data:image/png;base64,"));
    assertEquals("validation.imageData.invalidEncoding", emptyPayload.getMessage());

    byte[] imageBytes =
        Base64.decodeBase64(RSpaceCoreTestUtils.getResourceAsByteArray("Picture1.b64"));
    String exampleImage = ImageUtils.getBase64DataImageFromImageBytes(imageBytes, "png");

    assertEquals("png", ImageUtils.getExtensionFromBase64DataImage(exampleImage));
    assertThat(ImageUtils.getImageBytesFromBase64DataImage(exampleImage)).hasSize(83667);
  }

  @Test
  public void tiffFromShortReadingStreamIsCopiedExactly(@TempDir Path tempDir) throws IOException {
    Path original = Path.of(tiffFile);
    Path copy;
    try (ShortReadStream in = new ShortReadStream(original, 700)) {
      copy = ImageUtils.copyToTempTiff(in, tempDir);
    }
    assertEquals(Files.size(original), Files.size(copy));
    assertEquals(-1L, Files.mismatch(copy, original));

    BufferedImage expected = getBufferedImageFromTiffFile(original.toFile()).get();
    BufferedImage actual =
        getBufferedImageFromUploadedFile("tiff", new ShortReadStream(original, 700), tempDir).get();
    assertEquals(expected.getWidth(), actual.getWidth());
    assertEquals(expected.getHeight(), actual.getHeight());
    for (int x = 0; x < expected.getWidth(); x++) {
      for (int y = 0; y < expected.getHeight(); y++) {
        assertEquals(expected.getRGB(x, y), actual.getRGB(x, y));
      }
    }
  }

  @Test
  public void tiffTempCopyIsDeletedAfterDecoding(@TempDir Path tempDir) throws IOException {
    ShortReadStream stream = new ShortReadStream(Path.of(tiffFile), Integer.MAX_VALUE);
    assertThat(getBufferedImageFromUploadedFile("tif", stream, tempDir)).isPresent();
    assertTrue(stream.closed);
    assertThat(tempDir).isEmptyDirectory();
  }

  @Test
  public void tiffTempCopyIsDeletedWhenDecodingFails(@TempDir Path tempDir) throws IOException {
    byte[] truncated = Arrays.copyOf(Files.readAllBytes(Path.of(tiffFile)), 2048);
    assertThat(
            getBufferedImageFromUploadedFile("tif", new ByteArrayInputStream(truncated), tempDir))
        .isNotPresent();
    assertThat(tempDir).isEmptyDirectory();
  }

  @Test
  public void tiffTempCopyIsDeletedWhenStreamThrowsMidRead(@TempDir Path tempDir)
      throws IOException {
    ShortReadStream stream = new ShortReadStream(Path.of(tiffFile), 700, 4096);
    assertThrows(IOException.class, () -> getBufferedImageFromUploadedFile("tif", stream, tempDir));
    assertTrue(stream.closed);
    assertThat(tempDir).isEmptyDirectory();
  }

  @Test
  public void streamIsClosedWhenTempFileCannotBeCreated(@TempDir Path tempDir) throws IOException {
    Path missingDir = tempDir.resolve("missing");
    ShortReadStream stream = new ShortReadStream(Path.of(tiffFile), 700);
    assertThrows(
        IOException.class, () -> getBufferedImageFromUploadedFile("tif", stream, missingDir));
    assertTrue(stream.closed);
  }

  @Test
  public void multipartTiffTempCopyIsDeleted(@TempDir Path tempDir) throws IOException {
    when(multipartFile.getOriginalFilename()).thenReturn("x.tif");
    doAnswer(
            invocation -> {
              Files.copy(
                  Path.of(tiffFile),
                  invocation.<File>getArgument(0).toPath(),
                  StandardCopyOption.REPLACE_EXISTING);
              return null;
            })
        .when(multipartFile)
        .transferTo(any(File.class));
    assertThat(getBufferedImageFromUploadedFile(multipartFile, tempDir)).isPresent();
    assertThat(tempDir).isEmptyDirectory();
  }

  @Test
  public void multipartTiffTempCopyIsDeletedWhenTransferThrows(@TempDir Path tempDir)
      throws IOException {
    when(multipartFile.getOriginalFilename()).thenReturn("x.tif");
    doAnswer(
            invocation -> {
              Files.write(invocation.<File>getArgument(0).toPath(), new byte[100]);
              throw new IOException("transfer failed");
            })
        .when(multipartFile)
        .transferTo(any(File.class));
    assertThrows(IOException.class, () -> getBufferedImageFromUploadedFile(multipartFile, tempDir));
    assertThat(tempDir).isEmptyDirectory();
  }

  /** Returns at most {@code maxRead} bytes per read, optionally failing after {@code failAfter}. */
  private static class ShortReadStream extends FilterInputStream {
    private final int maxRead;
    private final long failAfter;
    private long bytesRead;
    boolean closed;

    ShortReadStream(Path file, int maxRead) throws IOException {
      this(file, maxRead, Long.MAX_VALUE);
    }

    ShortReadStream(Path file, int maxRead, long failAfter) throws IOException {
      super(Files.newInputStream(file));
      this.maxRead = maxRead;
      this.failAfter = failAfter;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (bytesRead >= failAfter) {
        throw new IOException("stream failed");
      }
      int n = super.read(b, off, Math.min(len, maxRead));
      if (n > 0) {
        bytesRead += n;
      }
      return n;
    }

    @Override
    public void close() throws IOException {
      closed = true;
      super.close();
    }
  }
}
