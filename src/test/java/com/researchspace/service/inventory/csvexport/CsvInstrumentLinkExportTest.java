package com.researchspace.service.inventory.csvexport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.inventory.field.InventoryLink;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import org.junit.jupiter.api.Test;

/** Instrument link fields use the same single-cell form as sample ones. */
public class CsvInstrumentLinkExportTest {

  private final CsvInstrumentExporter exporter = new CsvInstrumentExporter();

  @Test
  void blankServerUrlExportsTheRelationAloneRatherThanAnAddressToNowhere() {
    // a deployment with server.urls.prefix unset cannot name a resolvable target, so the cell
    // carries the relation only. Deliberately asymmetric: such a cell will not re-import.
    IPropertyHolder unset = mock(IPropertyHolder.class);
    when(unset.getServerUrl()).thenReturn("");
    exporter.properties = unset;

    assertEquals("Cites", exporter.csvValueForLink(link("Cites", GlobalIdPrefix.SA, 1L, null)));
  }

  private static InventoryLink link(String relation, GlobalIdPrefix prefix, long dbId, Long pin) {
    InventoryLink link = new InventoryLink();
    link.setRelationType(relation);
    link.setTargetPrefix(prefix);
    link.setTargetDbId(dbId);
    link.setTargetGlobalId(prefix.name() + dbId);
    link.setVersionPin(pin);
    return link;
  }

  @Test
  void aFilestoreItemLinkExportsAsRelationTypeAndFilestoreIdWithPath() {
    InventoryLink link = new InventoryLink();
    link.setRelationType("IsSourceOf");
    link.setFilestoreTarget(
        GalleryFilestoreTestUtils.createS3FileSystemAndFileStore(12L, "My S3", new User("o")),
        "/XRD/run 1.dat");

    assertEquals("IsSourceOf 12:/XRD/run 1.dat", exporter.csvValueForLink(link));
  }
}
