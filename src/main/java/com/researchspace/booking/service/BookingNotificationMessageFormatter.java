package com.researchspace.booking.service;

import com.ibm.icu.text.DateFormat;
import com.researchspace.booking.service.BookingDisplayPreferencesManager.ResolvedBookingDisplayPreferences;
import com.researchspace.model.booking.BookingClockFormat;
import com.researchspace.model.booking.BookingTimeFormat;
import com.researchspace.model.booking.BookingTimeZones;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import com.researchspace.model.comms.data.BookingNotificationData;
import com.researchspace.service.MessageSourceUtils;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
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
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriUtils;

/**
 * Formats booking notification messages for the recipient's display timezone.
 *
 * <p>Messages are HTML: user-controlled values are escaped, and the booking and its bookable item
 * are links. In-app messages use root-relative links; messages that leave RSpace, such as email,
 * use absolute links built from {@code server.urls.prefix}, like the rest of the email template.
 */
@Service
public class BookingNotificationMessageFormatter {

  private static final Logger log =
      LoggerFactory.getLogger(BookingNotificationMessageFormatter.class);

  private static final String CHANGED_MESSAGE_KEY = "bookingNotifications.changed";
  private static final String CREATED_MESSAGE_KEY = "bookingNotifications.created";
  private static final String CANCELLED_MESSAGE_KEY = "bookingNotifications.cancelled";
  private static final String RESTORED_MESSAGE_KEY = "bookingNotifications.restored";
  private static final String CANCELLED_WITH_REASON_MESSAGE_KEY =
      "bookingNotifications.cancelledWithReason";
  private static final String BOOKING_PATH = "/booking/calendar/bookings/";
  private static final String BOOKABLE_ITEM_PATH = "/booking/bookable-items/";

  private static final String ZONED_TIME_KEY = "bookingNotifications.zonedTime";

  private final MessageSource messageSource;
  private final MessageSourceUtils messages;
  private final String absoluteLinkBase;

  public BookingNotificationMessageFormatter(
      MessageSource messageSource, @Value("${server.urls.prefix}") String serverUrlPrefix) {
    this.messageSource = messageSource;
    this.messages = new MessageSourceUtils(messageSource);
    this.absoluteLinkBase = stripTrailingSlashes(serverUrlPrefix);
    // Checked once at startup rather than per email: failing inside a booking transaction would
    // block the booking itself over a configuration problem.
    if (!isAbsoluteHttpUrl(absoluteLinkBase)) {
      log.warn(
          "server.urls.prefix '{}' is not an absolute http(s) URL; links in booking notification"
              + " emails will not work",
          absoluteLinkBase);
    }
  }

  /** Whether {@code value} is an absolute http or https URL with a host, as email links need. */
  static boolean isAbsoluteHttpUrl(String value) {
    try {
      URI uri = new URI(value);
      return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
          && uri.getHost() != null;
    } catch (URISyntaxException ex) {
      return false;
    }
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
      case CUSTOM ->
          BookingTimeZones.parseStored(preferences.customTimezone()).orElse(fallbackZone);
      case INSTITUTION ->
          BookingTimeZones.parseStored(preferences.institutionTimezone()).orElse(fallbackZone);
      case BROWSER ->
          browserZone != null
              ? browserZone
              : BookingTimeZones.parseStored(preferences.institutionTimezone())
                  .orElse(fallbackZone);
    };
  }

  /**
   * Resolves the browser's regional format from the primary locale of an {@code Accept-Language}
   * header, or null when the header is absent, malformed or names no specific language.
   *
   * <p>The request's own locale cannot be used: {@code LocaleFilter} replaces it with the app
   * language.
   */
  public static Locale regionalLocaleFrom(String acceptLanguage) {
    if (acceptLanguage == null || acceptLanguage.isBlank()) {
      return null;
    }
    try {
      return Locale.LanguageRange.parse(acceptLanguage).stream()
          .filter(range -> range.getWeight() > 0 && !range.getRange().contains("*"))
          .map(range -> Locale.forLanguageTag(range.getRange()))
          .filter(locale -> !locale.getLanguage().isEmpty())
          .findFirst()
          .orElse(null);
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  /**
   * Formats structured booking data as an HTML-safe message, with root-relative links, for display
   * inside RSpace in the given recipient zone. An explicit 12- or 24-hour {@code timeFormat}, the
   * recipient's Booking preference, sets the clock; a null or {@link BookingTimeFormat#AUTOMATIC}
   * {@code timeFormat} uses the clock of {@code regionalLocale}, the viewer's browser region, when
   * it is not null. Words stay in {@code locale}, as on the booking pages.
   */
  String format(
      NotificationType type,
      BookingNotificationData data,
      ZoneId zone,
      Locale locale,
      Locale regionalLocale,
      BookingTimeFormat timeFormat) {
    return render(
        type,
        data,
        zone,
        locale,
        BookingClockFormat.hourCycleKeyword(timeFormat, regionalLocale),
        "");
  }

  /**
   * Formats structured booking data as an HTML-safe message, with absolute links, for delivery
   * outside RSpace, such as email, in the given recipient zone and the recipient's explicit 12- or
   * 24-hour {@code timeFormat}. Email has no browser region, so a null or {@link
   * BookingTimeFormat#AUTOMATIC} {@code timeFormat} keeps the usual clock of {@code locale}.
   */
  public String formatForEmail(
      NotificationType type,
      BookingNotificationData data,
      ZoneId zone,
      Locale locale,
      BookingTimeFormat timeFormat) {
    return render(
        type,
        data,
        zone,
        locale,
        BookingClockFormat.hourCycleKeyword(timeFormat, null),
        absoluteLinkBase);
  }

  private String render(
      NotificationType type,
      BookingNotificationData data,
      ZoneId zone,
      Locale locale,
      String hourCycle,
      String linkBase) {
    if (!isBookingNotification(type)) {
      throw new IllegalArgumentException("Unsupported booking notification type: " + type);
    }
    return messageSource.getMessage(
        messageKey(type, data),
        new Object[] {
          StringEscapeUtils.escapeHtml4(data.getBookingId()),
          StringEscapeUtils.escapeHtml4(data.getInstrumentName()),
          StringEscapeUtils.escapeHtml4(data.getInstrumentGlobalIdentifier()),
          formatInstant(data.getStartTime(), zone, messages, locale, hourCycle),
          formatRangeEnd(data.getStartTime(), data.getEndTime(), zone, messages, locale, hourCycle),
          href(linkBase, BOOKING_PATH, data.getBookingId()),
          href(linkBase, BOOKABLE_ITEM_PATH, data.getInstrumentGlobalIdentifier()),
          StringEscapeUtils.escapeHtml4(data.getCancellationReason()),
          data.getPreviousStartTime() == null
              ? null
              : formatInstant(data.getPreviousStartTime(), zone, messages, locale, hourCycle),
          data.getPreviousEndTime() == null
              ? null
              : formatRangeEnd(
                  data.getPreviousStartTime(),
                  data.getPreviousEndTime(),
                  zone,
                  messages,
                  locale,
                  hourCycle)
        },
        locale);
  }

  private static String href(String linkBase, String path, String identifier) {
    return StringEscapeUtils.escapeHtml4(
        linkBase + path + UriUtils.encodePathSegment(identifier, StandardCharsets.UTF_8));
  }

  private static String stripTrailingSlashes(String value) {
    return StringUtils.stripEnd(StringUtils.trimToEmpty(value), "/");
  }

  /**
   * Formats booking notifications for the dashboard, using stored text when structured data is
   * absent or cannot be formatted.
   */
  public Map<Long, String> formatNotifications(
      List<Notification> notifications,
      ZoneId zone,
      Locale locale,
      Locale regionalLocale,
      BookingTimeFormat timeFormat) {
    Map<Long, String> messages = new HashMap<>();
    for (Notification notification : notifications) {
      NotificationType type = notification.getNotificationType();
      if (!isBookingNotification(type)) {
        continue;
      }
      try {
        if (notification.getNotificationDataObject() instanceof BookingNotificationData data) {
          messages.put(
              notification.getId(), format(type, data, zone, locale, regionalLocale, timeFormat));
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
    return NotificationType.NOTIFICATION_BOOKING_CREATED.equals(type)
        || NotificationType.NOTIFICATION_BOOKING_CANCELLED.equals(type)
        || NotificationType.NOTIFICATION_BOOKING_RESTORED.equals(type)
        || NotificationType.NOTIFICATION_BOOKING_CHANGED.equals(type);
  }

  private static String messageKey(NotificationType type, BookingNotificationData data) {
    if (NotificationType.NOTIFICATION_BOOKING_CHANGED.equals(type)) {
      return CHANGED_MESSAGE_KEY;
    }
    if (NotificationType.NOTIFICATION_BOOKING_RESTORED.equals(type)) {
      return RESTORED_MESSAGE_KEY;
    }
    if (NotificationType.NOTIFICATION_BOOKING_CREATED.equals(type)) {
      return CREATED_MESSAGE_KEY;
    }
    return data.getCancellationReason() == null
        ? CANCELLED_MESSAGE_KEY
        : CANCELLED_WITH_REASON_MESSAGE_KEY;
  }

  /**
   * Formats the email header using the recipient snapshot saved with its body, with {@code
   * messages} supplying the pattern that joins the time and its zone.
   */
  public static String formatEmailTimestamp(
      Instant instant, BookingNotificationData data, MessageSourceUtils messages, Locale locale) {
    ZoneId zone =
        BookingTimeZones.parseStored(data.getEmailDisplayTimezone()).orElse(ZoneOffset.UTC);
    return formatInstant(
        instant.toString(),
        zone,
        messages,
        locale,
        BookingClockFormat.hourCycleKeyword(data.getEmailTimeFormat(), null));
  }

  private static String formatRangeEnd(
      String start,
      String end,
      ZoneId zone,
      MessageSourceUtils messages,
      Locale locale,
      String hourCycle) {
    ZonedDateTime endTime = Instant.parse(end).atZone(zone);
    boolean sameDay =
        start != null
            && Instant.parse(start).atZone(zone).toLocalDate().equals(endTime.toLocalDate());
    return formatInstant(endTime, messages, locale, hourCycle, !sameDay);
  }

  /** Formats an instant with the {@code hc} keyword {@code hourCycle}, or the locale's if null. */
  private static String formatInstant(
      String value, ZoneId zone, MessageSourceUtils messages, Locale locale, String hourCycle) {
    return formatInstant(Instant.parse(value).atZone(zone), messages, locale, hourCycle, true);
  }

  /** The local time, the zone's short name in {@code locale} and its ID, joined by the catalog. */
  private static String formatInstant(
      ZonedDateTime value,
      MessageSourceUtils messages,
      Locale locale,
      String hourCycle,
      boolean includeDate) {
    ZoneId zone = value.getZone();
    String localDateTime =
        hourCycle == null
            ? (includeDate
                    ? DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                    : DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                .withLocale(locale)
                .withZone(zone)
                .format(value)
            : includeDate
                ? BookingClockFormat.formatDateTime(
                    value.toLocalDateTime(), locale, hourCycle, DateFormat.MEDIUM, DateFormat.SHORT)
                : BookingClockFormat.formatTime(value.toLocalTime(), locale, hourCycle);
    String zoneName = DateTimeFormatter.ofPattern("z", locale).withZone(zone).format(value);
    return messages.getMessage(
        ZONED_TIME_KEY, new Object[] {localDateTime, zoneName, zone.getId()}, locale);
  }
}
