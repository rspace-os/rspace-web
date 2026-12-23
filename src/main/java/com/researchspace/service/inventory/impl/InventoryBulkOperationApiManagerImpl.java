package com.researchspace.service.inventory.impl;

import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationResult;
import com.researchspace.service.inventory.InventoryBulkOperationApiManager;
import com.researchspace.service.inventory.WorkbenchAppendContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service("inventoryBulkOperationApiManager")
public class InventoryBulkOperationApiManagerImpl implements InventoryBulkOperationApiManager {

  private @Autowired InventoryBulkOperationHandler bulkOperationHandler;
  private @Autowired WorkbenchAppendContext workbenchAppendContext;

  @Override
  public ApiInventoryBulkOperationResult runBulkOperation(
      InventoryBulkOperationConfig bulkOpConfig) {
    BulkApiOperationType type = bulkOpConfig.getOperationType();
    if (type == BulkApiOperationType.CREATE || type == BulkApiOperationType.DUPLICATE) {
      // new items land on the workbench; lock it first, as in SampleApiManager.createNewApiSample.
      // Must stay the first statement; see WorkbenchAppendContext.
      workbenchAppendContext.lockWorkbench(bulkOpConfig.getUser());
    }
    return bulkOperationHandler.runBulkOperation(bulkOpConfig);
  }
}
