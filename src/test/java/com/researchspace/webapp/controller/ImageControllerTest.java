package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.core.testutil.JakartaValidatorTest;
import com.researchspace.core.util.ResponseUtil;
import com.researchspace.documentconversion.ext.DocumentConversionError;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.User;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.IMediaFactory;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RecordManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
public class ImageControllerTest extends JakartaValidatorTest {

  @Mock UserManager usrMgr;
  @Mock RecordManager recordMgr;
  @Mock BaseRecordManager baseRecordManager;
  @Mock FileStore fStore;
  @Mock IMediaFactory mediaFactory;
  @Mock DocumentConversionService docConverter;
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
  public void busyConverterKeepsTheThumbnailAttemptAndCachesTheIconBriefly() throws IOException {
    EcatDocumentFile doc = thumbnailFailingWith(DocumentConversionError.SERVICE_BUSY);

    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);

    assertEquals(1, doc.getNumThumbnailConversionAttemptsMade());
    verify(recordMgr, never()).save(doc, anyUser);
    assertEquals(
        "max-age=" + ImageController.RETRYABLE_THUMBNAIL_CACHE_SECONDS,
        resp.getHeaders().getFirst(ResponseUtil.CACHE_CONTROL_HDR));
  }

  @Test
  public void invalidDocumentUsesAThumbnailAttemptAndCachesTheIcon() throws IOException {
    EcatDocumentFile doc = thumbnailFailingWith(DocumentConversionError.INPUT_INVALID);

    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);

    assertEquals(2, doc.getNumThumbnailConversionAttemptsMade());
    verify(recordMgr).save(doc, anyUser);
    assertEquals(
        "max-age=" + ResponseUtil.YEAR, resp.getHeaders().getFirst(ResponseUtil.CACHE_CONTROL_HDR));
  }

  private EcatDocumentFile thumbnailFailingWith(DocumentConversionError error) throws IOException {
    EcatDocumentFile doc = setUpThumbnailMocks();
    doc.setNumThumbnailConversionAttemptsMade((byte) 1);
    when(docConverter.supportsConversion(doc, "png")).thenReturn(true);
    when(docConverter.convert(Mockito.eq(doc), Mockito.eq("png"), Mockito.any(File.class)))
        .thenReturn(new ConversionResult(error.code()));
    when(mediaFactory.getFileSuffixIcon(doc.getFileName())).thenReturn(new byte[] {1});
    return doc;
  }

  @Test
  public void thumbnailOfRevisionIsNeitherGeneratedNorSaved() throws IOException {
    EcatDocumentFile revision = setUpThumbnailMocks();
    when(mediaFactory.getFileSuffixIcon(revision.getFileName())).thenReturn(new byte[] {1});

    imgController.getDocThumbnail(revision.getId(), 2L);
    verifyNoInteractions(docConverter);
    verify(recordMgr, never()).save(Mockito.any(), Mockito.any());
  }
}
