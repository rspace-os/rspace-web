package com.axiope.search;

import com.researchspace.model.User;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Strategy interface to abstract different searching strategies */
public interface FileSearchStrategy {

  /**
   * @param searchStr The search term. Implementations should specify any restrictions on the search
   *     term.
   * @param subject The user performing the search, can be <code>null</code> if user information is
   *     not needed
   * @return
   * @throws IOException
   */
  List<FileSearchResult> searchFiles(String searchStr, User subject) throws IOException;

  /**
   * Files whose contents match every search string. This default intersects separate searches, so
   * each search's hit limit applies before intersecting; strategies that can combine the strings
   * into one query should override it.
   *
   * @param searchStrs one or more search strings, each with the same restrictions as in {@link
   *     #searchFiles(String, User)}
   * @param subject The user performing the search
   */
  default List<FileSearchResult> searchFilesMatchingAll(List<String> searchStrs, User subject)
      throws IOException {
    List<FileSearchResult> files = new ArrayList<>(searchFiles(searchStrs.get(0), subject));
    for (String searchStr : searchStrs.subList(1, searchStrs.size())) {
      if (files.isEmpty()) {
        break;
      }
      Set<String> matchingPaths =
          searchFiles(searchStr, subject).stream()
              .map(FileSearchResult::getRspaceRelativePath)
              .collect(Collectors.toSet());
      files.removeIf(file -> !matchingPaths.contains(file.getRspaceRelativePath()));
    }
    return files;
  }

  /**
   * Set the number of search hits to limit search to
   *
   * @param nbrDocs
   */
  void setDefaultReturnDocs(int nbrDocs);

  /**
   * Boolean test as to whether search is local to the RSpace server, or is an external search (e.g
   * with Egnyte)
   *
   * @return <code>true</code> if the search is local (i.e. standard default filestore) or <code>
   *     false</code> otherwise.
   */
  boolean isLocal();
}
