package com.researchspace.booking.service;

/** The requested booking lifecycle transition is not permitted. */
public final class BookingStateTransitionException extends RuntimeException {
  public BookingStateTransitionException() {
    super("errors.booking.timeSlotBooking.state.transition");
  }
}
