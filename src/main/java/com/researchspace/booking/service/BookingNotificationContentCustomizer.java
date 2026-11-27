package com.researchspace.booking.service;

import com.researchspace.booking.config.BookingTimeConfig;
import com.researchspace.booking.service.BookingDisplayPreferencesManager.ResolvedBookingDisplayPreferences;
import com.researchspace.model.User;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.comms.data.BookingNotificationData;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NotificationContentCustomizer;
import com.researchspace.service.NotificationTypeMessages;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.text.StringEscapeUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.stereotype.Service;

/**
 * Renders booking notification emails with the instrument in the subject and the send time in the
 * recipient zone saved with the notification, and dashboard messages in the viewer's current
 * Booking display zone, in the app language but with the viewer's explicit Booking time format or,
 * for Automatic, the 12- or 24-hour clock of the browser region, as the booking pages do. Booking
 * notifications without saved booking data use the default email content and their stored dashboard
 * message.
 */
@Service
public class BookingNotificationContentCustomizer implements NotificationContentCustomizer {

  private static final String DEFAULT_SUBJECT_KEY = "email.notification.subject";
  private static final String HEADER_KEY =
      "email.notification.notification.generatedBookingNotificationWithType";

  private final BookingNotificationMessageFormatter messageFormatter;
  private final BookingDisplayPreferencesManager displayPreferences;
  private final Clock institutionClock;

  public BookingNotificationContentCustomizer(
      BookingNotificationMessageFormatter messageFormatter,
      BookingDisplayPreferencesManager displayPreferences,
      @Qualifier(BookingTimeConfig.INSTITUTION_CLOCK) Clock institutionClock) {
    this.messageFormatter = messageFormatter;
    this.displayPreferences = displayPreferences;
    this.institutionClock = institutionClock;
  }

  @Override
  public boolean supports(NotificationType type) {
    return BookingNotificationMessageFormatter.isBookingNotification(type);
  }

  @Override
  public MessageSourceResolvable emailSubject(Notification notification) {
    if (!(notification.getNotificationDataObject() instanceof BookingNotificationData data)) {
      return new DefaultMessageSourceResolvable(DEFAULT_SUBJECT_KEY);
    }
    return new DefaultMessageSourceResolvable(
        new String[] {subjectKey(notification.getNotificationType())},
        new Object[] {data.getInstrumentName()});
  }

  @Override
  public Map<String, Object> emailModel(
      Notification notification, String baseUrl, MessageSourceUtils messages, Locale locale) {
    if (!(notification.getNotificationDataObject() instanceof BookingNotificationData data)) {
      return Map.of();
    }
    String timestamp =
        BookingNotificationMessageFormatter.formatEmailTimestamp(
            Instant.now(), data, messages, locale);
    String header =
        messages.getMessage(
            HEADER_KEY,
            new Object[] {
              baseUrl + "/userform?userId=" + notification.getOriginator().getId(),
              StringEscapeUtils.escapeHtml4(notification.getOriginator().getFullName()),
              messages.getMessageForLocale(
                  NotificationTypeMessages.keyFor(notification.getNotificationType()), locale),
              StringEscapeUtils.escapeHtml4(timestamp)
            },
            locale);
    return Map.of("notificationHeader", header);
  }

  @Override
  public Map<Long, String> dashboardMessages(
      List<Notification> notifications,
      User viewer,
      Locale locale,
      ZoneId browserZone,
      String acceptLanguage) {
    ResolvedBookingDisplayPreferences preferences =
        displayPreferences.getForNotificationRecipient(viewer).orElse(null);
    ZoneId displayZone =
        BookingNotificationMessageFormatter.zoneFor(
            preferences, browserZone, institutionClock.getZone());
    return messageFormatter.formatNotifications(
        notifications,
        displayZone,
        locale,
        BookingNotificationMessageFormatter.regionalLocaleFrom(acceptLanguage),
        preferences == null ? null : preferences.timeFormat());
  }

  private static String subjectKey(NotificationType type) {
    return switch (type) {
      case NOTIFICATION_BOOKING_CREATED -> "notificationType.bookingCreatedSubject";
      case NOTIFICATION_BOOKING_CANCELLED -> "notificationType.bookingCancelledSubject";
      case NOTIFICATION_BOOKING_RESTORED -> "notificationType.bookingRestoredSubject";
      case NOTIFICATION_BOOKING_CHANGED -> "notificationType.bookingChangedSubject";
      default -> throw new IllegalArgumentException("Not a booking notification: " + type);
    };
  }
}
