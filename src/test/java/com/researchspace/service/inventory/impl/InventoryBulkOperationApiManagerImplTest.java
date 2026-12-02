package com.researchspace.service.inventory.impl;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationResult;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.dao.ContainerDao;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.dao.InstrumentTemplateDao;
import com.researchspace.dao.SampleDao;
import com.researchspace.dao.SampleTemplateDao;
import com.researchspace.model.User;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InventoryBulkOperationApiManagerImplTest {

  @Mock private InventoryBulkOperationHandler bulkOperationHandler;
  @Mock private SampleDao sampleDao;
  @Mock private SampleTemplateDao sampleTemplateDao;
  @Mock private ContainerDao containerDao;
  @Mock private InstrumentDao instrumentDao;
  @Mock private InstrumentTemplateDao instrumentTemplateDao;
  @InjectMocks private InventoryBulkOperationApiManagerImpl manager;

  private final User subject = new User("subject");

  @Test
  void transferLocksRowsInTypeAndIdOrderBeforeRunningTheBatch() {
    List<ApiInventoryRecordInfo> records =
        Arrays.asList(instrument(30L), container(50L), null, instrument(10L), container(20L));
    InventoryBulkOperationConfig config =
        new InventoryBulkOperationConfig(BulkApiOperationType.CHANGE_OWNER, records, true, subject);
    ApiInventoryBulkOperationResult result = new ApiInventoryBulkOperationResult();
    when(bulkOperationHandler.runBulkOperation(config)).thenReturn(result);

    assertSame(result, manager.runBulkOperation(config));

    // CONTAINER precedes INSTRUMENT in ApiInventoryRecordType
    InOrder order = inOrder(containerDao, instrumentDao, bulkOperationHandler);
    order.verify(containerDao).lockRowsInIdOrder(Set.of(20L, 50L));
    order.verify(instrumentDao).lockRowsInIdOrder(Set.of(10L, 30L));
    order.verify(bulkOperationHandler).runBulkOperation(config);
  }

  @Test
  void otherOperationsLockNothingUpFront() {
    InventoryBulkOperationConfig config =
        new InventoryBulkOperationConfig(
            BulkApiOperationType.DELETE, List.of(container(20L)), true, subject);
    ApiInventoryBulkOperationResult result = new ApiInventoryBulkOperationResult();
    when(bulkOperationHandler.runBulkOperation(config)).thenReturn(result);

    assertSame(result, manager.runBulkOperation(config));

    verifyNoInteractions(containerDao, instrumentDao);
  }

  private static ApiContainer container(Long id) {
    ApiContainer container = new ApiContainer();
    container.setId(id);
    return container;
  }

  private static ApiInstrument instrument(Long id) {
    ApiInstrument instrument = new ApiInstrument();
    instrument.setId(id);
    return instrument;
  }
}
