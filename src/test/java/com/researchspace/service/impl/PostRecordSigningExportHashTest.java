package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.archive.ArchiveResult;
import com.researchspace.dao.SignatureDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.FileProperty;
import com.researchspace.model.Signature;
import com.researchspace.model.User;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.SigningResult;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.FileDuplicateStrategy;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.export.ExportFileResult;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class PostRecordSigningExportHashTest {
  @Mock CommunicationManager comms;
  @Mock FileStore fStore;
  @Mock SignatureDao sigDao;
  @Mock ExportImport exportImport;
  @InjectMocks PostRecordSigningExportHash postSigner;
  User any;
  StructuredDocument doc = null;
  ArchiveResult result = null;
  Signature sig = null;
  SigningResult signatureResult = null;
  ExportFileResult mockPdfExportFile = null;

  @BeforeEach
  public void setUp() throws Exception {
    postSigner.setServerURLPrefix("http://anywhere.com");
    any = TestFactory.createAnyUser("any");
    doc = TestFactory.createAnySD();
    doc.setOwner(any);
    doc.setId(1L);
    result = new ArchiveResult();
    sig = TestFactory.createASignature(doc, any);
    signatureResult = new SigningResult(doc, "OK", sig);
    mockPdfExportFile = new ExportFileResult(File.createTempFile("pdf", ".pdf"), null);
  }

  @Test
  public void testBasicExportAndSigning() throws IOException {
    result.setExportFile(File.createTempFile("test", "html"));
    when(performMockArchive()).thenReturn(CompletableFuture.completedFuture(result));
    setUpPerformPdfExportOk();
    postSigner.postRecordSign(signatureResult);
    final int EXPECTED_TOTAL_EXPORT_COUNT = 3;
    verifyNFilesSaved(EXPECTED_TOTAL_EXPORT_COUNT);
    verifyNSigsUpdated(EXPECTED_TOTAL_EXPORT_COUNT);
  }

  @Test
  public void testBasicExportAndSigningContinuesIfAnyExceptionThrown() throws IOException {
    result.setExportFile(File.createTempFile("test", "html"));
    when(performMockArchive()).thenThrow(RuntimeException.class);
    setUpPerformPdfExportOk();
    postSigner.postRecordSign(signatureResult);
    // pdf export works ok even if archiving throws exception
    final int EXPECTED_TOTAL_EXPORT_COUNT = 1;
    verifyNFilesSaved(EXPECTED_TOTAL_EXPORT_COUNT);
    verifyNSigsUpdated(EXPECTED_TOTAL_EXPORT_COUNT);
  }

  @Test
  public void completionNoticeShowsRecordNameAsText() throws IOException {
    doc.setName("<img src=x onerror=alert(1)>");
    when(performMockArchive()).thenThrow(RuntimeException.class);
    setUpPerformPdfExportOk();

    postSigner.postRecordSign(signatureResult);

    ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    verify(comms)
        .systemNotify(
            eq(NotificationType.PROCESS_COMPLETED),
            message.capture(),
            eq(any.getUsername()),
            eq(true));
    assertThat(message.getValue())
        .doesNotContain("<img")
        .contains("&lt;img src=x onerror=alert(1)&gt;");
  }

  private Future<ArchiveResult> performMockArchive() {
    return exportImport.asyncExportSelectionToArchive(
        Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any());
  }

  private void verifyNSigsUpdated(final int EXPECTED_TOTAL_EXPORT_COUNT) {
    verify(sigDao, times(EXPECTED_TOTAL_EXPORT_COUNT)).save(Mockito.any(Signature.class));
  }

  private void verifyNFilesSaved(final int EXPECTED_TOTAL_EXPORT_COUNT) throws IOException {
    verify(fStore, times(EXPECTED_TOTAL_EXPORT_COUNT))
        .save(
            Mockito.any(FileProperty.class),
            Mockito.any(File.class),
            Mockito.any(FileDuplicateStrategy.class));
  }

  private void setUpPerformPdfExportOk() throws IOException {
    when(exportImport.asyncExportSelectionToPdfForSigning(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
        .thenReturn(CompletableFuture.completedFuture(mockPdfExportFile));
  }
}
