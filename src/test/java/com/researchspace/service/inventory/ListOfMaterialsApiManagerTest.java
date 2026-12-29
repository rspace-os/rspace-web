package com.researchspace.service.inventory;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction;
import com.researchspace.api.v1.model.ApiListOfMaterials;
import com.researchspace.api.v1.model.ApiMaterialUsage;
import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.dao.ListOfMaterialsDao;
import com.researchspace.dao.SampleTemplateDao;
import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.elninventory.ListOfMaterials;
import com.researchspace.model.events.ListOfMaterialsCreationEvent;
import com.researchspace.model.events.ListOfMaterialsDeleteEvent;
import com.researchspace.model.events.ListOfMaterialsEditingEvent;
import com.researchspace.model.field.Field;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SampleTemplate;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.model.units.RSUnitDef;
import com.researchspace.testutils.SpringTransactionalTest;
import jakarta.ws.rs.NotFoundException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BindException;

public class ListOfMaterialsApiManagerTest extends SpringTransactionalTest {

  private @Autowired ListOfMaterialsApiManager lomManager;
  private @Autowired InventoryPermissionUtils invPermissionUtils;
  private @Autowired SampleTemplateDao sampleTemplateDao;
  private @Autowired SubSampleApiManager subSampleManager;
  private @Autowired ListOfMaterialsDao lomDao;

  private ApplicationEventPublisher mockPublisher;
  private User testUser;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();

    sampleTemplateDao.resetDefaultTemplateOwner();
    testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithExampleContent(testUser);
    assertTrue(testUser.isContentInitialized());

    mockPublisher = Mockito.mock(ApplicationEventPublisher.class);
    lomManager.setPublisher(mockPublisher);
  }

  @Test
  public void testBasicLomOperations() throws BindException {

    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(testUser, "test");
    Long basicDocFieldId = basicDoc.getFields().get(0).getId();

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    ApiSubSample basicSubSample = basicSample.getSubSamples().get(0);
    GlobalIdentifier basicSubSampleOid = new GlobalIdentifier(basicSubSample.getGlobalId());

    List<ApiListOfMaterials> foundLoms =
        lomManager.getListOfMaterialsForFieldId(basicDocFieldId, testUser);
    assertThat(foundLoms).isEmpty();
    foundLoms = lomManager.getListOfMaterialsForInvRecGlobalId(basicSubSampleOid, testUser);
    assertThat(foundLoms).isEmpty();

    // add new lom
    ApiListOfMaterials newLom = new ApiListOfMaterials();
    newLom.setName("test LoM");
    newLom.setElnFieldId(basicDocFieldId);
    newLom.addMaterialUsage(
        basicSubSample, basicSubSample.getQuantity(), false); // add subsample usage
    ApiListOfMaterials createdLom = lomManager.createNewListOfMaterials(newLom, testUser);
    assertNotNull(createdLom.getId());
    assertThat(createdLom.getMaterials()).hasSize(1);
    ApiMaterialUsage createdSubSampleUsage = createdLom.getMaterials().get(0);
    assertEquals("mySubSample", createdSubSampleUsage.getRecord().getName());
    assertEquals("5 g", createdSubSampleUsage.getUsedQuantity().toQuantityInfo().toPlainString());
    assertThat(createdSubSampleUsage.getRecord().getPermittedActions()).hasSize(3);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(ListOfMaterialsCreationEvent.class));

    // check lom can be found when querying for field loms or by id
    foundLoms = lomManager.getListOfMaterialsForFieldId(basicDocFieldId, testUser);
    assertThat(foundLoms).hasSize(1);
    assertNull(
        foundLoms.get(0).getElnDocument()); // not populated when searching with doc/field ids
    foundLoms = lomManager.getListOfMaterialsForInvRecGlobalId(basicSubSampleOid, testUser);
    assertThat(foundLoms).hasSize(1);
    assertNotNull(
        foundLoms.get(0).getElnDocument()); // not populated when searching with doc/field ids

    ApiListOfMaterials secondLom = lomManager.getListOfMaterialsById(createdLom.getId(), testUser);
    assertEquals(createdLom, secondLom);

    // update
    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    Long secondLomId = secondLom.getId();
    lomUpdate.setId(secondLomId);
    lomUpdate.setName("updatedName");
    lomUpdate.setDescription("new description");
    lomUpdate.addMaterialUsage(basicSample, null, false); // switch to sample usage
    lomManager.updateListOfMaterials(lomUpdate, testUser);

    // verify updated fine
    secondLom = lomManager.getListOfMaterialsById(secondLomId, testUser);
    assertEquals("updatedName", secondLom.getName());
    assertThat(secondLom.getMaterials()).hasSize(1);
    assertEquals("mySample", secondLom.getMaterials().get(0).getRecord().getName());
    assertThat(secondLom.getMaterials().get(0).getRecord().getPermittedActions()).hasSize(4);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(ListOfMaterialsEditingEvent.class));

    // delete
    lomManager.deleteListOfMaterials(secondLomId, testUser);
    NotFoundException nfe =
        assertThrows(
            NotFoundException.class,
            () -> lomManager.getListOfMaterialsById(secondLomId, testUser));
    assertThat(nfe.getMessage()).as(nfe.getMessage()).contains("possibly it has been deleted");
    foundLoms = lomManager.getListOfMaterialsForFieldId(basicDocFieldId, testUser);
    assertThat(foundLoms).isEmpty();
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(ListOfMaterialsDeleteEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void testMaterialUsageChangesWithinLom() throws BindException {

    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(testUser, "test");
    Field basicDocField = basicDoc.getFields().get(0);

    // create LoM with empty list of materials
    ApiListOfMaterials createdLom =
        createBasicListOfMaterialsForUserAndDocField(testUser, basicDocField, null);
    Long createdLomId = createdLom.getId();
    ApiListOfMaterials latestLom = lomManager.getListOfMaterialsById(createdLomId, testUser);
    assertThat(latestLom.getMaterials()).isEmpty();

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    ApiSubSample basicSubSample = basicSample.getSubSamples().get(0);
    ApiSampleWithFullSubSamples complexSample = createComplexSampleForUser(testUser);
    ApiContainer basicContainer = createBasicContainerForUser(testUser);

    // update to store usage of basic subsample
    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    lomUpdate.setId(createdLomId);
    lomUpdate.addMaterialUsage(basicSubSample, basicSubSample.getQuantity(), false);
    ApiListOfMaterials updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);

    latestLom = lomManager.getListOfMaterialsById(createdLomId, testUser);
    assertEquals(updatedLom, latestLom);
    assertThat(latestLom.getMaterials()).hasSize(1);
    assertEquals("mySubSample", latestLom.getMaterials().get(0).getRecord().getName());
    assertEquals(
        "5 g", latestLom.getMaterials().get(0).getUsedQuantity().toQuantityInfo().toPlainString());
    // inventory quantity not updated
    assertEquals(
        "5 g",
        latestLom.getMaterials().get(0).getRecord().getQuantity().toQuantityInfo().toPlainString());

    // update to store different usage
    lomUpdate
        .getMaterials()
        .get(0)
        .setUsedQuantity(new ApiQuantityInfo(BigDecimal.valueOf(3.5), RSUnitDef.GRAM));
    updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);

    latestLom = lomManager.getListOfMaterialsById(createdLomId, testUser);
    assertEquals(updatedLom, latestLom);
    assertThat(latestLom.getMaterials()).hasSize(1);
    assertEquals("mySubSample", latestLom.getMaterials().get(0).getRecord().getName());
    assertEquals(
        "3.5 g",
        latestLom.getMaterials().get(0).getUsedQuantity().toQuantityInfo().toPlainString());
    // inventory quantity not updated
    assertEquals(
        "5 g",
        latestLom.getMaterials().get(0).getRecord().getQuantity().toQuantityInfo().toPlainString());

    // change to add usage of complex sample, and a container
    lomUpdate.addMaterialUsage(complexSample, null, false);
    lomUpdate.addMaterialUsage(basicContainer, null, false);
    updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);

    latestLom = lomManager.getListOfMaterialsById(createdLomId, testUser);
    assertEquals(updatedLom, latestLom);
    assertThat(latestLom.getMaterials()).hasSize(3);
    assertEquals("mySubSample", latestLom.getMaterials().get(0).getRecord().getName());
    assertEquals("myComplexSample", latestLom.getMaterials().get(1).getRecord().getName());
    assertEquals("listContainer", latestLom.getMaterials().get(2).getRecord().getName());
  }

  @Test
  public void testLomUsageChangesWithUpdatingRemaining() throws BindException {

    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(testUser, "test");
    Field basicDocField = basicDoc.getFields().get(0);

    // create LoM with empty list of materials
    ApiListOfMaterials createdLom =
        createBasicListOfMaterialsForUserAndDocField(testUser, basicDocField, null);
    Long createdLomId = createdLom.getId();

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    ApiSubSample basicSubSample = basicSample.getSubSamples().get(0);

    Long subSampleId = basicSubSample.getId();
    ApiSubSample latestSubSample = subSampleManager.getApiSubSampleById(subSampleId, testUser);
    assertEquals("5 g", latestSubSample.getQuantity().toQuantityInfo().toPlainString());

    // update to store usage of basic subsample
    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    lomUpdate.setId(createdLomId);
    lomUpdate.addMaterialUsage(basicSubSample, basicSubSample.getQuantity(), true);
    ApiListOfMaterials updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);

    ApiListOfMaterials latestLom = lomManager.getListOfMaterialsById(createdLomId, testUser);
    assertEquals(updatedLom, latestLom);
    assertThat(latestLom.getMaterials()).hasSize(1);
    assertEquals("mySubSample", latestLom.getMaterials().get(0).getRecord().getName());
    assertEquals(
        "5 g", latestLom.getMaterials().get(0).getUsedQuantity().toQuantityInfo().toPlainString());
    assertEquals(
        "0 g",
        latestLom.getMaterials().get(0).getRecord().getQuantity().toQuantityInfo().toPlainString());

    latestSubSample = subSampleManager.getApiSubSampleById(subSampleId, testUser);
    assertEquals("0 g", latestSubSample.getQuantity().toQuantityInfo().toPlainString());

    // reduce the used quantity
    lomUpdate
        .getMaterials()
        .get(0)
        .setUsedQuantity(new ApiQuantityInfo(BigDecimal.valueOf(3.5), RSUnitDef.GRAM));
    updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);
    assertEquals(
        "3.5 g",
        updatedLom.getMaterials().get(0).getUsedQuantity().toQuantityInfo().toPlainString());
    assertEquals(
        "1.5 g",
        updatedLom
            .getMaterials()
            .get(0)
            .getRecord()
            .getQuantity()
            .toQuantityInfo()
            .toPlainString());

    latestSubSample = subSampleManager.getApiSubSampleById(subSampleId, testUser);
    assertEquals("1.5 g", latestSubSample.getQuantity().toQuantityInfo().toPlainString());

    // increase the used quantity
    lomUpdate
        .getMaterials()
        .get(0)
        .setUsedQuantity(new ApiQuantityInfo(BigDecimal.valueOf(3.8), RSUnitDef.GRAM));
    updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);
    assertEquals(
        "3.8 g",
        updatedLom.getMaterials().get(0).getUsedQuantity().toQuantityInfo().toPlainString());
    assertEquals(
        "1.2 g",
        updatedLom
            .getMaterials()
            .get(0)
            .getRecord()
            .getQuantity()
            .toQuantityInfo()
            .toPlainString());

    latestSubSample = subSampleManager.getApiSubSampleById(subSampleId, testUser);
    assertEquals("1.2 g", latestSubSample.getQuantity().toQuantityInfo().toPlainString());

    // reduce above the inventory stock - should zero the inventory quantity.
    lomUpdate
        .getMaterials()
        .get(0)
        .setUsedQuantity(new ApiQuantityInfo(BigDecimal.valueOf(7.5), RSUnitDef.GRAM));
    updatedLom = lomManager.updateListOfMaterials(lomUpdate, testUser);
    assertEquals(
        "7.5 g",
        updatedLom.getMaterials().get(0).getUsedQuantity().toQuantityInfo().toPlainString());
    assertEquals(
        "0 g",
        updatedLom
            .getMaterials()
            .get(0)
            .getRecord()
            .getQuantity()
            .toQuantityInfo()
            .toPlainString());

    latestSubSample = subSampleManager.getApiSubSampleById(subSampleId, testUser);
    assertEquals("0 g", latestSubSample.getQuantity().toQuantityInfo().toPlainString());
  }

  @Test
  public void instrumentCanBeAddedAndFetchedFromLom() throws BindException {

    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(testUser, "test");
    Long basicDocFieldId = basicDoc.getFields().get(0).getId();

    ApiInstrument instrument = createBasicInstrumentForUser(testUser);
    GlobalIdentifier instrumentOid = new GlobalIdentifier(instrument.getGlobalId());

    // no LoM yet
    List<ApiListOfMaterials> foundLoms =
        lomManager.getListOfMaterialsForInvRecGlobalId(instrumentOid, testUser);
    assertThat(foundLoms).isEmpty();

    // create LoM with instrument (no quantity)
    ApiListOfMaterials newLom = new ApiListOfMaterials();
    newLom.setName("instrument LoM");
    newLom.setElnFieldId(basicDocFieldId);
    newLom.addMaterialUsage(instrument, null, false);
    ApiListOfMaterials createdLom = lomManager.createNewListOfMaterials(newLom, testUser);
    assertNotNull(createdLom.getId());
    assertThat(createdLom.getMaterials()).hasSize(1);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(ListOfMaterialsCreationEvent.class));

    // fetch by id: instrument record info must be enriched (name, permittedActions)
    ApiListOfMaterials fetchedLom = lomManager.getListOfMaterialsById(createdLom.getId(), testUser);
    ApiMaterialUsage instrumentUsage = fetchedLom.getMaterials().get(0);
    ApiInventoryRecordInfo instrumentRecord = instrumentUsage.getRecord();
    assertEquals("myInstrument", instrumentRecord.getName());
    assertEquals(instrument.getGlobalId(), instrumentRecord.getGlobalId());
    assertThat(instrumentRecord.getPermittedActions()).isNotEmpty();
    assertNull(instrumentUsage.getUsedQuantity()); // instruments have no quantity

    // findLomsByInvRecGlobalId runs a native SQL query, so pending inserts must be flushed for it
    // to be visible within this single transaction (see SpringTransactionalTest#flushDatabaseState)
    flushDatabaseState();
    // find LoM via instrument globalId
    foundLoms = lomManager.getListOfMaterialsForInvRecGlobalId(instrumentOid, testUser);
    assertThat(foundLoms).hasSize(1);
    assertNotNull(foundLoms.get(0).getElnDocument());

    // remove instrument from LoM: an explicit empty materials list clears all materials,
    // whereas a null materials list would mean "leave materials unchanged"
    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    lomUpdate.setId(createdLom.getId());
    lomUpdate.setMaterials(List.of());
    lomManager.updateListOfMaterials(lomUpdate, testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(ListOfMaterialsEditingEvent.class));

    // flush the material removal so the native-query search reflects it within this transaction
    flushDatabaseState();
    foundLoms = lomManager.getListOfMaterialsForInvRecGlobalId(instrumentOid, testUser);
    assertThat(foundLoms).isEmpty();
  }

  @Test
  public void deletedItemAllowedInLom() throws BindException {

    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(testUser, "test");
    Long basicDocFieldId = basicDoc.getFields().get(0).getId();

    // create a sample and delete its subsample
    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    ApiSubSample basicSubSample = basicSample.getSubSamples().get(0);
    subSampleApiMgr.markSubSampleAsDeleted(basicSubSample.getId(), testUser, false);

    // add new lom with sample and deleted subsample
    ApiListOfMaterials newLom = new ApiListOfMaterials();
    newLom.setName("new lom");
    newLom.setElnFieldId(basicDocFieldId);
    newLom.addMaterialUsage(basicSample, null, false); // add subsample usage
    newLom.addMaterialUsage(
        basicSubSample, basicSubSample.getQuantity(), false); // add subsample usage
    ApiListOfMaterials createdLom = lomManager.createNewListOfMaterials(newLom, testUser);
    assertNotNull(createdLom.getId());
    assertThat(createdLom.getMaterials()).hasSize(2);
    assertEquals("mySample", createdLom.getMaterials().get(0).getRecord().getName());
    assertEquals("mySubSample", createdLom.getMaterials().get(1).getRecord().getName());

    // retrieve lom by doc id
    GlobalIdentifier basicSampleOid = new GlobalIdentifier(basicSample.getGlobalId());
    List<ApiListOfMaterials> foundLoms =
        lomManager.getListOfMaterialsForDocId(basicDoc.getId(), testUser);
    assertThat(foundLoms).hasSize(1);
    assertThat(foundLoms.get(0).getMaterials()).hasSize(2);

    // check lom can be found when querying for deleted item's id (PRT-605)
    GlobalIdentifier basicSubSampleOid = new GlobalIdentifier(basicSubSample.getGlobalId());
    foundLoms = lomManager.getListOfMaterialsForInvRecGlobalId(basicSubSampleOid, testUser);
    assertThat(foundLoms).hasSize(1);
    assertThat(foundLoms.get(0).getMaterials()).hasSize(2);
  }

  @Test
  public void onlyItemsReadableByUserCanBeAddedToLom() {

    // create a pi and a group
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);

    // groupA with pi and test user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);

    // as a pi create 2 private containers, one within another
    ApiContainer piContainer = createBasicContainerForUser(piUser, "c1", List.of());
    ApiContainer piSubContainer = createBasicContainerForUser(piUser, "c2", List.of());
    moveContainerIntoListContainer(piSubContainer.getId(), piContainer.getId(), piUser);

    // sanity-check that testUser has limited-read access to container, but not to subcontainer
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(piContainer.getOid(), testUser));
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            piSubContainer.getOid(), testUser));

    // as a testUser try creating a private document with a lom listing pi's subcontainer
    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(testUser, "test");
    Long basicDocFieldId = basicDoc.getFields().get(0).getId();

    ApiListOfMaterials newLom = new ApiListOfMaterials();
    newLom.setName("new lom");
    newLom.setElnFieldId(basicDocFieldId);
    newLom.addMaterialUsage(piSubContainer, null, false);
    NotFoundException nfe =
        assertThrows(
            NotFoundException.class, () -> lomManager.createNewListOfMaterials(newLom, testUser));
    assertThat(nfe.getMessage())
        .as(nfe.getMessage())
        .contains("or you do not have permission to access it");

    // sanity-check: testUser can add LoM with limited-read container fine
    newLom.getMaterials().clear();
    newLom.addMaterialUsage(piContainer, null, false);
    ApiListOfMaterials createdLom = lomManager.createNewListOfMaterials(newLom, testUser);
    assertNotNull(createdLom.getId());
    assertThat(createdLom.getMaterials()).hasSize(1);

    // user sholdn't be able to update the lom with subcontainer either
    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    Long secondLomId = createdLom.getId();
    lomUpdate.setId(secondLomId);
    lomUpdate.addMaterialUsage(piSubContainer, null, false); // switch to subcontainer usage
    nfe =
        assertThrows(
            NotFoundException.class, () -> lomManager.updateListOfMaterials(lomUpdate, testUser));
    assertThat(nfe.getMessage())
        .as(nfe.getMessage())
        .contains("or you do not have permission to access it");
  }

  @Test
  public void accessToLomGivesLimitedViewToItsItems() {

    // create a pi and a group
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);

    // groupA with pi and test user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);

    // as a pi create 2 private containers and 2 private samples
    ApiContainer apiContainer = createBasicContainerForUser(piUser, "c1", List.of());
    ApiContainer apiSubContainer = createBasicContainerForUser(piUser, "c2", List.of());
    ApiSampleWithFullSubSamples createdSample1 =
        createBasicSampleForUser(piUser, "s1", "ss1", List.of());
    ApiSubSample createdSubSample1 = createdSample1.getSubSamples().get(0);
    ApiSampleWithFullSubSamples createdSample2 =
        createBasicSampleForUser(piUser, "s2", "ss2", List.of());
    ApiSubSample createdSubSample2 = createdSample2.getSubSamples().get(0);

    // move subscontainer and subsamples into private container, making them effectively
    // non-readable by other group members
    moveContainerIntoListContainer(apiSubContainer.getId(), apiContainer.getId(), piUser);
    moveSubSampleIntoListContainer(createdSubSample1.getId(), apiContainer.getId(), piUser);
    moveSubSampleIntoListContainer(createdSubSample2.getId(), apiContainer.getId(), piUser);

    // as a pi create a private document with a lom listing a container, sample and subsample
    StructuredDocument basicDoc = createBasicDocumentInRootFolderWithText(piUser, "test");
    Long basicDocFieldId = basicDoc.getFields().get(0).getId();

    ApiListOfMaterials newLom = new ApiListOfMaterials();
    newLom.setName("new lom");
    newLom.setElnFieldId(basicDocFieldId);
    newLom.addMaterialUsage(apiSubContainer, null, false); // add container usage
    newLom.addMaterialUsage(createdSample1, null, false); // add sample usage
    newLom.addMaterialUsage(
        createdSubSample2, createdSubSample1.getQuantity(), false); // add subsample usage
    ApiListOfMaterials createdLom = lomManager.createNewListOfMaterials(newLom, piUser);
    assertNotNull(createdLom.getId());
    assertThat(createdLom.getMaterials()).hasSize(3);

    // sanity-check that lom and items on it are non-readeable by testUser
    assertFalse(lomManager.canUserAccessApiLom(basicDocFieldId, testUser, PermissionType.READ));
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiSubContainer.getOid(), testUser));
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            createdSample1.getOid(), testUser));
    assertFalse(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            createdSubSample2.getOid(), testUser));

    // as a pi share the document with group
    logoutAndLoginAs(piUser);
    shareRecordWithGroup(piUser, groupA, basicDoc);

    // testUser should now have limited view permission to the items
    assertTrue(lomManager.canUserAccessApiLom(basicDocFieldId, testUser, PermissionType.READ));
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            apiSubContainer.getOid(), testUser));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(apiSubContainer.getOid(), testUser));
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            createdSample1.getOid(), testUser));
    assertFalse(invPermissionUtils.canUserReadInventoryRecord(createdSample1.getOid(), testUser));
    assertTrue(
        invPermissionUtils.canUserReadOrLimitedReadInventoryRecord(
            createdSubSample2.getOid(), testUser));
    assertFalse(
        invPermissionUtils.canUserReadInventoryRecord(createdSubSample2.getOid(), testUser));

    // should be able to retrieve lom by id id
    ApiListOfMaterials foundLom = lomManager.getListOfMaterialsById(createdLom.getId(), testUser);
    assertThat(foundLom.getMaterials()).hasSize(3);
    // items should have permittedAction populated to 'LIMITED_READ'
    ApiInventoryRecordInfo containerOnLomListing = foundLom.getMaterials().get(0).getRecord();
    assertEquals(
        apiSubContainer.getGlobalId(),
        containerOnLomListing.getGlobalId()); // not visible in limited view
    assertThat(containerOnLomListing.getPermittedActions()).hasSize(1);
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.LIMITED_READ,
        containerOnLomListing.getPermittedActions().get(0));
    assertNull(containerOnLomListing.getModifiedBy()); // not visible in limited view

    ApiInventoryRecordInfo sampleOnLomListing = foundLom.getMaterials().get(1).getRecord();
    assertEquals(
        createdSample1.getGlobalId(),
        sampleOnLomListing.getGlobalId()); // not visible in limited view
    assertThat(sampleOnLomListing.getPermittedActions()).hasSize(1);
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.LIMITED_READ,
        sampleOnLomListing.getPermittedActions().get(0));
    assertNull(sampleOnLomListing.getModifiedBy()); // not visible in limited view

    ApiInventoryRecordInfo subSampleOnLomListing = foundLom.getMaterials().get(2).getRecord();
    assertEquals(
        createdSubSample2.getGlobalId(),
        subSampleOnLomListing.getGlobalId()); // not visible in limited view
    assertThat(subSampleOnLomListing.getPermittedActions()).hasSize(1);
    assertEquals(
        ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.LIMITED_READ,
        subSampleOnLomListing.getPermittedActions().get(0));
    assertNull(subSampleOnLomListing.getModifiedBy()); // not visible in limited view
  }

  @Test
  public void lomViewChecksDocumentOnceForUnsharedMaterials() {
    User owner = createAndSaveUserIfNotExists(getRandomAlphabeticString("owner"));
    initialiseContentWithEmptyContent(owner);

    assertOneDocumentCheckForOwnersSubSamplesOnViewersList(owner, 5);
    assertOneDocumentCheckForOwnersSubSamplesOnViewersList(owner, 20);
    assertOneDocumentCheckForOwnersSamplesOnViewersList(owner, 5);
    assertOneDocumentCheckForOwnersSamplesOnViewersList(owner, 20);
  }

  private void assertOneDocumentCheckForOwnersSubSamplesOnViewersList(User owner, int count) {
    List<InventoryRecord> subSamples = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      subSamples.add(
          sampleEntity(createBasicSampleForUser(owner, "s" + i), owner).getSubSamples().get(0));
    }
    assertOneDocumentCheckForViewersList(subSamples);
  }

  private void assertOneDocumentCheckForOwnersSamplesOnViewersList(User owner, int count) {
    List<InventoryRecord> samples = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      ApiSampleWithFullSubSamples newSample = new ApiSampleWithFullSubSamples("s" + i);
      newSample.setSubSamples(
          List.of(new ApiSubSample("a"), new ApiSubSample("b"), new ApiSubSample("c")));
      samples.add(sampleEntity(sampleApiMgr.createNewApiSample(newSample, owner), owner));
    }
    assertOneDocumentCheckForViewersList(samples);
  }

  private void assertOneDocumentCheckForViewersList(List<InventoryRecord> ownersMaterials) {
    ListOfMaterials lom = saveLomInNewDocument(testUser, ownersMaterials);
    LookupCounts counts = convertCountingLookups(lom.getId(), testUser);
    assertEquals(0, counts.reverseLookups());
    assertEquals(1, counts.documentChecks());
    assertThat(counts.lom().getMaterials())
        .hasSize(ownersMaterials.size())
        .allSatisfy(
            mu ->
                assertEquals(
                    List.of(ApiInventoryRecordPermittedAction.LIMITED_READ),
                    mu.getRecord().getPermittedActions()));
  }

  @Test
  public void lomViewOfOwnMaterialsRunsNoReverseLookups() {
    List<InventoryRecord> ownMaterials = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      SampleEntity sample = sampleEntity(createBasicSampleForUser(testUser, "s" + i), testUser);
      ownMaterials.add(sample);
      ownMaterials.add(sample.getSubSamples().get(0));
    }
    ListOfMaterials lom = saveLomInNewDocument(testUser, ownMaterials);

    LookupCounts counts = convertCountingLookups(lom.getId(), testUser);

    assertEquals(0, counts.reverseLookups());
    assertEquals(0, counts.documentChecks());
    assertThat(counts.lom().getMaterials())
        .allSatisfy(
            mu ->
                assertThat(mu.getRecord().getPermittedActions())
                    .contains(ApiInventoryRecordPermittedAction.UPDATE));
  }

  @Test
  public void negativeHintStillConsultsOtherLists() {
    User owner = createAndSaveUserIfNotExists(getRandomAlphabeticString("owner"));
    initialiseContentWithEmptyContent(owner);
    SubSample ownersSubSample =
        sampleEntity(createBasicSampleForUser(owner), owner).getSubSamples().get(0);
    ListOfMaterials listOnOwnersPrivateDoc = saveLomInNewDocument(owner, List.of(ownersSubSample));
    logoutAndLoginAs(testUser);

    // the controller converts before asserting list access, so the manager sees unreadable lists
    ApiListOfMaterials viewWithoutReadableList =
        lomManager.getListOfMaterialsById(listOnOwnersPrivateDoc.getId(), testUser);
    assertThat(viewWithoutReadableList.getMaterials().get(0).getRecord().getPermittedActions())
        .doesNotContain(ApiInventoryRecordPermittedAction.LIMITED_READ);

    saveLomInNewDocument(testUser, List.of(ownersSubSample));
    ApiListOfMaterials viewWithReadableList =
        lomManager.getListOfMaterialsById(listOnOwnersPrivateDoc.getId(), testUser);
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.LIMITED_READ),
        viewWithReadableList.getMaterials().get(0).getRecord().getPermittedActions());
  }

  @Test
  public void hintIgnoredForWorkbenchAndTemplateMaterials() {
    User owner = createAndSaveUserIfNotExists(getRandomAlphabeticString("owner"));
    initialiseContentWithEmptyContent(owner);
    Container ownersWorkbench =
        containerApiMgr.getContainerById(containerApiMgr.getWorkbenchIdForUser(owner), owner);
    SampleTemplate ownersTemplate = sampleTemplateDao.get(createBasicSampleTemplate(owner).getId());
    ListOfMaterials lom = saveLomInNewDocument(testUser, List.of(ownersWorkbench, ownersTemplate));
    logoutAndLoginAs(testUser);

    ApiListOfMaterials view = lomManager.getListOfMaterialsById(lom.getId(), testUser);

    for (int i = 0; i < 2; i++) {
      InventoryRecord material = lom.getMaterials().get(i).getInventoryRecord();
      ApiInventoryRecordInfo expected = ApiInventoryRecordInfo.fromInventoryRecord(material);
      invPermissionUtils.setPermissionsInApiInventoryRecord(expected, material, testUser);
      List<ApiInventoryRecordPermittedAction> actual =
          view.getMaterials().get(i).getRecord().getPermittedActions();
      assertEquals(expected.getPermittedActions(), actual);
      assertThat(actual).doesNotContain(ApiInventoryRecordPermittedAction.LIMITED_READ);
    }
  }

  @Test
  public void updateThenConvertUsesSavedList() {
    User owner = createAndSaveUserIfNotExists(getRandomAlphabeticString("owner"));
    initialiseContentWithEmptyContent(owner);
    ApiSampleWithFullSubSamples ownersSample = createBasicSampleForUser(owner);
    ApiSubSample ownersSubSample = ownersSample.getSubSamples().get(0);
    saveLomInNewDocument(
        testUser, List.of(sampleEntity(ownersSample, owner).getSubSamples().get(0)));
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(testUser, "updated list");
    ApiListOfMaterials emptyList =
        createBasicListOfMaterialsForUserAndDocField(testUser, doc.getFields().get(0), null);
    logoutAndLoginAs(testUser);

    ApiListOfMaterials lomUpdate = new ApiListOfMaterials();
    lomUpdate.setId(emptyList.getId());
    lomUpdate.addMaterialUsage(ownersSubSample, null, false);
    ApiListOfMaterials updated = lomManager.updateListOfMaterials(lomUpdate, testUser);

    assertThat(updated.getMaterials()).hasSize(1);
    assertEquals(
        List.of(ApiInventoryRecordPermittedAction.LIMITED_READ),
        updated.getMaterials().get(0).getRecord().getPermittedActions());
  }

  private SampleEntity sampleEntity(ApiSampleWithFullSubSamples apiSample, User owner) {
    return sampleApiMgr.getSampleById(apiSample.getId(), owner);
  }

  private ListOfMaterials saveLomInNewDocument(User docOwner, List<InventoryRecord> materials) {
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(docOwner, "lom doc");
    ListOfMaterials lom = new ListOfMaterials();
    lom.setName("lom");
    materials.forEach(material -> lom.addMaterial(material, null));
    doc.getFields().get(0).addListOfMaterials(lom);
    ListOfMaterials savedLom = lomDao.save(lom);
    // the reverse lookup is a native query, so the new rows must be flushed for it to see them
    flushDatabaseState();
    return savedLom;
  }

  private record LookupCounts(ApiListOfMaterials lom, long reverseLookups, long documentChecks) {}

  /**
   * Converts the list for the viewer, counting reverse list lookups and document permission checks
   * made by the limited-read fallback and by the conversion itself.
   */
  private LookupCounts convertCountingLookups(Long lomId, User viewer) {
    logoutAndLoginAs(viewer);
    flushDatabaseState();
    Object permissionsTarget = AopTestUtils.getUltimateTargetObject(invPermissionUtils);
    Object managerTarget = AopTestUtils.getUltimateTargetObject(lomManager);
    ListOfMaterialsDao realDao =
        (ListOfMaterialsDao) ReflectionTestUtils.getField(permissionsTarget, "lomDao");
    IPermissionUtils realElnPermissions =
        (IPermissionUtils) ReflectionTestUtils.getField(permissionsTarget, "elnPermissionUtils");
    IPermissionUtils realManagerPermissions =
        (IPermissionUtils) ReflectionTestUtils.getField(managerTarget, "permissionUtils");
    ListOfMaterialsDao countingDao =
        Mockito.mock(ListOfMaterialsDao.class, AdditionalAnswers.delegatesTo(realDao));
    IPermissionUtils countingElnPermissions =
        Mockito.mock(IPermissionUtils.class, AdditionalAnswers.delegatesTo(realElnPermissions));
    IPermissionUtils countingManagerPermissions =
        Mockito.mock(IPermissionUtils.class, AdditionalAnswers.delegatesTo(realManagerPermissions));
    ReflectionTestUtils.setField(permissionsTarget, "lomDao", countingDao);
    ReflectionTestUtils.setField(permissionsTarget, "elnPermissionUtils", countingElnPermissions);
    ReflectionTestUtils.setField(managerTarget, "permissionUtils", countingManagerPermissions);
    try {
      ApiListOfMaterials lom = lomManager.getListOfMaterialsById(lomId, viewer);
      return new LookupCounts(
          lom,
          invocationsOf(countingDao, "findLomsByInvRecGlobalId"),
          invocationsOf(countingElnPermissions, "isPermitted")
              + invocationsOf(countingManagerPermissions, "isPermitted"));
    } finally {
      ReflectionTestUtils.setField(permissionsTarget, "lomDao", realDao);
      ReflectionTestUtils.setField(permissionsTarget, "elnPermissionUtils", realElnPermissions);
      ReflectionTestUtils.setField(managerTarget, "permissionUtils", realManagerPermissions);
    }
  }

  private static long invocationsOf(Object mock, String methodName) {
    return Mockito.mockingDetails(mock).getInvocations().stream()
        .filter(invocation -> invocation.getMethod().getName().equals(methodName))
        .count();
  }
}
