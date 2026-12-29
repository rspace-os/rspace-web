package com.researchspace.model.inventory;

import com.researchspace.model.inventory.InventoryRecord.InventoryRecordType;
import java.util.Comparator;
import java.util.Date;

/**
 * The columns of one item stored in a container that container content listings sort, filter and
 * page by, read without loading the item itself.
 *
 * @param type SUBSAMPLE, CONTAINER or INSTRUMENT
 * @param ownerUsername for a subsample, the owner of its sample
 */
public record ContainerContentRow(
    InventoryRecordType type,
    Long id,
    String name,
    String ownerUsername,
    Date creationDate,
    Date modificationDate,
    int coordY,
    int coordX,
    Long locationId) {

  /** The order of {@link Container#getLocations()}, with the location id breaking ties. */
  public static final Comparator<ContainerContentRow> LOCATION_ORDER =
      Comparator.comparingInt(ContainerContentRow::coordY)
          .thenComparingInt(ContainerContentRow::coordX)
          .thenComparing(ContainerContentRow::locationId);
}
