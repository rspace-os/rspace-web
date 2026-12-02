package com.researchspace.service.inventory.impl;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toCollection;

import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationResult;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordType;
import com.researchspace.dao.ContainerDao;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.dao.InstrumentTemplateDao;
import com.researchspace.dao.SampleDao;
import com.researchspace.dao.SampleTemplateDao;
import com.researchspace.service.inventory.InventoryBulkOperationApiManager;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service("inventoryBulkOperationApiManager")
public class InventoryBulkOperationApiManagerImpl implements InventoryBulkOperationApiManager {

  private @Autowired InventoryBulkOperationHandler bulkOperationHandler;
  private @Autowired SampleDao sampleDao;
  private @Autowired SampleTemplateDao sampleTemplateDao;
  private @Autowired ContainerDao containerDao;
  private @Autowired InstrumentDao instrumentDao;
  private @Autowired InstrumentTemplateDao instrumentTemplateDao;

  @Override
  public ApiInventoryBulkOperationResult runBulkOperation(
      InventoryBulkOperationConfig bulkOpConfig) {
    if (bulkOpConfig.getOperationType() == BulkApiOperationType.CHANGE_OWNER) {
      lockTransferredRowsInOrder(bulkOpConfig.getRecords());
    }
    return bulkOperationHandler.runBulkOperation(bulkOpConfig);
  }

  /**
   * Each transfer keeps its record's row lock until this transaction commits. Taking all of them
   * first, in (type, id) order, stops two overlapping batches from waiting on each other's record
   * rows; the handler then transfers and reports in request order. Rows a transfer locks later,
   * such as eager associations and workbenches, are not ordered.
   */
  private void lockTransferredRowsInOrder(List<ApiInventoryRecordInfo> records) {
    if (records == null) {
      return;
    }
    EnumMap<ApiInventoryRecordType, TreeSet<Long>> idsByType =
        records.stream()
            .filter(Objects::nonNull)
            .filter(record -> record.getType() != null && record.getId() != null)
            .collect(
                groupingBy(
                    ApiInventoryRecordInfo::getType,
                    () -> new EnumMap<>(ApiInventoryRecordType.class),
                    mapping(ApiInventoryRecordInfo::getId, toCollection(TreeSet::new))));
    idsByType.forEach(
        (type, ids) -> {
          switch (type) {
            case SAMPLE -> sampleDao.lockRowsInIdOrder(ids);
            case SAMPLE_TEMPLATE -> sampleTemplateDao.lockRowsInIdOrder(ids);
            case CONTAINER -> containerDao.lockRowsInIdOrder(ids);
            case INSTRUMENT -> instrumentDao.lockRowsInIdOrder(ids);
            case INSTRUMENT_TEMPLATE -> instrumentTemplateDao.lockRowsInIdOrder(ids);
            case SUBSAMPLE -> {
              // not transferable on its own; the handler reports the error
            }
          }
        });
  }
}
