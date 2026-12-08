package com.researchspace.service.inventory;

import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInstrumentTemplate;
import com.researchspace.api.v1.model.ApiInventoryRecordRevisionList;
import com.researchspace.api.v1.model.ApiInventoryRecordVersionSummaryList;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InstrumentTemplate;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SampleTemplate;
import com.researchspace.model.inventory.SubSample;

/** For handling revision history requests around RS Inventory items */
public interface InventoryAuditApiManager {

  ApiInventoryRecordRevisionList getInventoryRecordRevisions(InventoryRecord currentInvRec);

  /**
   * Returns the version history of the Inventory record with the given unversioned global id: one
   * entry per audit revision with the record's version, modification date and last editor, read
   * without loading historical records. Entries follow {@link
   * #getInventoryRecordRevisions(InventoryRecord)}: same revisions, same order.
   *
   * @param globalId global id with one of the SA, IT, SS, IC, BE, IN or NT prefixes
   * @param user the user asking, who needs read or limited read access to the record
   * @throws jakarta.ws.rs.NotFoundException if no record of the kind the prefix names has that id
   *     (a sample addressed as a template, or a workbench as a container), or the user cannot read
   *     it
   */
  ApiInventoryRecordVersionSummaryList getInventoryRecordVersionSummaries(
      GlobalIdentifier globalId, User user);

  ApiSample getApiSampleRevision(Long sampleId, Long revisionId);

  ApiSubSample getApiSubSampleRevision(Long subSampleId, Long revisionId);

  ApiSampleTemplate getApiTemplateVersion(SampleTemplate latestTemplate, Long version);

  ApiInstrument getApiInstrumentRevision(Long instrumentId, Long revisionId);

  ApiInstrumentTemplate getApiInstrumentTemplateRevision(Long templateId, Long revisionId);

  ApiInstrumentTemplate getApiInstrumentTemplateVersion(
      InstrumentTemplate latestTemplate, Long version);

  /**
   * Returns the sample (or sample template) as it was at the given user-facing version. The current
   * version is served from the live entity; older versions resolve to the newest audit revision
   * carrying that version, flagged as historical. Returns null if the version does not exist.
   *
   * <p>Must be called with an entity attached to the current transaction (i.e. from within another
   * manager's transaction, as {@link #getApiTemplateVersion(SampleTemplate, Long)} is). The caller
   * is responsible for populating outgoing fields, such as permitted actions, on the result.
   */
  ApiSample getApiSampleVersion(SampleEntity currentSample, Long version);

  /** As {@link #getApiSampleVersion(SampleEntity, Long)}, for a subsample. */
  ApiSubSample getApiSubSampleVersion(SubSample currentSubSample, Long version);

  /**
   * As {@link #getApiSampleVersion(SampleEntity, Long)}, for a container. Historical container
   * snapshots exclude content: locations are not audited, so a snapshot could only show present-day
   * contents.
   */
  ApiContainer getApiContainerVersion(Container currentContainer, Long version);

  /** As {@link #getApiSampleVersion(SampleEntity, Long)}, for an instrument. */
  ApiInstrument getApiInstrumentVersion(Instrument currentInstrument, Long version);

  /**
   * Returns the container snapshot at the given audit revision, without content (locations are not
   * audited). Returns null if the revision does not exist.
   */
  ApiContainer getApiContainerRevision(Long containerId, Long revisionId);
}
