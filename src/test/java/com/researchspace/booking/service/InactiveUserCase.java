package com.researchspace.booking.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;

/** The three ways a subject or actor can fail the Booking active-user rule, with the outcome. */
enum InactiveUserCase {
  MISSING("errors.api.v2.authenticationRequired"),
  DISABLED("errors.api.v2.forbidden"),
  LOCKED("errors.api.v2.forbidden");

  final String message;

  InactiveUserCase(String message) {
    this.message = message;
  }

  User user() {
    if (this == MISSING) {
      return null;
    }
    User user = mock(User.class);
    if (this == LOCKED) {
      when(user.isEnabled()).thenReturn(true);
      when(user.isAccountLocked()).thenReturn(true);
    }
    return user;
  }

  static User active(long id) {
    User user = mock(User.class);
    when(user.getId()).thenReturn(id);
    when(user.isEnabled()).thenReturn(true);
    return user;
  }
}
