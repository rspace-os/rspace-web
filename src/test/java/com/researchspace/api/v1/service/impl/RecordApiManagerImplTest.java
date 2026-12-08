package com.researchspace.api.v1.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.model.User;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.DocumentTagManager;
import com.researchspace.service.FolderManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RecordManager;
import com.researchspace.service.SharingHandler;
import com.researchspace.service.impl.ApiGroupShareLock;
import com.researchspace.service.impl.ApiUploadTargetFolderLocator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class RecordApiManagerImplTest {

  @Mock private RecordManager recordManager;
  @Mock private ApiUploadTargetFolderLocator folderLocator;
  @Mock private ApiGroupShareLock groupShareLock;
  @Mock private FolderManager folderManager;
  @Mock private SharingHandler recordShareHandler;
  @Mock private ApplicationEventPublisher publisher;
  @Mock private MessageSourceUtils messages;
  @Mock private DocumentTagManager documentTagManager;
  @InjectMocks private RecordApiManagerImpl manager;

  @Test
  void reportsUnavailableFormWhenDocumentCreationReturnsNull() {
    ApiDocument document = new ApiDocument();
    User user = new User("user");
    RSForm form = new RSForm();
    form.setId(42L);
    Folder targetFolder = new Folder();
    targetFolder.setId(23L);
    when(folderLocator.getApiUploadTargetFolder("", user, null)).thenReturn(targetFolder);
    when(messages.getResourceNotFoundMessage("Form", 42L)).thenReturn("form unavailable");

    IllegalArgumentException exception =
        assertThrows(
            IllegalArgumentException.class, () -> manager.createNewDocument(document, form, user));

    assertEquals("form unavailable", exception.getMessage());
  }

  @Test
  void rejectedTagsCreateNoDocument() {
    ApiDocument document = new ApiDocument();
    document.setTags("a/b");
    User user = new User("user");
    IllegalArgumentException rejection = new IllegalArgumentException("forbidden tag");
    doThrow(rejection).when(documentTagManager).validateApiTagsForNewDocument("a/b", user);

    IllegalArgumentException exception =
        assertThrows(
            IllegalArgumentException.class,
            () -> manager.createNewDocument(document, new RSForm(), user));

    assertSame(rejection, exception);
    verifyNoInteractions(folderLocator, recordManager, groupShareLock);
  }

  @Test
  void createWithoutSharedTargetOrAutoshareTakesNoGroupShareLock() {
    User user = new User("user");
    RSForm form = new RSForm();
    form.setId(42L);
    Folder inbox = new Folder();
    inbox.setId(23L);
    StructuredDocument created = new StructuredDocument(form);
    created.setId(99L);
    when(folderLocator.getApiUploadTargetFolder("", user, null)).thenReturn(inbox);
    when(recordManager.createNewStructuredDocument(eq(23L), eq(42L), isNull(), eq(user), any()))
        .thenReturn(created);

    assertEquals(99L, manager.createNewDocument(new ApiDocument(), form, user));

    verifyNoInteractions(groupShareLock);
  }

  @Test
  void shareIntoParentFolderRunsUnderGroupShareLock() {
    User user = new User("user");
    RSForm form = new RSForm();
    form.setId(42L);
    Folder inbox = new Folder();
    inbox.setId(23L);
    Folder sharedFolder = new Folder();
    sharedFolder.setId(7L);
    StructuredDocument created = new StructuredDocument(form);
    created.setId(99L);
    ApiDocument document = new ApiDocument();
    document.setParentFolderId(7L);
    when(folderLocator.getApiUploadTargetFolder("", user, 7L)).thenReturn(inbox);
    when(recordManager.createNewStructuredDocument(eq(23L), eq(42L), isNull(), eq(user), any()))
        .thenReturn(created);
    when(folderManager.getFolder(7L, user)).thenReturn(sharedFolder);
    AtomicBoolean locked = new AtomicBoolean();
    when(groupShareLock.callLocked(any()))
        .thenAnswer(
            invocation -> {
              locked.set(true);
              try {
                return invocation.<Supplier<?>>getArgument(0).get();
              } finally {
                locked.set(false);
              }
            });
    AtomicBoolean sharedUnderLock = new AtomicBoolean();
    when(recordShareHandler.shareIntoSharedFolderOrNotebook(user, sharedFolder, 99L, null))
        .thenAnswer(
            invocation -> {
              sharedUnderLock.set(locked.get());
              return List.of();
            });

    assertEquals(99L, manager.createNewDocument(document, form, user));

    assertTrue(sharedUnderLock.get());
  }
}
