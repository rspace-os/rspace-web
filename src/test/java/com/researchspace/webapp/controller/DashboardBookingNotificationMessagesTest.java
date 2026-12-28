package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.booking.service.BookingDisplayPreferencesManager;
import com.researchspace.booking.service.BookingNotificationContentCustomizer;
import com.researchspace.booking.service.BookingNotificationMessageFormatter;
import com.researchspace.model.User;
import com.researchspace.model.booking.BookingTimezoneMode;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.comms.data.BookingNotificationData;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.UserManager;
import com.researchspace.session.SessionAttributeUtils;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

class DashboardBookingNotificationMessagesTest {

  private final DashboardController controller = new DashboardController();
  private final UserManager userManager = mock(UserManager.class);
  private final User recipient = mock(User.class);
  private final BookingDisplayPreferencesManager preferences =
      mock(BookingDisplayPreferencesManager.class);
  private final HttpSession session = mock(HttpSession.class);

  @BeforeEach
  void setUp() {
    controller.setUserManager(userManager);
    ReflectionTestUtils.setField(
        controller,
        "notificationContentCustomizers",
        List.of(
            new BookingNotificationContentCustomizer(
                new BookingNotificationMessageFormatter(new JsonMessageSource()),
                preferences,
                Clock.fixed(Instant.EPOCH, ZoneId.of("Europe/Berlin")))));
    when(userManager.getUserByUsername("recipient")).thenReturn(recipient);
  }

  @AfterEach
  void resetLocale() {
    LocaleContextHolder.resetLocaleContext();
  }

  @Test
  void rendersForCurrentRecipientAndLeavesStoredMessageUntouched() {
    LocaleContextHolder.setLocale(Locale.US);
    Notification structured =
        bookingNotification(
            1L, "Stored email text", data("2026-01-02T03:04:05Z", "2026-01-02T04:04:05Z"));
    when(preferences.getForNotificationRecipient(recipient))
        .thenReturn(
            Optional.of(
                new BookingDisplayPreferencesManager.ResolvedBookingDisplayPreferences(
                    "08:00",
                    "18:00",
                    BookingTimezoneMode.CUSTOM,
                    "America/Los_Angeles",
                    "Europe/Berlin",
                    true)));
    when(session.getAttribute(SessionAttributeUtils.TIMEZONE))
        .thenReturn(TimeZone.getTimeZone("Asia/Tokyo"));

    Notification other = new Notification();
    other.setId(3L);
    other.setNotificationType(NotificationType.PROCESS_COMPLETED);

    Map<Long, String> messages =
        controller.customNotificationMessages(List.of(structured, other), "recipient", session);

    assertEquals("Stored email text", structured.getNotificationMessage());
    assertTrue(
        messages
            .get(1L)
            .replace('\u202f', ' ')
            .contains("Jan 1, 2026, 7:04 PM (America/Los_Angeles, UTC-08:00)"));
    assertFalse(messages.containsKey(3L));
    verify(preferences).getForNotificationRecipient(recipient);
  }

  private static Notification bookingNotification(
      long id, String message, BookingNotificationData data) {
    Notification notification = new Notification();
    notification.setId(id);
    notification.setNotificationType(NotificationType.NOTIFICATION_BOOKING_CREATED);
    notification.setNotificationMessage(message);
    notification.setNotificationDataObject(data);
    return notification;
  }

  private static BookingNotificationData data(String start, String end) {
    BookingNotificationData data = new BookingNotificationData();
    data.setBookingId("42");
    data.setInstrumentName("Microscope");
    data.setInstrumentGlobalIdentifier("IN12");
    data.setStartTime(start);
    data.setEndTime(end);
    return data;
  }
}
