package com.researchspace.model.audit;

import java.util.Date;
import org.hibernate.envers.RevisionType;

/**
 * The version and last edit of an audited Inventory record at one audit revision, read without
 * loading the historical entity.
 *
 * @param revision the Envers revision number
 * @param revisionType the kind of change the revision recorded
 * @param version the record's user-facing version at that revision
 * @param modificationDate the record's modification date at that revision
 * @param modifiedBy the username of the record's last editor at that revision
 */
public record InventoryRevisionSummary(
    Number revision,
    RevisionType revisionType,
    Long version,
    Date modificationDate,
    String modifiedBy) {}
