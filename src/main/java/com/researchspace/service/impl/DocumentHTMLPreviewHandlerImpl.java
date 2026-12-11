package com.researchspace.service.impl;

import com.researchspace.export.pdf.ExportProcessorInput;
import com.researchspace.export.pdf.HTMLStringGenerator;
import com.researchspace.export.pdf.StructuredDocumentHTMLViewConfig;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.DocHtmlPreview;
import com.researchspace.service.DocumentHTMLPreviewHandler;
import com.researchspace.service.RecordManager;
import java.util.Objects;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

public class DocumentHTMLPreviewHandlerImpl implements DocumentHTMLPreviewHandler {

  static final String PREVIEW_CACHE_NAME = "com.researchspace.documentPreview";

  private @Autowired HTMLStringGenerator htmlGenerator;
  private @Autowired RecordManager recordManager;
  private @Autowired CacheManager cacheManager;
  private @Autowired IPermissionUtils permissionUtils;

  // Entries are keyed by document only, so READ is checked on every request before the cache
  // lookup; a cache hit must never be what grants access. RecordManager#saveStructuredDocument
  // evicts a document's entry when its content changes. Unsharing queues a refresh of the
  // sharee's cached Shiro grants, which must be applied before that READ check.
  @Override
  public DocHtmlPreview generateHtmlPreview(Long docId, User subject) {
    permissionUtils.refreshCacheIfNotified();
    StructuredDocument structuredDocument =
        recordManager.getRecordWithFields(docId, subject).asStrucDoc();
    Cache cache = previewCache();
    DocHtmlPreview cached = cache.get(docId, DocHtmlPreview.class);
    if (cached != null) {
      return cached;
    }
    DocHtmlPreview preview = renderPreview(structuredDocument);
    cache.put(docId, preview);
    return preview;
  }

  private Cache previewCache() {
    return Objects.requireNonNull(
        cacheManager.getCache(PREVIEW_CACHE_NAME), "Missing cache " + PREVIEW_CACHE_NAME);
  }

  private DocHtmlPreview renderPreview(StructuredDocument structuredDocument) {
    ExportProcessorInput htmlConcat =
        htmlGenerator.extractHtmlStr(structuredDocument, new StructuredDocumentHTMLViewConfig() {});
    String html = htmlConcat.getDocumentAsHtml();
    return new DocHtmlPreview(Jsoup.parse(html).body().html());
  }
}
