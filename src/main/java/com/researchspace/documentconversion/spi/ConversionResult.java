package com.researchspace.documentconversion.spi;

import java.io.File;

/**
 * POJO class containing the File of the converted document, and its content type. This should be
 * immutable as it encapsulates the result of the conversion operation.
 */
public class ConversionResult {

  private final File converted;
  private final String contentType;
  private final boolean successful;
  private final String errorMsg;
  private final boolean transientFailure;

  public boolean isSuccessful() {
    return successful;
  }

  /**
   * The converter queue was full, the caller was interrupted, or the caller's wait expired. An
   * expired wait cancels the job whether it was still queued or already running, so it says the
   * converter was congested, not that the document cannot be converted. Retry later; do not count
   * this as a failed conversion attempt.
   *
   * @return <code>true</code> for a failed result caused by converter congestion
   */
  public boolean isTransientFailure() {
    return transientFailure;
  }

  public String getErrorMsg() {
    return errorMsg;
  }

  public File getConverted() {
    return converted;
  }

  public String getContentType() {
    return contentType;
  }

  /**
   * If successful, <code>errMessage</code> can be <code>null</code>.<br>
   * If failed, then <code>converted</code>, <code>contentType</code> can be <code>null</code> but
   * <code>errMessage</code> should be non-null (and <code>succeeded</code> should be <code>false
   * </code>).
   *
   * @param converted The converted file
   * @param contentType mimetype
   * @param succeeded boolean
   * @param errMessage the error message
   */
  public ConversionResult(
      File converted, String contentType, boolean succeeded, String errMessage) {
    this(converted, contentType, succeeded, errMessage, false);
  }

  private ConversionResult(
      File converted,
      String contentType,
      boolean succeeded,
      String errMessage,
      boolean transientFailure) {
    this.converted = converted;
    this.contentType = contentType;
    this.successful = succeeded;
    this.errorMsg = errMessage;
    this.transientFailure = transientFailure;
  }

  /**
   * Failed result for a converter that was busy, or whose caller stopped waiting.
   *
   * @param errMessage the user-facing error message
   * @return a failed result marked as transient
   */
  public static ConversionResult busy(String errMessage) {
    return new ConversionResult(null, null, false, errMessage, true);
  }

  /**
   * ConvenienceFor a successful conversion
   *
   * @param converted the converted file
   * @param contentType mimeType of converted file
   */
  public ConversionResult(File converted, String contentType) {
    this(converted, contentType, true, null);
  }

  /**
   * Constructor for failed conversion
   *
   * @param errMessage the error message
   */
  public ConversionResult(String errMessage) {
    this(null, null, false, errMessage);
  }

  @Override
  public int hashCode() {
    final int prime = 31;
    int result = 1;
    result = prime * result + ((contentType == null) ? 0 : contentType.hashCode());
    result = prime * result + ((converted == null) ? 0 : converted.hashCode());
    result = prime * result + (transientFailure ? 1231 : 1237);
    return result;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) return true;
    if (obj == null) return false;
    if (getClass() != obj.getClass()) return false;
    ConversionResult other = (ConversionResult) obj;
    if (contentType == null) {
      if (other.contentType != null) return false;
    } else if (!contentType.equals(other.contentType)) return false;
    if (converted == null) {
      if (other.converted != null) return false;
    } else if (!converted.equals(other.converted)) return false;
    return transientFailure == other.transientFailure;
  }

  @Override
  public String toString() {
    return "ConversionResult [converted="
        + converted
        + ", contentType="
        + contentType
        + ", successful="
        + successful
        + ", errorMsg="
        + errorMsg
        + ", transientFailure="
        + transientFailure
        + "]";
  }
}
