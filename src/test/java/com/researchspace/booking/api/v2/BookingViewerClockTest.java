package com.researchspace.booking.api.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v2.auth.ApiV2Caller;
import com.researchspace.booking.service.BookingDisplayPreferencesManager;
import com.researchspace.booking.service.BookingDisplayPreferencesManager.ResolvedBookingDisplayPreferences;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookingTimeFormat;
import com.researchspace.model.booking.BookingTimezoneMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class BookingViewerClockTest {

  private final BookingDisplayPreferencesManager preferences =
      mock(BookingDisplayPreferencesManager.class);
  private final BookingViewerClock clock = new BookingViewerClock(preferences);
  private final User subject = mock(User.class);

  @AfterEach
  void clearRequest() {
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void usesTheSubjectsExplicitClock() {
    bindCaller();
    when(preferences.get(subject, subject))
        .thenReturn(
            new ResolvedBookingDisplayPreferences(
                "08:00",
                "18:00",
                BookingTimezoneMode.BROWSER,
                null,
                BookingTimeFormat.H24,
                "UTC",
                true));

    assertEquals("h23", clock.hourCycle());
  }

  @Test
  void fallsBackToTheLocalesClockWithoutACaller() {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));

    assertNull(clock.hourCycle());
    verifyNoInteractions(preferences);
  }

  @Test
  void fallsBackToTheLocalesClockWhenThePreferenceReadFails() {
    bindCaller();
    when(preferences.get(subject, subject)).thenThrow(new IllegalStateException("rolled back"));

    assertNull(clock.hourCycle());
  }

  private void bindCaller() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setAttribute(ApiV2Caller.REQUEST_ATTRIBUTE, ApiV2Caller.direct(subject));
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
  }
}
