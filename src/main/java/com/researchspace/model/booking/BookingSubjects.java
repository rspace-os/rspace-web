package com.researchspace.model.booking;

import com.researchspace.model.User;

/** Account-state rules for users acting in or subject to Booking operations. */
public final class BookingSubjects {

  private BookingSubjects() {}

  /** True when the user exists, is enabled and is not locked. */
  public static boolean isActive(User user) {
    return user != null && user.isEnabled() && !user.isAccountLocked();
  }
}
