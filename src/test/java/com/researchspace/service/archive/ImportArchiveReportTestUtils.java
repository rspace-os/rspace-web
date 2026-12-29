package com.researchspace.service.archive;

/** Reads {@link ImportArchiveReport} validation results from tests outside this package. */
public class ImportArchiveReportTestUtils {

  public static ValidationTestResult validationResult(
      ImportArchiveReport report, ImportValidationRule rule) {
    return report.getResults().stream()
        .filter(result -> result.getRule() == rule)
        .map(ImportArchiveReport.ValidationResult::getPassed)
        .findFirst()
        .orElseThrow();
  }
}
