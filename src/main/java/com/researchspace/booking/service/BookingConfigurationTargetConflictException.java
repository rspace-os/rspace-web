package com.researchspace.booking.service;

/** A bookable target already has a different booking configuration. */
public final class BookingConfigurationTargetConflictException extends RuntimeException {

  public BookingConfigurationTargetConflictException() {
    super("errors.booking.configuration.target.conflict");
  }

  public BookingConfigurationTargetConflictException(Throwable cause) {
    super("errors.booking.configuration.target.conflict", cause);
  }
}
