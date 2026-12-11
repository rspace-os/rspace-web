package com.axiope.search;

import static com.researchspace.testutils.TestFactory.createAnyUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.dao.EcatDocumentFileDao;
import com.researchspace.search.impl.FileIndexer;
import com.researchspace.search.impl.IndexRebuildProgress;
import com.researchspace.search.impl.LuceneSearchStrategy;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class FileIndexSearchTest {

  class FileIndexerTSS extends FileIndexer {
    /** Overrides real setter to provide a test instance of the file index folder */
    public String getIndexFolderPath() {
      return indexPath;
    }

    protected void extractFiles(File folder, List<File> fileList) {
      super.extractFiles(folder, fileList);
      // get a determined order of files: alphabetically ascending
      fileList.sort(Comparator.comparing(File::getName));
    }
  }

  private @Mock EcatDocumentFileDao docDao;

  LuceneSearchStrategy searcher = new LuceneSearchStrategy();

  final String pdfPath = "src/test/resources/TestResources/smartscotland3.pdf";
  // this is 2nd in list when sorted alphabeticallt
  final String pdfCorruptedPath = "src/test/resources/TestResources/NotIndexable.pdf";
  // this should be indexed, even if failing fast
  final String msPath = "src/test/resources/TestResources/MSattachment.doc";
  final String odtPath = "src/test/resources/TestResources/ODT.odt";
  final String odsPath = "src/test/resources/TestResources/ODS.ods";
  final String odpPath = "src/test/resources/TestResources/ODP.odp";
  final String indexPath = "src/test/resources/indextest/file_store";
  final String pdfSearch = "algorithm";
  final String msSearch = "Fedora";
  final String odtSearch = "Cycling";
  final String odsSearch = "primers";
  final String odpSearch = "Olympics";
  final String docxWithEmbeddedPdfPath =
      "src/test/resources/TestResources/docWithEmbeddedEMFPDF.docx";

  String[] pathsToIndex = new String[] {pdfPath, msPath, odpPath, odsPath, odtPath};
  // corrupted is 3rd in list
  String[] pathsToIndexWithCorruptFile =
      new String[] {pdfPath, msPath, pdfCorruptedPath, odpPath, odsPath, odtPath};

  @TempDir File dataFolder;

  @TempDir File indexFolder;

  @AfterEach
  void closeSearcher() {
    searcher.close();
  }

  @Test
  void testAccept() {
    FileIndexer idxer = new FileIndexerTSS();
    assertTrue(idxer.accept(new File(pdfPath)));
    assertTrue(idxer.accept(new File(odtPath)));
    assertTrue(idxer.accept(new File(odsPath)));
    assertTrue(idxer.accept(new File(odpPath)));
    assertFalse(idxer.accept(RSpaceTestUtils.getResource("Picture1.png")));
  }

  private void setUpIndexFiles(boolean failFast, String... pathsToIndex) throws Exception {
    FileIndexer indexer;
    Stream.of(pathsToIndex)
        .forEach(
            (path) -> {
              File inF = new File(path);
              try {
                copyToDataFolder(inF);
              } catch (IOException e) {
                fail("Couldn't copy file to data folder for indexing: " + e.getMessage());
              }
            });

    indexer = new FileIndexerTSS();
    try {
      indexer.setIndexFolderDirectly(indexFolder);
      searcher.setIndexFolderDirectly(indexFolder);
      indexer.init(true);
      int indexedDocs = indexer.indexFolder(dataFolder, failFast);
      assertEquals(indexedDocs, indexer.getWriter().getDocStats().numDocs);
    } finally {
      indexer.close();
    }
  }

  private void copyToDataFolder(File inF) throws IOException {
    if (inF.exists()) {
      File ouF = new File(dataFolder, inF.getName());
      IOUtils.copy(new FileInputStream(inF), new FileOutputStream(ouF));
    }
  }

  @Test
  void failFastIndexerThrowsIAEForCorrupted() throws Exception {
    for (String path : pathsToIndexWithCorruptFile) {
      copyToDataFolder(new File(path));
    }
    FileIndexer indexer = new FileIndexerTSS();
    Logger logger = (Logger) LogManager.getLogger(IndexRebuildProgress.class);
    StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
    capture.start();
    logger.addAppender(capture);
    try {
      indexer.setIndexFolderDirectly(indexFolder);
      searcher.setIndexFolderDirectly(indexFolder);
      indexer.init(true);

      assertThrows(IOException.class, () -> indexer.indexFolder(dataFolder, true));
    } finally {
      logger.removeAppender(capture);
      capture.stop();
      indexer.close();
    }
    assertThat(capture.logContents).endsWith(", 1 of 6 indexed, 1 failed, 4 not attempted");
    assertThat(searcher.searchFiles(odtSearch, createAnyUser("any"))).isEmpty();
    // this gets indexed first, before NonIdexable.pdf, and can still be searched
    assertThat(searcher.searchFiles(msSearch, createAnyUser("any"))).hasSize(1);
  }

  @Test
  void failFastIndexerContinues() throws Exception {
    copyToDataFolder(RSpaceTestUtils.getResource("Picture1.png"));
    Logger logger = (Logger) LogManager.getLogger(IndexRebuildProgress.class);
    StringAppenderForTestLogging capture = new StringAppenderForTestLogging();
    capture.start();
    logger.addAppender(capture);
    try {
      setUpIndexFiles(false, pathsToIndexWithCorruptFile);
    } finally {
      logger.removeAppender(capture);
      capture.stop();
    }
    // even though an earlier file fails, this still gets indexed
    assertThat(searcher.searchFiles(odtSearch, createAnyUser("any"))).hasSize(1);
    // Picture1.png isn't accepted for indexing, so it's left out of the total
    assertThat(capture.logContents)
        .startsWith("Attachment search index: rebuild ended after ")
        .endsWith(", 5 of 6 indexed, 1 failed");
  }

  // this specific type of file (docx with embedded EMF with embedded PDF) has previously caused
  // indexing to fail, so test that it can be indexed and searched successfully
  @Test
  void testIndexingDocxWithEmbeddedPdf() throws Exception {
    setUpIndexFiles(true, docxWithEmbeddedPdfPath);

    List<FileSearchResult> results = searcher.searchFiles("Outer_haystack", createAnyUser("any"));

    assertThat(results.stream())
        .anyMatch(f -> f.getFileName().equals("docWithEmbeddedEMFPDF.docx"));
  }

  @Test
  void testFileSearcher() throws Exception {
    setUpIndexFiles(true, pathsToIndex);

    List<String> files = Arrays.asList(pdfPath, msPath, odtPath, odsPath, odpPath);
    List<String> terms = Arrays.asList(pdfSearch, msSearch, odtSearch, odsSearch, odpSearch);

    IntStream.range(0, files.size())
        .forEach(
            i -> {
              try {
                List<FileSearchResult> results =
                    searcher.searchFiles(terms.get(i), createAnyUser("any"));
                assertThat(results.stream())
                    .anyMatch(f -> f.getFileName().equals(FilenameUtils.getName(files.get(i))));
              } catch (IOException e) {
                e.printStackTrace();
              }
            });
  }
}
