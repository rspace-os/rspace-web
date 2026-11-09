package com.researchspace.booking.service;

/** Raised when a command is incompatible with the configuration's lifecycle state. */
public final class BookingConfigurationLifecycleException extends RuntimeException {

  public static final String MESSAGE_KEY = "errors.booking.configuration.lifecycleConflict";

  public BookingConfigurationLifecycleException() {
    super(MESSAGE_KEY);
  }
}
