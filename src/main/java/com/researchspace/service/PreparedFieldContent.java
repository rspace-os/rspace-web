package com.researchspace.service;

import java.util.List;

/**
 * Field content prepared for {@link RecordManager#saveFieldContentsAndDocument}. Kept free of API
 * types so the service layer does not depend on {@code api.v1}.
 *
 * @param content the content to save; may hold the placeholder tokens of {@code pendingChem}
 * @param pendingChem chemistry elements to persist in the save transaction, each replacing its
 *     token
 */
public record PreparedFieldContent(String content, List<PendingChemElement> pendingChem) {

  public PreparedFieldContent {
    pendingChem = List.copyOf(pendingChem);
  }

  /** Content with no chemistry element to persist. */
  public static PreparedFieldContent of(String content) {
    return new PreparedFieldContent(content, List.of());
  }

  /**
   * A chemistry element prepared outside the transaction and persisted inside it.
   *
   * @param token the unique placeholder in the content, replaced by the element's link
   * @param chemistryFileId the chemistry file the element is made from
   * @param data the prepared values
   */
  public record PendingChemElement(String token, Long chemistryFileId, PreparedChemData data) {}
}
