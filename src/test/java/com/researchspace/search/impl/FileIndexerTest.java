package com.researchspace.search.impl;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.axiope.search.FileSearchResult;
import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.model.User;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.apache.lucene.codecs.CodecUtil;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.SegmentInfos;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.store.IOContext;
import org.apache.lucene.store.IndexOutput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class FileIndexerTest {

  @TempDir File indexFolder;

  @TempDir File dataFolder;

  @TempDir File uploadFolder;

  private final FaultInjectingIndexer indexer = new FaultInjectingIndexer();

  @AfterEach
  void tearDown() throws IOException {
    indexer.close();
  }

  @Test
  void deleteReindexRecoversFromIndexWrittenByUnsupportedLuceneVersion() throws IOException {
    File staleIndexFile = writePreLucene8SegmentsFile();
    indexer.setIndexFolderDirectly(indexFolder);

    indexer.init(true);

    assertTrue(indexer.isInitialised());
    assertEquals(0, indexer.getWriter().getDocStats().numDocs);
    assertThat(staleIndexFile).doesNotExist();
  }

  @Test
  void appendModeRecoversFromIndexWrittenByUnsupportedLuceneVersion() throws IOException {
    File staleIndexFile = writePreLucene8SegmentsFile();
    indexer.setIndexFolderDirectly(indexFolder);

    indexer.init(false);

    assertTrue(indexer.isInitialised());
    assertEquals(0, indexer.getWriter().getDocStats().numDocs);
    assertThat(staleIndexFile).doesNotExist();
  }

  @Test
  void appendModePreservesExistingCompatibleIndex() throws IOException {
    File toIndex = new File(dataFolder, "indexme.txt");
    FileUtils.writeStringToFile(toIndex, "some searchable content", UTF_8);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(false);
    indexer.indexFile(toIndex);
    indexer.close();

    FileIndexer reopened = new FileIndexer();
    reopened.setIndexFolderDirectly(indexFolder);
    reopened.init(false);
    assertEquals(1, reopened.getWriter().getDocStats().numDocs);
    reopened.close();
  }

  @Test
  void concurrentlyIndexedFilesAreAllSearchable() throws Exception {
    List<String> searchTerms =
        List.of("alphaunique", "bravounique", "charlieunique", "deltaunique");
    List<File> files = new ArrayList<>();
    for (int i = 0; i < searchTerms.size(); i++) {
      File file = new File(dataFolder, i + ".txt");
      FileUtils.writeStringToFile(file, "content containing " + searchTerms.get(i), UTF_8);
      files.add(file);
    }

    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    ExecutorService executor = Executors.newFixedThreadPool(files.size());
    try {
      List<Future<?>> indexingTasks = new ArrayList<>();
      for (File file : files) {
        indexingTasks.add(
            executor.submit(
                () -> {
                  indexer.indexFile(file);
                  return null;
                }));
      }
      for (Future<?> task : indexingTasks) {
        task.get(10, TimeUnit.SECONDS);
      }
    } finally {
      executor.shutdownNow();
    }

    LuceneSearchStrategy searcher = new LuceneSearchStrategy();
    searcher.setIndexFolderDirectly(indexFolder);
    User user = TestFactory.createAnyUser("any");
    for (int i = 0; i < files.size(); i++) {
      List<FileSearchResult> results = searcher.searchFiles(searchTerms.get(i), user);
      String expectedFileName = files.get(i).getName();
      assertTrue(
          results.stream().map(FileSearchResult::getFileName).anyMatch(expectedFileName::equals));
    }
  }

  @Test
  void rebuildCommitsOncePerBatchAndAtEnd() throws IOException {
    writeTextFiles(5);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    long generationBefore = latestCommitGeneration();
    indexer.rebuildCommitInterval = 2;

    int indexed = indexer.indexFolder(dataFolder, false);

    assertEquals(5, indexed);
    assertEquals(3, latestCommitGeneration() - generationBefore);
    assertEquals(5, committedDocumentCount());
  }

  @Test
  void rebuildCommitsAddedDocumentsWhenFailFastAborts() throws IOException {
    writeTextFiles(6);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    indexer.rebuildCommitInterval = 2;
    indexer.failOnDocument = 4;

    IOException thrown =
        assertThrows(IOException.class, () -> indexer.indexFolder(dataFolder, true));

    assertSame(indexer.injectedAddFailure, thrown);
    assertEquals(3, committedDocumentCount());
  }

  @Test
  void rebuildCommitsAddedDocumentsWhenParserLinkageErrorAborts() throws IOException {
    writeTextFiles(6);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    indexer.rebuildCommitInterval = 2;
    indexer.failOnDocument = 4;
    indexer.addFailure = indexer.injectedLinkageError;

    NoClassDefFoundError thrown =
        assertThrows(NoClassDefFoundError.class, () -> indexer.indexFolder(dataFolder, false));

    assertSame(indexer.injectedLinkageError, thrown);
    assertEquals(3, committedDocumentCount());
  }

  @Test
  void failedBatchCommitStopsTheRebuild() throws IOException {
    writeTextFiles(3);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    indexer.rebuildCommitInterval = 1;
    indexer.failCommits = true;

    IOException thrown =
        assertThrows(IOException.class, () -> indexer.indexFolder(dataFolder, false));

    assertSame(indexer.injectedCommitFailure, thrown);
    assertThat(thrown.getSuppressed()).isEmpty();
    assertEquals(1, indexer.documentsRead);
  }

  @Test
  void failedFinalCommitPropagates() throws IOException {
    writeTextFiles(2);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    indexer.failCommits = true;

    Logger progressLogger = (Logger) LogManager.getLogger(IndexRebuildProgress.class);
    StringAppenderForTestLogging summary = new StringAppenderForTestLogging();
    summary.start();
    progressLogger.addAppender(summary);
    try {
      IOException thrown =
          assertThrows(IOException.class, () -> indexer.indexFolder(dataFolder, false));

      assertSame(indexer.injectedCommitFailure, thrown);
    } finally {
      progressLogger.removeAppender(summary);
      summary.stop();
    }
    assertThat(summary.logContents).contains("2 of 2 added, 0 committed, 0 failed");
    assertEquals(0, committedDocumentCount());
  }

  @Test
  void failedBestEffortCommitIsSuppressed() throws IOException {
    writeTextFiles(3);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    indexer.failOnDocument = 2;
    indexer.failCommits = true;

    IOException thrown =
        assertThrows(IOException.class, () -> indexer.indexFolder(dataFolder, true));

    assertSame(indexer.injectedAddFailure, thrown);
    assertThat(thrown.getSuppressed()).containsExactly(indexer.injectedCommitFailure);
  }

  @Test
  void rebuildCountExcludesAnUploadAwaitingItsCommit() throws Exception {
    writeTextFiles(3);
    File upload = new File(uploadFolder, "upload.txt");
    FileUtils.writeStringToFile(upload, "uploaded content", UTF_8);
    indexer.setIndexFolderDirectly(indexFolder);
    indexer.init(true);
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      indexer.afterRebuildCommit =
          () ->
              executor.submit(
                  () -> {
                    indexer.pausedUploadThread = Thread.currentThread();
                    indexer.indexFile(upload);
                    return null;
                  });

      int indexed = indexer.indexFolder(dataFolder, false);

      assertEquals(3, indexed);
      assertEquals(3, committedDocumentCount());
      assertEquals(4, indexer.getWriter().getDocStats().numDocs);
      indexer.releaseUpload.countDown();
      executor.shutdown();
      assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
      assertEquals(4, committedDocumentCount());
    } finally {
      indexer.releaseUpload.countDown();
      executor.shutdownNow();
    }
  }

  private void writeTextFiles(int count) throws IOException {
    for (int i = 0; i < count; i++) {
      FileUtils.writeStringToFile(new File(dataFolder, i + ".txt"), "content " + i, UTF_8);
    }
  }

  private long latestCommitGeneration() throws IOException {
    try (Directory dir = FSDirectory.open(indexFolder.toPath())) {
      return SegmentInfos.readLatestCommit(dir).getGeneration();
    }
  }

  private int committedDocumentCount() throws IOException {
    try (Directory dir = FSDirectory.open(indexFolder.toPath());
        DirectoryReader reader = DirectoryReader.open(dir)) {
      return reader.numDocs();
    }
  }

  private static class FaultInjectingIndexer extends FileIndexer {
    final IOException injectedAddFailure = new IOException("injected add failure");
    final NoClassDefFoundError injectedLinkageError =
        new NoClassDefFoundError("injected parser linkage error");
    final IOException injectedCommitFailure = new IOException("injected commit failure");
    Throwable addFailure = injectedAddFailure;
    int failOnDocument = -1;
    boolean failCommits;
    int documentsRead;

    /**
     * Starts an upload once, on the rebuild thread, after the rebuild's first commit; the rebuild
     * then waits until the upload has added its document and is paused before its own commit.
     */
    Runnable afterRebuildCommit;

    volatile Thread pausedUploadThread;
    final CountDownLatch uploadAdded = new CountDownLatch(1);
    final CountDownLatch releaseUpload = new CountDownLatch(1);

    @Override
    Document getIndexDocument(File file) throws IOException {
      if (Thread.currentThread() != pausedUploadThread && ++documentsRead == failOnDocument) {
        if (addFailure instanceof Error error) {
          throw error;
        }
        throw (IOException) addFailure;
      }
      return super.getIndexDocument(file);
    }

    @Override
    public void commit() throws IOException {
      if (Thread.currentThread() == pausedUploadThread) {
        uploadAdded.countDown();
        awaitQuietly(releaseUpload);
      } else if (failCommits) {
        throw injectedCommitFailure;
      }
      super.commit();
      if (afterRebuildCommit != null && Thread.currentThread() != pausedUploadThread) {
        Runnable startUpload = afterRebuildCommit;
        afterRebuildCommit = null;
        startUpload.run();
        awaitQuietly(uploadAdded);
      }
    }

    private static void awaitQuietly(CountDownLatch latch) throws IOException {
      try {
        if (!latch.await(10, TimeUnit.SECONDS)) {
          throw new IOException("timed out waiting for the paused upload");
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
    }
  }

  /**
   * Writes a segments file whose header declares format version 6, the version written by the
   * Lucene 5.5.5 in use before the Hibernate Search 6 upgrade, which current Lucene refuses to open
   * (it reads indexes created with release 8.0 and later only). Also writes a segment data file
   * alongside it, and returns that file so tests can assert the stale index was wiped: an empty
   * fresh index never writes one, whereas its first commit can reuse the name segments_1.
   */
  private File writePreLucene8SegmentsFile() throws IOException {
    try (Directory dir = FSDirectory.open(indexFolder.toPath());
        IndexOutput out = dir.createOutput("segments_1", IOContext.DEFAULT)) {
      CodecUtil.writeHeader(out, "segments", 6);
    }
    File staleSegmentData = new File(indexFolder, "_0.cfs");
    FileUtils.writeStringToFile(staleSegmentData, "stale segment data", UTF_8);
    return staleSegmentData;
  }
}
