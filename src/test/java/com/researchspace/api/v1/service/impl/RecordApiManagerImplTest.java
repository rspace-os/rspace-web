package com.researchspace.api.v1.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.api.v1.model.ApiDocumentField;
import com.researchspace.api.v1.service.ApiFieldsHelper;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.GenericEvent;
import com.researchspace.model.field.Field;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.views.FolderRecordPair;
import com.researchspace.service.DocumentTagManager;
import com.researchspace.service.FolderManager;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.PreparedFieldContent;
import com.researchspace.service.RecordManager;
import com.researchspace.service.chemistry.ApiChemElementPreparer;
import com.researchspace.service.chemistry.ApiChemPreparations;
import com.researchspace.service.impl.RecordEditorTracker;
import com.researchspace.testutils.TestFactory;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class RecordApiManagerImplTest {

  @Mock private RecordManager recordManager;
  @Mock private FolderManager folderManager;
  @Mock private MessageSourceUtils messages;
  @Mock private DocumentTagManager documentTagManager;
  @Mock private ApiFieldsHelper apiFieldsHelper;
  @Mock private RecordEditorTracker recordEditorTracker;
  @Mock private ApplicationEventPublisher publisher;
  @Mock private ApiChemElementPreparer chemPreparer;
  @InjectMocks private RecordApiManagerImpl manager;

  @Test
  void reportsUnavailableFormWhenDocumentCreationReturnsNull() {
    ApiDocument document = new ApiDocument();
    User user = new User("user");
    RSForm form = new RSForm();
    form.setId(42L);
    Folder targetFolder = new Folder();
    targetFolder.setId(23L);
    when(folderManager.getApiUploadTargetFolder("", user, null)).thenReturn(targetFolder);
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
    verifyNoInteractions(folderManager, recordManager);
  }

  @Test
  void savesAllSuppliedFieldsInOneCall() throws Exception {
    User user = new User("user");
    StructuredDocument doc = TestFactory.createAnySD();
    doc.setId(5L);
    Field first = doc.getFields().get(0);
    first.setId(11L);
    Field second = TestFactory.createTextFieldForm().createNewFieldFromForm();
    second.setId(12L);
    doc.addField(second);
    Field third = TestFactory.createTextFieldForm().createNewFieldFromForm();
    third.setId(13L);
    doc.addField(third);
    ApiDocument apiDoc = new ApiDocument();
    apiDoc.getFields().add(fieldWithContent("one"));
    apiDoc.getFields().add(fieldWithContent(null));
    apiDoc.getFields().add(fieldWithContent("three"));
    PreparedFieldContent preparedOne = PreparedFieldContent.of("one");
    PreparedFieldContent preparedThree = PreparedFieldContent.of("three");
    ApiChemPreparations chemPreparations = new ApiChemPreparations(chemPreparer, user);
    when(apiFieldsHelper.newChemPreparations(user)).thenReturn(chemPreparations);
    when(apiFieldsHelper.prepareContentForIncomingApiContent("one", first, user, chemPreparations))
        .thenReturn(preparedOne);
    when(apiFieldsHelper.prepareContentForIncomingApiContent(
            "three", third, user, chemPreparations))
        .thenReturn(preparedThree);
    Map<Long, PreparedFieldContent> expected = new LinkedHashMap<>();
    expected.put(11L, preparedOne);
    expected.put(13L, preparedThree);
    when(recordManager.saveFieldContentsAndDocument(5L, expected, user))
        .thenReturn(new FolderRecordPair(doc, null));

    manager.createNewRevision(doc, apiDoc, user);

    verify(recordManager).saveFieldContentsAndDocument(5L, expected, user);
    verify(recordManager, never()).saveTemporaryDocument(any(Field.class), any(), any());
    verify(publisher).publishEvent(any(GenericEvent.class));
  }

  private static ApiDocumentField fieldWithContent(String content) {
    ApiDocumentField field = new ApiDocumentField();
    field.setContent(content);
    return field;
  }
}
