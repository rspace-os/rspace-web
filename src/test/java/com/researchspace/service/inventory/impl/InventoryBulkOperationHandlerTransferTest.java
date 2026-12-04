package com.researchspace.service.inventory.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.controller.InstrumentsApiController;
import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationResult;
import com.researchspace.model.User;
import com.researchspace.service.MessageSourceUtils;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.validation.BindException;
import org.springframework.validation.SmartValidator;

@ExtendWith(MockitoExtension.class)
class InventoryBulkOperationHandlerTransferTest {

  @Mock private InstrumentsApiController instrumentsApiController;
  @Mock private SmartValidator mvcValidator;
  @Mock private MessageSourceUtils messages;
  @InjectMocks private InventoryBulkOperationHandler handler;

  @Test
  void instrumentTransferRunsForTheSubjectAndAuditsTheActor() throws BindException {
    User subject = new User("operated.as");
    User actor = new User("sysadmin");
    ApiInstrument instrument = instrument(7L);
    when(instrumentsApiController.changeInstrumentOwner(
            eq(7L), same(instrument), any(), same(subject), same(actor)))
        .thenReturn(instrument);

    ApiInventoryBulkOperationResult result =
        handler.runBulkOperation(
            new InventoryBulkOperationConfig(
                BulkApiOperationType.CHANGE_OWNER, List.of(instrument), true, subject, actor));

    assertEquals(1, result.getSuccessCount());
    verify(instrumentsApiController)
        .changeInstrumentOwner(eq(7L), same(instrument), any(), same(subject), same(actor));
  }

  @Test
  void aNullEntryFailsOnItsOwnWhenTheBatchContinuesAfterErrors() throws BindException {
    User subject = new User("subject");
    ApiInstrument instrument = instrument(7L);
    when(instrumentsApiController.changeInstrumentOwner(
            eq(7L), same(instrument), any(), same(subject), same(subject)))
        .thenReturn(instrument);

    ApiInventoryBulkOperationResult result =
        handler.runBulkOperation(
            new InventoryBulkOperationConfig(
                BulkApiOperationType.CHANGE_OWNER,
                Arrays.asList(null, instrument),
                false,
                subject));

    assertEquals(1, result.getErrorCount());
    assertEquals(1, result.getSuccessCount());
    assertNotNull(result.getResults().get(0).getError());
    assertSame(instrument, result.getResults().get(1).getRecord());
  }

  private static ApiInstrument instrument(Long id) {
    ApiInstrument instrument = new ApiInstrument();
    instrument.setId(id);
    return instrument;
  }
}
