package com.researchspace.service.archive.export;

import java.io.File;
import java.util.Locale;

public interface ExportObjectWriter {

  /**
   * Writes one exported record.
   *
   * @param locale the exporter's language, resolved once per export, for any rendered text
   */
  void writeExportObject(File outputFile, ExportedRecord exported, Locale locale);
}
