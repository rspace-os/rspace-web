package com.researchspace.service.archive;

import static com.researchspace.core.util.progress.ProgressMonitor.NULL_MONITOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.archive.ArchivalImportConfig;
import com.researchspace.archive.ArchiveImportScope;
import com.researchspace.model.User;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** RSDEV-2011: an archive item that cannot be imported does not stop the rest of the import. */
class ArchiveImportItemFailureIT extends RealTransactionSpringTestBase {

  private static final File DOCUMENTS_ARCHIVE =
      new File("src/test/resources/TestResources/archives/v1-35.zip");
  private static final int DOCUMENTS_IN_DOCUMENTS_ARCHIVE = 14;
  private static final Pattern DOCUMENT_XML =
      Pattern.compile("/doc_[^/]+/doc_[^/]+(?<!_form)\\.xml$");

  // 9 documents and 13 Gallery items; the METS file is in the Gallery but linked from no document
  private static final File GALLERY_ARCHIVE =
      new File("src/test/resources/TestResources/archives/RSPAC-890.zip");
  private static final int DOCUMENTS_IN_GALLERY_ARCHIVE = 9;
  private static final Pattern METS_METADATA =
      Pattern.compile(
          "^restored/media_metshandwrittenxml-25263/media_metshandwrittenxml-25263\\.xml$");
  private static final Pattern SCREENSHOT_PNG_FILE =
      Pattern.compile("^restored/media_Screenshot20140627at115909png-25302/[^/]+\\.png$");
  private static final Pattern METS_FILE =
      Pattern.compile("^restored/media_metshandwrittenxml-25263/mets-handwritten\\.xml$");

  private static final String OVERLONG_TEXT = "x".repeat(400);

  @TempDir File tempDir;

  private @Autowired ExportImport exportImportMgr;
  private @Autowired @Qualifier("importRecordsOnly") ImportStrategy importStrategy;
  private @Autowired JdbcTemplate jdbcTemplate;
  private @Autowired PlatformTransactionManager transactionManager;

  @Test
  void documentWithOverlongNameFailsAloneAndTheOthersAreImported() throws Exception {
    User importer = loggedInImporter();
    File archive =
        rewritten(
            DOCUMENTS_ARCHIVE,
            DOCUMENT_XML,
            xml ->
                xml.replaceFirst(
                    "<name>[^<]*</name>",
                    Matcher.quoteReplacement("<name>" + OVERLONG_TEXT + "</name>")));

    ImportArchiveReport report = importArchive(archive, importer);

    assertFalse(report.isSuccessful());
    assertEquals(1, report.getFailedItemCount());
    assertEquals(DOCUMENTS_IN_DOCUMENTS_ARCHIVE - 1, report.getImportedDocumentCount());
    assertThat(report.getErrorList().getErrorMessages())
        .singleElement()
        .asString()
        .contains("could not be imported: it holds a value the database cannot store")
        .doesNotContain("Data too long", "insert into", "update BaseRecord");
    assertImportedRecordsArePersisted(report);
  }

  @Test
  void galleryItemWithOverlongDescriptionFailsAloneAndTheOthersAreImported() throws Exception {
    User importer = loggedInImporter();
    File archive =
        rewritten(
            GALLERY_ARCHIVE,
            METS_METADATA,
            xml ->
                xml.replace(
                    "</archivalGalleryMetadata>",
                    "<description>" + OVERLONG_TEXT + "</description></archivalGalleryMetadata>"));

    ImportArchiveReport report = importArchive(archive, importer);

    assertFalse(report.isSuccessful());
    assertEquals(1, report.getFailedItemCount());
    assertEquals(DOCUMENTS_IN_GALLERY_ARCHIVE, report.getImportedDocumentCount());
    assertThat(report.getErrorList().getErrorMessages())
        .singleElement()
        .asString()
        .contains("mets-handwritten.xml could not be imported: it holds a value the database")
        .contains("error ID");
    assertImportedRecordsArePersisted(report);
    assertEquals(3, countOwnedRecordsNamed("apostropheError.PNG", importer));
    assertEquals(0, countOwnedRecordsNamed("mets-handwritten.xml", importer));
  }

  // every image in this archive is linked from a document; with no id mapping for the rejected
  // Gallery item, that document re-imports the linked Gallery file, which is rejected again
  @Test
  void galleryItemWithMismatchedContentIsCountedAsFailedAndTheOthersAreImported() throws Exception {
    User importer = loggedInImporter();
    File archive = rewritten(GALLERY_ARCHIVE, SCREENSHOT_PNG_FILE, png -> "not an image");

    ImportArchiveReport report = importArchive(archive, importer);

    assertFalse(report.isSuccessful());
    assertEquals(2, report.getFailedItemCount());
    assertEquals(DOCUMENTS_IN_GALLERY_ARCHIVE - 1, report.getImportedDocumentCount());
    assertThat(report.getErrorList().getErrorMessages())
        .hasSize(2)
        .allSatisfy(
            message ->
                assertThat(message)
                    .contains("its content does not match the image/png type")
                    .contains("error ID"))
        .anySatisfy(
            message ->
                assertThat(message)
                    .contains("Screen shot 2014-06-27 at 11.59.09.png could not be imported"))
        .anySatisfy(
            message ->
                assertThat(message)
                    .contains("doc_fromtest114template-25301 could not be imported"));
    assertImportedRecordsArePersisted(report);
    assertEquals(3, countOwnedRecordsNamed("apostropheError.PNG", importer));
  }

  @Test
  void itemFailureInsideACallersTransactionLetsTheCallerCommit() throws Exception {
    User importer = loggedInImporter();
    File archive = rewritten(GALLERY_ARCHIVE, METS_FILE, file -> null);

    ImportArchiveReport report =
        new TransactionTemplate(transactionManager)
            .execute(
                status -> {
                  try {
                    return importArchive(archive, importer);
                  } catch (Exception e) {
                    throw new IllegalStateException(e);
                  }
                });

    assertNotNull(report);
    assertEquals(1, report.getFailedItemCount());
    assertEquals(DOCUMENTS_IN_GALLERY_ARCHIVE, report.getImportedDocumentCount());
    assertImportedRecordsArePersisted(report);
    assertEquals(3, countOwnedRecordsNamed("apostropheError.PNG", importer));
  }

  private User loggedInImporter() throws Exception {
    User importer = createAndSaveUser(getRandomAlphabeticString("import"));
    initUser(importer);
    logoutAndLoginAs(importer);
    return importer;
  }

  private ImportArchiveReport importArchive(File archive, User importer) throws Exception {
    ArchivalImportConfig cfg = new ArchivalImportConfig();
    cfg.setScope(ArchiveImportScope.IGNORE_USERS_AND_GROUPS);
    cfg.setUser(importer.getUsername());
    return exportImportMgr.importArchive(
        archive, importer.getUsername(), cfg, NULL_MONITOR, importStrategy::doImport);
  }

  private void assertImportedRecordsArePersisted(ImportArchiveReport report) {
    for (BaseRecord imported : report.getImportedRecords()) {
      assertNotNull(imported.getId());
      assertEquals(
          1,
          jdbcTemplate.queryForObject(
              "select count(*) from BaseRecord where id = ?", Integer.class, imported.getId()));
    }
  }

  private int countOwnedRecordsNamed(String name, User owner) {
    return jdbcTemplate.queryForObject(
        "select count(*) from BaseRecord b join User u on u.id = b.owner_id"
            + " where b.name = ? and u.username = ?",
        Integer.class,
        name,
        owner.getUsername());
  }

  /**
   * Copies an archive, changing the first entry that matches; a change that returns null leaves the
   * entry out.
   */
  private File rewritten(File source, Pattern entryToChange, UnaryOperator<String> change)
      throws IOException {
    File out = new File(tempDir, "rewritten-" + source.getName());
    boolean changed = false;
    try (ZipFile in = new ZipFile(source);
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out))) {
      for (ZipEntry entry : in.stream().toList()) {
        byte[] content = in.getInputStream(entry).readAllBytes();
        if (!changed && entryToChange.matcher(entry.getName()).find()) {
          changed = true;
          String newContent = change.apply(new String(content, StandardCharsets.UTF_8));
          if (newContent == null) {
            continue;
          }
          content = newContent.getBytes(StandardCharsets.UTF_8);
        }
        zos.putNextEntry(new ZipEntry(entry.getName()));
        zos.write(content);
        zos.closeEntry();
      }
    }
    assertTrue(changed, "no entry matches " + entryToChange);
    return out;
  }
}
