package com.researchspace.booking.service;

public final class StaleBookingSettingsException extends RuntimeException {

  public StaleBookingSettingsException() {
    super("errors.booking.configuration.stale");
  }
}
