package com.researchspace.booking.api.v2;

import com.researchspace.booking.service.BookingAccessGuards;
import com.researchspace.model.User;
import com.researchspace.service.FeatureFlagManager;
import jakarta.ws.rs.NotFoundException;

/** Shared concealed read-availability gate for Booking endpoints. */
public final class BookingControllerSupport {

  private BookingControllerSupport() {}

  public static void requireEnabled(FeatureFlagManager featureFlags, User subject) {
    BookingAccessGuards.requireEnabled(featureFlags, subject, NotFoundException::new);
  }
}
