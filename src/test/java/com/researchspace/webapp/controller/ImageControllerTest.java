package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.core.testutil.JakartaValidatorTest;
import com.researchspace.documentconversion.spi.ConversionResult;
import com.researchspace.documentconversion.spi.DocumentConversionService;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.FileProperty;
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
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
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
  public void generateThumbnailCalledIfNotExists(@TempDir Path tempDir) throws IOException {
    EcatDocumentFile doc = setUpThumbnailMocks();
    when(docConverter.supportsConversion(doc, "png")).thenReturn(true);
    doc.setNumThumbnailConversionAttemptsMade((byte) 1);
    File converted = tempDir.resolve("converted.png").toFile();
    FileUtils.copyFile(RSpaceTestUtils.getAnyAttachment(), converted);
    ConversionResult result = new ConversionResult(converted, "png");
    when(docConverter.convert(Mockito.eq(doc), Mockito.eq("png"), Mockito.any(File.class)))
        .thenReturn(result);

    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);
    final int ATTACH_FILE_LENGTH = 506;
    assertThat(resp.getBody()).hasSize(ATTACH_FILE_LENGTH);
    verify(recordMgr).save(doc, anyUser);

    ArgumentCaptor<InputStream> savedStream = ArgumentCaptor.forClass(InputStream.class);
    verify(fStore).createAndSaveFileProperty(any(), any(), any(), savedStream.capture());
    assertFalse(((FileInputStream) savedStream.getValue()).getChannel().isOpen());
    ArgumentCaptor<File> tempFile = ArgumentCaptor.forClass(File.class);
    verify(docConverter).convert(Mockito.eq(doc), Mockito.eq("png"), tempFile.capture());
    assertThat(tempFile.getValue()).doesNotExist();
    assertThat(converted).exists();
  }

  @Test
  public void cachedThumbnailStreamIsClosed() throws IOException {
    EcatDocumentFile doc = setUpThumbnailMocks();
    doc.setDocThumbnailFP(new FileProperty());
    FileInputStream fis = new FileInputStream(RSpaceTestUtils.getAnyAttachment());
    when(fStore.retrieve(any())).thenReturn(Optional.of(fis));

    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);

    assertThat(resp.getBody()).hasSize(506);
    assertFalse(fis.getChannel().isOpen());
  }

  @Test
  public void thumbnailOfRevisionIsNeitherGeneratedNorSaved() throws IOException {
    EcatDocumentFile revision = setUpThumbnailMocks();
    when(mediaFactory.getFileSuffixIcon(revision.getFileName())).thenReturn(new byte[] {1});

    imgController.getDocThumbnail(revision.getId(), 2L);
    verifyNoInteractions(docConverter);
    verify(recordMgr, never()).save(Mockito.any(), Mockito.any());
  }

  @Test
  public void transientFailureDoesNotCountAttemptOrYearCache() throws IOException {
    EcatDocumentFile doc = setUpThumbnailMocks();
    when(docConverter.supportsConversion(doc, "png")).thenReturn(true);
    doc.setNumThumbnailConversionAttemptsMade((byte) 1);
    when(docConverter.convert(Mockito.eq(doc), Mockito.eq("png"), Mockito.any(File.class)))
        .thenReturn(ConversionResult.busy("busy"));
    when(mediaFactory.getFileSuffixIcon(doc.getFileName())).thenReturn(new byte[] {1});

    ResponseEntity<byte[]> resp = imgController.getDocThumbnail(doc.getId(), null);

    assertEquals(1, doc.getNumThumbnailConversionAttemptsMade());
    verify(recordMgr, never()).save(Mockito.any(), Mockito.any());
    assertEquals("max-age=10", resp.getHeaders().getCacheControl());
  }
}
