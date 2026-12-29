package com.researchspace.model.booking;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Optional;
import java.util.Set;

/**
 * Time-zone rules for Booking. Writes that supply a zone must name a supported one; stored values
 * are read leniently so data written under an older rule keeps working.
 */
public final class BookingTimeZones {

  // Java exposes these legacy IDs even though the supported-browser matrix rejects them.
  private static final Set<String> LEGACY_BROWSER_INCOMPATIBLE_TIME_ZONES =
      Set.of("CST6CDT", "EST5EDT", "MST7MDT", "PST8PDT");

  private BookingTimeZones() {}

  /** True for a region ID that both Java and every supported browser accept. */
  public static boolean isSupported(String timeZone) {
    return timeZone != null
        && !timeZone.isBlank()
        && ZoneId.getAvailableZoneIds().contains(timeZone)
        && !timeZone.startsWith("SystemV/")
        && !LEGACY_BROWSER_INCOMPATIBLE_TIME_ZONES.contains(timeZone);
  }

  /** Parses a stored zone, or returns empty when it is missing or no longer parses. */
  public static Optional<ZoneId> parseStored(String timeZone) {
    if (timeZone == null || timeZone.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(ZoneId.of(timeZone));
    } catch (DateTimeException ex) {
      return Optional.empty();
    }
  }
}
