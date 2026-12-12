package com.researchspace.booking.service;

import java.util.regex.Pattern;

/** The identifiers booking resources record in the audit trail, such as {@code bookings:12}. */
public final class BookingAuditIdentifiers {

  /** Exact identifier syntax used by booking resources in the audit trail. */
  public static final String PATTERN =
      "(?:bookings|booking-configurations|booking-settings):[0-9]+";

  private static final Pattern IDENTIFIER = Pattern.compile(PATTERN);

  private BookingAuditIdentifiers() {}

  /** Returns whether {@code identifier} is an exact booking audit resource ID. */
  public static boolean isBookingIdentifier(String identifier) {
    return identifier != null && IDENTIFIER.matcher(identifier).matches();
  }
}
