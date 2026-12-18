package com.axiope.search;

import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventoryRecord.InventoryRecordType;
import java.util.Objects;
import java.util.Set;

/**
 * Keeps or drops the inventory records of one type whose database IDs are in a set.
 *
 * @param type the record type the IDs belong to; IDs are only unique within a type
 * @param ids database IDs of that type
 * @param include {@code true} to keep only the matching records, {@code false} to drop them
 */
public record TypedIdRestriction(InventoryRecordType type, Set<Long> ids, boolean include) {

  public TypedIdRestriction {
    Objects.requireNonNull(type, "Record type");
    ids = Set.copyOf(ids);
  }

  /** Whether a record of {@link #type} with an ID in {@link #ids} is this record. */
  public boolean matches(InventoryRecord record) {
    return record.getType() == type && ids.contains(record.getId());
  }

  /** Whether a search keeps the record. */
  public boolean admits(InventoryRecord record) {
    return matches(record) == include;
  }
}
