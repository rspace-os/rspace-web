package com.researchspace.booking.service;

import com.researchspace.booking.service.BookingDisplayPreferencesManager.ResolvedBookingDisplayPreferences;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.comms.data.BookingNotificationData;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

/** Formats booking notification intervals for the recipient's display timezone. */
@Service
public class BookingNotificationMessageFormatter {

  private static final Logger log =
      LoggerFactory.getLogger(BookingNotificationMessageFormatter.class);

  private static final String CREATED_MESSAGE_KEY = "bookingNotifications.created";
  private static final String CHANGED_MESSAGE_KEY = "bookingNotifications.changed";
  private static final String CANCELLED_MESSAGE_KEY = "bookingNotifications.cancelled";

  private final MessageSource messageSource;

  public BookingNotificationMessageFormatter(MessageSource messageSource) {
    this.messageSource = messageSource;
  }

  /**
   * Resolves the viewer's configured zone, using the institution zone when browser data is absent.
   */
  public static ZoneId zoneFor(
      ResolvedBookingDisplayPreferences preferences, ZoneId browserZone, ZoneId fallbackZone) {
    if (preferences == null) {
      return browserZone == null ? fallbackZone : browserZone;
    }
    return switch (preferences.timezoneMode()) {
      case CUSTOM -> validZone(preferences.customTimezone()).orElse(fallbackZone);
      case INSTITUTION -> validZone(preferences.institutionTimezone()).orElse(fallbackZone);
      case BROWSER ->
          browserZone != null
              ? browserZone
              : validZone(preferences.institutionTimezone()).orElse(fallbackZone);
    };
  }

  /** Formats structured booking data as an HTML-safe message for the given recipient zone. */
  public String format(
      NotificationType type, BookingNotificationData data, ZoneId zone, Locale locale) {
    if (!isBookingNotification(type)) {
      throw new IllegalArgumentException("Unsupported booking notification type: " + type);
    }
    return messageSource.getMessage(
        messageKey(type),
        new Object[] {
          StringEscapeUtils.escapeHtml4(data.getBookingId()),
          StringEscapeUtils.escapeHtml4(data.getInstrumentName()),
          StringEscapeUtils.escapeHtml4(data.getInstrumentGlobalIdentifier()),
          formatInstant(data.getStartTime(), zone, locale),
          formatRangeEnd(data.getStartTime(), data.getEndTime(), zone, locale)
        },
        locale);
  }

  /**
   * Formats booking notifications for the dashboard, using stored text when structured data is
   * absent or cannot be formatted.
   */
  public Map<Long, String> formatNotifications(
      List<Notification> notifications, ZoneId zone, Locale locale) {
    Map<Long, String> messages = new HashMap<>();
    for (Notification notification : notifications) {
      NotificationType type = notification.getNotificationType();
      if (!isBookingNotification(type)) {
        continue;
      }
      try {
        if (notification.getNotificationDataObject() instanceof BookingNotificationData data) {
          messages.put(notification.getId(), format(type, data, zone, locale));
          continue;
        }
      } catch (RuntimeException ex) {
        log.warn(
            "Could not format booking notification [{}]; using its stored message",
            notification.getId(),
            ex);
      }
      messages.put(notification.getId(), notification.getNotificationMessage());
    }
    return messages;
  }

  public static boolean isBookingNotification(NotificationType type) {
    return NotificationType.NOTIFICATION_BOOKING_CHANGED.equals(type)
        || NotificationType.NOTIFICATION_BOOKING_CREATED.equals(type)
        || NotificationType.NOTIFICATION_BOOKING_CANCELLED.equals(type);
  }

  private static String messageKey(NotificationType type) {
    if (type == NotificationType.NOTIFICATION_BOOKING_CHANGED) return CHANGED_MESSAGE_KEY;
    return NotificationType.NOTIFICATION_BOOKING_CREATED.equals(type)
        ? CREATED_MESSAGE_KEY
        : CANCELLED_MESSAGE_KEY;
  }

  /** Formats the email header in the recipient zone saved with its body. */
  public static String formatEmailTimestamp(
      Instant instant, BookingNotificationData data, Locale locale) {
    return formatInstant(
        instant.toString(),
        validZone(data.getEmailDisplayTimezone()).orElse(ZoneOffset.UTC),
        locale);
  }

  private static String formatRangeEnd(String start, String end, ZoneId zone, Locale locale) {
    ZonedDateTime endTime = Instant.parse(end).atZone(zone);
    boolean sameDay = Instant.parse(start).atZone(zone).toLocalDate().equals(endTime.toLocalDate());
    return formatInstant(endTime, locale, !sameDay);
  }

  private static String formatInstant(String value, ZoneId zone, Locale locale) {
    return formatInstant(Instant.parse(value).atZone(zone), locale, true);
  }

  private static String formatInstant(ZonedDateTime value, Locale locale, boolean includeDate) {
    String localDateTime =
        (includeDate
                ? DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                : DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
            .withLocale(locale)
            .format(value);
    String offset = value.getOffset().getId();
    return localDateTime
        + " ("
        + value.getZone().getId()
        + ", UTC"
        + ("Z".equals(offset) ? "" : offset)
        + ")";
  }

  private static Optional<ZoneId> validZone(String value) {
    if (value == null || value.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(ZoneId.of(value));
    } catch (DateTimeException ex) {
      return Optional.empty();
    }
  }
}
