package com.researchspace.model.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class BookingClockFormatTest {

  private static final LocalTime HALF_TWO = LocalTime.of(14, 30);

  @Test
  void anExplicitPreferenceWinsOverTheRegion() {
    assertEquals("h12", BookingClockFormat.hourCycleKeyword(BookingTimeFormat.H12, Locale.GERMANY));
    assertEquals("h23", BookingClockFormat.hourCycleKeyword(BookingTimeFormat.H24, Locale.US));
    assertEquals(
        "h12", BookingClockFormat.hourCycleKeyword(BookingTimeFormat.AUTOMATIC, Locale.US));
    assertNull(BookingClockFormat.hourCycleKeyword(BookingTimeFormat.AUTOMATIC, null));
    assertNull(BookingClockFormat.hourCycleKeyword(null, null));
  }

  @Test
  void formatsTimesInTheNamedClockOrTheLocalesWhenNone() {
    assertEquals("14:30", BookingClockFormat.formatTime(HALF_TWO, Locale.US, "h23"));
    assertEquals(
        "2:30 PM",
        BookingClockFormat.formatTime(HALF_TWO, Locale.GERMANY, "h12").replace(' ', ' '));
    assertEquals(
        HALF_TWO.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.US)),
        BookingClockFormat.formatTime(HALF_TWO, Locale.US, null));
  }
}
