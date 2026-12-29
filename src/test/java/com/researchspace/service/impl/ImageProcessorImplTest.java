package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatImage;
import com.researchspace.model.FileProperty;
import com.researchspace.model.ImageBlob;
import com.researchspace.model.User;
import com.researchspace.service.FileDuplicateStrategy;
import com.researchspace.service.RecordManager;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class ImageProcessorImplTest {

  @Mock RecordManager rcdMgr;
  @Mock FileStore fileStore;
  EcatImage img = null;
  User anyUser = null;
  static BufferedImage anyBR = null;

  static class ImageProcessorImplTSS extends ImageProcessorImpl {
    boolean setupRotateOrigFileStoreOK = true;
    boolean setupRotateTiffOK = true;

    Optional<BufferedImage> rotateFileStoreImage(
        byte timesToRotate, EcatImage ecatImage, FileProperty sourceFileProperty)
        throws IOException {
      return setupRotateOrigFileStoreOK ? Optional.of(anyBR) : Optional.empty();
    }

    Optional<BufferedImage> rotateOriginalTiffFile(
        Byte timesToRotate, EcatImage ecatImage, FileProperty sourceFileProperty)
        throws IOException {
      return setupRotateTiffOK ? Optional.of(anyBR) : Optional.empty();
    }

    BufferedImage rotateImage(byte timesToRotate, BufferedImage workingBI) {
      return workingBI;
    }

    BufferedImage readWorkingImage(EcatImage ecatImage) throws IOException {
      return anyBR;
    }
  }

  @InjectMocks ImageProcessorImplTSS imgHandler;

  static class TiffRotationStub extends ImageProcessorImpl {
    boolean rotates;
    File tempFile;

    @Override
    boolean rotateTiff(Byte timesToRotate, File tiff, File tempFile) {
      this.tempFile = tempFile;
      return rotates;
    }
  }

  @InjectMocks TiffRotationStub tiffProcessor;
  @InjectMocks ImageProcessorImpl realProcessor;

  @BeforeEach
  public void setUp() throws Exception {
    anyUser = TestFactory.createAnyUser("any");
    img = TestFactory.createEcatImage(1L);
    img.setOwner(anyUser);
    anyBR = RSpaceTestUtils.getImageFromTestResourcesFolder("Picture1.png");
  }

  @Test
  public void rotateOKSmallFileWitoutWorkingImage() throws IOException {
    setupImage();
    when(rcdMgr.save(img, anyUser)).thenReturn(img);
    //		when(mediaFac.updateThumbnailImage(Mockito.eq(img), Mockito.any(BufferedImage.class)))
    //		  .thenReturn(img);
    imgHandler.rotate(img, (byte) 1, anyUser);
    verify(rcdMgr).save(img, anyUser);
    assertEquals(anyBR.getWidth(), img.getWidth());
    assertEquals(anyBR.getHeight(), img.getHeight());
  }

  @Test
  public void rotateOKTiffFile() throws IOException {
    setupImage();
    // set up as tiff
    img.setExtension("tif");
    img.setWorkingImage(anyImageBlob());
    //		when(mediaFac.updateThumbnailImage(Mockito.eq(img), Mockito.any(BufferedImage.class)))
    //		  .thenReturn(img);
    //		when(mediaFac.updateWorkingImage(Mockito.eq(img), Mockito.any(BufferedImage.class)))
    //		  .thenReturn(img);
    when(rcdMgr.save(img, anyUser)).thenReturn(img);
    imgHandler.rotate(img, (byte) 1, anyUser);

    verify(rcdMgr).save(img, anyUser);
    assertEquals(anyBR.getWidth(), img.getWidth());
    assertEquals(anyBR.getHeight(), img.getHeight());
    assertEquals(1, img.getRotation());
  }

  private void setupImage() {
    FileProperty fp = new FileProperty();
    fp.setFileOwner(anyUser.getUsername());

    img.setImageThumbnailed(anyImageBlob());
    img.setFileProperty(fp);
  }

  @Test
  public void imgNotUpdatedIfTiffRotationFails() throws IOException {
    imgHandler.setupRotateTiffOK = false;
    setupImage();
    // set up as tiff
    img.setExtension("tif");
    img.setWorkingImage(anyImageBlob());
    int originalWidth = img.getWidth();
    int originalHeight = img.getHeight();

    //		when(mediaFac.updateThumbnailImage(Mockito.eq(img), Mockito.any(BufferedImage.class)))
    //		  .thenReturn(img);
    //		when(mediaFac.updateWorkingImage(Mockito.eq(img), Mockito.any(BufferedImage.class)))
    //		  .thenReturn(img);
    imgHandler.rotate(img, (byte) 1, anyUser);

    verify(rcdMgr, never()).save(img, anyUser);
    assertEquals(originalWidth, img.getWidth());
    assertEquals(originalHeight, img.getHeight());
    assertEquals(0, img.getRotation());
  }

  @Test
  public void imageNotUpdatedIfRotateSmallFileFails() throws IOException {
    setupImage();
    imgHandler.setupRotateOrigFileStoreOK = false; // will return empty
    imgHandler.rotate(img, (byte) 1, anyUser);
    verify(rcdMgr, never()).save(img, anyUser);
  }

  @Test
  public void rotateFileStoreImageDeletesTempOutput() throws IOException {
    setupImage();
    img.setExtension("png");
    FileProperty fp = img.getFileProperty();
    when(fileStore.retrieve(fp))
        .thenReturn(Optional.of(new FileInputStream(RSpaceTestUtils.getResource("Picture1.png"))));
    File[] saved = new File[1];
    when(fileStore.save(eq(fp), any(File.class), eq(FileDuplicateStrategy.REPLACE)))
        .thenAnswer(
            inv -> {
              saved[0] = inv.getArgument(1);
              assertTrue(saved[0].length() > 0);
              return saved[0].toURI();
            });

    assertTrue(realProcessor.rotateFileStoreImage((byte) 1, img, fp).isPresent());

    assertFalse(saved[0].exists());
  }

  @Test
  public void rotateOriginalTiffFileDeletesTempFileWhenRotationFails() throws IOException {
    setupImage();
    FileProperty fp = img.getFileProperty();
    when(fileStore.findFile(fp)).thenReturn(RSpaceTestUtils.getResource("Picture1.png"));

    assertTrue(tiffProcessor.rotateOriginalTiffFile((byte) 1, img, fp).isEmpty());

    assertFalse(tiffProcessor.tempFile.exists());
    verify(fileStore, never()).save(any(), any(File.class), any());
  }

  @Test
  public void rotateOriginalTiffFileDeletesTempFileAfterSave() throws IOException {
    setupImage();
    FileProperty fp = img.getFileProperty();
    when(fileStore.findFile(fp)).thenReturn(RSpaceTestUtils.getResource("Picture1.tiff"));
    tiffProcessor.rotates = true;
    when(fileStore.save(eq(fp), any(File.class), eq(FileDuplicateStrategy.REPLACE)))
        .thenAnswer(
            inv -> {
              File saved = inv.getArgument(1);
              assertTrue(saved.exists());
              return saved.toURI();
            });

    assertTrue(tiffProcessor.rotateOriginalTiffFile((byte) 1, img, fp).isPresent());

    verify(fileStore).save(fp, tiffProcessor.tempFile, FileDuplicateStrategy.REPLACE);
    assertFalse(tiffProcessor.tempFile.exists());
  }

  private ImageBlob anyImageBlob() {
    return new ImageBlob(new byte[] {1, 2, 3, 4, 5});
  }
}
