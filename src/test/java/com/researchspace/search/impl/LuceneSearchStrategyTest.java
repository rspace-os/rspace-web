package com.researchspace.search.impl;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.axiope.search.FileSearchResult;
import com.researchspace.model.User;
import com.researchspace.search.impl.LuceneSearchStrategy.Lease;
import com.researchspace.testutils.TestFactory;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.commons.io.FileUtils;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexWriterConfig.OpenMode;
import org.apache.lucene.index.SegmentInfos;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.store.FilterDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LuceneSearchStrategyTest {

  @TempDir File folderA;
  @TempDir File folderB;
  @TempDir File dataFolder;

  private final User user = TestFactory.createAnyUser("any");
  private final CountingStrategy strategy = new CountingStrategy();
  private final List<FileIndexer> indexers = new ArrayList<>();

  @AfterEach
  void tearDown() throws IOException {
    strategy.close();
    for (FileIndexer indexer : indexers) {
      indexer.close();
    }
  }

  @Test
  void reusesReaderWhenIndexUnchanged() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);

    assertEquals(List.of("a1.txt"), search("alpha"));
    assertEquals(List.of("a1.txt"), search("alpha"));

    Lease first = strategy.lease();
    strategy.release(first);
    Lease second = strategy.lease();
    strategy.release(second);
    assertSame(first.searcher().getIndexReader(), second.searcher().getIndexReader());
    assertEquals(1, strategy.managers);
  }

  @Test
  void seesFilesIndexedAfterFirstSearch() throws Exception {
    FileIndexer indexer = indexer(folderA);
    indexer.indexFile(file("a1.txt", "alpha"));
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("a1.txt"), search("alpha"));

    indexer.indexFile(file("a2.txt", "alpha bravo"));

    assertThat(search("alpha")).containsExactlyInAnyOrder("a1.txt", "a2.txt");
    assertEquals(List.of("a2.txt"), search("bravo"));
    assertEquals(1, strategy.managers);
  }

  @Test
  void matchesFreshReaderAfterCommitDeleteAndRebuild() throws Exception {
    FileIndexer indexer = indexer(folderA);
    indexer.indexFile(file("a1.txt", "common alpha"));
    indexer.indexFile(file("a2.txt", "common common bravo"));
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(freshHits(folderA, "common"), search("common"));

    indexer.indexFile(file("a3.txt", "common common common"));
    assertEquals(freshHits(folderA, "common"), search("common"));

    indexer.getWriter().deleteDocuments(new Term(FileIndexer.FIELD_NAME, "a2.txt"));
    indexer.commit();
    assertEquals(freshHits(folderA, "common"), search("common"));
    assertThat(search("common")).doesNotContain("a2.txt");

    indexer.close();
    FileIndexer rebuilder = new FileIndexer();
    indexers.add(rebuilder);
    rebuilder.setIndexFolderDirectly(folderA);
    rebuilder.init(true);
    rebuilder.indexFile(file("b1.txt", "common delta"));
    rebuilder.indexFile(file("b2.txt", "common common"));

    assertEquals(freshHits(folderA, "common"), search("common"));
    assertThat(search("common")).containsExactlyInAnyOrder("b1.txt", "b2.txt");
  }

  @Test
  void switchesToNewIndexFolder() throws Exception {
    indexInto(folderA, "a1.txt", "shared alpha");
    indexInto(folderB, "b1.txt", "shared bravo");
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("a1.txt"), search("shared"));

    strategy.setIndexFolderDirectly(folderB);

    assertEquals(List.of("b1.txt"), search("shared"));
    assertEquals(2, strategy.managers);
    assertEquals(1, strategy.directories.get(0).closes);
    assertEquals(0, strategy.directories.get(1).closes);
  }

  @Test
  void twoLiveGenerationsAcrossSwitchAndClose() throws Exception {
    indexInto(folderA, "a1.txt", "shared alpha");
    indexInto(folderB, "b1.txt", "shared bravo");
    strategy.setIndexFolderDirectly(folderA);
    Lease onA = strategy.lease();

    strategy.setIndexFolderDirectly(folderB);
    assertEquals(List.of("b1.txt"), search("shared"));
    CountingDirectory dirA = strategy.directories.get(0);
    CountingDirectory dirB = strategy.directories.get(1);
    assertEquals(0, dirA.closes);
    Lease onB = strategy.lease();

    strategy.close();
    assertThrows(IllegalStateException.class, strategy::lease);

    assertEquals(List.of("a1.txt"), hits(onA, "shared"));
    strategy.release(onA);
    assertEquals(1, dirA.closes);
    assertEquals(0, dirB.closes);

    strategy.release(onB);
    assertEquals(1, dirA.closes);
    assertEquals(1, dirB.closes);
  }

  @Test
  void missingIndexReturnsEmptyThenRecovers() throws Exception {
    strategy.setIndexFolderDirectly(folderA);

    assertThat(search("alpha")).isEmpty();
    assertThat(search("alpha")).isEmpty();
    assertNull(strategy.currentGeneration());
    assertThat(strategy.directories).hasSize(2).allMatch(d -> d.closes == 1);

    indexInto(folderA, "a1.txt", "alpha");
    assertEquals(List.of("a1.txt"), search("alpha"));
  }

  @Test
  void emptiedFolderUnderOpenReaderReturnsEmpty() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("a1.txt"), search("alpha"));

    FileUtils.cleanDirectory(folderA);

    assertThat(search("alpha")).isEmpty();
    indexInto(folderA, "a2.txt", "alpha");
    assertEquals(List.of("a2.txt"), search("alpha"));
  }

  @Test
  void deletedFolderUnderOpenReaderReturnsEmpty() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("a1.txt"), search("alpha"));

    FileUtils.deleteDirectory(folderA);

    assertThat(search("alpha")).isEmpty();
    indexInto(folderA, "a2.txt", "alpha");
    assertEquals(List.of("a2.txt"), search("alpha"));
  }

  @Test
  void rebuiltWithDifferentCommitCountReturnsNewFile() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    indexInto(folderA, "a2.txt", "alpha");
    indexInto(folderA, "a3.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    assertThat(search("alpha")).hasSize(3);

    FileUtils.cleanDirectory(folderA);
    indexInto(folderA, "b1.txt", "bravo");

    assertEquals(List.of("b1.txt"), search("bravo"));
    assertThat(search("alpha")).isEmpty();
  }

  @Test
  void rebuiltWithSameCommitCountReturnsNewFile() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("a1.txt"), search("alpha"));
    long resetsBefore = FileIndexer.resetCount();

    FileUtils.cleanDirectory(folderA);
    indexInto(folderA, "b1.txt", "bravo");

    assertEquals(List.of("b1.txt"), search("bravo"));
    assertThat(search("alpha")).isEmpty();
    assertNotEquals(resetsBefore, FileIndexer.resetCount());
  }

  @Test
  void externalReplacementWithSameVersionIsDetected() throws Exception {
    File sourceB = new File(dataFolder, "indexB");
    File sourceC = new File(dataFolder, "indexC");
    writePlainIndex(sourceB, "b1.txt", "bravo");
    writePlainIndex(sourceC, "c1.txt", "charlie");
    SegmentInfos infosB = latestCommit(sourceB);
    SegmentInfos infosC = latestCommit(sourceC);
    assertEquals(infosB.getVersion(), infosC.getVersion());
    assertFalse(Arrays.equals(infosB.getId(), infosC.getId()));

    FileUtils.copyDirectory(sourceB, folderA);
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("b1.txt"), search("bravo"));
    long resetsBefore = FileIndexer.resetCount();

    FileUtils.cleanDirectory(folderA);
    FileUtils.copyDirectory(sourceC, folderA);

    assertEquals(resetsBefore, FileIndexer.resetCount());
    assertEquals(freshHits(folderA, "charlie"), search("charlie"));
    assertEquals(List.of("c1.txt"), search("charlie"));
    assertThat(search("bravo")).isEmpty();
  }

  @Test
  void rebuildThroughInitTrueIsPickedUp() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    assertEquals(List.of("a1.txt"), search("alpha"));
    long resetsBefore = FileIndexer.resetCount();

    FileIndexer rebuilder = new FileIndexer();
    indexers.add(rebuilder);
    rebuilder.setIndexFolderDirectly(folderA);
    rebuilder.init(true);
    rebuilder.indexFile(file("b1.txt", "bravo"));

    assertEquals(List.of("b1.txt"), search("bravo"));
    assertThat(search("alpha")).isEmpty();
    assertNotEquals(resetsBefore, FileIndexer.resetCount());
    assertEquals(2, strategy.managers);
  }

  @Test
  void retargetedSymlinkServesNewIndex() throws Exception {
    indexInto(folderA, "a1.txt", "shared alpha");
    indexInto(folderB, "b1.txt", "shared bravo");
    Path link = dataFolder.toPath().resolve("index-link");
    Files.createSymbolicLink(link, folderA.toPath());
    strategy.setIndexFolderDirectly(link.toFile());
    assertEquals(List.of("a1.txt"), search("shared"));
    long resetsBefore = FileIndexer.resetCount();

    Files.delete(link);
    Files.createSymbolicLink(link, folderB.toPath());

    assertEquals(resetsBefore, FileIndexer.resetCount());
    assertEquals(List.of("b1.txt"), search("shared"));
    assertThat(search("alpha")).isEmpty();
  }

  @Test
  void failedCommitCheckReleasesSearcher() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    Lease first = strategy.lease();
    IndexReader oldReader = first.searcher().getIndexReader();
    strategy.release(first);
    strategy.commitReadFailure = new IOException("too many open files");

    assertEquals(List.of("a1.txt"), search("alpha"));

    assertEquals(0, oldReader.getRefCount());
    assertEquals(2, strategy.managers);
  }

  @Test
  void closeIsTerminal() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    search("alpha");

    strategy.close();
    strategy.close();

    assertThrows(IllegalStateException.class, () -> strategy.searchFiles("alpha", user));
    assertEquals(1, strategy.directories.get(0).closes);
  }

  @Test
  void directoryClosedWhenManagerConstructionFails() throws Exception {
    indexInto(folderA, "a1.txt", "alpha");
    strategy.setIndexFolderDirectly(folderA);
    strategy.managerFailure = new IOException("cannot open reader");

    assertThrows(IOException.class, () -> strategy.searchFiles("alpha", user));

    assertEquals(1, strategy.directories.get(0).closes);
    assertNull(strategy.currentGeneration());
  }

  private List<String> search(String term) throws IOException {
    return strategy.searchFiles(term, user).stream().map(FileSearchResult::getFileName).toList();
  }

  private static List<String> hits(Lease lease, String term) throws Exception {
    return names(lease.searcher(), term);
  }

  /** Searches the folder the way the strategy did before readers were reused. */
  private static List<String> freshHits(File folder, String term) throws Exception {
    try (Directory dir = FSDirectory.open(folder.toPath());
        DirectoryReader reader = DirectoryReader.open(dir)) {
      return names(new IndexSearcher(reader), term);
    }
  }

  private static List<String> names(IndexSearcher searcher, String term) throws Exception {
    QueryParser parser = new QueryParser(FileIndexer.FIELD_CONTENTS, new StandardAnalyzer());
    TopDocs docs = searcher.search(parser.parse(QueryParser.escape(term)), 100);
    List<String> names = new ArrayList<>();
    for (ScoreDoc scoreDoc : docs.scoreDocs) {
      names.add(searcher.doc(scoreDoc.doc).get(FileIndexer.FIELD_NAME));
    }
    return names;
  }

  /** Indexes one file into the folder with a new indexer, one commit. */
  private void indexInto(File folder, String name, String content) throws IOException {
    FileIndexer indexer = indexer(folder);
    indexer.indexFile(file(name, content));
    indexer.close();
  }

  private FileIndexer indexer(File folder) throws IOException {
    FileIndexer indexer = new FileIndexer();
    indexers.add(indexer);
    indexer.setIndexFolderDirectly(folder);
    indexer.init(false);
    return indexer;
  }

  private File file(String name, String content) throws IOException {
    File file = new File(dataFolder, name);
    FileUtils.writeStringToFile(file, content, UTF_8);
    return file;
  }

  private static void writePlainIndex(File folder, String name, String content) throws IOException {
    IndexWriterConfig config = new IndexWriterConfig(new StandardAnalyzer());
    config.setOpenMode(OpenMode.CREATE);
    try (Directory dir = FSDirectory.open(folder.toPath());
        IndexWriter writer = new IndexWriter(dir, config)) {
      Document doc = new Document();
      doc.add(new TextField(FileIndexer.FIELD_CONTENTS, content, Field.Store.NO));
      doc.add(new StringField(FileIndexer.FIELD_NAME, name, Field.Store.YES));
      doc.add(new StringField(FileIndexer.FIELD_PATH, "/data/file_store/" + name, Field.Store.YES));
      writer.addDocument(doc);
      writer.commit();
    }
  }

  private static SegmentInfos latestCommit(File folder) throws IOException {
    try (Directory dir = FSDirectory.open(folder.toPath())) {
      return SegmentInfos.readLatestCommit(dir);
    }
  }

  /**
   * Counts searcher managers built, wraps each directory to count its closes, and can fail a commit
   * ID read.
   */
  static class CountingStrategy extends LuceneSearchStrategy {
    int managers;
    IOException managerFailure;
    IOException commitReadFailure;
    final List<CountingDirectory> directories = new ArrayList<>();

    @Override
    Directory openDirectory(Path folder) throws IOException {
      CountingDirectory dir = new CountingDirectory(super.openDirectory(folder));
      directories.add(dir);
      return dir;
    }

    @Override
    SearcherManager newManager(Directory dir) throws IOException {
      if (managerFailure != null) {
        throw managerFailure;
      }
      managers++;
      return super.newManager(dir);
    }

    /** Fails the next commit ID read once, after a searcher has been acquired for it. */
    @Override
    SegmentInfos readLatestCommit(Directory dir) throws IOException {
      IOException failure = commitReadFailure;
      if (failure != null) {
        commitReadFailure = null;
        throw failure;
      }
      return super.readLatestCommit(dir);
    }
  }

  static class CountingDirectory extends FilterDirectory {
    int closes;

    CountingDirectory(Directory in) {
      super(in);
    }

    @Override
    public void close() throws IOException {
      closes++;
      super.close();
    }
  }
}
