package com.researchspace.model.inventory;

import static java.util.stream.Collectors.toCollection;

import com.researchspace.model.FileProperty;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.AuditDomain;
import com.researchspace.model.audittrail.AuditTrailData;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.field.LocalizedIllegalArgumentException;
import com.researchspace.model.inventory.field.ExtraField;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Transient;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Validate;
import org.hibernate.annotations.BatchSize;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;
import org.hibernate.envers.RelationTargetAuditMode;
import org.hibernate.search.mapper.pojo.automaticindexing.ReindexOnUpdate;
import org.hibernate.search.mapper.pojo.mapping.definition.annotation.Indexed;
import org.hibernate.search.mapper.pojo.mapping.definition.annotation.IndexedEmbedded;
import org.hibernate.search.mapper.pojo.mapping.definition.annotation.IndexingDependency;

@Entity
@Audited
@Slf4j
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@AuditTrailData(auditDomain = AuditDomain.INV_CONTAINER)
@Indexed
public class Container extends MovableInventoryRecord implements Serializable {

  private static final long serialVersionUID = 1015505407767174705L;

  public enum ContainerType {
    LIST,
    GRID,
    IMAGE,
    WORKBENCH
  }

  private ContainerType containerType = ContainerType.LIST;

  private User owner;

  @IndexedEmbedded(name = "extraFields")
  private List<ExtraField> extraFields = new ArrayList<>();

  @IndexedEmbedded private List<Barcode> barcodes = new ArrayList<>();

  private List<DigitalObjectIdentifier> identifiers = new ArrayList<>();

  @IndexedEmbedded(name = "files")
  private List<InventoryFile> files = new ArrayList<>();

  private FileProperty locationsImageFileProperty;

  private List<ContainerLocation> locations = new ArrayList<>();
  private int locationsCount;

  @Setter(AccessLevel.PRIVATE)
  private int contentCount;

  @Setter(AccessLevel.PRIVATE)
  private int contentCountSubSamples;

  @Setter(AccessLevel.PRIVATE)
  private int contentCountContainers;

  @Setter(AccessLevel.PRIVATE)
  private int contentCountInstruments;

  /* Number of columns in grid layout. Will be 0 for non-grid container. */
  @Setter(AccessLevel.PRIVATE)
  @Min(0)
  @Max(24)
  private int gridLayoutColumnsNumber;

  /* Number of rows in grid layout. Will be 0 for non-grid container. */
  @Setter(AccessLevel.PRIVATE)
  @Min(0)
  @Max(24)
  private int gridLayoutRowsNumber;

  public enum GridLayoutAxisLabelEnum {
    ABC,
    CBA,
    N123,
    N321
  }

  private GridLayoutAxisLabelEnum gridLayoutColumnsLabelType = GridLayoutAxisLabelEnum.N123;
  private GridLayoutAxisLabelEnum gridLayoutRowsLabelType = GridLayoutAxisLabelEnum.ABC;

  private boolean canStoreSamples = true;
  private boolean canStoreContainers = true;
  private boolean canStoreInstruments = true;

  public Container(ContainerType type) {
    this.containerType = type;
  }

  public static Container createListContainer(
      boolean canStoreContainers, boolean canStoreSamples, boolean canStoreInstruments) {
    Container rc = new Container(ContainerType.LIST);
    rc.setAllowedStoredTypes(canStoreContainers, canStoreSamples, canStoreInstruments);
    return rc;
  }

  public static Container createGridContainer(
      int columns,
      int rows,
      boolean canStoreContainers,
      boolean canStoreSamples,
      boolean canStoreInstruments) {
    Validate.isTrue(rows > 0 && columns > 0);
    Container rc = new Container(ContainerType.GRID);
    rc.configureAsGridLayoutContainer(columns, rows);
    rc.setAllowedStoredTypes(canStoreContainers, canStoreSamples, canStoreInstruments);
    return rc;
  }

  public static Container createImageContainer(
      boolean canStoreContainers, boolean canStoreSamples, boolean canStoreInstruments) {
    Container rc = new Container(ContainerType.IMAGE);
    rc.setAllowedStoredTypes(canStoreContainers, canStoreSamples, canStoreInstruments);
    return rc;
  }

  private void setAllowedStoredTypes(
      boolean canStoreContainers, boolean canStoreSamples, boolean canStoreInstruments) {
    Validate.isTrue(canStoreContainers || canStoreSamples || canStoreInstruments);
    setCanStoreContainers(canStoreContainers);
    setCanStoreSamples(canStoreSamples);
    setCanStoreInstruments(canStoreInstruments);
  }

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  @NotNull
  public ContainerType getContainerType() {
    return containerType;
  }

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  @NotNull
  public GridLayoutAxisLabelEnum getGridLayoutColumnsLabelType() {
    return gridLayoutColumnsLabelType;
  }

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  @NotNull
  public GridLayoutAxisLabelEnum getGridLayoutRowsLabelType() {
    return gridLayoutRowsLabelType;
  }

  @ManyToOne
  @JoinColumn(nullable = false)
  @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
  @IndexedEmbedded
  @IndexingDependency(reindexOnUpdate = ReindexOnUpdate.SHALLOW)
  public User getOwner() {
    return owner;
  }

  /**
   * @return the list of extra fields of this Container, including deleted fields.
   */
  @OneToMany(mappedBy = "container", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy(value = "id")
  @Override
  protected List<ExtraField> getExtraFields() {
    return extraFields;
  }

  protected void setExtraFields(List<ExtraField> extraFields) {
    this.extraFields = extraFields;
    refreshActiveExtraFields();
  }

  @OneToMany(mappedBy = "container", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy(value = "id")
  @BatchSize(size = 20)
  @Override
  protected List<Barcode> getBarcodes() {
    return barcodes;
  }

  /**
   * Container contents and Inventory search load every candidate container before slicing the page,
   * so container barcodes stay lazy until the page's records are converted.
   */
  @Override
  protected boolean buildsActiveBarcodesOnLoad() {
    return false;
  }

  protected void setBarcodes(List<Barcode> barcodes) {
    this.barcodes = barcodes;
  }

  @OneToMany(mappedBy = "container", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy(value = "id")
  @BatchSize(size = 20)
  @Override
  protected List<DigitalObjectIdentifier> getIdentifiers() {
    return identifiers;
  }

  protected void setIdentifiers(List<DigitalObjectIdentifier> identifiers) {
    this.identifiers = identifiers;
    refreshActiveIdentifiers();
  }

  @OneToMany(mappedBy = "container", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy(value = "id")
  @BatchSize(size = 20)
  protected List<InventoryFile> getFiles() {
    return files;
  }

  protected void setFiles(List<InventoryFile> files) {
    this.files = files;
    refreshActiveAttachedFiles();
  }

  @ManyToOne(cascade = {CascadeType.PERSIST, CascadeType.MERGE})
  @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
  public FileProperty getLocationsImageFileProperty() {
    return locationsImageFileProperty;
  }

  @NotAudited
  @OneToMany(cascade = CascadeType.ALL, mappedBy = "container", orphanRemoval = true)
  @OrderBy(value = "coordY, coordX")
  public List<ContainerLocation> getLocations() {
    return locations;
  }

  public boolean removeLocation(ContainerLocation location) {
    boolean result = locations.remove(location);
    if (result) {
      resetLocationsCount();
    }
    return result;
  }

  @Transient
  public List<Container> getStoredContainers() {
    return locations.stream()
        .map(ContainerLocation::getStoredContainer)
        .filter(Objects::nonNull)
        .collect(toCollection(() -> new ArrayList<>()));
  }

  @Transient
  public List<SubSample> getStoredSubSamples() {
    return locations.stream()
        .map(ContainerLocation::getStoredSubSample)
        .filter(Objects::nonNull)
        .collect(toCollection(() -> new ArrayList<>()));
  }

  @Transient
  public List<Instrument> getStoredInstruments() {
    return locations.stream()
        .map(ContainerLocation::getStoredInstrument)
        .filter(Objects::nonNull)
        .collect(toCollection(() -> new ArrayList<>()));
  }

  @Transient
  @Override
  public GlobalIdPrefix getGlobalIdPrefix() {
    return isWorkbench() ? GlobalIdPrefix.BE : GlobalIdPrefix.IC;
  }

  @Transient
  @Override
  public InventoryRecord.InventoryRecordType getType() {
    return InventoryRecordType.CONTAINER;
  }

  public ContainerLocation addToNewLocation(MovableInventoryRecord record) {
    if (!isListLayoutContainer() && !isWorkbench()) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.container.noCoordinatesRequired", getContainerType());
    }
    ContainerLocation newLocation = createOrRetrieveLocationWithCoords(nextFreeCoordX(), 1);
    setRecordInLocation(record, newLocation);
    return newLocation;
  }

  /**
   * Adds the record at {@code (coordX, 1)} of a list container or workbench without loading {@code
   * locations}: the new location is queued on the uninitialised collection, and the content counts
   * change by one instead of being recounted.
   *
   * <p>Exact only while no other transaction can add to or remove from this container before ours
   * commits: the caller must hold the container's lock (for the workbench, {@code
   * WorkbenchAppendContext}) and supply the next free coordinate. Everything is validated before
   * anything changes, so a rejected record leaves the container untouched. The caller sets the move
   * date.
   *
   * @throws IllegalArgumentException if this container has fixed locations, or the record cannot be
   *     stored here
   */
  public ContainerLocation appendToListLocations(MovableInventoryRecord record, int coordX) {
    Validate.notNull(record);
    if (!isListLayoutContainer() && !isWorkbench()) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.container.noCoordinatesRequired", getContainerType());
    }
    // assertCanStoreRecord accepts anything for a workbench, so check the type here
    if (record instanceof InstrumentTemplate) {
      throw new IllegalArgumentException(InstrumentTemplate.TEMPLATE_MOVE_NOT_ALLOWED);
    }
    if (record instanceof Container && ((Container) record).isWorkbench()) {
      throw new LocalizedIllegalArgumentException("errors.inventory.move.workbenchIntoContainer");
    }
    if (!(record instanceof SubSample)
        && !(record instanceof Instrument)
        && !(record instanceof Container)) {
      throw new IllegalArgumentException(
          "can't put record: " + record.getGlobalIdentifier() + " into container location");
    }
    assertCanStoreRecord(record);

    ContainerLocation newLocation = new ContainerLocation(this);
    newLocation.setCoordX(coordX);
    newLocation.setCoordY(1);
    locations.add(newLocation);
    newLocation.addStoredRecord(record);
    record.setParentLocation(newLocation);

    if (record.isSubSample()) {
      contentCountSubSamples++;
    } else if (record.isContainer()) {
      contentCountContainers++;
    } else {
      contentCountInstruments++;
    }
    contentCount++;
    return newLocation;
  }

  /**
   * One past the highest coordinate in use, NOT one past how many locations there are. The two
   * agree only while the coordinates are the contiguous 1..n that {@code
   * resetListLayoutLocationCoords} restores; where the persisted rows have a gap, counting resolves
   * to a location that holds a record, identically on every subsequent add, so the container can
   * never be added to again.
   *
   * <p>The result cannot collide with an occupied location, so this needs no conflict handling: no
   * stored coordinate can equal one past the maximum, and {@code coordX} is a primitive on a NOT
   * NULL column so there is no absent-coordinate case for the maximum to miss.
   */
  private int nextFreeCoordX() {
    int highestInUse = locations.stream().mapToInt(ContainerLocation::getCoordX).max().orElse(0);
    if (highestInUse != locations.size()) {
      log.warn(
          "Container {} has {} locations but highest coordX {}; adding at {}",
          getId(),
          locations.size(),
          highestInUse,
          highestInUse + 1);
    }
    return highestInUse + 1;
  }

  public ContainerLocation addToNewLocationWithCoords(
      MovableInventoryRecord record, Integer coordX, Integer coordY) {
    if (isListLayoutContainer() || isWorkbench()) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.container.explicitCoordinatesNotAllowed", getContainerType());
    }
    if (isImageLayoutContainer()) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.container.imageContainerLocationRequired");
    }
    ContainerLocation targetLocation = createOrRetrieveLocationWithCoords(coordX, coordY);
    setRecordInLocation(record, targetLocation);
    return targetLocation;
  }

  public ContainerLocation createNewImageContainerLocation(Integer coordX, Integer coordY) {
    if (!isImageLayoutContainer()) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.container.directLocationUnsupported", getContainerType());
    }
    return createOrRetrieveLocationWithCoords(coordX, coordY);
  }

  private ContainerLocation createOrRetrieveLocationWithCoords(Integer coordX, Integer coordY) {
    Validate.notNull(coordX);
    Validate.notNull(coordY);
    validateNewCoordinates(coordX, coordY);

    Optional<ContainerLocation> existingLocation =
        findSavedLocationByIdOrCoordinates(null, coordX, coordY);
    if (existingLocation.isPresent()) {
      return existingLocation.get();
    }

    ContainerLocation newLocation = new ContainerLocation(this);
    newLocation.setCoordX(coordX);
    newLocation.setCoordY(coordY);
    locations.add(newLocation);
    resetLocationsCount();

    return newLocation;
  }

  public Optional<ContainerLocation> findSavedLocationByIdOrCoordinates(
      Long id, Integer coordX, Integer coordY) {
    return locations.stream()
        .filter(
            l ->
                (id != null && id.equals(l.getId()))
                    || (coordX != null
                        && coordX.equals(l.getCoordX())
                        && coordY != null
                        && coordY.equals(l.getCoordY())))
        .findAny();
  }

  private void validateNewCoordinates(Integer coordX, Integer coordY) {
    if (isGridLayoutContainer()) {
      if (coordX > getGridLayoutColumnsNumber() || coordY > getGridLayoutRowsNumber()) {
        throw new LocalizedIllegalArgumentException(
            "errors.inventory.location.outsideGridDimensions",
            coordX,
            coordY,
            getGridLayoutColumnsNumber(),
            getGridLayoutRowsNumber());
      }
    }
  }

  private void resetLocationsCount() {
    switch (containerType) {
      case LIST:
      case WORKBENCH:
        locationsCount = 0;
        break;
      case GRID:
        locationsCount = gridLayoutColumnsNumber * gridLayoutRowsNumber;
        break;
      case IMAGE:
        locationsCount = locations.size();
        break;
    }
  }

  @Transient
  public void setRecordInLocation(MovableInventoryRecord record, ContainerLocation location) {
    Validate.notNull(record);
    Validate.notNull(location);

    assertCanStoreRecord(record);

    InventoryRecord currentlyStoredRecord = location.getStoredRecord();
    if (currentlyStoredRecord != null && !currentlyStoredRecord.equals(record)) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.location.occupied",
          location.getId(),
          currentlyStoredRecord.getGlobalIdentifier());
    }
    location.addStoredRecord(record);
    record.setParentLocation(location);
    record.setLastMoveDate(Instant.now());

    resetContentCount();
  }

  private void resetContentCount() {
    contentCountSubSamples = 0;
    contentCountContainers = 0;
    contentCountInstruments = 0;
    contentCount = 0;
    for (ContainerLocation loc : locations) {
      InventoryRecord storedRecord = loc.getStoredRecord();
      if (storedRecord != null) {
        if (storedRecord.isSubSample()) {
          contentCountSubSamples++;
        } else if (storedRecord.isContainer()) {
          contentCountContainers++;
        } else if (storedRecord.isInstrument()) {
          contentCountInstruments++;
        }
        contentCount++;
      }
    }
  }

  /**
   * @throws IllegalArgumentException if record is not allowed to be located in this container
   */
  public void assertCanStoreRecord(InventoryRecord record) {
    if (isWorkbench()) {
      return;
    }

    if (isDeleted()) {
      throw new LocalizedIllegalArgumentException("errors.inventory.move.containerDeleted");
    }
    if (record.isContainer()) {
      if (record.getId() != null && record.getId().equals(getId())) {
        throw new LocalizedIllegalArgumentException("errors.inventory.move.containerIntoItself");
      }
      if (hasRecordOnParentList((Container) record)) {
        throw new LocalizedIllegalArgumentException(
            "errors.inventory.move.containerIntoSubcontainer");
      }
      Container container = (Container) record;
      if (container.isWorkbench()) {
        throw new LocalizedIllegalArgumentException("errors.inventory.move.workbenchIntoContainer");
      }
    }

    if (!(record.isContainer() && canStoreContainers)
        && !(record.isSubSample() && canStoreSamples)
        && !(record.isInstrument() && canStoreInstruments)) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.move.unsupportedRecordType", getGlobalIdentifier(), record.getType());
    }
  }

  private boolean hasRecordOnParentList(Container record) {
    Container currParent = getParentContainer();
    while (currParent != null) {
      if (currParent.getId().equals(record.getId())) {
        return true;
      }
      currParent = currParent.getParentContainer();
    }
    return false;
  }

  public void removeStoredRecord(ContainerLocation location) {
    Validate.notNull(location);

    location.removeStoredRecord();
    resetLocationsAfterRecordRemoval(location);
    resetContentCount();
  }

  private void resetLocationsAfterRecordRemoval(ContainerLocation locationToRemove) {
    if (isImageLayoutContainer()) {
      return; /* for image container we keep defined locations permanently */
    }

    locations.removeIf(l -> l.getId() == locationToRemove.getId() && l.getStoredRecord() == null);
    resetListLayoutLocationCoords();
  }

  private void resetListLayoutLocationCoords() {
    if (isListLayoutContainer() || isWorkbench()) {
      for (int i = 0; i < locations.size(); i++) {
        locations.get(i).setCoordX(i + 1);
      }
    }
  }

  public void configureAsGridLayoutContainer(
      int gridLayoutColumnsNumber, int gridLayoutRowsNumber) {
    this.gridLayoutColumnsNumber = gridLayoutColumnsNumber;
    this.gridLayoutRowsNumber = gridLayoutRowsNumber;

    if (gridLayoutColumnsNumber > 0 && gridLayoutRowsNumber > 0) {
      setContainerType(ContainerType.GRID);
      resetLocationsCount();
    }
  }

  @Transient
  public boolean isListLayoutContainer() {
    return ContainerType.LIST.equals(containerType);
  }

  @Transient
  public boolean isGridLayoutContainer() {
    return ContainerType.GRID.equals(containerType);
  }

  @Transient
  public boolean isImageLayoutContainer() {
    return ContainerType.IMAGE.equals(containerType);
  }

  @Transient
  public boolean isWorkbench() {
    return ContainerType.WORKBENCH.equals(containerType);
  }

  @Override
  protected void assertCanStoreAttachments() {
    if (isWorkbench()) {
      throw new LocalizedIllegalArgumentException(
          "errors.inventory.attachment.workbenchUnsupported");
    }
  }

  @PrePersist
  @PreUpdate
  public void validateBeforeSave() {
    if (!canStoreContainers && !canStoreSamples && !canStoreInstruments) {
      throw new ConstraintViolationException(
          "Container cannot have all \"canStoreSamples\", \"canStoreContainers\" and "
              + "\"canStoreInstruments\" set to false",
          null);
    }
    if (!canStoreContainers && !getStoredContainers().isEmpty()) {
      throw new ConstraintViolationException(
          "Container has \"canStoreContainers\" set to false, but also has a stored container",
          null);
    }
    if (!canStoreSamples && !getStoredSubSamples().isEmpty()) {
      throw new ConstraintViolationException(
          "Container has \"canStoreSamples\" set to false, but also has a stored subsample", null);
    }
    if (!canStoreInstruments && !getStoredInstruments().isEmpty()) {
      throw new ConstraintViolationException(
          "Container has \"canStoreInstruments\" set to false, but also has a stored instrument",
          null);
    }
  }

  @Override
  public Container copy(User currentUser) {
    return copy(this::defaultNameCopy, currentUser);
  }

  public Container copy(Function<Container, String> nameMapper, User currentUser) {
    Validate.isTrue(!isWorkbench(), "Workbench cannot be copied");

    Container copy = shallowCopy();
    copy.setContainerType(containerType);
    copy.setImageFileProperty(getImageFileProperty());
    copy.setThumbnailFileProperty(getThumbnailFileProperty());
    copy.setLocationsImageFileProperty(getLocationsImageFileProperty());
    copy.setName(nameMapper.apply(this));
    copy.setCreatedBy(currentUser.getUsername());
    copy.setModifiedBy(currentUser.getUsername());
    copy.setOwner(currentUser);

    // keep container type/design but will be empty.
    copy.setCanStoreSamples(canStoreSamples);
    copy.setCanStoreContainers(canStoreContainers);
    copy.setCanStoreInstruments(canStoreInstruments);
    copy.setGridLayoutColumnsNumber(gridLayoutColumnsNumber);
    copy.setGridLayoutRowsNumber(gridLayoutRowsNumber);
    copy.setGridLayoutColumnsLabelType(gridLayoutColumnsLabelType);
    copy.setGridLayoutRowsLabelType(gridLayoutRowsLabelType);
    copy.setLocationsCount(locationsCount);
    if (isImageLayoutContainer()) {
      for (ContainerLocation loc : locations) {
        copy.createNewImageContainerLocation(loc.getCoordX(), loc.getCoordY());
      }
    }
    return copy;
  }

  Container shallowCopy() {
    Container copy = new Container(getContainerType());
    shallowCopyBasicFields(copy);
    return copy;
  }

  static final Set<String> RESERVED_FIELD_NAMES =
      Collections.unmodifiableSet(
          Stream.concat(
                  InventoryRecord.RESERVED_FIELD_NAMES.stream(),
                  Stream.of("can store", "type", "locations image", "grid dimensions"))
              .collect(Collectors.toSet()));

  @Override
  @Transient
  public Set<String> getReservedFieldNames() {
    return RESERVED_FIELD_NAMES;
  }
}
