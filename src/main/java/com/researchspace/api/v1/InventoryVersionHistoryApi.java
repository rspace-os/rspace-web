package com.researchspace.api.v1;

import com.researchspace.api.v1.model.ApiInventoryRecordVersionSummaryList;
import com.researchspace.model.User;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Version history of an Inventory record. Internal, used by the web UI; not part of the published
 * Inventory API spec.
 */
@RequestMapping("/api/inventory/v1")
public interface InventoryVersionHistoryApi {

  /**
   * Lists the audit revisions of the record with the given unversioned global id (SA, IT, SS, IC,
   * BE, IN or NT), each with the record's version, modification date and last editor at that
   * revision.
   */
  @GetMapping("/versionHistory/{globalId}")
  ApiInventoryRecordVersionSummaryList getVersionHistory(@PathVariable String globalId, User user)
      throws BindException;
}
