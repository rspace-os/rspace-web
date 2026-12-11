package com.researchspace.service.inventory.csvexport;

/** Sections of an inventory CSV export, in export order, with their file name suffixes. */
public enum CsvExportSection {
  LIST_OF_MATERIALS("list_of_materials"),
  CONTAINERS("containers"),
  SAMPLES("samples"),
  SUBSAMPLES("subSamples"),
  SAMPLE_TEMPLATES("sample_templates"),
  INSTRUMENTS("instruments"),
  INSTRUMENT_TEMPLATES("instrument_templates");

  private final String fileNameSuffix;

  CsvExportSection(String fileNameSuffix) {
    this.fileNameSuffix = fileNameSuffix;
  }

  public String getFileName(String fileNamePrefix) {
    return fileNamePrefix + "_" + fileNameSuffix + ".csv";
  }
}
