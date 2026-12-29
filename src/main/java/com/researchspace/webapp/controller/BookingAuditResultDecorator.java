package com.researchspace.webapp.controller;

import com.google.common.base.Suppliers;
import com.researchspace.booking.service.BookingDisplayPreferencesManager;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.model.booking.BookingClockFormat;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.audit.search.AuditResultDecorator;
import com.researchspace.service.audit.search.AuditTrailSearchResult;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Words booking events in the My RSpace audit page and its CSV download. */
@Component
@Slf4j
class BookingAuditResultDecorator implements AuditResultDecorator {

  private final MessageSourceUtils messages;
  private final BookingDisplayPreferencesManager displayPreferences;

  @Autowired
  BookingAuditResultDecorator(
      MessageSourceUtils messages, BookingDisplayPreferencesManager displayPreferences) {
    this.messages = messages;
    this.displayPreferences = displayPreferences;
  }

  @Override
  public boolean supports(AuditTrailSearchResult result) {
    return BookingAuditDetails.isBookingEvent(result.getEvent());
  }

  /** Times use the viewer's Booking clock, read once and only when a booking event is listed. */
  @Override
  public void decorate(List<AuditTrailSearchResult> results, User viewer, Locale locale) {
    Supplier<String> hourCycle = Suppliers.memoize(() -> viewerHourCycle(viewer));
    for (AuditTrailSearchResult result : results) {
      if (supports(result)) {
        decorate(result, locale, hourCycle.get());
      }
    }
  }

  /** Words one booking event; times use {@code hourCycle}, or {@code locale}'s clock when null. */
  void decorate(AuditTrailSearchResult result, Locale locale, String hourCycle) {
    HistoricData event = result.getEvent();
    Map<String, Object> data = BookingAuditDetails.payload(event);
    event.setDisplayAction(
        BookingAuditDetails.displayAction(
            event,
            data,
            label -> messages.getMessageForLocale("export.audit.booking.action" + label, locale)));
    event.setDisplayDomain(
        messages.getMessageForLocale("export.audit.booking.activityArea", locale));
    event.setDetails(
        BookingAuditDetails.combine(
            BookingAuditDetails.format(data, messages, locale, true, hourCycle),
            BookingAuditDetails.readableDescription(event.getDescription(), messages, locale),
            messages,
            locale));
    event.setDisplayName(BookingAuditDetails.displayName(data));
    event.setResourceHref(BookingAuditDetails.resourceHref(event, data));
  }

  @Override
  public CsvColumns csvColumns(AuditTrailSearchResult result, Locale locale) {
    HistoricData event = result.getEvent();
    Map<String, Object> data = BookingAuditDetails.payload(event);
    return new CsvColumns(
        BookingAuditDetails.displayAction(
            event,
            data,
            label ->
                messages.getMessageForLocale("export.audit.csv.bookingAction" + label, locale)),
        messages.getMessageForLocale("export.audit.csv.bookingType", locale),
        BookingAuditDetails.displayName(data),
        BookingAuditDetails.combine(
            BookingAuditDetails.format(data, messages, locale),
            BookingAuditDetails.readableDescription(event.getDescription(), messages, locale),
            messages,
            locale));
  }

  /**
   * The viewer's Booking clock for audit times, or null for the request locale's clock when the
   * preference is automatic, Booking is not available to the viewer, or the preference cannot be
   * read.
   */
  private String viewerHourCycle(User viewer) {
    try {
      return displayPreferences
          .findWhereAvailable(viewer)
          .map(preferences -> BookingClockFormat.hourCycleKeyword(preferences.timeFormat(), null))
          .orElse(null);
    } catch (RuntimeException ex) {
      log.warn(
          "Could not read the Booking time format of audit viewer [{}]; using the locale's clock",
          viewer.getId(),
          ex);
      return null;
    }
  }
}
