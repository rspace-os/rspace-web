package com.researchspace.booking.service;

import com.researchspace.model.booking.BookingConfigurationDefaults;

/**
 * Unchecked read of the global Booking defaults for display-preference resolution, which has no
 * acting user (for example notification recipients). Callers own any access check; everything else
 * reads defaults through {@link BookingConfigurationDefaultsManager}.
 */
public interface BookingGlobalDefaultsReader {

  /** Returns the global singleton row without checking a caller. */
  BookingConfigurationDefaults getGlobalDefaults();
}
