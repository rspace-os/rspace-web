package com.researchspace.service.inventory;

import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.service.inventory.csvexport.CsvExportMode;
import java.io.File;
import java.io.IOException;
import java.util.List;

/** To deal with inventory export requests. */
public interface InventoryExportManager {

  /**
   * Exports the items with the given global ids as CSV. Writes one file per non-empty section, in
   * export order, into {@code targetFolder}; writes no file for an empty section. Exported entities
   * stay attached to the current session. On an exception, files already written stay in {@code
   * targetFolder} for the caller to delete.
   *
   * @param globalIds items to export
   * @param exportMode full or compact
   * @param includeSampleContent whether a sample's subsamples should also be exported
   * @param includeContainerContent whether a container's content should also be exported
   * @param targetFolder existing folder to write the section files into
   * @param fileNamePrefix prefix of each section file name
   * @param user the exporting user
   * @return the written section files, in export order
   * @throws IOException if a section file cannot be written
   */
  List<File> exportSelectedItemsToCsvFiles(
      List<GlobalIdentifier> globalIds,
      CsvExportMode exportMode,
      boolean includeSampleContent,
      boolean includeContainerContent,
      File targetFolder,
      String fileNamePrefix,
      User user)
      throws IOException;

  /**
   * Exports all items owned by the given users as CSV, with the same file layout and failure
   * behaviour as {@link #exportSelectedItemsToCsvFiles}.
   *
   * @param usersToExport usernames whose items to export
   * @param exportMode full or compact
   * @param includeContainerContent whether a container's content should also be exported
   * @param targetFolder existing folder to write the section files into
   * @param fileNamePrefix prefix of each section file name
   * @param user the exporting user
   * @return the written section files, in export order
   * @throws IOException if a section file cannot be written
   */
  List<File> exportUserItemsToCsvFiles(
      List<String> usersToExport,
      CsvExportMode exportMode,
      boolean includeContainerContent,
      File targetFolder,
      String fileNamePrefix,
      User user)
      throws IOException;
}
