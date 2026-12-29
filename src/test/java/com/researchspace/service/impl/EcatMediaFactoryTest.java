package com.researchspace.service.impl;

import static com.researchspace.testutils.TestRunnerController.isJDK8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.EcatAudio;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatVideo;
import com.researchspace.model.FileProperty;
import com.researchspace.model.User;
import com.researchspace.service.IMediaFactory;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import com.sun.management.ThreadMXBean;
import ij.IJ;
import ij.ImagePlus;
import ij.io.FileSaver;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import net.coobird.thumbnailator.Thumbnails;
import org.apache.commons.imaging.ImageReadException;
import org.apache.commons.imaging.Imaging;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

@ExtendWith(MockitoExtension.class)
public class EcatMediaFactoryTest {

  private static final String TIFF_ICON_PATH = "src/main/webapp/images/icons/tiff.png";
  private static final String UNPARSEABLE_TIFF_PATH = "testimages/ImageJError.tiff";
  private static final String IMAGE_J_ERROR_TIFF_NAME = "ImageJError.tiff";
  User user;
  IMediaFactory ecatImageFactoryAPI;
  EcatMediaFactory impl;
  @Mock ResourceLoader mockResourceLoader;
  @Mock Resource resource, resource2;

  @BeforeEach
  public void setUp() throws Exception {
    user = TestFactory.createAnyUser("user");
    impl = new EcatMediaFactory();
    impl.setResourceLoader(mockResourceLoader);
    ecatImageFactoryAPI = impl;
  }

  @AfterEach
  public void after() {
    impl.setMaxImageMemorySize(EcatImage.MAX_IMAGE_IN_MEMORY);
  }

  @Test
  public void createTiff2() throws IOException {
    ImagePlus image = IJ.openImage("src/test/resources/TestResources/MS20-09HCD3x400s3.tif");

    File tmpFile = File.createTempFile("test", "jpg");
    new FileSaver(image).saveAsJpeg(tmpFile.getAbsolutePath());
    assertTrue(tmpFile.length() > 10000);
  }

  @Test
  public void generateEcatImage() throws Exception {
    File file = RSpaceTestUtils.getResource("Picture1.png");
    assertThat(file).exists();
    User user = TestFactory.createAnyUser("user");
    FileProperty fp = new FileProperty();

    EcatImage ecatImage =
        ecatImageFactoryAPI.generateEcatImage(user, fp, file, "png", file.getName(), null);
    assertNotNull(ecatImage.getOwner());
  }

  @Test
  public void generateEcatBigImage() throws Exception {
    File file = RSpaceTestUtils.getResource("Picture1.png");
    FileProperty fp = new FileProperty();
    EcatImage ecatImage =
        ecatImageFactoryAPI.generateEcatImage(user, fp, file, "png", "test.png", null);
    int maxWidth = (int) EcatImage.MAX_PAGE_DISPLAY_WIDTH;
    assertEquals(maxWidth, ecatImage.getWidthResized());
  }

  @Test
  public void generateEcatNullBufferedImage() throws IOException {
    FileProperty fp = new FileProperty();
    assertThrows(
        NullPointerException.class,
        () -> ecatImageFactoryAPI.generateEcatImage(user, fp, null, "png", "test.png", null));
  }

  @Test
  public void generateEcatImageSucceedsForResizeableUnparseableTiff() throws IOException {
    // RSPAC-1817 - this image is parsed OK on java11
    assumeTrue(isJDK8());

    FileProperty fp = new FileProperty();
    File file = RSpaceTestUtils.getResource(UNPARSEABLE_TIFF_PATH);
    when(mockResourceLoader.getResource(Mockito.endsWith("png"))).thenReturn(resource);
    when(resource.exists()).thenReturn(true);
    when(resource.getInputStream()).thenReturn(new FileInputStream(TIFF_ICON_PATH));
    // image will be resized
    impl.setMaxImageMemorySize(Long.MAX_VALUE);
    EcatImage ecatImage =
        ecatImageFactoryAPI.generateEcatImage(
            user, fp, file, "tiff", IMAGE_J_ERROR_TIFF_NAME, null);
    verify(resource, times(1)).getInputStream();
    assertNotNull(ecatImage.getWorkingImage());
  }

  @Test
  public void generateEcatImageSucceedsForNonresizableUnparseableTiff() throws IOException {
    // RSPAC-1817 - this image is parsed OK on java11
    assumeTrue(isJDK8());

    FileProperty fp = new FileProperty();
    File file = RSpaceTestUtils.getResource(UNPARSEABLE_TIFF_PATH);
    impl.setMaxImageMemorySize(1L); // we check non-resizable flow
    when(mockResourceLoader.getResource(Mockito.endsWith("png"))).thenReturn(resource);
    when(resource.exists()).thenReturn(true);
    when(resource.getInputStream()).thenReturn(new FileInputStream(TIFF_ICON_PATH));
    EcatImage ecatImage =
        ecatImageFactoryAPI.generateEcatImage(
            user, fp, file, "tiff", IMAGE_J_ERROR_TIFF_NAME, null);
    verify(resource, times(1)).getInputStream();
    assertNotNull(ecatImage.getWorkingImage());
  }

  @Test
  public void generateEcatVideo() {
    User user = TestFactory.createAnyUser("user");
    FileProperty fp = new FileProperty();
    EcatVideo ecatVideo = ecatImageFactoryAPI.generateEcatVideo(user, fp, "flv", "video.flv", null);
    assertNotNull(ecatVideo.getOwner());
  }

  @Test
  public void generateEcatAudio() {
    User user = TestFactory.createAnyUser("user");
    FileProperty fp = new FileProperty();

    EcatAudio ecatAudio =
        ecatImageFactoryAPI.generateEcatAudio(user, fp, "mp3", "mpthreetest.mp3", null);
    assertNotNull(ecatAudio.getOwner());
  }

  @Test
  public void getIconSuffixBytes() throws IOException {
    File file = RSpaceTestUtils.getResource(UNPARSEABLE_TIFF_PATH);
    when(mockResourceLoader.getResource(Mockito.endsWith("png"))).thenReturn(resource);
    when(resource.exists()).thenReturn(true);
    when(resource.getInputStream()).thenReturn(new FileInputStream(TIFF_ICON_PATH));
    // image will be resized
    byte[] data = impl.getFileSuffixIcon("x.tiff");
    assertTrue(data.length > 0);
  }

  @Test
  public void getIconSuffixBytesReturnsDefault() throws IOException {

    when(mockResourceLoader.getResource(Mockito.endsWith("png"))).thenReturn(resource, resource2);
    when(resource.exists()).thenReturn(false);
    when(resource2.getInputStream()).thenReturn(new FileInputStream(TIFF_ICON_PATH));
    // image will be resized
    byte[] data = impl.getFileSuffixIcon("x.XYZ");
    assertTrue(data.length > 0);
  }

  /** Main's dimension routine before RSDEV-1975: full Thumbnailator decode, then Imaging. */
  private static Dimension oldDimensionRoutine(File imageFile)
      throws IOException, ImageReadException {
    try (FileInputStream fis = new FileInputStream(imageFile)) {
      BufferedImage bufferedImage = Thumbnails.of(fis).scale(1).asBufferedImage();
      return new Dimension(bufferedImage.getWidth(), bufferedImage.getHeight());
    } catch (Exception e) {
      return Imaging.getImageSize(imageFile);
    }
  }

  /** The dimension, or the exception class when the routine throws. */
  private static Object outcome(Callable<Dimension> routine) {
    try {
      return routine.call();
    } catch (Exception e) {
      return e.getClass();
    }
  }

  static Stream<File> testImages() throws IOException {
    try (Stream<Path> files = Files.walk(RSpaceTestUtils.getResource("").toPath())) {
      return files
          .map(Path::toFile)
          .filter(f -> f.getName().toLowerCase().matches(".*\\.(png|gif|bmp|jpe?g|tiff?)$"))
          .sorted()
          .toList()
          .stream();
    }
  }

  @ParameterizedTest
  @MethodSource("testImages")
  public void readDimensionMatchesOldRoutine(File image) {
    assertEquals(
        outcome(() -> oldDimensionRoutine(image)), outcome(() -> impl.readDimension(image)));
  }

  @Test
  public void bmpDimensionMatchesOldRoutine(@TempDir Path tmp) throws Exception {
    File bmp = tmp.resolve("image.bmp").toFile();
    assertTrue(ImageIO.write(new BufferedImage(30, 20, BufferedImage.TYPE_INT_RGB), "bmp", bmp));
    assertEquals(new Dimension(30, 20), oldDimensionRoutine(bmp));
    assertEquals(new Dimension(30, 20), impl.readDimension(bmp));
  }

  @Test
  public void exifBeforeJfifMatchesOldRoutine(@TempDir Path tmp) throws Exception {
    File rotated = tmp.resolve("rotated.jpg").toFile();
    Files.write(rotated.toPath(), jpegWithExif(40, 20, 6, false));
    // ImageIO cannot read this file's metadata, so Thumbnailator recovers the
    // orientation from the EXIF bytes it captured while streaming
    try (ImageInputStream iis = ImageIO.createImageInputStream(rotated)) {
      ImageReader reader = ImageIO.getImageReaders(iis).next();
      reader.setInput(iis);
      assertThrows(IOException.class, () -> reader.getImageMetadata(0));
      reader.dispose();
    }
    assertEquals(new Dimension(20, 40), oldDimensionRoutine(rotated));

    assertEquals(new Dimension(20, 40), impl.readDimension(rotated));
  }

  @Test
  public void rotatedJpegSwapsAxesFromTheHeader(@TempDir Path tmp) throws Exception {
    byte[] jpeg = jpegWithExif(40, 20, 6, true);
    File rotated = tmp.resolve("rotated.jpg").toFile();
    Files.write(rotated.toPath(), jpeg);
    assertEquals(new Dimension(20, 40), oldDimensionRoutine(rotated));
    assertEquals(new Dimension(20, 40), impl.readDimension(rotated));

    // without pixels the decode fallback reports the unrotated 40 x 20
    File headerOnly = tmp.resolve("headerOnly.jpg").toFile();
    Files.write(headerOnly.toPath(), Arrays.copyOf(jpeg, indexOfFirstScan(jpeg)));
    assertEquals(new Dimension(40, 20), oldDimensionRoutine(headerOnly));
    assertEquals(new Dimension(20, 40), impl.readDimension(headerOnly));
  }

  @Test
  public void malformedImageFallsBackAsToday(@TempDir Path tmp) throws Exception {
    byte[] jpeg = Files.readAllBytes(RSpaceTestUtils.getResource("spray.jpg").toPath());
    File halfJpeg = tmp.resolve("half.jpg").toFile();
    Files.write(halfJpeg.toPath(), Arrays.copyOf(jpeg, jpeg.length / 2));
    File headerOnlyJpeg = tmp.resolve("headerOnly.jpg").toFile();
    Files.write(headerOnlyJpeg.toPath(), Arrays.copyOf(jpeg, indexOfFirstScan(jpeg)));
    File textAsPng = tmp.resolve("text.png").toFile();
    Files.writeString(textAsPng.toPath(), "not an image");

    for (File file : new File[] {halfJpeg, headerOnlyJpeg, textAsPng}) {
      assertEquals(
          outcome(() -> oldDimensionRoutine(file)),
          outcome(() -> impl.readDimension(file)),
          file.getName());
    }
    assertEquals(new Dimension(2000, 1908), impl.readDimension(halfJpeg));
    assertEquals(new Dimension(2000, 1908), impl.readDimension(headerOnlyJpeg));
    assertThrows(ImageReadException.class, () -> impl.readDimension(textAsPng));
  }

  @Test
  public void pngHeaderReadDoesNotDecodePixels(@TempDir Path tmp) throws Throwable {
    assertHeaderReadAllocatesLittle(tmp, "png");
  }

  @Test
  public void jpegHeaderReadDoesNotDecodePixels(@TempDir Path tmp) throws Throwable {
    assertHeaderReadAllocatesLittle(tmp, "jpg");
  }

  @Test
  public void tiffHeaderReadDoesNotDecodePixels(@TempDir Path tmp) throws Throwable {
    assertHeaderReadAllocatesLittle(tmp, "tiff");
  }

  @Test
  public void progressiveJpegHeaderReadStopsAtTheFirstScan(@TempDir Path tmp) throws Throwable {
    impl.readDimension(writeProgressiveNoiseJpeg(tmp.resolve("warmup.jpg").toFile(), 8));
    File large = writeProgressiveNoiseJpeg(tmp.resolve("large.jpg").toFile(), 3000);
    assertThat(large.length()).isGreaterThan(4L * 1024 * 1024);

    Dimension[] read = new Dimension[1];
    long allocated = allocatedBytes(() -> read[0] = impl.readDimension(large));

    assertEquals(new Dimension(3000, 3000), read[0]);
    assertThat(allocated).isLessThan(1024 * 1024);
  }

  private static File writeProgressiveNoiseJpeg(File file, int size) throws IOException {
    BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_BYTE_GRAY);
    byte[] pixels = new byte[size * size];
    new Random(1).nextBytes(pixels);
    image.getRaster().setDataElements(0, 0, size, size, pixels);
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
    ImageWriteParam param = writer.getDefaultWriteParam();
    param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
    try (ImageOutputStream out = ImageIO.createImageOutputStream(file)) {
      writer.setOutput(out);
      writer.write(null, new IIOImage(image, null, null), param);
    } finally {
      writer.dispose();
    }
    return file;
  }

  private void assertHeaderReadAllocatesLittle(Path tmp, String format) throws Throwable {
    File warmUp = writeGrayImage(tmp.resolve("warmup." + format).toFile(), 8, 8, format);
    impl.readDimension(warmUp);
    File large = writeGrayImage(tmp.resolve("large." + format).toFile(), 6000, 6000, format);

    Dimension[] read = new Dimension[1];
    long allocated = allocatedBytes(() -> read[0] = impl.readDimension(large));

    assertEquals(new Dimension(6000, 6000), read[0]);
    assertThat(allocated).isLessThan(4L * 1024 * 1024);
  }

  private static long allocatedBytes(Executable action) throws Throwable {
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    long before = threads.getCurrentThreadAllocatedBytes();
    action.execute();
    return threads.getCurrentThreadAllocatedBytes() - before;
  }

  private static File writeGrayImage(File file, int width, int height, String format)
      throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
    ImageWriter writer = ImageIO.getImageWritersByFormatName(format).next();
    ImageWriteParam param = writer.getDefaultWriteParam();
    if ("tiff".equals(format)) {
      param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      param.setCompressionType("LZW");
    }
    try (ImageOutputStream out = ImageIO.createImageOutputStream(file)) {
      writer.setOutput(out);
      writer.write(null, new IIOImage(image, null, null), param);
    } finally {
      writer.dispose();
    }
    return file;
  }

  private static int indexOfFirstScan(byte[] jpeg) {
    for (int i = 2; i < jpeg.length - 1; i++) {
      if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == 0xDA) {
        return i;
      }
    }
    throw new IllegalArgumentException("no SOS marker");
  }

  /** A JPEG with an EXIF orientation segment just after the JFIF segment, or before it. */
  private static byte[] jpegWithExif(int width, int height, int orientation, boolean afterJfif)
      throws IOException {
    ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", jpeg);
    byte[] plain = jpeg.toByteArray();
    ByteArrayOutputStream exif = new ByteArrayOutputStream();
    // APP1 marker and segment length
    exif.write(new byte[] {(byte) 0xFF, (byte) 0xE1, 0, 34});
    exif.write("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
    // big-endian TIFF header with the first IFD at offset 8, holding one entry
    exif.write(new byte[] {'M', 'M', 0, 0x2A, 0, 0, 0, 8, 0, 1});
    // Orientation tag, type SHORT, count 1, then the offset of a next IFD (none)
    exif.write(new byte[] {0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0});
    exif.write(new byte[] {0, 0, 0, 0});
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    // SOI, then the JFIF APP0 segment and its length
    int split = afterJfif ? 4 + (((plain[4] & 0xFF) << 8) | (plain[5] & 0xFF)) : 2;
    out.write(plain, 0, split);
    out.write(exif.toByteArray());
    out.write(plain, split, plain.length - split);
    return out.toByteArray();
  }
}
