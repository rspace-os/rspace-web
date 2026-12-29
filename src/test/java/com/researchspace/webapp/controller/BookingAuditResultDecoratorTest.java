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
 * events, as this layer's page words them: the server's details stand in front of the readable
 * recorded description, and a permanently deleted configuration has no link.
 */
class BookingAuditResultDecoratorTest {

  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
  private final BookingAuditResultDecorator decorator =
      new BookingAuditResultDecorator(messages, null);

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
    assertEquals("IN5", event.getDisplayName());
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
    assertNull(event.getResourceHref());
  }

  @Test
  void wordsOtherBookingActions() {
    assertEquals(
        "Created",
        decorated(AuditAction.CREATE, "", "{\"data\":{\"id\":\"bookings:3\"}}").getDisplayAction());
    assertEquals(
        "Deleted",
        decorated(AuditAction.DELETE, "", "{\"data\":{\"id\":\"bookings:3\"}}").getDisplayAction());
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
    decorator.decorate(new AuditTrailSearchResult(event, 0L), Locale.US, null);
    return event;
  }

  private String details(HistoricData event) {
    String details =
        BookingAuditDetails.format(
            BookingAuditDetails.payload(event), messages, Locale.US, true, null);
    assertFalse(details.isBlank());
    return details;
  }
}
