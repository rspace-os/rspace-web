package com.researchspace.webapp.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.researchspace.Constants;
import com.researchspace.archive.ArchiveResult;
import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.export.pdf.ExportToFileConfig;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.PostArchiveCompletion;
import com.researchspace.service.archive.export.ExportFailureException;
import com.researchspace.spring.taskexecutors.ShiroThreadBindingSubjectThreadPoolExecutor;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * RSDEV-2023 guards: an export right after a revoke must not use the reader's cached grant.
 *
 * <p>The reader stays logged in on the test thread and primes the cache with a successful export of
 * the document before the owner revokes it. The owner revokes in their own Shiro subject on another
 * thread, so nothing on the reader's side logs out or refreshes the cache in between.
 */
public class RevokedShareExportGuardMVCIT extends MVCTestBase {

  private static final String REVOKED_TEXT = "RevokedExportGuardText";
  private static final String KEPT_TEXT = "KeptExportGuardText";

  @Autowired private ExportImport exportImport;

  @Autowired
  @Qualifier("standardPostExportCompletionImpl")
  private PostArchiveCompletion postArchiveCompletion;

  @TempDir File archiveRoot;

  private final ExecutorService ownerThread = Executors.newSingleThreadExecutor();

  /** Binds the submitting subject to its worker thread, as the production archiveTaskExecutor. */
  private ThreadPoolTaskExecutor archiveExecutor;

  private User owner;
  private User reader;
  private StructuredDocument kept;
  private StructuredDocument revoked;
  private RecordGroupSharing revokedShare;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();
    archiveExecutor = ShiroThreadBindingSubjectThreadPoolExecutor.createNewExecutor(1, 1, 10);
    archiveExecutor.initialize();

    owner = createAndSaveUser(getRandomAlphabeticString("own"), Constants.PI_ROLE);
    reader = createAndSaveUser(getRandomAlphabeticString("rdr"));
    initUsers(owner, reader);
    createGroupForPiAndUsers(owner, new User[] {owner, reader});
    logoutAndLoginAs(owner);
    kept = createBasicDocumentInRootFolderWithText(owner, KEPT_TEXT);
    revoked = createBasicDocumentInRootFolderWithText(owner, REVOKED_TEXT);
    shareRecordWithUser(owner, kept, reader);
    revokedShare = shareRecordWithUser(owner, revoked, reader);
    logoutAndLoginAs(reader);
  }

  @AfterEach
  public void tearDown() throws Exception {
    ownerThread.shutdownNow();
    archiveExecutor.shutdown();
    RSpaceTestUtils.logout();
  }

  private void revokeAsOwner(RecordGroupSharing share) throws Exception {
    ownerThread
        .submit(
            () -> {
              Subject subject =
                  new Subject.Builder(SecurityUtils.getSecurityManager()).buildSubject();
              subject.login(new UsernamePasswordToken(owner.getUsername(), TESTPASSWD));
              return subject.execute(() -> sharingHandler.unshare(share.getId(), owner));
            })
        .get(60, SECONDS);
  }

  private String pdfTextAsReader(StructuredDocument doc) throws IOException {
    ExportToFileConfig config = new ExportToFileConfig();
    config.setExportName(getRandomAlphabeticString("guard"));
    EcatDocumentFile pdf =
        exportImport
            .syncExportSelectionToPdf(
                new Long[] {doc.getId()},
                new String[] {doc.getName()},
                new String[] {RecordType.NORMAL.name()},
                config,
                reader)
            .getEcatDocumentFile();
    assertNotNull(pdf, "no PDF was produced");
    try (PdfReader pdfReader = new PdfReader(pdf.getFileUri())) {
      PdfTextExtractor extractor = new PdfTextExtractor(pdfReader);
      StringBuilder text = new StringBuilder();
      for (int page = 1; page <= pdfReader.getNumberOfPages(); page++) {
        text.append(extractor.getTextFromPage(page));
      }
      return text.toString();
    }
  }

  /** Runs the archive export on the subject-binding executor; returns the text of every entry. */
  private String archiveTextAsReader(StructuredDocument doc) throws Exception {
    ArchiveExportConfig config =
        createDefaultArchiveConfig(
            reader, Files.createTempDirectory(archiveRoot.toPath(), "archive").toFile());
    config.setArchiveType(ArchiveExportConfig.HTML);
    ExportSelection selection =
        ExportSelection.createRecordsExportSelection(
            new Long[] {doc.getId()}, new String[] {RecordType.NORMAL.name()});
    URI baseUrl = new URI("http://localhost:8080");
    ArchiveResult result =
        archiveExecutor
            .submit(
                () ->
                    exportImport
                        .asyncExportSelectionToArchive(
                            selection, config, reader, baseUrl, postArchiveCompletion)
                        .get())
            .get(120, SECONDS);
    return zipText(result.getExportFile());
  }

  private static String zipText(File zip) throws IOException {
    StringBuilder text = new StringBuilder();
    try (ZipFile zipFile = new ZipFile(zip)) {
      for (ZipEntry entry : Collections.list(zipFile.entries())) {
        if (!entry.isDirectory()) {
          try (InputStream in = zipFile.getInputStream(entry)) {
            text.append(new String(in.readAllBytes(), StandardCharsets.UTF_8));
          }
        }
      }
    }
    return text.toString();
  }

  /** Pins PDF export of a revoked document failing as unauthorised after a primed export. */
  @Test
  public void pdfExportOfRevokedDocumentIsDenied() throws Exception {
    assertThat(pdfTextAsReader(revoked)).contains(REVOKED_TEXT);

    revokeAsOwner(revokedShare);

    ExportFailureException denied =
        assertThrows(ExportFailureException.class, () -> pdfTextAsReader(revoked));
    assertThat(denied.getMessage()).contains("Unauthorized").contains(revoked.getId().toString());
    assertThat(pdfTextAsReader(kept)).contains(KEPT_TEXT).doesNotContain(REVOKED_TEXT);
  }

  /** Pins archive export on the subject-bound executor refusing a revoked document. */
  @Test
  public void archiveExportOfRevokedDocumentIsDenied() throws Exception {
    assertThat(archiveTextAsReader(revoked)).contains(REVOKED_TEXT);

    revokeAsOwner(revokedShare);

    ExecutionException denied =
        assertThrows(ExecutionException.class, () -> archiveTextAsReader(revoked));
    ExportFailureException cause =
        assertInstanceOf(ExportFailureException.class, denied.getCause());
    assertThat(cause.getMessage()).contains("Unauthorized").contains(revoked.getId().toString());
    assertThat(archiveTextAsReader(kept)).contains(KEPT_TEXT).doesNotContain(REVOKED_TEXT);
  }
}
