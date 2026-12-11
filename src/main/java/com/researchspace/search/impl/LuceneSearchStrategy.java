package com.researchspace.search.impl;

import com.axiope.search.FileSearchResult;
import com.axiope.search.FileSearchStrategy;
import com.axiope.search.SearchQueryParseException;
import com.researchspace.model.User;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexNotFoundException;
import org.apache.lucene.index.SegmentInfos;
import org.apache.lucene.index.StandardDirectoryReader;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

/**
 * Performs Lucene search on locally indexed FileStore.
 *
 * <p>Keeps one reader generation (directory plus {@link SearcherManager}) per index folder and
 * refreshes it per search, instead of opening a new reader for every search. A generation is
 * replaced when the folder or the real path it links to changes, when {@link
 * FileIndexer#resetCount()} reports a destructive reset, or when refreshing fails or does not reach
 * the latest commit on disk. A replaced generation stays open until the last search using it
 * releases it.
 */
@Slf4j
public class LuceneSearchStrategy extends AttachmentSearchBase
    implements FileSearchStrategy, Closeable {
  private int defaultReturnDocs;
  private boolean isInitialized = false;

  private final Object lock = new Object();
  private Generation current;
  private boolean closed;

  /** One open directory and searcher manager for an index folder; guarded by {@code lock}. */
  static final class Generation {
    final Path folder;
    final Directory dir;
    final SearcherManager manager;
    final long resetCount;
    int active;
    boolean retired;

    Generation(Path folder, Directory dir, SearcherManager manager, long resetCount) {
      this.folder = folder;
      this.dir = dir;
      this.manager = manager;
      this.resetCount = resetCount;
    }
  }

  /** A searcher acquired for one search, released to the generation it came from. */
  record Lease(Generation generation, IndexSearcher searcher) {}

  public LuceneSearchStrategy() {
    super();
    defaultReturnDocs = 100;
  }

  public LuceneSearchStrategy(int defaultReturnDocs) {
    super();
    this.defaultReturnDocs = defaultReturnDocs;
  }

  public int getDefaultReturnDocs() {
    return defaultReturnDocs;
  }

  public void setDefaultReturnDocs(int nbrDocs) {
    defaultReturnDocs = nbrDocs;
  }

  @Override
  public void setIndexFolderDirectly(File indexFolder) {
    synchronized (lock) {
      super.setIndexFolderDirectly(indexFolder);
    }
  }

  public List<FileSearchResult> searchFiles(String searchStr, User subject) throws IOException {
    Lease lease = lease();
    if (lease == null) {
      // Index has not been initialised yet (no attachments have been indexed); return empty
      // results.
      log.info(
          "Attachment search index not found at {}, returning empty results", getIndexFolderPath());
      return new ArrayList<>();
    }
    try {
      // allow parser AND/OR, default tokenize is OR
      QueryParser queryParser = new QueryParser(FileIndexer.FIELD_CONTENTS, new StandardAnalyzer());
      Query query = queryParser.parse(QueryParser.escape(searchStr));
      TopDocs docs = lease.searcher().search(query, defaultReturnDocs);
      return setResultFiles(lease.searcher(), docs);
    } catch (ParseException e) {
      throw new SearchQueryParseException(e);
    } finally {
      release(lease);
    }
  }

  /**
   * Acquires a searcher on the latest commit of the current index folder.
   *
   * @return the lease, or {@code null} when the folder holds no index yet
   */
  Lease lease() throws IOException {
    synchronized (lock) {
      if (closed) {
        throw new IllegalStateException("attachment search closed");
      }
      if (!isInitialized) {
        setIndexFolder();
      }
      Path folder = realFolder(getIndexFolder().toPath());
      if (current != null
          && (!current.folder.equals(folder) || current.resetCount != FileIndexer.resetCount())) {
        retire(current);
        current = null;
      }
      if (current != null) {
        try {
          Lease lease = acquireLatest(current);
          if (lease != null) {
            return lease;
          }
          log.info("Attachment search index at {} was replaced, reopening it", folder);
        } catch (IOException | IllegalStateException e) {
          log.warn(
              "Reopening attachment search index at {} after refresh failed: {}",
              folder,
              e.toString());
        }
        retire(current);
        current = null;
      }
      Generation fresh;
      try {
        fresh = openGeneration(folder);
      } catch (IndexNotFoundException e) {
        return null;
      }
      current = fresh;
      // just opened on the latest commit: a commit landing since then is picked up by the next
      // search's refresh, as a reader opened just before a commit always was
      IndexSearcher searcher = fresh.manager.acquire();
      fresh.active++;
      return new Lease(fresh, searcher);
    }
  }

  /**
   * Resolves symlinks, as {@link FSDirectory} does when it opens, so a link retargeted to another
   * index gets a new generation. A missing folder keeps its configured path: opening creates it.
   */
  private static Path realFolder(Path folder) throws IOException {
    try {
      return folder.toRealPath();
    } catch (NoSuchFileException e) {
      return folder;
    }
  }

  /** Refreshes the generation; returns null when its reader is not on the latest commit. */
  private Lease acquireLatest(Generation g) throws IOException {
    g.manager.maybeRefresh();
    IndexSearcher searcher = g.manager.acquire();
    boolean leased = false;
    try {
      if (!isLatestCommit(searcher, g.dir)) {
        return null;
      }
      g.active++;
      leased = true;
      return new Lease(g, searcher);
    } finally {
      if (!leased) {
        g.manager.release(searcher);
      }
    }
  }

  /**
   * Compares commit IDs, since a refresh compares only the commit version and so misses an index
   * replaced at the same path with the same version.
   */
  private boolean isLatestCommit(IndexSearcher searcher, Directory dir) throws IOException {
    if (!(searcher.getIndexReader() instanceof StandardDirectoryReader reader)) {
      return true;
    }
    return Arrays.equals(reader.getSegmentInfos().getId(), readLatestCommit(dir).getId());
  }

  SegmentInfos readLatestCommit(Directory dir) throws IOException {
    return SegmentInfos.readLatestCommit(dir);
  }

  void release(Lease lease) throws IOException {
    Generation g = lease.generation();
    try {
      g.manager.release(lease.searcher());
    } finally {
      synchronized (lock) {
        g.active--;
        if (g.retired && g.active == 0) {
          closeGeneration(g);
        }
      }
    }
  }

  private Generation openGeneration(Path folder) throws IOException {
    // read before opening, so a reset finishing during the open causes a reopen, never a miss
    long resets = FileIndexer.resetCount();
    Directory dir = openDirectory(folder);
    SearcherManager manager;
    try {
      manager = newManager(dir);
    } catch (IOException | RuntimeException e) {
      try {
        dir.close();
      } catch (IOException closeFailure) {
        e.addSuppressed(closeFailure);
      }
      throw e;
    }
    return new Generation(folder, dir, manager, resets);
  }

  Directory openDirectory(Path folder) throws IOException {
    return FSDirectory.open(folder);
  }

  SearcherManager newManager(Directory dir) throws IOException {
    return new SearcherManager(dir, null);
  }

  Generation currentGeneration() {
    synchronized (lock) {
      return current;
    }
  }

  private void retire(Generation g) {
    g.retired = true;
    if (g.active == 0) {
      closeGeneration(g);
    }
  }

  private static void closeGeneration(Generation g) {
    try {
      g.manager.close();
    } catch (IOException | RuntimeException e) {
      log.warn("Could not close attachment search reader for {}", g.folder, e);
    }
    try {
      g.dir.close();
    } catch (IOException | RuntimeException e) {
      log.warn("Could not close attachment search directory {}", g.folder, e);
    }
  }

  /**
   * Stops searching: later searches throw {@link IllegalStateException}, searches already running
   * finish, and the reader closes when the last of them releases it. Called by Spring at context
   * close; a second call does nothing.
   */
  @Override
  public void close() {
    synchronized (lock) {
      if (closed) {
        return;
      }
      closed = true;
      if (current != null) {
        retire(current);
        current = null;
      }
    }
  }

  // ------------------support method --------------------
  List<FileSearchResult> setResultFiles(IndexSearcher searcher, TopDocs docs) throws IOException {
    List<FileSearchResult> lst = new ArrayList<>();
    for (ScoreDoc sdc : docs.scoreDocs) {
      Document dc = searcher.doc(sdc.doc);
      FileSearchResult rf =
          FileSearchResult.builder()
              .fileName(dc.get(FileIndexer.FIELD_NAME))
              .filePath(dc.get(FileIndexer.FIELD_PATH))
              .score(sdc.doc)
              .rspaceRelativePath(absPathToRelPath(dc.get(FileIndexer.FIELD_PATH)))
              .build();
      lst.add(rf);
    }
    return lst;
  }

  public static String absPathToRelPath(String absPath) {
    return absPath.substring(absPath.lastIndexOf("file_store") + 11);
  }
}
