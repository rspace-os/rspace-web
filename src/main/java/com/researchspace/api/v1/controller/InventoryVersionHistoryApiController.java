package com.researchspace.api.v1.controller;

import com.researchspace.api.v1.InventoryVersionHistoryApi;
import com.researchspace.api.v1.model.ApiInventoryRecordVersionSummaryList;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.service.inventory.InventoryAuditApiManager;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.BindException;
import org.springframework.validation.MapBindingResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;

/** Internal, used by the web UI's Inventory version history views. */
@ApiController
public class InventoryVersionHistoryApiController implements InventoryVersionHistoryApi {

  private static final Set<GlobalIdPrefix> VERSIONED_RECORD_PREFIXES =
      EnumSet.of(
          GlobalIdPrefix.SA,
          GlobalIdPrefix.IT,
          GlobalIdPrefix.SS,
          GlobalIdPrefix.IC,
          GlobalIdPrefix.BE,
          GlobalIdPrefix.IN,
          GlobalIdPrefix.NT);

  @Autowired private InventoryAuditApiManager inventoryAuditMgr;

  @Override
  public ApiInventoryRecordVersionSummaryList getVersionHistory(
      @PathVariable String globalId, @RequestAttribute(name = "user") User user)
      throws BindException {
    return inventoryAuditMgr.getInventoryRecordVersionSummaries(
        parseUnversionedRecordGlobalId(globalId), user);
  }

  private GlobalIdentifier parseUnversionedRecordGlobalId(String globalId) throws BindException {
    GlobalIdentifier parsed =
        GlobalIdentifier.isValid(globalId) ? new GlobalIdentifier(globalId) : null;
    if (parsed == null
        || parsed.hasVersionId()
        || !VERSIONED_RECORD_PREFIXES.contains(parsed.getPrefix())) {
      MapBindingResult errors = new MapBindingResult(new HashMap<>(), "globalId");
      errors.reject(
          "errors.inventory.globalId.unversionedRecordRequired", new Object[] {globalId}, null);
      throw new BindException(errors);
    }
    return parsed;
  }
}
