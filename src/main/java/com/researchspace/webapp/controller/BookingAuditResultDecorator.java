package com.researchspace.webapp.controller;

import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.audit.search.AuditResultDecorator;
import com.researchspace.service.audit.search.AuditTrailSearchResult;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Words booking events in the My RSpace audit page and its CSV download. */
@Component
class BookingAuditResultDecorator implements AuditResultDecorator {

  private final MessageSourceUtils messages;

  @Autowired
  BookingAuditResultDecorator(MessageSourceUtils messages) {
    this.messages = messages;
  }

  @Override
  public boolean supports(AuditTrailSearchResult result) {
    return BookingAuditDetails.isBookingEvent(result.getEvent());
  }

  @Override
  public void decorate(AuditTrailSearchResult result, Locale locale) {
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
            BookingAuditDetails.format(data, messages, locale, true),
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
}
