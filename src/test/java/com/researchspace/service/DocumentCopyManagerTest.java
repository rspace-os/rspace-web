package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.dao.FolderDao;
import com.researchspace.dao.RecordDao;
import com.researchspace.files.service.FileStore;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.FileProperty;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.EditInfo;
import com.researchspace.model.record.Record;
import com.researchspace.service.chemistry.ChemistryClientException;
import com.researchspace.service.exceptions.RecordCopyException;
import com.researchspace.service.impl.DocumentCopyManagerImpl;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.apache.commons.io.FilenameUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class DocumentCopyManagerTest {

  @InjectMocks private DocumentCopyManagerImpl documentCopyManager;

  @Mock private RecordDao recordDao;
  @Mock private FolderDao folderDao;
  @Mock private IPermissionUtils permissionUtils;
  @Mock private FileStore fileStore;
  @Mock private RSChemElementManager rsChemElementManager;

  private User user;

  @BeforeEach
  public void setup() {
    MockitoAnnotations.openMocks(this);
    when(recordDao.get(anyLong())).thenReturn(getImageMediaFile());
    when(recordDao.save(any(Record.class))).thenReturn(null);
    when(permissionUtils.isPermitted(any(Record.class), eq(PermissionType.COPY), eq(user)))
        .thenReturn(true);
  }

  @Test
  void testCopyMediaFileUnableToRetrieveOriginal() {
    when(fileStore.retrieve(any())).thenReturn(Optional.empty());
    EcatMediaFile mediaFile = getImageMediaFile();
    var parent = mediaFile.getParent();
    assertThrows(
        RecordCopyException.class,
        () -> documentCopyManager.copy(mediaFile, "test-image_copy", user, parent));
  }

  @Test
  void testCopyMediaFileUnableToSaveNewCopy() throws IOException {
    FileInputStream fileInputStream = new FileInputStream(RSpaceTestUtils.getAnyAttachment());
    when(fileStore.retrieve(any())).thenReturn(Optional.of(fileInputStream));
    when(fileStore.save(any(), any(), any(), any())).thenThrow(IOException.class);
    EcatMediaFile mediaFile = getImageMediaFile();
    var parent = mediaFile.getParent();
    assertThrows(
        RecordCopyException.class,
        () -> documentCopyManager.copy(mediaFile, "test-image_copy", user, parent));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "550e8400-e29b-41d4-a716-446655440000",
        "550e8400-e29b-41d4-a716-446655440000.png"
      })
  void copiesCollisionGeneratedFilenames(String storedName) throws IOException {
    EcatMediaFile mediaFile = getImageMediaFile();
    mediaFile.getFileProperty().setFileName(storedName);
    when(recordDao.get(anyLong())).thenReturn(mediaFile);
    when(recordDao.save(any(Record.class))).thenAnswer(invocation -> invocation.getArgument(0));
    try (FileInputStream input = new FileInputStream(RSpaceTestUtils.getAnyAttachment())) {
      when(fileStore.retrieve(any())).thenReturn(Optional.of(input));
      when(fileStore.save(any(), any(), any(), any())).thenReturn(URI.create("file:/copy"));
      documentCopyManager.copy(mediaFile, "copy", user, null);
      ArgumentCaptor<String> name = ArgumentCaptor.forClass(String.class);
      verify(fileStore)
          .save(
              any(FileProperty.class),
              same(input),
              name.capture(),
              eq(FileDuplicateStrategy.AS_NEW));
      assertTrue(name.getValue().startsWith(FilenameUtils.getBaseName(storedName) + "_"));
      assertEquals(
          FilenameUtils.getExtension(storedName), FilenameUtils.getExtension(name.getValue()));
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void copiesGalleryChemElementOfChemistryFile(boolean originalHasElement) throws IOException {
    EcatChemistryFile chemFile = chemistryFileWhoseCopyGetsId2();
    RSChemElement originalElement =
        RSChemElement.builder().ecatChemFileId(1L).smilesString("C").build();
    when(rsChemElementManager.getRSChemElementsLinkedToFile(1L, user))
        .thenReturn(originalHasElement ? List.of(originalElement) : List.of());
    try (FileInputStream input = new FileInputStream(RSpaceTestUtils.getAnyAttachment())) {
      when(fileStore.retrieve(any())).thenReturn(Optional.of(input));
      when(fileStore.save(any(), any(), any(), any())).thenReturn(URI.create("file:/copy"));
      documentCopyManager.copy(chemFile, "copy", user, null);
    }
    if (originalHasElement) {
      verify(rsChemElementManager)
          .save(
              argThat(
                  c ->
                      Long.valueOf(2L).equals(c.getEcatChemFileId())
                          && "C".equals(c.getSmilesString())),
              eq(user));
      assertEquals(1L, originalElement.getEcatChemFileId());
    } else {
      verify(rsChemElementManager, never()).save(any(), any());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void removesTheCopiedFileOnlyIfTheCopyRollsBack(boolean rolledBack) throws IOException {
    EcatChemistryFile chemFile = chemistryFileWhoseCopyGetsId2();
    when(rsChemElementManager.getRSChemElementsLinkedToFile(1L, user))
        .thenReturn(List.of(RSChemElement.builder().ecatChemFileId(1L).build()));
    when(rsChemElementManager.save(any(), eq(user)))
        .thenThrow(new ChemistryClientException("errors.chemistry.saveFailed"));
    File written = new File("/filestore/copy.smiles");
    TransactionSynchronizationManager.initSynchronization();
    try (FileInputStream input = new FileInputStream(RSpaceTestUtils.getAnyAttachment())) {
      when(fileStore.retrieve(any())).thenReturn(Optional.of(input));
      when(fileStore.save(any(), any(), any(), any())).thenReturn(written.toURI());
      assertThrows(
          ChemistryClientException.class,
          () -> documentCopyManager.copy(chemFile, "copy", user, null));
      for (TransactionSynchronization sync :
          TransactionSynchronizationManager.getSynchronizations()) {
        sync.afterCompletion(
            rolledBack
                ? TransactionSynchronization.STATUS_ROLLED_BACK
                : TransactionSynchronization.STATUS_COMMITTED);
      }
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
    if (rolledBack) {
      verify(fileStore).removeUserFilestoreFiles(List.of(written));
    } else {
      verify(fileStore, never()).removeUserFilestoreFiles(any());
    }
  }

  private EcatChemistryFile chemistryFileWhoseCopyGetsId2() {
    EcatChemistryFile chemFile = new EcatChemistryFile();
    chemFile.setEditInfo(getNewEditInfo());
    chemFile.setFileName("caffeine.smiles");
    chemFile.setId(1L);
    chemFile.setFileProperty(getNewFileProperty());
    when(recordDao.get(anyLong())).thenReturn(chemFile);
    when(recordDao.save(any(Record.class)))
        .thenAnswer(
            invocation -> {
              Record saved = invocation.getArgument(0);
              if (saved.getId() == null) {
                saved.setId(2L);
              }
              return saved;
            });
    return chemFile;
  }

  private EcatImage getImageMediaFile() {
    EcatImage mediaFile = new EcatImage();

    mediaFile.setEditInfo(getNewEditInfo());
    mediaFile.setFileName("test-image.png");
    mediaFile.setId(1L);
    mediaFile.setFileProperty(getNewFileProperty());
    return mediaFile;
  }

  private EditInfo getNewEditInfo() {
    EditInfo editInfo = new EditInfo();
    editInfo.setName("test-image");
    editInfo.setCreationDate(new Date());
    return editInfo;
  }

  private FileProperty getNewFileProperty() {
    FileProperty fileProperty = new FileProperty();
    fileProperty.setFileName("test-image.png");
    return fileProperty;
  }
}
