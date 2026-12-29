package com.researchspace.service.inventory.csvexport;

import com.researchspace.core.util.ZipUtils;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.archive.IExportUtils;
import com.researchspace.service.archive.export.ArchiveNamingStrategy;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Slf4j
@Setter
@Component
public class InventoryExportFileCreator {

  private static final byte[] SECTION_SEPARATOR = {'\n'};

  private @Autowired ArchiveNamingStrategy archiveNamingStrategy;
  private @Autowired IExportUtils exportUtils;

  private @Autowired IPropertyHolder properties;

  private String exportFolderLocation;

  public String getExportFolderLocation() {
    if (exportFolderLocation == null) {
      exportFolderLocation = properties.getExportFolderLocation();
    }
    return exportFolderLocation;
  }

  /** Buffered stream for writing one CSV file; the caller closes it. */
  public static OutputStream openCsvOutputStream(File file) throws IOException {
    return new BufferedOutputStream(new FileOutputStream(file));
  }

  /**
   * Joins section files into one CSV file in the export folder, in the given order, with one line
   * feed between consecutive sections. Writes an empty file when there are no sections. A partly
   * written file is deleted if the join fails.
   */
  public File joinSectionsIntoSingleCsv(List<File> sections) throws IOException {
    String fileName = archiveNamingStrategy.generateArchiveName("CSV", "INVENTORY") + ".csv";
    File csvFile = new File(getExportFolderLocation(), fileName);
    try (OutputStream out = openCsvOutputStream(csvFile)) {
      for (int i = 0; i < sections.size(); i++) {
        if (i > 0) {
          out.write(SECTION_SEPARATOR);
        }
        Files.copy(sections.get(i).toPath(), out);
      }
    } catch (IOException | RuntimeException e) {
      deletePartialOutput(csvFile);
      throw e;
    }
    return csvFile;
  }

  public File createCsvArchiveAssemblyFolder() throws IOException {
    String folderName = archiveNamingStrategy.generateArchiveName("CSV", "INVENTORY");
    File exportFolder = new File(getExportFolderLocation());
    File archiveAssemblyFolder = new File(exportFolder, folderName);
    exportUtils.createFolder(archiveAssemblyFolder);
    return archiveAssemblyFolder;
  }

  /**
   * Zips the assembly folder into the export folder; a partly written zip is deleted on failure.
   */
  public File zipAssemblyFolder(File assemblyFolder) throws IOException {
    String zipFileName = assemblyFolder.getName() + ".zip";
    File zipFile = new File(getExportFolderLocation(), zipFileName);
    try {
      ZipUtils.createZip(zipFile, assemblyFolder);
    } catch (IOException | RuntimeException e) {
      deletePartialOutput(zipFile);
      throw e;
    }
    return zipFile;
  }

  private void deletePartialOutput(File file) {
    try {
      Files.deleteIfExists(file.toPath());
    } catch (IOException e) {
      log.warn("Could not delete partly written export file {}", file.getAbsolutePath(), e);
    }
  }
}
