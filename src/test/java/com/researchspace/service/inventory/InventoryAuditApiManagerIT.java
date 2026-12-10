package com.researchspace.service.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.researchspace.api.v1.model.ApiBarcode;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryFile;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordRevisionList;
import com.researchspace.api.v1.model.ApiInventoryRecordRevisionList.ApiInventoryRecordRevision;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.api.v1.model.ApiSubSampleNote;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import com.researchspace.webapp.integrations.datacite.DataCiteConnector;
import com.researchspace.webapp.integrations.datacite.DataCiteConnectorDummy;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * This class extends RealTransactionSpringTestBase as auditing only happens after a transaction is
 * really committed to the database.
 */
public class InventoryAuditApiManagerIT extends RealTransactionSpringTestBase {

  private @Autowired InventoryAuditApiManager inventoryAuditMgr;
  private @Autowired InventoryIdentifierApiManager inventoryIdentifierApiMgr;
  private @Autowired DataCiteConnector realDataCiteConnector;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @AfterEach
  public void tearDown() throws Exception {
    super.tearDown();
  }

  @Test
  public void getSampleSubSampleRevisions() {
    User anyUser = createInitAndLoginAnyUser();

    // create sample
    ApiSampleWithFullSubSamples sample = createComplexSampleForUser(anyUser);
    ApiSubSample subSample = sample.getSubSamples().get(0);
    // add subsample note
    subSampleApiMgr.addSubSampleNote(
        subSample.getId(), new ApiSubSampleNote("another note"), anyUser);
    // update sample name
    sample.setName("updated sample");
    sampleApiMgr.updateApiSample(sample, anyUser);
    // update subsample name
    subSample.setName("updated subSample");
    subSampleApiMgr.updateApiSubSample(subSample, anyUser);

    SampleEntity dbSample = sampleApiMgr.assertUserCanEditSample(sample.getId(), anyUser);
    SubSample dbSubSample = subSampleApiMgr.assertUserCanEditSubSample(subSample.getId(), anyUser);

    // get all subsample revisions
    ApiInventoryRecordRevisionList subSampleRevisions =
        inventoryAuditMgr.getInventoryRecordRevisions(dbSubSample);
    assertEquals(3, subSampleRevisions.getRevisionsCount());
    List<ApiInventoryRecordRevision> subSampleHistory = subSampleRevisions.getRevisions();
    ApiInventoryRecordInfo ssRev1 = subSampleHistory.get(0).getRecord();
    assertEquals("mySubSample", ssRev1.getName());
    ApiInventoryRecordInfo ssRev2 = subSampleHistory.get(1).getRecord();
    assertEquals("mySubSample", ssRev2.getName());
    ApiInventoryRecordInfo ssRev3 = subSampleHistory.get(2).getRecord();
    assertEquals("updated subSample", ssRev3.getName());

    // get specific revision of the subsample
    long subSampleSecondRevisionId = subSampleHistory.get(1).getRevisionId();
    ApiSubSample apiSubSampleRev2 =
        inventoryAuditMgr.getApiSubSampleRevision(subSample.getId(), subSampleSecondRevisionId);
    assertEquals("mySubSample", apiSubSampleRev2.getName());
    assertEquals(subSampleSecondRevisionId, apiSubSampleRev2.getRevisionId());
    assertThat(apiSubSampleRev2.getExtraFields()).hasSize(1);
    assertThat(apiSubSampleRev2.getNotes()).hasSize(2);

    // get all sample revisions
    ApiInventoryRecordRevisionList sampleRevisions =
        inventoryAuditMgr.getInventoryRecordRevisions(dbSample);
    List<ApiInventoryRecordRevision> sampleHistory = sampleRevisions.getRevisions();
    assertThat(sampleHistory).hasSize(2);
    ApiInventoryRecordInfo saRev1 = sampleHistory.get(0).getRecord();
    assertEquals("myComplexSample", saRev1.getName());
    ApiInventoryRecordInfo saRev2 = sampleHistory.get(1).getRecord();
    assertEquals("updated sample", saRev2.getName());

    // get specific revision of the sample
    long sampleFirstRevisionId = sampleHistory.get(0).getRevisionId();
    ApiSample apiSampleRev1 =
        inventoryAuditMgr.getApiSampleRevision(sample.getId(), sampleFirstRevisionId);
    assertEquals("myComplexSample", apiSampleRev1.getName());
    assertEquals(sampleFirstRevisionId, apiSampleRev1.getRevisionId());
    assertThat(apiSampleRev1.getExtraFields()).hasSize(1);
    assertThat(apiSampleRev1.getFields()).hasSize(10);
  }

  @Test
  public void getInstrumentRevisions() {
    User anyUser = createInitAndLoginAnyUser();

    // create instrument
    ApiInstrument instrument = createBasicInstrumentForUser(anyUser, "original instrument");
    // update instrument name to create a second revision
    instrument.setName("updated instrument");
    instrumentApiMgr.updateApiInstrument(instrument, anyUser);

    Instrument dbInstrument =
        instrumentApiMgr.assertUserCanEditInstrument(instrument.getId(), anyUser);

    // get all instrument revisions
    ApiInventoryRecordRevisionList revisions =
        inventoryAuditMgr.getInventoryRecordRevisions(dbInstrument);
    assertEquals(2, revisions.getRevisionsCount());
    List<ApiInventoryRecordRevision> history = revisions.getRevisions();
    ApiInventoryRecordInfo rev1 = history.get(0).getRecord();
    assertEquals("original instrument", rev1.getName());
    ApiInventoryRecordInfo rev2 = history.get(1).getRecord();
    assertEquals("updated instrument", rev2.getName());

    // get 1st specific revision of the instrument
    long firstRevisionId = history.get(0).getRevisionId();
    ApiInstrument apiInstrumentRev1 =
        inventoryAuditMgr.getApiInstrumentRevision(instrument.getId(), firstRevisionId);
    assertNotNull(apiInstrumentRev1);
    assertEquals("original instrument", apiInstrumentRev1.getName());
    assertEquals(firstRevisionId, apiInstrumentRev1.getRevisionId());
    assertNotNull(apiInstrumentRev1.getGlobalId());

    // get 2nd pecific revision of the instrument
    long secondRevisionId = history.get(1).getRevisionId();
    ApiInstrument apiInstrumentRev2 =
        inventoryAuditMgr.getApiInstrumentRevision(instrument.getId(), secondRevisionId);
    assertNotNull(apiInstrumentRev1);
    assertEquals("updated instrument", apiInstrumentRev2.getName());
    assertEquals(secondRevisionId, apiInstrumentRev2.getRevisionId());
    assertNotNull(apiInstrumentRev2.getGlobalId());
  }

  @Test
  public void sampleRevisionsKeepTheirOwnBarcodesIdentifiersAndAttachments() throws Exception {
    User anyUser = createInitAndLoginAnyUser();
    ApiSampleWithFullSubSamples newSample = new ApiSampleWithFullSubSamples("barcoded sample");
    newSample.getBarcodes().add(new ApiBarcode("first-barcode"));
    ApiSampleWithFullSubSamples sample = sampleApiMgr.createNewApiSample(newSample, anyUser);

    ApiSample barcodeChange = new ApiSample();
    barcodeChange.setId(sample.getId());
    ApiBarcode addedBarcode = new ApiBarcode("second-barcode");
    addedBarcode.setNewBarcodeRequest(true);
    ApiBarcode removedBarcode = sample.getBarcodes().get(0);
    removedBarcode.setDeleteBarcodeRequest(true);
    barcodeChange.getBarcodes().addAll(List.of(addedBarcode, removedBarcode));
    sampleApiMgr.updateApiSample(barcodeChange, anyUser);
    inventoryIdentifierApiMgr.setDataCiteConnector(new DataCiteConnectorDummy());
    try {
      inventoryIdentifierApiMgr.registerNewIdentifier(sample.getOid(), anyUser);
    } finally {
      inventoryIdentifierApiMgr.setDataCiteConnector(realDataCiteConnector);
    }
    addFileAttachmentToInventoryItem(sample.getOid(), anyUser);
    ApiSample nameUpdate = new ApiSample();
    nameUpdate.setId(sample.getId());
    nameUpdate.setName("renamed barcoded sample");
    sampleApiMgr.updateApiSample(nameUpdate, anyUser);

    SampleEntity dbSample = sampleApiMgr.assertUserCanEditSample(sample.getId(), anyUser);
    List<ApiInventoryRecordRevision> revisions =
        inventoryAuditMgr.getInventoryRecordRevisions(dbSample).getRevisions();
    ApiSample firstRevision =
        inventoryAuditMgr.getApiSampleRevision(sample.getId(), revisions.get(0).getRevisionId());
    ApiSample latestRevision =
        inventoryAuditMgr.getApiSampleRevision(
            sample.getId(), revisions.get(revisions.size() - 1).getRevisionId());

    assertEquals("barcoded sample", firstRevision.getName());
    assertThat(firstRevision.getBarcodes())
        .extracting(ApiBarcode::getData)
        .containsExactly("first-barcode");
    assertThat(firstRevision.getIdentifiers()).isEmpty();
    assertThat(firstRevision.getAttachments()).isEmpty();

    assertEquals("renamed barcoded sample", latestRevision.getName());
    assertThat(latestRevision.getBarcodes())
        .extracting(ApiBarcode::getData)
        .containsExactly("second-barcode");
    assertThat(latestRevision.getIdentifiers()).hasSize(1);
    assertThat(latestRevision.getAttachments())
        .extracting(ApiInventoryFile::getName)
        .containsExactly("Picture1.png");
  }
}
