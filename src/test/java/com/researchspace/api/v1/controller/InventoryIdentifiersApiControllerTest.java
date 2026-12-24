package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.controller.InventoryIdentifiersApiController.ApiInventoryIdentifierPost;
import com.researchspace.api.v1.model.ApiInventoryDOI;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventorySystemSettings.InventorySettingType;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.DigitalObjectIdentifier;
import com.researchspace.model.inventory.DigitalObjectIdentifier.IdentifierType;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.service.ApiAvailabilityHandler;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.inventory.InstrumentEntityApiManager;
import com.researchspace.service.inventory.InventoryIdentifierApiManager;
import com.researchspace.service.inventory.SampleApiManager;
import com.researchspace.testutils.TestFactory;
import com.researchspace.webapp.integrations.b2inst.B2instConnector;
import com.researchspace.webapp.integrations.datacite.DataCiteConnector;
import jakarta.ws.rs.NotFoundException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class InventoryIdentifiersApiControllerTest {

  @Mock private InventoryIdentifierApiManager mockIdentifierMgr;
  @Mock private ApiAvailabilityHandler mockApiHandler;
  @Mock private InstrumentEntityApiManager mockInstrumentApiMgr;
  @Mock private SampleApiManager mockSampleApiMgr;
  @Mock private DataCiteConnector mockDataCiteConnector;
  @Mock private B2instConnector mockB2instConnector;

  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
  private InventoryIdentifiersApiController controller;
  private User user;

  @BeforeEach
  void setUp() {
    controller = new InventoryIdentifiersApiController();
    ReflectionTestUtils.setField(controller, "identifierMgr", mockIdentifierMgr);
    ReflectionTestUtils.setField(controller, "apiHandler", mockApiHandler);
    ReflectionTestUtils.setField(controller, "instrumentApiMgr", mockInstrumentApiMgr);
    ReflectionTestUtils.setField(controller, "sampleApiMgr", mockSampleApiMgr);
    ReflectionTestUtils.setField(controller, "dataCiteConnector", mockDataCiteConnector);
    ReflectionTestUtils.setField(controller, "b2instConnector", mockB2instConnector);
    ReflectionTestUtils.setField(controller, "messages", messages);
    user = TestFactory.createAnyUser("any");
  }

  @Test
  void testIgsnConnectionTestsIgsnClient() {
    when(mockDataCiteConnector.testDataCiteConnection(InventorySettingType.IGSN)).thenReturn(true);

    assertTrue(controller.testIgsnConnection(user));
    verify(mockDataCiteConnector).testDataCiteConnection(InventorySettingType.IGSN);
  }

  @Test
  void testPidinstConnectionWithoutProviderTestsDataCiteWhenB2instNotEnabled() {
    when(mockDataCiteConnector.isDataCiteConfiguredAndEnabled(InventorySettingType.PIDINST))
        .thenReturn(true);
    when(mockDataCiteConnector.testDataCiteConnection(InventorySettingType.PIDINST))
        .thenReturn(true);

    assertTrue(controller.testPidinstConnection(null, user));
    verify(mockB2instConnector, never()).testConnection();
  }

  @Test
  void testPidinstConnectionWithoutProviderRoutesToB2instWhenB2instEnabled() {
    when(mockB2instConnector.isConfiguredAndEnabled()).thenReturn(true);
    when(mockB2instConnector.testConnection()).thenReturn(true);

    assertTrue(controller.testPidinstConnection(null, user));
    verify(mockDataCiteConnector, never()).testDataCiteConnection(InventorySettingType.PIDINST);
  }

  @Test
  void testB2instConnectionIsFalseWithoutFallingBackToDataCiteWhenB2instNotEnabled() {
    when(mockB2instConnector.isConfiguredAndEnabled()).thenReturn(false);

    assertFalse(controller.testPidinstConnection(IdentifierType.PIDINST_B2INST, user));
    verify(mockB2instConnector, never()).testConnection();
    verifyNoInteractions(mockDataCiteConnector);
  }

  @Test
  void testDataCitePidinstConnectionTestsDataCiteEvenWhenB2instEnabled() {
    when(mockDataCiteConnector.isDataCiteConfiguredAndEnabled(InventorySettingType.PIDINST))
        .thenReturn(true);
    when(mockDataCiteConnector.testDataCiteConnection(InventorySettingType.PIDINST))
        .thenReturn(true);

    assertTrue(controller.testPidinstConnection(IdentifierType.PIDINST_DATACITE, user));
    verifyNoInteractions(mockB2instConnector);
  }

  @Test
  void testDataCitePidinstConnectionIsFalseWhenDataCiteNotConfigured() {
    when(mockDataCiteConnector.isDataCiteConfiguredAndEnabled(InventorySettingType.PIDINST))
        .thenReturn(false);

    assertFalse(controller.testPidinstConnection(IdentifierType.PIDINST_DATACITE, user));
    verify(mockDataCiteConnector, never()).testDataCiteConnection(InventorySettingType.PIDINST);
  }

  @Test
  void testPidinstConnectionRejectsIgsnProvider() {
    assertThrows(
        IllegalArgumentException.class,
        () -> controller.testPidinstConnection(IdentifierType.IGSN_DATACITE, user));
  }

  private ApiInventoryRecordInfo recordWithOneIdentifier() {
    ApiSample sample = new ApiSample();
    sample.getIdentifiers().add(new ApiInventoryDOI());
    return sample;
  }

  private InventoryRecord recordWithOid(String globalId) {
    InventoryRecord record = mock(InventoryRecord.class);
    when(record.getOid()).thenReturn(new GlobalIdentifier(globalId));
    return record;
  }

  @Test
  void registerForInstrumentGlobalIdGatesOnPidinst() {
    when(mockIdentifierMgr.registerNewIdentifier(any(), eq(user)))
        .thenReturn(recordWithOneIdentifier());
    ApiInventoryIdentifierPost registerPost = new ApiInventoryIdentifierPost();
    registerPost.setParentGlobalId("IN12345");

    controller.registerNewIdentifier(registerPost, user);

    verify(mockApiHandler)
        .assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.PIDINST);
    verify(mockApiHandler, never())
        .assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.IGSN);
  }

  @Test
  void registerForSampleGlobalIdGatesOnIgsn() {
    when(mockIdentifierMgr.registerNewIdentifier(any(), eq(user)))
        .thenReturn(recordWithOneIdentifier());
    ApiInventoryIdentifierPost registerPost = new ApiInventoryIdentifierPost();
    registerPost.setParentGlobalId("SA12345");

    controller.registerNewIdentifier(registerPost, user);

    verify(mockApiHandler).assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.IGSN);
  }

  @Test
  void publishGatesByIdentifierType() {
    ApiInventoryDOI pidinstDoi = new ApiInventoryDOI();
    pidinstDoi.setDoiType("PIDINST_DATACITE");
    InventoryRecord instrumentRecord = recordWithOid("IN12345");
    when(mockIdentifierMgr.getIdentifierById(5L)).thenReturn(pidinstDoi);
    when(mockIdentifierMgr.getInventoryRecordByIdentifierId(5L)).thenReturn(instrumentRecord);
    when(mockIdentifierMgr.publishIdentifier(any(), eq(user)))
        .thenReturn(recordWithOneIdentifier());

    controller.publishIdentifier(5L, user);

    verify(mockApiHandler)
        .assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.PIDINST);
  }

  @Test
  void retractGatesByIdentifierType() {
    ApiInventoryDOI igsnDoi = new ApiInventoryDOI();
    igsnDoi.setDoiType("IGSN_DATACITE");
    InventoryRecord sampleRecord = recordWithOid("SA12345");
    when(mockIdentifierMgr.getIdentifierById(6L)).thenReturn(igsnDoi);
    when(mockIdentifierMgr.getInventoryRecordByIdentifierId(6L)).thenReturn(sampleRecord);
    when(mockIdentifierMgr.retractIdentifier(any(), eq(user)))
        .thenReturn(recordWithOneIdentifier());

    controller.retractIdentifier(6L, user);

    verify(mockApiHandler).assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.IGSN);
  }

  @Test
  void deleteGatesByIdentifierType() {
    ApiInventoryDOI pidinstDraftDoi = new ApiInventoryDOI();
    pidinstDraftDoi.setDoiType("PIDINST_DATACITE");
    pidinstDraftDoi.setState("draft");
    when(mockIdentifierMgr.getIdentifierById(7L)).thenReturn(pidinstDraftDoi);
    when(mockIdentifierMgr.deleteUnassociatedIdentifier(pidinstDraftDoi, user)).thenReturn(true);

    controller.deleteIdentifier(7L, user);

    verify(mockApiHandler)
        .assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.PIDINST);
  }

  /**
   * Only {@code declined} is reached by an ordinary curator action; cancelling sends the identifier
   * back to {@code draft} instead. The other two stay listed because the provider's status is
   * stored verbatim, so a route that does produce them must not leave an identifier undeletable.
   */
  @Test
  void deleteAllowsB2instClosedReviewStates() {
    for (String state : List.of("declined", "cancelled", "expired")) {
      ApiInventoryDOI doi = new ApiInventoryDOI();
      doi.setDoiType("PIDINST_B2INST");
      doi.setState(state);
      // unassociated path keeps the test small; the state gate under test runs before the split
      when(mockIdentifierMgr.getIdentifierById(7L)).thenReturn(doi);
      when(mockIdentifierMgr.deleteUnassociatedIdentifier(doi, user)).thenReturn(true);

      assertTrue(controller.deleteIdentifier(7L, user));
    }
  }

  @Test
  void deleteRejectsB2instOpenOrPublishedStates() {
    for (String state : List.of("submitted", "created", "accepted")) {
      ApiInventoryDOI doi = new ApiInventoryDOI();
      doi.setDoiType("PIDINST_B2INST");
      doi.setState(state);
      when(mockIdentifierMgr.getIdentifierById(7L)).thenReturn(doi);

      assertThrows(IllegalArgumentException.class, () -> controller.deleteIdentifier(7L, user));
    }
  }

  @Test
  void deleteRejectsClosedReviewStatesForNonB2instTypes() {
    ApiInventoryDOI doi = new ApiInventoryDOI();
    doi.setDoiType("IGSN_DATACITE");
    doi.setState("declined");
    when(mockIdentifierMgr.getIdentifierById(7L)).thenReturn(doi);

    assertThrows(IllegalArgumentException.class, () -> controller.deleteIdentifier(7L, user));
  }

  @Test
  void deleteTranslatesMissingIdentifierTo404() {
    // getIdentifierById -> GenericDaoHibernate#get throws (never returns null) for an unknown id
    when(mockIdentifierMgr.getIdentifierById(404L))
        .thenThrow(new ObjectRetrievalFailureException(DigitalObjectIdentifier.class, 404L));

    assertThrows(NotFoundException.class, () -> controller.deleteIdentifier(404L, user));
  }

  @Test
  void publishTranslatesMissingIdentifierTo404() {
    when(mockIdentifierMgr.getIdentifierById(404L))
        .thenThrow(new ObjectRetrievalFailureException(DigitalObjectIdentifier.class, 404L));

    assertThrows(NotFoundException.class, () -> controller.publishIdentifier(404L, user));
  }

  @Test
  void refreshGatesByIdentifierTypeAndDelegates() {
    ApiInventoryDOI pidinstDoi = new ApiInventoryDOI();
    pidinstDoi.setDoiType("PIDINST_B2INST");
    InventoryRecord instrumentRecord = recordWithOid("IN12345");
    when(mockIdentifierMgr.getIdentifierById(5L)).thenReturn(pidinstDoi);
    when(mockIdentifierMgr.getInventoryRecordByIdentifierId(5L)).thenReturn(instrumentRecord);
    when(mockIdentifierMgr.refreshIdentifier(any(), eq(user)))
        .thenReturn(recordWithOneIdentifier());

    controller.refreshIdentifier(5L, user);

    verify(mockApiHandler)
        .assertInventoryAndIdentifierTypeEnabled(user, InventorySettingType.PIDINST);
    verify(mockIdentifierMgr).refreshIdentifier(any(), eq(user));
  }

  @Test
  void refreshTranslatesMissingIdentifierTo404() {
    when(mockIdentifierMgr.getIdentifierById(404L))
        .thenThrow(new ObjectRetrievalFailureException(DigitalObjectIdentifier.class, 404L));

    assertThrows(NotFoundException.class, () -> controller.refreshIdentifier(404L, user));
  }

  @Test
  void bulkAllocateRejectsCountAboveMaximum() {
    int tooMany = InventoryIdentifiersApiController.MAX_BULK_IGSN_ALLOCATION + 1;

    IllegalArgumentException exception =
        assertThrows(
            IllegalArgumentException.class,
            () -> controller.bulkAllocateIdentifiers(tooMany, user));

    assertEquals("cannot allocate more than 100 IGSNs in a single request", exception.getMessage());
    verify(mockIdentifierMgr, never()).registerBulkIdentifiers(any(), any());
  }
}
