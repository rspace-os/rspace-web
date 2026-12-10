package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.core.testutil.JakartaValidatorTest;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatImageAnnotation;
import com.researchspace.model.FileProperty;
import com.researchspace.model.ImageBlob;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.service.AuditManager;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.EcatImageAnnotationManager;
import com.researchspace.service.IMediaFactory;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RecordManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;

@ExtendWith(MockitoExtension.class)
public class ImageControllerTest extends JakartaValidatorTest {

  @Mock UserManager usrMgr;
  @Mock RecordManager recordMgr;
  @Mock BaseRecordManager baseRecordManager;
  @Mock FileStore fStore;
  @Mock IMediaFactory mediaFactory;
  @Mock DocumentConversionService docConverter;
  @Mock IPermissionUtils permissionUtils;
  @Mock EcatImageAnnotationManager ecatImageAnnotationManager;
  @Mock AuditManager auditManager;
  @TempDir Path tempDir;
  @InjectMocks private ImageController imgController;
  User anyUser;

  @BeforeEach
  public void setUp() throws Exception {
    anyUser = TestFactory.createAnyUser("any");
    imgController.setMessageSource(new MessageSourceUtils(new JsonMessageSource()));
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void generateThumbnailNotCalledAfterMaxRetriesExceeeded() throws IOException {
    EcatDocumentFile doc = setUpThumbnailMocks();
    doc.setNumThumbnailConversionAttemptsMade((byte) 3);
    byte[] fallback = new byte[] {1, 2, 3, 4};
    when(mediaFactory.getFileSuffixIcon(doc.getFileName())).thenReturn(fallback);
    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);
    assertThat(resp.getBody()).hasSameSizeAs(fallback);
    verify(recordMgr, never()).save(doc, anyUser);
  }

  private EcatDocumentFile setUpThumbnailMocks() {
    EcatDocumentFile doc = TestFactory.createEcatDocument(123L, anyUser);
    when(usrMgr.getAuthenticatedUserInSession()).thenReturn(anyUser);
    when(baseRecordManager.retrieveMediaFile(
            Mockito.eq(anyUser),
            Mockito.eq(doc.getId()),
            Mockito.any(),
            Mockito.any(),
            Mockito.any()))
        .thenReturn(doc);
    return doc;
  }

  @Test
  public void generateThumbnailCalledIfNotExists() throws IOException {
    EcatDocumentFile doc = setUpThumbnailMocks();
    when(docConverter.supportsConversion(doc, "png")).thenReturn(true);
    doc.setNumThumbnailConversionAttemptsMade((byte) 1);
    ConversionResult result = new ConversionResult(RSpaceTestUtils.getAnyAttachment(), "png");
    when(docConverter.convert(Mockito.eq(doc), Mockito.eq("png"), Mockito.any(File.class)))
        .thenReturn(result);

    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);
    final int ATTACH_FILE_LENGTH = 506;
    assertThat(resp.getBody()).hasSize(ATTACH_FILE_LENGTH);
    verify(recordMgr).save(doc, anyUser);
  }

  @Test
  public void thumbnailOfRevisionIsNeitherGeneratedNorSaved() throws IOException {
    EcatDocumentFile revision = setUpThumbnailMocks();
    when(mediaFactory.getFileSuffixIcon(revision.getFileName())).thenReturn(new byte[] {1});

    imgController.getDocThumbnail(revision.getId(), 2L);
    verifyNoInteractions(docConverter);
    verify(recordMgr, never()).save(Mockito.any(), Mockito.any());
  }

  private static final long IMAGE_ID = 7L;
  private static final String COMPOSED_ID = "1-" + IMAGE_ID;
  private static final byte[] WORKING_BYTES = {1, 2, 3};
  private static final byte[] THUMBNAIL_BYTES = {4, 5};

  private final FileProperty originalFp = new FileProperty();
  private final FileProperty workingFp = new FileProperty();
  private final FileProperty thumbnailFp = new FileProperty();

  /** File-backed image with original, working and thumbnail files and no blobs. */
  private EcatImage fileBackedImage() {
    EcatImage image = TestFactory.createEcatImage(IMAGE_ID);
    image.setFileProperty(originalFp);
    image.setWorkingImageFP(workingFp);
    image.setThumbnailImageFP(thumbnailFp);
    return image;
  }

  private void givenReadableImage(EcatImage image) {
    when(usrMgr.getAuthenticatedUserInSession()).thenReturn(anyUser);
    when(recordMgr.getEcatImage(IMAGE_ID, false)).thenReturn(image);
    when(permissionUtils.isRecordAccessPermitted(anyUser, image, PermissionType.READ))
        .thenReturn(true);
  }

  /**
   * Readable image with only a working blob: loaded without its bytes first, with them on reload.
   */
  private EcatImage givenReadableBlobOnlyImage() {
    EcatImage withoutBytes = TestFactory.createEcatImage(IMAGE_ID);
    withoutBytes.setWorkingImage(new ImageBlob(new byte[0]));
    givenReadableImage(withoutBytes);
    EcatImage withBytes = TestFactory.createEcatImage(IMAGE_ID);
    withBytes.setWorkingImage(new ImageBlob(WORKING_BYTES));
    when(recordMgr.getEcatImage(IMAGE_ID, true)).thenReturn(withBytes);
    return withoutBytes;
  }

  private CloseTrackingStream fileStream(String name, byte[] content) throws IOException {
    Path file = tempDir.resolve(name);
    Files.write(file, content);
    return new CloseTrackingStream(file.toFile());
  }

  @Test
  public void getImageStreamsWorkingFileWithoutBufferingOrCaching() throws IOException {
    givenReadableImage(fileBackedImage());
    CloseTrackingStream working = fileStream("working.png", WORKING_BYTES);
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.of(working));
    MockHttpServletResponse response = new MockHttpServletResponse();

    ResponseEntity<byte[]> result = imgController.getImage(COMPOSED_ID, "x", null, false, response);

    assertNull(result);
    assertEquals(HttpStatus.OK.value(), response.getStatus());
    assertArrayEquals(WORKING_BYTES, response.getContentAsByteArray());
    assertEquals("image/png", response.getContentType());
    assertEquals("no-store", response.getHeader("Cache-Control"));
    assertNull(response.getHeader("ETag"));
    assertNull(response.getHeader("Last-Modified"));
    assertTrue(working.closed);
    verify(recordMgr, never()).getEcatImage(IMAGE_ID, true);
  }

  @Test
  public void getImageWithFullImageStreamsOriginalFile() throws IOException {
    givenReadableImage(fileBackedImage());
    byte[] original = {9, 9, 9, 9};
    when(fStore.retrieve(same(originalFp)))
        .thenReturn(Optional.of(fileStream("original.png", original)));
    MockHttpServletResponse response = new MockHttpServletResponse();

    imgController.getImage(COMPOSED_ID, "x", null, true, response);

    assertArrayEquals(original, response.getContentAsByteArray());
  }

  @Test
  public void unavailableWorkingFileFallsBackToThumbnailOnGetImage() throws IOException {
    givenReadableImage(fileBackedImage());
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.empty());
    CloseTrackingStream thumbnail = fileStream("thumbnail.png", THUMBNAIL_BYTES);
    when(fStore.retrieve(same(thumbnailFp))).thenReturn(Optional.of(thumbnail));
    MockHttpServletResponse response = new MockHttpServletResponse();

    imgController.getImage(COMPOSED_ID, "x", null, false, response);

    assertEquals(HttpStatus.OK.value(), response.getStatus());
    assertArrayEquals(THUMBNAIL_BYTES, response.getContentAsByteArray());
    assertTrue(thumbnail.closed);
  }

  @Test
  public void unavailableWorkingFileGivesEmpty500OnGetImageToAnnotate() throws IOException {
    givenReadableImage(fileBackedImage());
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.empty());
    MockHttpServletResponse response = new MockHttpServletResponse();

    ResponseEntity<byte[]> result = imgController.getImageToAnnotate(COMPOSED_ID, "x", response);

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, result.getStatusCode());
    assertEquals(0, result.getBody().length);
    verify(fStore, never()).retrieve(same(originalFp));
    verify(fStore, never()).retrieve(same(thumbnailFp));
  }

  @Test
  public void getImageToAnnotateStreamsWorkingFileAsPng() throws IOException {
    givenReadableImage(fileBackedImage());
    CloseTrackingStream working = fileStream("working.png", WORKING_BYTES);
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.of(working));
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertNull(imgController.getImageToAnnotate(COMPOSED_ID, "x", response));

    assertEquals(HttpStatus.OK.value(), response.getStatus());
    assertEquals("image/png", response.getContentType());
    assertEquals("no-store", response.getHeader("Cache-Control"));
    assertArrayEquals(WORKING_BYTES, response.getContentAsByteArray());
    assertTrue(working.closed);
  }

  @Test
  public void exceptionOpeningWorkingFileFallsThroughToThumbnail() throws IOException {
    givenReadableImage(fileBackedImage());
    when(fStore.retrieve(same(workingFp))).thenThrow(new IllegalStateException("no root"));
    when(fStore.retrieve(same(thumbnailFp)))
        .thenReturn(Optional.of(fileStream("thumbnail.png", THUMBNAIL_BYTES)));
    MockHttpServletResponse response = new MockHttpServletResponse();

    imgController.getImage(COMPOSED_ID, "x", null, false, response);

    assertArrayEquals(THUMBNAIL_BYTES, response.getContentAsByteArray());
  }

  @Test
  public void blobOnlyImageLoadsBytesOnlyAfterSelection() throws IOException {
    EcatImage withoutBytes = givenReadableBlobOnlyImage();
    MockHttpServletResponse response = new MockHttpServletResponse();

    ResponseEntity<byte[]> result = imgController.getImage(COMPOSED_ID, "x", null, false, response);

    assertEquals(HttpStatus.OK, result.getStatusCode());
    assertArrayEquals(WORKING_BYTES, result.getBody());
    assertThat(result.getHeaders().get("Cache-Control")).containsExactly("no-store");
    assertThat(response.getHeaders("Cache-Control")).isEmpty();
    InOrder order = inOrder(recordMgr, permissionUtils);
    order.verify(recordMgr).getEcatImage(IMAGE_ID, false);
    order
        .verify(permissionUtils)
        .isRecordAccessPermitted(anyUser, withoutBytes, PermissionType.READ);
    order.verify(recordMgr).getEcatImage(IMAGE_ID, true);
  }

  @Test
  public void blobOnlyImageToAnnotateIsSentWithNoStore() throws IOException {
    givenReadableBlobOnlyImage();
    MockHttpServletResponse response = new MockHttpServletResponse();

    ResponseEntity<byte[]> result = imgController.getImageToAnnotate(COMPOSED_ID, "x", response);

    assertEquals(HttpStatus.OK, result.getStatusCode());
    assertArrayEquals(WORKING_BYTES, result.getBody());
    assertThat(result.getHeaders().get("Cache-Control")).containsExactly("no-store");
    assertThat(response.getHeaders("Cache-Control")).isEmpty();
  }

  @Test
  public void annotationRevisionFallbackToBlobKeepsCachePolicy() throws IOException {
    EcatImageAnnotation annotation = TestFactory.createImageAnnoatation(1L, 3L);
    annotation.setImageId(IMAGE_ID);
    when(ecatImageAnnotationManager.get(3L, anyUser)).thenReturn(annotation);
    when(auditManager.getLinkableElementForRevision(EcatImageAnnotation.class, 3L, 5))
        .thenReturn(null);
    givenReadableBlobOnlyImage();
    MockHttpServletResponse response = new MockHttpServletResponse();

    ResponseEntity<byte[]> result = imgController.getAnnotation(3L, "x", 5, false, response);

    assertArrayEquals(WORKING_BYTES, result.getBody());
    assertNull(result.getHeaders().getCacheControl());
    assertThat(response.getHeaders("Cache-Control")).containsExactly("max-age=604800");
  }

  @Test
  public void noUsableSourceGivesEmpty500() throws IOException {
    givenReadableImage(fileBackedImage());
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.empty());
    when(fStore.retrieve(same(thumbnailFp))).thenReturn(Optional.empty());

    ResponseEntity<byte[]> result =
        imgController.getImage(COMPOSED_ID, "x", null, false, new MockHttpServletResponse());

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, result.getStatusCode());
    assertEquals(0, result.getBody().length);
  }

  @Test
  public void readIsCheckedBeforeAnyFileIsOpened() {
    EcatImage image = fileBackedImage();
    when(usrMgr.getAuthenticatedUserInSession()).thenReturn(anyUser);
    when(recordMgr.getEcatImage(IMAGE_ID, false)).thenReturn(image);
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertThrows(
        AuthorizationException.class,
        () -> imgController.getImage(COMPOSED_ID, "x", null, false, response));
    assertThrows(
        AuthorizationException.class,
        () -> imgController.getImageToAnnotate(COMPOSED_ID, "x", response));
    verifyNoInteractions(fStore);
    assertNull(response.getHeader("Cache-Control"));
  }

  @Test
  public void streamIsClosedWhenWritingTheResponseFails() throws IOException {
    givenReadableImage(fileBackedImage());
    CloseTrackingStream working = fileStream("working.png", WORKING_BYTES);
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.of(working));
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getOutputStream()).thenReturn(new FailingOutputStream());

    assertThrows(
        IOException.class, () -> imgController.getImage(COMPOSED_ID, "x", null, false, response));
    assertTrue(working.closed);
  }

  @Test
  public void annotationRevisionFallbackStreamsImageKeepsCachePolicyAndClosesStream()
      throws IOException {
    EcatImageAnnotation annotation = TestFactory.createImageAnnoatation(1L, 3L);
    annotation.setImageId(IMAGE_ID);
    when(ecatImageAnnotationManager.get(3L, anyUser)).thenReturn(annotation);
    when(auditManager.getLinkableElementForRevision(EcatImageAnnotation.class, 3L, 5))
        .thenReturn(null);
    givenReadableImage(fileBackedImage());
    CloseTrackingStream working = fileStream("working.png", WORKING_BYTES);
    when(fStore.retrieve(same(workingFp))).thenReturn(Optional.of(working));
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertNull(imgController.getAnnotation(3L, "x", 5, false, response));

    assertEquals(HttpStatus.OK.value(), response.getStatus());
    assertArrayEquals(WORKING_BYTES, response.getContentAsByteArray());
    assertThat(response.getHeaders("Cache-Control")).containsExactly("max-age=604800");
    assertTrue(working.closed);
  }

  private static final class CloseTrackingStream extends FileInputStream {
    boolean closed;

    CloseTrackingStream(File file) throws IOException {
      super(file);
    }

    @Override
    public void close() throws IOException {
      closed = true;
      super.close();
    }
  }

  private static final class FailingOutputStream extends ServletOutputStream {
    @Override
    public void write(int b) throws IOException {
      throw new IOException("client went away");
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      throw new IOException("client went away");
    }

    @Override
    public boolean isReady() {
      return true;
    }

    @Override
    public void setWriteListener(WriteListener writeListener) {}
  }
}
