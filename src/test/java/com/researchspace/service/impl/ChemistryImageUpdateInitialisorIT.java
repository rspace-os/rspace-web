package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.dao.EcatChemistryFileDao;
import com.researchspace.dao.FileMetadataDao;
import com.researchspace.dao.RSChemElementDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.files.service.FileStoreImpl;
import com.researchspace.model.ChemElementsFormat;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.FileProperty;
import com.researchspace.model.FileStoreRoot;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.chemistry.ChemistryProvider;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs regeneration against committed data with real transactions, as at startup: pages commit on
 * their own, and when called inside a transaction regeneration starts after it commits.
 */
@ExtendWith(MockitoExtension.class)
public class ChemistryImageUpdateInitialisorIT extends RealTransactionSpringTestBase {

  private static final byte[] OLD = {0};
  private static final byte[] A = {1, 1};
  private static final byte[] B = {2, 2};
  private static final byte[] C = {3, 3};
  private static final byte[] D = {4, 4};

  @Autowired RSChemElementDao rsChemElementDao;
  @Autowired EcatChemistryFileDao ecatChemistryFileDao;
  @Autowired FileMetadataDao fileMetadataDao;

  @Autowired
  @Qualifier("compositeFileStore")
  FileStore compositeFileStore;

  @Mock ChemistryProvider mockProvider;

  private ChemistryImageUpdateInitialisor initialisor;
  private User user;

  // Test 3 state, undone in tearDown
  private Long movedFilePropertyId;
  private Long originalRootId;
  private final AtomicReference<Long> newRootId = new AtomicReference<>();

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    user = createInitAndLoginAnyUser();
    initialisor = new ChemistryImageUpdateInitialisor();
    initialisor.setReGenerateImages(true);
    initialisor.setEcatChemistryFileDao(ecatChemistryFileDao);
    initialisor.setChemistryProvider(mockProvider);
    initialisor.setRsChemElementDao(rsChemElementDao);
    initialisor.setCompositeFileStore(compositeFileStore);
    initialisor.setTransactionManager(getTxMger());
    initialisor.pageSize = 2;
  }

  @AfterEach
  public void tearDown() throws Exception {
    if (originalRootId != null) {
      JdbcTemplate jdbc = new JdbcTemplate(dataSource);
      jdbc.update(
          "update FileProperty set root_id = ? where id = ?", originalRootId, movedFilePropertyId);
      if (newRootId.get() != null) {
        jdbc.update("delete from FileStoreRoot where id = ?", newRootId.get());
      }
      jdbc.update("update FileStoreRoot set current = 1 where id = ?", originalRootId);
    }
    super.tearDown();
  }

  /** Answers by the chem text: marked inputs get {@code bytes}, others an empty image (skipped). */
  private void provideImages(
      String marker, AtomicReference<byte[]> bytes, AtomicReference<String> failOn) {
    when(mockProvider.exportToImage(anyString(), anyString(), any()))
        .thenAnswer(
            inv -> {
              String chem = inv.getArgument(0);
              if (chem.equals(failOn.get())) {
                // a plain RuntimeException: updateImage swallows ChemistryClientException
                throw new IllegalArgumentException("render failed for " + chem);
              }
              return chem.startsWith(marker) ? bytes.get() : new byte[0];
            });
  }

  private RSChemElement saveKet(String chemText, Long docId) throws Exception {
    return doInTransaction(
        () ->
            rsChemElementDao.save(
                RSChemElement.builder()
                    .chemElementsFormat(ChemElementsFormat.KET)
                    .chemElements(chemText)
                    .dataImage(OLD)
                    .record(
                        docId == null
                            ? null
                            : sessionFactory
                                .getCurrentSession()
                                .getReference(StructuredDocument.class, docId))
                    .build()));
  }

  private void attachPng(RSChemElement chem, byte[] png) throws Exception {
    doInTransaction(
        () -> {
          try {
            return rsChemElementManager.saveChemImagePng(
                rsChemElementDao.get(chem.getId()), new ByteArrayInputStream(png), user);
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
        });
  }

  /** Pads with a filler row so that the next KET row starts a page of {@code pageSize} 2. */
  private void alignKetPages() throws Exception {
    if (ketIdsBetween(0L, Long.MAX_VALUE).size() % 2 != 0) {
      saveKet("filler", null);
    }
  }

  private List<Long> ketIdsBetween(long fromInclusive, long toInclusive) throws Exception {
    return doInTransaction(
        () ->
            sessionFactory
                .getCurrentSession()
                .createQuery(
                    "select id from RSChemElement where chemElementsFormat = :f and id between"
                        + " :from and :to order by id",
                    Long.class)
                .setParameter("f", ChemElementsFormat.KET)
                .setParameter("from", fromInclusive)
                .setParameter("to", toInclusive)
                .list());
  }

  private void assertPageLayout(RSChemElement first, List<RSChemElement> fixture) throws Exception {
    assertEquals(0, ketIdsBetween(0L, first.getId() - 1).size() % 2, "fixture not page aligned");
    long last = fixture.get(fixture.size() - 1).getId();
    assertEquals(
        fixture.stream().map(RSChemElement::getId).toList(),
        ketIdsBetween(first.getId(), last),
        "unexpected KET rows inside the fixture");
  }

  private RSChemElement reload(RSChemElement chem) throws Exception {
    return doInTransaction(
        () -> {
          RSChemElement loaded = rsChemElementDao.get(chem.getId());
          if (loaded.getImageFileProperty() != null) {
            loaded.getImageFileProperty().getRoot().getId();
          }
          return loaded;
        });
  }

  private byte[] png(FileStore store, RSChemElement chem) throws Exception {
    FileProperty fp = reload(chem).getImageFileProperty();
    Optional<FileInputStream> in = store.retrieve(fp);
    assertTrue(in.isPresent(), "no PNG for " + chem.getId());
    try (FileInputStream fis = in.get()) {
      return fis.readAllBytes();
    }
  }

  private TransactionTemplate outerTransaction() {
    return new TransactionTemplate(getTxMger());
  }

  @Test
  public void failingPageRollsBackOnlyItselfAndRerunRepairsFileAndDatabaseImages()
      throws Exception {
    alignKetPages();
    RSChemElement k1 = saveKet("T1 k1", null);
    RSChemElement k2 = saveKet("T1 k2", null);
    RSChemElement k3 = saveKet("T1 k3", null);
    RSChemElement k4 = saveKet("T1 k4", null);
    attachPng(k3, OLD);
    assertPageLayout(k1, List.of(k1, k2, k3, k4));

    AtomicReference<byte[]> bytes = new AtomicReference<>(A);
    AtomicReference<String> failOn = new AtomicReference<>("T1 k4");
    provideImages("T1", bytes, failOn);

    // run 1, deferred to the commit of a surrounding transaction as at startup
    IllegalStateException failure =
        assertThrows(
            IllegalStateException.class,
            () -> outerTransaction().executeWithoutResult(s -> initialisor.onAppStartup(null)));
    assertThat(failure.getMessage()).contains("KET").contains(k3.getId() + ".." + k4.getId());
    assertArrayEquals(A, reload(k1).getDataImage());
    assertArrayEquals(A, reload(k2).getDataImage());
    assertArrayEquals(OLD, reload(k3).getDataImage());
    assertArrayEquals(OLD, reload(k4).getDataImage());
    // the PNG is replaced outside the database transaction, so it keeps run 1's image
    assertArrayEquals(A, png(compositeFileStore, k3));

    // run 2, no surrounding transaction: runs at once and repairs both images
    bytes.set(B);
    failOn.set(null);
    initialisor.onAppStartup(null);
    for (RSChemElement chem : List.of(k1, k2, k3, k4)) {
      assertArrayEquals(B, reload(chem).getDataImage());
    }
    assertArrayEquals(B, png(compositeFileStore, k3));
  }

  @Test
  public void molGalleryFileWithImageFilePropertyIsRegenerated() throws Exception {
    EcatChemistryFile file = addChemistryFileToGallery("Aminoglutethimide.mol", user);
    RSChemElement chem =
        doInTransaction(
            () -> rsChemElementDao.getChemElementFromChemistryGalleryFile(file.getId()));
    attachPng(chem, OLD);
    String chemString =
        doInTransaction(() -> ecatChemistryFileDao.get(file.getId()).getChemString());
    when(mockProvider.exportToImage(anyString(), anyString(), any()))
        .thenAnswer(inv -> chemString.equals(inv.getArgument(0)) ? C : new byte[0]);

    initialisor.onAppStartup(null);

    RSChemElement reloaded = reload(chem);
    assertArrayEquals(C, reloaded.getDataImage());
    assertArrayEquals(C, png(compositeFileStore, chem));
    FileStoreRoot current = doInTransaction(() -> fileMetadataDao.getCurrentFileStoreRoot(false));
    assertEquals(current.getId(), reloaded.getImageFileProperty().getRoot().getId());
  }

  @Test
  @Timeout(30)
  public void changedFileStoreRootDoesNotBlockRegeneration(@TempDir File newStoreDir)
      throws Exception {
    RSChemElement chem = saveKet("T3 chem", null);
    attachPng(chem, OLD);
    FileProperty before = reload(chem).getImageFileProperty();
    movedFilePropertyId = before.getId();
    originalRootId = before.getRoot().getId();

    InternalFileStoreImpl newStore = new InternalFileStoreImpl();
    newStore.setFileMetadataDao(fileMetadataDao);
    newStore.setBaseDir(newStoreDir);
    initialisor.setCompositeFileStore(new FileStoreImpl(newStore));

    AtomicBoolean startupBodyReturned = new AtomicBoolean();
    when(mockProvider.exportToImage(anyString(), anyString(), any()))
        .thenAnswer(
            inv -> {
              if (!"T3 chem".equals(inv.getArgument(0))) {
                // other rows stay on the original root
                return new byte[0];
              }
              assertTrue(startupBodyReturned.get(), "regeneration ran inside the startup body");
              return D;
            });

    // a new root, inserted and uncommitted, then the initialisor, in one startup transaction
    outerTransaction()
        .executeWithoutResult(
            s -> {
              newRootId.set(newStore.setupInternalFileStoreRoot().getId());
              initialisor.onAppStartup(null);
              startupBodyReturned.set(true);
            });

    RSChemElement reloaded = reload(chem);
    assertArrayEquals(D, reloaded.getDataImage());
    assertEquals(newRootId.get(), reloaded.getImageFileProperty().getRoot().getId());
    assertArrayEquals(D, png(new FileStoreImpl(newStore), chem));
  }

  @Test
  public void rolledBackSurroundingTransactionSkipsRegeneration() throws Exception {
    RSChemElement chem = saveKet("T5 chem", null);

    outerTransaction()
        .executeWithoutResult(
            s -> {
              initialisor.onAppStartup(null);
              s.setRollbackOnly();
            });

    verifyNoInteractions(mockProvider);
    assertArrayEquals(OLD, reload(chem).getDataImage());
  }

  @Test
  public void documentWritesWhenItsElementsAreInDifferentPages() throws Exception {
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "chem doc");
    alignKetPages();
    RSChemElement e1 = saveKet("T4 e1", doc.getId());
    RSChemElement f1 = saveKet("filler", null);
    RSChemElement f2 = saveKet("filler", null);
    RSChemElement e2 = saveKet("T4 e2", doc.getId());
    assertPageLayout(e1, List.of(e1, f1, f2, e2));
    AtomicReference<byte[]> bytes = new AtomicReference<>(A);
    provideImages("T4", bytes, new AtomicReference<>());

    // session-factory-wide count: holds while no other committed element's document has a delta
    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.clear();
    stats.setStatisticsEnabled(true);
    long documentUpdates;
    try {
      initialisor.onAppStartup(null);
      documentUpdates =
          stats.getEntityStatistics(StructuredDocument.class.getName()).getUpdateCount();
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
    }

    assertArrayEquals(A, reload(e1).getDataImage());
    assertArrayEquals(A, reload(e2).getDataImage());
    // written once, by the first page that loads it (loading clears its delta); later pages find
    // it unchanged, so splitting a document's elements over pages adds no writes
    assertEquals(1, documentUpdates, "StructuredDocument updates during regeneration");
  }
}
