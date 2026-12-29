package com.researchspace.model.booking;

import com.ibm.icu.text.DateFormat;
import com.ibm.icu.text.DateTimePatternGenerator;
import com.ibm.icu.util.TimeZone;
import com.ibm.icu.util.ULocale;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Date;
import java.util.Locale;

/**
 * Writes Booking times with the viewer's 12- or 24-hour clock, named by the Unicode {@code hc}
 * keyword as the booking pages do. java.time ignores that keyword, so a named clock is formatted
 * with ICU, which also backs the browser's {@code Intl} API. A null clock keeps the locale's usual
 * one.
 */
public final class BookingClockFormat {

  private BookingClockFormat() {}

  /**
   * The {@code hc} keyword for writing times: the explicit clock of {@code timeFormat} when there
   * is one, otherwise the clock of {@code regionalLocale}, or null for the usual clock of the
   * message language when both are absent.
   */
  public static String hourCycleKeyword(BookingTimeFormat timeFormat, Locale regionalLocale) {
    String explicit = timeFormat == null ? null : timeFormat.hourCycleKeyword();
    if (explicit != null) {
      return explicit;
    }
    return regionalLocale == null ? null : regionalHourCycleKeyword(regionalLocale);
  }

  /** A short wall time such as {@code 3:00 PM} or {@code 15:00}. */
  public static String formatTime(LocalTime time, Locale locale, String hourCycle) {
    if (hourCycle == null) {
      return time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale));
    }
    return format(
        DateFormat.getTimeInstance(DateFormat.SHORT, withHourCycle(locale, hourCycle)),
        LocalDate.EPOCH.atTime(time));
  }

  /**
   * A wall-clock date and time in {@code locale}'s words and field order; {@code hourCycle} must
   * not be null. ICU formatters are not thread-safe, so each call builds its own.
   */
  public static String formatDateTime(
      LocalDateTime wallClock, Locale locale, String hourCycle, int dateStyle, int timeStyle) {
    return format(
        DateFormat.getDateTimeInstance(dateStyle, timeStyle, withHourCycle(locale, hourCycle)),
        wallClock);
  }

  // The wall clock is already in the display zone, so ICU formats it in GMT and never maps the
  // zone to its own tz data.
  private static String format(DateFormat formatter, LocalDateTime wallClock) {
    formatter.setTimeZone(TimeZone.GMT_ZONE);
    return formatter.format(Date.from(wallClock.toInstant(ZoneOffset.UTC)));
  }

  private static ULocale withHourCycle(Locale locale, String hourCycle) {
    return new ULocale.Builder()
        .setLocale(ULocale.forLocale(locale))
        .setUnicodeLocaleKeyword("hc", hourCycle)
        .build();
  }

  private static String regionalHourCycleKeyword(Locale regionalLocale) {
    return switch (DateTimePatternGenerator.getInstance(ULocale.forLocale(regionalLocale))
        .getDefaultHourCycle()) {
      case HOUR_CYCLE_11 -> "h11";
      case HOUR_CYCLE_12 -> "h12";
      case HOUR_CYCLE_23 -> "h23";
      case HOUR_CYCLE_24 -> "h24";
    };
  }
}
