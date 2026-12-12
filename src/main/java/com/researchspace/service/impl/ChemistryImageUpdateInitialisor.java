package com.researchspace.service.impl;

import com.researchspace.dao.EcatChemistryFileDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.dtos.chemistry.ChemicalExportFormat;
import com.researchspace.model.dtos.chemistry.ChemicalExportType;
import com.researchspace.service.FileDuplicateStrategy;
import com.researchspace.service.IApplicationInitialisor;
import com.researchspace.service.chemistry.ChemistryClientException;
import com.researchspace.service.chemistry.ChemistryProvider;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.utils.FileNameUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Regenerates the images of MOL and KET chemistry elements when {@code
 * chemistry.service.reGenerateOpenSourceImages} is true.
 *
 * <p>Elements are processed in pages of {@link #pageSize} ids, each page in its own {@code
 * REQUIRES_NEW} transaction, so memory stays bounded and a failure rolls back only its page;
 * earlier pages stay committed and a rerun starts again from the first element.
 *
 * <p>When called inside an actual transaction (the startup transaction of {@link
 * GlobalInitManagerImpl}), regeneration runs after that transaction commits, so no page waits on a
 * row the startup transaction holds, such as a new file store root. If that transaction does not
 * commit, regeneration is skipped and a warning is logged. Without a surrounding transaction it
 * runs at once. A page failure throws {@link IllegalStateException} naming the format and id range.
 */
@NoArgsConstructor
@Slf4j
public class ChemistryImageUpdateInitialisor implements IApplicationInitialisor {

  @Value("${chemistry.service.reGenerateOpenSourceImages}")
  @Setter(AccessLevel.PACKAGE)
  private boolean reGenerateImages;

  @Autowired
  @Setter(AccessLevel.PACKAGE)
  EcatChemistryFileDao ecatChemistryFileDao;

  @Autowired
  @Setter(AccessLevel.PACKAGE)
  ChemistryProvider chemistryProvider;

  @Autowired
  @Setter(AccessLevel.PACKAGE)
  RSChemElementDao rsChemElementDao;

  @Autowired
  @Setter(AccessLevel.PACKAGE)
  FileStore compositeFileStore;

  private TransactionTemplate pageTransaction;

  int pageSize = 200;

  @Autowired
  void setTransactionManager(PlatformTransactionManager transactionManager) {
    pageTransaction = new TransactionTemplate(transactionManager);
    pageTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public void onInitialAppDeployment() {}

  @Override
  public void onAppVersionUpdate() {}

  @Override
  public void onAppStartup(ApplicationContext applicationContext) {
    if (!reGenerateImages) {
      log.info("'chemistry.service.reGenerateOpenSourceImages' set to false, regeneration skipped");
      return;
    }
    if (TransactionSynchronizationManager.isSynchronizationActive()
        && TransactionSynchronizationManager.isActualTransactionActive()) {
      log.info("chemistry image regeneration will run after the startup transaction commits");
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              regenerateAll();
            }

            @Override
            public void afterCompletion(int status) {
              if (status != STATUS_COMMITTED) {
                log.warn(
                    "chemistry image regeneration skipped: the surrounding transaction did not"
                        + " commit");
              }
            }
          });
    } else {
      regenerateAll();
    }
  }

  private void regenerateAll() {
    log.info("running chemistry image update initialisor");
    // chemicals added as files are MOL format, chemicals drawn in the editor are KET
    PageResult mol = regenerateFormat(ChemElementsFormat.MOL);
    PageResult ket = regenerateFormat(ChemElementsFormat.KET);
    log.info(
        "re-generated {} out of {} open-source chemistry images.",
        mol.updated() + ket.updated(),
        mol.idCount() + ket.idCount());
  }

  private PageResult regenerateFormat(ChemElementsFormat format) {
    log.info("re-generating {} chemistry images", format);
    long afterId = 0;
    int idCount = 0;
    int updated = 0;
    int pages = 0;
    while (true) {
      final long cursor = afterId;
      IdRange range = new IdRange();
      PageResult page;
      try {
        page = pageTransaction.execute(status -> regeneratePage(format, cursor, range));
      } catch (RuntimeException e) {
        throw new IllegalStateException(failureMessage(format, cursor, range), e);
      }
      pages++;
      idCount += page.idCount();
      updated += page.updated();
      if (page.idCount() < pageSize) {
        break;
      }
      afterId = range.last;
    }
    log.info(
        "re-generated {} out of {} {} chemistry images in {} pages",
        updated,
        idCount,
        format,
        pages);
    return new PageResult(idCount, updated);
  }

  private PageResult regeneratePage(ChemElementsFormat format, long afterId, IdRange range) {
    List<Long> ids = rsChemElementDao.getIdPageWithFormat(format, afterId, pageSize);
    if (ids.isEmpty()) {
      return new PageResult(0, 0);
    }
    range.first = ids.get(0);
    range.last = ids.get(ids.size() - 1);
    log.debug("re-generating {} chemistry images with ids {}..{}", format, range.first, range.last);
    int updated = 0;
    for (RSChemElement chemElement : rsChemElementDao.getByIds(ids)) {
      if (format == ChemElementsFormat.MOL) {
        // oldest RSpace databases may have MOL elements without connected ecatChemistryFile
        if (chemElement.getEcatChemFileId() != null) {
          EcatChemistryFile chemistryFile =
              ecatChemistryFileDao.get(chemElement.getEcatChemFileId());
          if (updateImage(
              chemElement,
              chemistryFile.getChemString(),
              FileNameUtils.getExtension(Path.of(chemistryFile.getFileName())))) {
            updated++;
          }
        }
      } else if (updateImage(chemElement, chemElement.getChemElements(), "ket")) {
        updated++;
      }
    }
    return new PageResult(ids.size(), updated);
  }

  private static String failureMessage(ChemElementsFormat format, long afterId, IdRange range) {
    String position =
        range.first == null ? "ids after " + afterId : "ids " + range.first + ".." + range.last;
    return "Chemistry image regeneration failed for " + format + " " + position;
  }

  private boolean updateImage(
      RSChemElement chemElement, String chemFileContents, String chemFileFormat) {
    try {
      byte[] chemImage =
          chemistryProvider.exportToImage(
              chemFileContents,
              chemFileFormat,
              ChemicalExportFormat.builder()
                  .exportType(ChemicalExportType.PNG)
                  .width(1000)
                  .height(1000)
                  .build());

      if (ArrayUtils.isNotEmpty(chemImage)) {
        if (chemElement.getImageFileProperty() != null) {
          File tmpChem = File.createTempFile("chem", ".png");
          Files.write(tmpChem.toPath(), chemImage);
          compositeFileStore.save(
              chemElement.getImageFileProperty(), tmpChem, FileDuplicateStrategy.REPLACE);
        }
        chemElement.setDataImage(chemImage);
        rsChemElementDao.save(chemElement);
        return true;
      }
    } catch (IOException | ChemistryClientException e) {
      log.warn(
          "problem re-generating the image for RSChemElement with id: {}", chemElement.getId(), e);
    }
    return false;
  }

  private static final class IdRange {
    private Long first;
    private Long last;
  }

  private record PageResult(int idCount, int updated) {}
}
