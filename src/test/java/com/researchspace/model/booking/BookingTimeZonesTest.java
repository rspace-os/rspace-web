package com.researchspace.model.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class BookingTimeZonesTest {

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " ", "SystemV/EST5", "EST5EDT", "PST8PDT", "Not/AZone", "+01:00"})
  void rejectsZonesAWriteMayNotStore(String zone) {
    assertFalse(BookingTimeZones.isSupported(zone));
  }

  @Test
  void acceptsRegionZones() {
    assertTrue(BookingTimeZones.isSupported("Europe/Berlin"));
    assertTrue(BookingTimeZones.isSupported("UTC"));
  }

  @Test
  void parsesStoredLegacyZonesAndIgnoresUnparseableOnes() {
    assertEquals(
        Optional.of(ZoneId.of("SystemV/EST5")), BookingTimeZones.parseStored("SystemV/EST5"));
    assertEquals(Optional.empty(), BookingTimeZones.parseStored("Not/AZone"));
    assertEquals(Optional.empty(), BookingTimeZones.parseStored(" "));
    assertEquals(Optional.empty(), BookingTimeZones.parseStored(null));
  }
}
