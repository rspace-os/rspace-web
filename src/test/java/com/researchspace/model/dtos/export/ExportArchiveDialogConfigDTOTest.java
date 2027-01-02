package com.researchspace.model.dtos.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.archive.model.ArchiveExportConfig;
import com.researchspace.model.dtos.ExportSelection;
import com.researchspace.model.dtos.ExportSelection.ExportType;
import com.researchspace.model.dtos.export.ExportArchiveDialogConfigDTO.ArchiveDialogConfig;
import org.junit.jupiter.api.Test;

public class ExportArchiveDialogConfigDTOTest {

  @Test
  public void elnExportIsAnXmlArchive() {
    ArchiveExportConfig cfg = dialogConfig("eln").toArchiveExportConfig();
    assertEquals(ArchiveExportConfig.XML, cfg.getArchiveType());
    assertTrue(cfg.isELNArchive());
  }

  @Test
  public void htmlAndXmlExportsKeepTheirType() {
    ArchiveExportConfig html = dialogConfig("html").toArchiveExportConfig();
    assertEquals(ArchiveExportConfig.HTML, html.getArchiveType());
    assertFalse(html.isELNArchive());
    assertEquals(
        ArchiveExportConfig.XML, dialogConfig("xml").toArchiveExportConfig().getArchiveType());
  }

  private ExportArchiveDialogConfigDTO dialogConfig(String archiveType) {
    ArchiveDialogConfig archiveDialogConfig = new ArchiveDialogConfig();
    archiveDialogConfig.setArchiveType(archiveType);
    archiveDialogConfig.setDescription("");
    archiveDialogConfig.setMaxLinkLevel(1);
    archiveDialogConfig.setAllVersions(false);
    ExportSelection selection = new ExportSelection();
    selection.setType(ExportType.SELECTION);
    ExportArchiveDialogConfigDTO dto = new ExportArchiveDialogConfigDTO();
    dto.setExportConfig(archiveDialogConfig);
    dto.setExportSelection(selection);
    return dto;
  }
}
