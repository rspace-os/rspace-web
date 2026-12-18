package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditData;
import com.researchspace.model.audittrail.AuditDomain;
import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.audit.search.AuditTrailSearchResult;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * The page strings below were captured from {@code audit.js} before the server worded booking
 * events: the same events, with the server's details standing in front of the recorded description.
 */
class BookingAuditResultDecoratorTest {

  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
  private final BookingAuditResultDecorator decorator = new BookingAuditResultDecorator(messages);

  @Test
  void wordsACancelledBookingAsThePageDid() {
    HistoricData event =
        decorated(
            AuditAction.WRITE,
            "subject=alice",
            "{\"data\":{\"id\":\"bookings:12\",\"state\":\"CANCELLED\"}}");

    assertEquals("Cancelled", event.getDisplayAction());
    assertEquals("Bookings", event.getDisplayDomain());
    assertEquals(details(event) + "; On behalf of alice", event.getDetails());
    assertEquals("/booking/calendar/bookings/12", event.getResourceHref());
  }

  @Test
  void wordsAnArchivedConfigurationAsThePageDid() {
    HistoricData event =
        decorated(
            AuditAction.DELETE,
            "",
            "{\"data\":{\"id\":\"booking-configurations:7\",\"state\":\"ARCHIVED\","
                + "\"target\":{\"type\":\"INSTRUMENT\",\"id\":5}}}");

    assertEquals("Archived", event.getDisplayAction());
    assertEquals("Bookings", event.getDisplayDomain());
    assertEquals(details(event), event.getDetails());
    assertEquals("/booking/bookable-items/IN5/details", event.getResourceHref());
  }

  @Test
  void wordsAPermanentDeleteAsThePageDid() {
    HistoricData event =
        decorated(
            AuditAction.DELETE,
            "permanent=true;subject=bob",
            "{\"data\":{\"id\":\"booking-configurations:8\","
                + "\"target\":{\"type\":\"INSTRUMENT\",\"id\":\"6\"}}}");

    assertEquals("Permanently deleted", event.getDisplayAction());
    assertEquals("Bookings", event.getDisplayDomain());
    assertEquals(details(event) + "; On behalf of bob", event.getDetails());
    assertEquals("/booking/bookable-items/IN6/details", event.getResourceHref());
  }

  @Test
  void leavesOtherDomainsAndUnlinkedBookingResourcesAlone() {
    AuditData data = new AuditData();
    data.getData().put("id", "SD3");
    AuditTrailSearchResult record =
        new AuditTrailSearchResult(
            new HistoricData(AuditDomain.RECORD, AuditAction.WRITE, "Any User", data, "any"), 0L);

    assertFalse(decorator.supports(record));
    assertNull(
        decorated(AuditAction.WRITE, "", "{\"data\":{\"id\":\"booking-settings:1\"}}")
            .getResourceHref());
  }

  private HistoricData decorated(AuditAction action, String description, String json) {
    HistoricData event =
        new HistoricData(AuditDomain.BOOKING, action, "Any User", AuditData.fromJson(json), "any");
    event.setDescription(description);
    decorator.decorate(new AuditTrailSearchResult(event, 0L), Locale.US);
    return event;
  }

  private String details(HistoricData event) {
    String details =
        BookingAuditDetails.format(BookingAuditDetails.payload(event), messages, Locale.US, true);
    assertFalse(details.isBlank());
    return details;
  }
}
