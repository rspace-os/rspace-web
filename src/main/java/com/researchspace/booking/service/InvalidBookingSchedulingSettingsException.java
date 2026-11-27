package com.researchspace.booking.service;

public final class InvalidBookingSchedulingSettingsException extends RuntimeException {

  public enum Reason {
    GRANULARITY("errors.booking.configuration.granularity.invalid"),
    OPENING_HOURS("errors.booking.configuration.openingHours.invalid"),
    BUFFER("errors.booking.configuration.buffer.invalid"),
    MAXIMUM_DURATION("errors.booking.configuration.maximumDuration.invalid"),
    TIME_ZONE("errors.booking.configuration.timeZone.invalid");

    private final String errorCode;

    Reason(String errorCode) {
      this.errorCode = errorCode;
    }

    public String errorCode() {
      return errorCode;
    }
  }

  private final Reason reason;

  public InvalidBookingSchedulingSettingsException(Reason reason) {
    super(reason.errorCode());
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }
}
