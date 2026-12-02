package com.researchspace.booking.service;

import com.researchspace.model.User;
import com.researchspace.model.booking.BookingConfigurationDefaults;
import com.researchspace.model.booking.BookingDisplaySettings;
import com.researchspace.model.booking.BookingSchedulingSettings;

/** Reads and atomically patches global Booking scheduling and display defaults. */
public interface BookingConfigurationDefaultsManager {

  /** Returns the required singleton row for any authenticated actor. */
  BookingConfigurationDefaults getDefaults(User actor);

  /**
   * Returns the global singleton row without checking a caller. For internal resolution that has no
   * acting user, such as display preferences for notification recipients; callers own any access
   * check.
   */
  BookingConfigurationDefaults getGlobalDefaults();

  /** Returns the singleton row for a system administrator. */
  BookingConfigurationDefaults getAdminDefaults(User actor);

  /** Applies one versioned patch as a sysadmin and publishes an audit event. */
  BookingConfigurationDefaults updateDefaults(
      BookingSchedulingSettings.Patch schedulingPatch,
      BookingDisplaySettings.Patch displayPatch,
      long expectedVersion,
      User subject,
      User actor);
}
