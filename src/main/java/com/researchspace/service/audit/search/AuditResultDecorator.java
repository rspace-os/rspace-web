package com.researchspace.service.audit.search;

import java.util.Locale;

/**
 * Words the audit search results of one domain for the My RSpace audit page and its CSV download.
 * Implementations live with the domain that owns them; a result no decorator supports keeps the
 * default action, type and description.
 */
public interface AuditResultDecorator {

  /** Whether this decorator words {@code result}. */
  boolean supports(AuditTrailSearchResult result);

  /**
   * Sets the page's display fields on a supported result: its action, type, details (shown in place
   * of the recorded description) and resource link.
   */
  void decorate(AuditTrailSearchResult result, Locale locale);

  /** The CSV action, type and description of a supported result. */
  CsvColumns csvColumns(AuditTrailSearchResult result, Locale locale);

  /** CSV columns a decorator words; the description is used only when the event recorded data. */
  record CsvColumns(String action, String type, String description) {}
}
