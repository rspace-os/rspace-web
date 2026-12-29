package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.export.pdf.ExportProcessorInput;
import com.researchspace.export.pdf.HTMLStringGenerator;
import com.researchspace.export.pdf.StructuredDocumentHTMLViewConfig;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.RecordManager;
import com.researchspace.testutils.TestFactory;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class DocumentHTMLPreviewHandlerImplTest {

  private User anyUser;
  private @Mock RecordManager recordManager;
  private @Mock HTMLStringGenerator htmlStringGenerator;
  private @Mock IPermissionUtils permissionUtils;

  @InjectMocks private DocumentHTMLPreviewHandlerImpl docPreviewer;

  @BeforeEach
  public void setUp() throws Exception {
    anyUser = TestFactory.createAnyUser("any");
    ReflectionTestUtils.setField(
        docPreviewer,
        "cacheManager",
        new ConcurrentMapCacheManager(DocumentHTMLPreviewHandlerImpl.PREVIEW_CACHE_NAME));
  }

  @Test
  public void generateHtmlFromDoc() {
    StructuredDocument anyDoc = createADocument();
    when(recordManager.getRecordWithFields(Mockito.eq(1L), Mockito.eq(anyUser))).thenReturn(anyDoc);
    when(htmlStringGenerator.extractHtmlStr(
            Mockito.eq(anyDoc), Mockito.any(StructuredDocumentHTMLViewConfig.class)))
        .thenReturn(anyInput());
    String content = docPreviewer.generateHtmlPreview(1L, anyUser).getHtmlContent();
    assertEquals(anyInput().getDocumentAsHtml(), content);
  }

  @Test
  public void cachedPreviewStillRequiresReadPermission() {
    User unauthorised = TestFactory.createAnyUser("unauthorised");
    StructuredDocument anyDoc = createADocument();
    when(recordManager.getRecordWithFields(1L, anyUser)).thenReturn(anyDoc);
    when(recordManager.getRecordWithFields(1L, unauthorised))
        .thenThrow(new AuthorizationException("no read permission"));
    when(htmlStringGenerator.extractHtmlStr(
            Mockito.eq(anyDoc), Mockito.any(StructuredDocumentHTMLViewConfig.class)))
        .thenReturn(anyInput());

    docPreviewer.generateHtmlPreview(1L, anyUser);

    assertThrows(
        AuthorizationException.class, () -> docPreviewer.generateHtmlPreview(1L, unauthorised));
    verify(htmlStringGenerator, times(1))
        .extractHtmlStr(Mockito.eq(anyDoc), Mockito.any(StructuredDocumentHTMLViewConfig.class));
  }

  @Test
  public void appliesAQueuedPermissionRefreshBeforeTheReadCheck() {
    StructuredDocument anyDoc = createADocument();
    when(recordManager.getRecordWithFields(1L, anyUser)).thenReturn(anyDoc);
    when(htmlStringGenerator.extractHtmlStr(
            Mockito.eq(anyDoc), Mockito.any(StructuredDocumentHTMLViewConfig.class)))
        .thenReturn(anyInput());

    docPreviewer.generateHtmlPreview(1L, anyUser);

    InOrder order = inOrder(permissionUtils, recordManager);
    order.verify(permissionUtils).refreshCacheIfNotified();
    order.verify(recordManager).getRecordWithFields(1L, anyUser);
  }

  private ExportProcessorInput anyInput() {
    return new ExportProcessorInput("<p>content</p>", null, null, null, null);
  }

  private StructuredDocument createADocument() {
    StructuredDocument anyDoc = TestFactory.createAnySD();
    anyDoc.setId(1L);
    anyDoc.setOwner(anyUser);
    return anyDoc;
  }
}
