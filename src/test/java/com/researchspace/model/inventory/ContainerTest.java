package com.researchspace.model.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.testutil.ModelTestUtils;
import com.researchspace.core.util.TransformerUtils;
import com.researchspace.model.FileProperty;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.inventory.Container.ContainerType;
import com.researchspace.model.record.TestFactory;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class ContainerTest {

  User anyUser;

  @BeforeEach
  void setup() {
    anyUser = TestFactory.createAnyUser("any");
  }

  @Test
  void testInitialProperties() {
    Container container = new Container(ContainerType.LIST);

    assertNotNull(container.getModificationDate());
    assertNotNull(container.getCreationDate());
    assertFalse(container.isDeleted());
  }

  @Test
  void addContentToListContainer() throws Exception {

    Container listContainer = Container.createListContainer(true, true, true);
    listContainer.setId(1L);

    // try creating locations explicitly - only allowed for image container
    IllegalArgumentException iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> listContainer.createNewImageContainerLocation(2, 2));
    assertEquals("errors.inventory.container.directLocationUnsupported", iae.getMessage());
    assertThat(listContainer.getLocations()).isEmpty();
    assertEquals(0, listContainer.getLocationsCount());

    // try adding subsample to unspecified location for each container - only allowed for list
    // container
    SubSample subSample = new SubSample();
    listContainer.addToNewLocation(new SubSample());
    assertEquals(1, listContainer.getContentCount());
    assertEquals(1, listContainer.getContentCountSubSamples());
    assertEquals(0, listContainer.getContentCountContainers());
    assertThat(listContainer.getLocations()).hasSize(1);
    assertEquals(0, listContainer.getLocationsCount());

    // try adding subsample to location with coordinates for each container - allowed for grid/image
    // containers
    iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> listContainer.addToNewLocationWithCoords(subSample, 2, 2));
    assertEquals("errors.inventory.container.explicitCoordinatesNotAllowed", iae.getMessage());
    assertEquals(1, listContainer.getContentCount()); // previously added
    assertThat(listContainer.getLocations()).hasSize(1);
    assertEquals(0, listContainer.getLocationsCount());
  }

  @Test
  void addsContentToACoordinateNothingHoldsWhenStoredLocationsAreNotContiguous() {
    // A persisted gap (e.g. from a partial rollback) means the next coordinate must come from the
    // highest one actually in use, not from count()+1.
    Container listContainer = Container.createListContainer(true, true, true);
    listContainer.setId(1L);
    listContainer.addToNewLocation(new SubSample());
    listContainer.addToNewLocation(new SubSample());
    listContainer.getLocations().get(0).setCoordX(3);

    SubSample nextRecord = new SubSample();
    listContainer.addToNewLocation(nextRecord);

    assertEquals(3, listContainer.getContentCount());
    assertEquals(4, nextRecord.getParentLocation().getCoordX());
  }

  @Test
  void addContentToGridContainer() throws Exception {

    Container gridContainer6by4 = Container.createGridContainer(6, 4, true, true, true);
    gridContainer6by4.setId(2L);
    assertTrue(gridContainer6by4.isCanStoreContainers());

    // try creating locations explicitly - only allowed for image container
    IllegalArgumentException iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> gridContainer6by4.createNewImageContainerLocation(2, 2));
    assertEquals("errors.inventory.container.directLocationUnsupported", iae.getMessage());
    assertThat(gridContainer6by4.getLocations()).isEmpty();
    assertEquals(24, gridContainer6by4.getLocationsCount());

    // try adding subsample to unspecified location for each container - only allowed for list
    // container
    SubSample subSample = new SubSample();
    iae =
        Assertions.assertThrows(
            IllegalArgumentException.class, () -> gridContainer6by4.addToNewLocation(subSample));
    assertEquals("errors.inventory.container.noCoordinatesRequired", iae.getMessage());
    assertEquals(0, gridContainer6by4.getContentCount());
    assertThat(gridContainer6by4.getLocations()).isEmpty();

    // for grid container: try adding subsample to location with wrong coordinates
    iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> gridContainer6by4.addToNewLocationWithCoords(subSample, 7, 2));
    assertEquals("errors.inventory.location.outsideGridDimensions", iae.getMessage());
    assertEquals(0, gridContainer6by4.getContentCount());
    assertThat(gridContainer6by4.getLocations()).isEmpty();

    iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> gridContainer6by4.addToNewLocationWithCoords(subSample, 2, 5));
    assertEquals("errors.inventory.location.outsideGridDimensions", iae.getMessage());
    assertEquals(0, gridContainer6by4.getContentCount());
    assertThat(gridContainer6by4.getLocations()).isEmpty();

    // try adding subsample to location with coordinates for each container - allowed for grid/image
    // containers
    gridContainer6by4.addToNewLocationWithCoords(subSample, 2, 2);
    assertEquals(1, gridContainer6by4.getContentCount());
    assertEquals(1, gridContainer6by4.getContentCountSubSamples());
    assertEquals(0, gridContainer6by4.getContentCountContainers());
    assertThat(gridContainer6by4.getLocations()).hasSize(1);
  }

  @Test
  void addContentToImageContainer() throws Exception {

    Container imageContainer = Container.createImageContainer(true, true, true);
    imageContainer.setLocationsImageFileProperty(new FileProperty());
    imageContainer.setId(3L);

    imageContainer.createNewImageContainerLocation(2, 2);
    assertThat(imageContainer.getLocations()).hasSize(1);
    assertEquals(1, imageContainer.getLocationsCount());

    // try adding subsample to unspecified location for each container - only allowed for list
    // container
    SubSample subSample = new SubSample();
    IllegalArgumentException iae =
        Assertions.assertThrows(
            IllegalArgumentException.class, () -> imageContainer.addToNewLocation(subSample));
    assertEquals("errors.inventory.container.noCoordinatesRequired", iae.getMessage());
    assertEquals(0, imageContainer.getContentCount());
    assertThat(imageContainer.getLocations()).hasSize(1);

    // try adding subsample to location with coordinates for each container - allowed for grid/image
    // containers
    iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> imageContainer.addToNewLocationWithCoords(subSample, 2, 2));
    assertEquals("errors.inventory.container.imageContainerLocationRequired", iae.getMessage());
    assertEquals(0, imageContainer.getContentCount());
    assertThat(imageContainer.getLocations()).hasSize(1);
    // image container can add using location though
    imageContainer.setRecordInLocation(subSample, imageContainer.getLocations().get(0));
    assertEquals(1, imageContainer.getContentCount());
    assertThat(imageContainer.getLocations()).hasSize(1);
  }

  @Test
  void moveContentBetweenContainerTypes() throws Exception {

    Container listContainer1 = Container.createListContainer(true, true, true);
    listContainer1.setId(1L);

    // create a subsample and a container to move around
    SubSample subSample = new SubSample();
    assertNull(subSample.getParentId());
    Container movingContainer = Container.createListContainer(true, true, true);
    movingContainer.setId(5L);
    assertNull(movingContainer.getParentId());

    // to list container
    subSample.moveToNewParent(listContainer1);
    assertEquals(listContainer1.getId(), subSample.getParentId());
    movingContainer.moveToNewParent(listContainer1);
    assertEquals(listContainer1.getId(), movingContainer.getParentId());
    assertEquals(2, listContainer1.getContentCount());
    assertEquals(1, listContainer1.getContentCountSubSamples());
    assertEquals(1, listContainer1.getContentCountContainers());
    assertThat(listContainer1.getLocations()).hasSize(2);

    // to another list container
    Container listContainer2 = Container.createListContainer(true, true, true);
    listContainer2.setId(2L);

    subSample.moveToNewParent(listContainer2);
    assertEquals(listContainer2.getId(), subSample.getParentId());
    movingContainer.moveToNewParent(listContainer2);
    assertEquals(listContainer2.getId(), movingContainer.getParentId());
    assertEquals(0, listContainer1.getContentCount());
    assertThat(listContainer1.getLocations()).isEmpty();
    assertEquals(2, listContainer2.getContentCount());
    assertThat(listContainer2.getLocations()).hasSize(2);

    // to grid container
    Container gridContainer6by4 = Container.createGridContainer(6, 4, false, true, false);
    gridContainer6by4.configureAsGridLayoutContainer(6, 4);
    gridContainer6by4.setId(3L);

    subSample.moveToNewParentWithCoords(gridContainer6by4, 2, 2);
    assertEquals(gridContainer6by4.getId(), subSample.getParentId());
    IllegalArgumentException iae =
        Assertions.assertThrows(
            IllegalArgumentException.class,
            () -> movingContainer.moveToNewParentWithCoords(gridContainer6by4, 2, 3));
    assertEquals("errors.inventory.move.unsupportedRecordType", iae.getMessage());
    assertEquals(0, listContainer2.getContentCount());
    assertThat(listContainer2.getLocations()).isEmpty();
    assertEquals(1, gridContainer6by4.getContentCount());
    assertThat(gridContainer6by4.getLocations()).hasSize(2);

    // to image container
    Container imageContainer = Container.createImageContainer(true, true, true);
    imageContainer.setContainerType(ContainerType.IMAGE);
    imageContainer.setId(4L);
    imageContainer.setLocationsImageFileProperty(new FileProperty());
    ContainerLocation imageLocation1 = new ContainerLocation(imageContainer);
    imageLocation1.setId(11L);
    imageContainer.getLocations().add(imageLocation1);
    ContainerLocation imageLocation2 = new ContainerLocation(imageContainer);
    imageLocation2.setId(12L);
    imageContainer.getLocations().add(imageLocation2);
    ContainerLocation imageLocation3 = new ContainerLocation(imageContainer);
    imageLocation3.setId(13L);
    imageContainer.getLocations().add(imageLocation3);

    subSample.moveToNewParentAndLocation(imageContainer, imageLocation1);
    assertEquals(imageContainer.getId(), subSample.getParentId());
    assertEquals(imageLocation1.getId(), subSample.getParentLocation().getId());
    movingContainer.moveToNewParentAndLocation(imageContainer, imageLocation2);
    assertEquals(imageContainer.getId(), movingContainer.getParentId());
    assertEquals(imageLocation2.getId(), movingContainer.getParentLocation().getId());
    assertEquals(0, gridContainer6by4.getContentCount());
    assertEquals(2, imageContainer.getContentCount());
    assertThat(imageContainer.getLocations()).hasSize(3);

    // to another location inside image container
    subSample.moveToNewParentAndLocation(imageContainer, imageLocation3);
    assertEquals(imageContainer.getId(), subSample.getParentId());
    assertEquals(imageLocation3.getId(), subSample.getParentLocation().getId());
    movingContainer.moveToNewParentAndLocation(imageContainer, imageLocation1);
    assertEquals(imageContainer.getId(), movingContainer.getParentId());
    assertEquals(imageLocation1.getId(), movingContainer.getParentLocation().getId());
    assertEquals(2, imageContainer.getContentCount());
    assertThat(imageContainer.getLocations()).hasSize(3);

    // back to original list container
    subSample.moveToNewParent(listContainer1);
    assertEquals(listContainer1.getId(), subSample.getParentId());
    movingContainer.moveToNewParent(listContainer1);
    assertEquals(listContainer1.getId(), movingContainer.getParentId());
    assertEquals(2, listContainer1.getContentCount());
    assertEquals(0, imageContainer.getContentCount());
    assertThat(imageContainer.getLocations()).hasSize(3);

    // remove subcontainer and add it again
    movingContainer.removeFromCurrentParent();
    assertNull(movingContainer.getParentId());
    assertEquals(1, listContainer1.getContentCount());
    assertThat(listContainer1.getLocations()).hasSize(1);
    movingContainer.moveToNewParent(listContainer1);
    assertEquals(listContainer1.getId(), movingContainer.getParentId());
    assertEquals(2, listContainer1.getContentCount());
    assertThat(listContainer1.getLocations()).hasSize(2);
  }

  @Test
  void copyListContainer() throws Exception {

    Container listContainer = TestFactory.createListContainer(anyUser);
    listContainer.setCanStoreContainers(false);
    listContainer.setId(1L);
    Container parentContainer = Container.createListContainer(true, true, true);
    parentContainer.addToNewLocation(listContainer);

    SubSample subSample = new SubSample();
    listContainer.addToNewLocation(subSample);
    assertEquals(1, listContainer.getContentCount());
    assertThat(listContainer.getLocations()).hasSize(1);

    Container copy = listContainer.copy(anyUser);

    assertEquals(0, copy.getContentCount());
    assertThat(copy.getLocations()).isEmpty();
    assertTrue(copy.isCanStoreSamples());
    assertFalse(copy.isCanStoreContainers());
    // copy is unattached, has no parent.
    assertNull(copy.getParentLocation());
    assertNull(copy.getId());
    Set<String> toIgnore =
        TransformerUtils.toSet(
            "id",
            "activeExtraFields",
            "extraFields",
            "activeBarcodes",
            "barcodes",
            "attachedFiles",
            "files",
            "parentLocation",
            "editInfo",
            "locations",
            "contentCount",
            "contentCountSubSamples",
            "contentCountContainers");

    ModelTestUtils.assertCopiedFieldsAreEqual(
        copy,
        listContainer,
        toIgnore,
        TransformerUtils.toList(Container.class, InventoryRecord.class));
  }

  @Test
  void copyImageContainer() throws Exception {

    Container imgContainer = TestFactory.createImageContainer(anyUser);

    imgContainer.setId(1L);
    Container parentContainer = Container.createListContainer(true, true, true);
    parentContainer.addToNewLocation(imgContainer);

    SubSample subSample = new SubSample();
    imgContainer.getLocations().get(0).setId(5L);
    imgContainer.setRecordInLocation(subSample, imgContainer.getLocations().get(0));
    assertEquals(1, imgContainer.getContentCount());
    assertThat(imgContainer.getLocations()).hasSize(2);
    assertEquals(2, imgContainer.getLocationsCount());

    Container copy = imgContainer.copy(anyUser);
    assertThat(copy.getName()).contains("_COPY");
    // locations are copied, but are empty
    assertEquals(0, copy.getContentCount());
    assertThat(copy.getLocations()).hasSize(2);
    // container locations are new:
    assertThat(copy.getLocations().stream()).allMatch(cl -> cl.getId() == null);

    // copy is unattached, has no parent.
    assertNull(copy.getParentLocation());
    assertNull(copy.getId());
    Set<String> toIgnore =
        TransformerUtils.toSet(
            "id",
            "activeExtraFields",
            "extraFields",
            "activeBarcodes",
            "barcodes",
            "attachedFiles",
            "files",
            "parentLocation",
            "editInfo",
            "locations",
            "contentCount",
            "contentCountSubSamples",
            "contentCountContainers");

    ModelTestUtils.assertCopiedFieldsAreEqual(
        copy,
        imgContainer,
        toIgnore,
        TransformerUtils.toList(Container.class, InventoryRecord.class));
  }

  @Test
  void copyGridContainer() throws Exception {
    final int origGridCol = 5;
    final int origGridRow = 8;
    Container gridContainer = TestFactory.createGridContainer(anyUser, origGridCol, origGridRow);
    gridContainer.setId(1L);
    gridContainer.setCanStoreContainers(false);
    Container parentContainer = Container.createListContainer(true, true, true);
    parentContainer.addToNewLocation(gridContainer);

    SubSample subSample = new SubSample();
    gridContainer.addToNewLocationWithCoords(subSample, 3, 6);
    assertEquals(1, gridContainer.getContentCount());
    assertThat(gridContainer.getLocations()).hasSize(1);
    assertEquals(40, gridContainer.getLocationsCount());

    Container copy = gridContainer.copy(anyUser);

    // grid dimensions are copied, but are empty.
    assertEquals(0, copy.getContentCount());
    assertThat(copy.getLocations()).isEmpty();
    assertEquals(origGridCol, copy.getGridLayoutColumnsNumber());
    assertEquals(origGridRow, copy.getGridLayoutRowsNumber());
    assertTrue(copy.isCanStoreSamples());
    assertFalse(copy.isCanStoreContainers());
    // copy is unattached, has no parent.
    assertNull(copy.getParentLocation());
    assertEquals(40, copy.getLocationsCount());

    Set<String> toIgnore =
        TransformerUtils.toSet(
            "id",
            "activeExtraFields",
            "extraFields",
            "activeBarcodes",
            "barcodes",
            "attachedFiles",
            "files",
            "parentLocation",
            "editInfo",
            "locations",
            "contentCount",
            "contentCountSubSamples",
            "contentCountContainers");
    ModelTestUtils.assertCopiedFieldsAreEqual(
        copy,
        gridContainer,
        toIgnore,
        TransformerUtils.toList(Container.class, InventoryRecord.class));
  }

  @Test
  void workbenchOperations() throws Exception {

    Container workbench = TestFactory.createWorkbench(anyUser);
    assertEquals(GlobalIdPrefix.BE, workbench.getGlobalIdPrefix());

    Container containerToMove = TestFactory.createListContainer(anyUser);
    containerToMove.setCanStoreContainers(false);
    containerToMove.setId(1L);
    assertNull(containerToMove.getParentContainer());
    assertNull(containerToMove.getLastNonWorkbenchParent());
    assertNull(containerToMove.getLastMoveDate());

    Container topContainer = Container.createListContainer(true, true, true);
    topContainer.setId(2L);

    // move container to top container
    containerToMove.moveToNewParent(topContainer);
    assertEquals(topContainer.getId(), containerToMove.getParentContainer().getId());
    assertNull(containerToMove.getLastNonWorkbenchParent());
    assertNotNull(containerToMove.getLastMoveDate());

    // move to workbench
    containerToMove.moveToNewParent(workbench);
    assertEquals(workbench.getId(), containerToMove.getParentContainer().getId());
    assertEquals(topContainer.getId(), containerToMove.getLastNonWorkbenchParent().getId());
    assertNotNull(containerToMove.getLastMoveDate());

    // move back to be a top one
    containerToMove.removeFromCurrentParent();
    assertNull(containerToMove.getParentContainer());
    assertEquals(topContainer.getId(), containerToMove.getLastNonWorkbenchParent().getId());
    assertNotNull(containerToMove.getLastMoveDate());

    // try moving workbench
    IllegalArgumentException iae =
        assertThrows(IllegalArgumentException.class, () -> workbench.moveToNewParent(topContainer));
    assertEquals("errors.inventory.move.workbenchIntoContainer", iae.getMessage());

    // try copy workbench
    iae = assertThrows(IllegalArgumentException.class, () -> workbench.copy(anyUser));
    assertEquals("Workbench cannot be copied", iae.getMessage());

    // try setting last non-workbench parent to workbench
    iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> containerToMove.setLastNonWorkbenchParent(workbench));
    assertEquals("Can't set workbench as lastNonWorkbenchParent", iae.getMessage());

    // try attaching a file to workbench
    InventoryFile attachment = new InventoryFile(null, null);
    iae = assertThrows(IllegalArgumentException.class, () -> workbench.addAttachedFile(attachment));
    assertEquals("errors.inventory.attachment.workbenchUnsupported", iae.getMessage());
  }

  @Test
  void appendToListLocationsRejectsGridContainer() {
    Container grid = Container.createGridContainer(2, 2, true, true, true);

    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class, () -> grid.appendToListLocations(new SubSample(), 1));
    assertEquals("errors.inventory.container.noCoordinatesRequired", iae.getMessage());
    assertUnchangedAndEmpty(grid);
  }

  @Test
  void appendToListLocationsRejectsInstrumentTemplate() {
    Container workbench = new Container(ContainerType.WORKBENCH);
    InstrumentTemplate template = new InstrumentTemplate();

    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class, () -> workbench.appendToListLocations(template, 1));
    assertEquals(InstrumentTemplate.TEMPLATE_MOVE_NOT_ALLOWED, iae.getMessage());
    assertUnchangedAndEmpty(workbench);
    assertNull(template.getParentLocation());
  }

  @Test
  void appendToListLocationsRejectsWorkbenchContainer() {
    Container workbench = new Container(ContainerType.WORKBENCH);
    Container otherWorkbench = new Container(ContainerType.WORKBENCH);

    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> workbench.appendToListLocations(otherWorkbench, 1));
    assertEquals("errors.inventory.move.workbenchIntoContainer", iae.getMessage());
    assertUnchangedAndEmpty(workbench);
  }

  @Test
  void appendToListLocationsUpdatesCountersByType() {
    Container workbench = new Container(ContainerType.WORKBENCH);
    SubSample subSample = new SubSample();
    Container listContainer = Container.createListContainer(true, true, true);
    Instrument instrument = new Instrument();

    ContainerLocation first = workbench.appendToListLocations(subSample, 7);
    workbench.appendToListLocations(listContainer, 8);
    workbench.appendToListLocations(instrument, 9);

    assertEquals(7, first.getCoordX());
    assertEquals(1, first.getCoordY());
    assertEquals(first, subSample.getParentLocation());
    assertEquals(workbench, instrument.getParentContainer());
    assertEquals(3, workbench.getContentCount());
    assertEquals(1, workbench.getContentCountSubSamples());
    assertEquals(1, workbench.getContentCountContainers());
    assertEquals(1, workbench.getContentCountInstruments());
    assertThat(workbench.getLocations())
        .extracting(ContainerLocation::getCoordX)
        .containsExactly(7, 8, 9);
  }

  private void assertUnchangedAndEmpty(Container container) {
    assertThat(container.getLocations()).isEmpty();
    assertEquals(0, container.getContentCount());
    assertEquals(0, container.getContentCountSubSamples());
    assertEquals(0, container.getContentCountContainers());
    assertEquals(0, container.getContentCountInstruments());
  }
}
