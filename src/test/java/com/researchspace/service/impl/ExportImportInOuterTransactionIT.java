package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.archive.ArchivalImportConfig;
import com.researchspace.core.util.progress.ProgressMonitor;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.service.archive.ExportImport;
import com.researchspace.service.archive.ImportArchiveReport;
import com.researchspace.service.archive.ImportStrategy;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * New-user example content imports an archive inside the caller's transaction, so the extraction
 * directory is deleted before that transaction commits. The imported media must still be readable
 * afterwards.
 */
class ExportImportInOuterTransactionIT extends RealTransactionSpringTestBase {

  private @Autowired ExportImport exportImport;
  private @Autowired @Qualifier("importRecordsOnly") ImportStrategy importRecordsOnly;
  private @Autowired @Qualifier("compositeFileStore") FileStore fileStore;

  @Test
  void exampleContentImportInOuterTransactionKeepsMediaAndDeletesExtraction() throws Exception {
    File exampleZip = new ClassPathResource("StartUpData/chemical-data-sheet.zip").getFile();
    User first = createInitAndLoginAnyUser();
    User second = createInitAndLoginAnyUser();
    List<ArchivalImportConfig> configs = new ArrayList<>();
    List<ImportArchiveReport> reports = new ArrayList<>();

    new TransactionTemplate(getTxMger())
        .executeWithoutResult(
            status -> {
              for (User user : List.of(first, second)) {
                logoutAndLoginAs(user);
                ArchivalImportConfig cfg = new ArchivalImportConfig();
                try {
                  reports.add(
                      exportImport.importArchive(
                          exampleZip,
                          user.getUsername(),
                          cfg,
                          ProgressMonitor.NULL_MONITOR,
                          importRecordsOnly::doImport));
                } catch (Exception e) {
                  throw new IllegalStateException(e);
                }
                configs.add(cfg);
                assertFalse(new File(cfg.getUnzipPath()).exists());
              }
            });

    assertTrue(exampleZip.exists());
    assertThat(configs).extracting(ArchivalImportConfig::getUnzipPath).doesNotHaveDuplicates();
    for (ImportArchiveReport report : reports) {
      assertThat(report.getImportedMedia()).isNotEmpty();
      new TransactionTemplate(getTxMger())
          .executeWithoutResult(
              status -> {
                for (EcatMediaFile imported : report.getImportedMedia()) {
                  EcatMediaFile media = (EcatMediaFile) recordMgr.get(imported.getId());
                  assertThat(readSize(media)).isPositive();
                }
              });
    }
  }

  private long readSize(EcatMediaFile media) {
    try {
      Optional<FileInputStream> in = fileStore.retrieve(media.getFileProperty());
      assertTrue(in.isPresent());
      try (FileInputStream fis = in.get()) {
        return fis.readAllBytes().length;
      }
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
