package com.researchspace.service.archive;

import com.researchspace.model.field.ErrorList;
import com.researchspace.model.record.RecordInformation;
import java.io.Serializable;
import java.util.List;

/**
 * Immutable snapshot of an {@link ImportArchiveReport} for the HTTP session. It holds no entities,
 * only detached rows, so a stored report does not keep the imported documents in memory. Its JSON
 * has the same properties as the report's JSON. Create it with {@link
 * ImportArchiveReport#toSummary()} or {@link ImportArchiveReport#toSummaryWithoutRecords()}.
 */
public final class ImportArchiveReportSummary implements Serializable {

  private static final long serialVersionUID = 3954112840741296437L;

  /** One validation rule and its outcome, as shown in the report's validation table. */
  public record ValidationRow(
      ImportValidationRule rule, ValidationTestResult passed, String description)
      implements Serializable {
    private static final long serialVersionUID = -4380718003117905331L;
  }

  // field order matches the property order of ImportArchiveReport's JSON
  private final ErrorList errorList;
  private final ErrorList infoList;
  private final List<ValidationRow> results;
  private final String expandedZipFolderPath;
  private final boolean complete;
  private final boolean validationComplete;
  private final List<RecordInformation> recordInfo;
  private final boolean successful;
  private final boolean validationSuccessful;

  ImportArchiveReportSummary(
      ImportArchiveReport report, List<ValidationRow> results, List<RecordInformation> recordInfo) {
    this.errorList = copyOf(report.getErrorList());
    this.infoList = copyOf(report.getInfoList());
    this.results = List.copyOf(results);
    this.expandedZipFolderPath = report.getExpandedZipFolderPath();
    this.complete = report.isComplete();
    this.validationComplete = report.isValidationComplete();
    this.successful = report.isSuccessful();
    this.validationSuccessful = report.isValidationSuccessful();
    this.recordInfo = List.copyOf(recordInfo);
  }

  // unresolved message codes become plain messages: the report's JSON already lists their keys
  private static ErrorList copyOf(ErrorList source) {
    ErrorList copy = new ErrorList();
    source.getErrorMessages().forEach(copy::addErrorMsg);
    return copy;
  }

  public ErrorList getErrorList() {
    return errorList;
  }

  public ErrorList getInfoList() {
    return infoList;
  }

  public List<ValidationRow> getResults() {
    return results;
  }

  public String getExpandedZipFolderPath() {
    return expandedZipFolderPath;
  }

  public boolean isComplete() {
    return complete;
  }

  public boolean isValidationComplete() {
    return validationComplete;
  }

  public boolean isSuccessful() {
    return successful;
  }

  public boolean isValidationSuccessful() {
    return validationSuccessful;
  }

  public List<RecordInformation> getRecordInfo() {
    return recordInfo;
  }
}
