package com.researchspace.booking.api.v2;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.booking.service.BookingDisplayPreferencesManager;
import com.researchspace.model.booking.BookingClockFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The 12- or 24-hour clock of the current request's subject, for times written into Booking problem
 * details. It runs while an error response is built, so it never throws.
 */
@Component
public class BookingViewerClock {

  private static final Logger log = LoggerFactory.getLogger(BookingViewerClock.class);

  private final BookingDisplayPreferencesManager preferences;

  public BookingViewerClock(BookingDisplayPreferencesManager preferences) {
    this.preferences = preferences;
  }

  /**
   * The {@code hc} keyword of the subject's time-format preference, or null for the request
   * locale's usual clock when the preference is automatic or cannot be read.
   */
  public String hourCycle() {
    try {
      ApiV2Caller caller =
          RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request
              ? ApiV2Caller.from(request.getRequest())
              : null;
      if (caller == null) {
        log.warn("No REST API v2 caller for a Booking problem; using the locale's clock");
        return null;
      }
      return BookingClockFormat.hourCycleKeyword(
          preferences.get(caller.subject(), caller.actor()).timeFormat(), null);
    } catch (RuntimeException ex) {
      log.warn(
          "Could not read the Booking time format for a problem; using the locale's clock", ex);
      return null;
    }
  }
}
