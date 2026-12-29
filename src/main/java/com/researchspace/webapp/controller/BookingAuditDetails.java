package com.researchspace.webapp.controller;

import static java.util.Map.entry;
import static java.util.stream.Collectors.joining;

import com.researchspace.core.util.JacksonUtil;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditDomain;
import com.researchspace.model.audittrail.HistoricData;
import com.researchspace.model.booking.BookingConfigurationState;
import com.researchspace.model.booking.BookingState;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.service.MessageSourceUtils;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.commons.lang3.StringUtils;

/**
 * Readable "Label: value" details of a booking audit snapshot for the My RSpace audit table and its
 * CSV export. Labels and value formatting match the bookable item's audit history.
 */
final class BookingAuditDetails {

  private static final String LABEL_PREFIX = "booking:bookableItemDetails.audit.values.";

  private static final Pattern PERMANENT_DELETE =
      Pattern.compile("(?:^|;)\\s*permanent=true(?:;|$)");
  private static final String PERMANENT_DELETE_MARKER = "permanent=true";
  private static final String SUBJECT_PREFIX = "subject=";
  private static final Pattern BOOKING_ID = Pattern.compile("bookings:([1-9][0-9]*)");
  private static final Pattern CONFIGURATION_ID =
      Pattern.compile("booking-configurations:([1-9][0-9]*)");

  // Snapshot key to label key, in display order; other keys follow alphabetically, unlabelled.
  private static final List<Map.Entry<String, String>> LABELS =
      List.of(
          entry("start", "start"),
          entry("end", "end"),
          entry("kind", "kind"),
          entry("purpose", "purpose"),
          entry("state", "state"),
          entry("target", "target"),
          entry("targetName", "targetName"),
          entry("bookingConfigurationId", "configuration"),
          entry("enabled", "enabled"),
          entry("timezone", "timezone"),
          entry("openingHours", "openingHours"),
          entry("slotGranularityMinutes", "increment"),
          entry("maxBookingDurationMinutes", "maximumDuration"),
          entry("bufferBeforeMinutes", "bufferBefore"),
          entry("bufferAfterMinutes", "bufferAfter"),
          entry("allowDoubleBooking", "allowDoubleBooking"),
          entry("availabilityWindowStart", "availabilityWindowStart"),
          entry("availabilityWindowEnd", "availabilityWindowEnd"),
          entry("timezoneMode", "timezoneMode"),
          entry("customTimezone", "customTimezone"),
          entry("timeFormat", "timeFormat"),
          entry("configurationVersion", "configurationVersion"),
          entry("removedBookings", "removedBookings"),
          entry("removedSubscriptions", "removedSubscriptions"),
          entry("deletedAt", "deletedAt"));

  // Recorded enum values, worded with the phrases the booking UI already uses.
  private static final Map<Object, String> DISPLAY_VALUES =
      Map.of(
          "CONFIRMED", "booking:bookings.details.confirmed",
          "CANCELLED", "booking:bookings.details.cancelled",
          "ACTIVE", "booking:allBookableItems.states.active",
          "ARCHIVED", "booking:bookableItemDetails.archived",
          "BOOKING", "booking:bookings.form.typeBooking",
          "MAINTENANCE", "booking:calendar.feed.maintenance");

  private BookingAuditDetails() {}

  static boolean isBookingEvent(HistoricData event) {
    return AuditDomain.BOOKING.equals(event.getDomain());
  }

  /**
   * The action of a booking event: a permanent delete, an archived configuration or a cancelled
   * booking gets the label {@code label} returns for "PermanentlyDeleted", "Archived" or
   * "Cancelled"; any other action stays the raw action, as in other domains.
   */
  static String displayAction(
      HistoricData event, Map<String, Object> data, Function<String, String> label) {
    AuditAction action = event.getAction();
    if (isPermanentDelete(event)) {
      return label.apply("PermanentlyDeleted");
    }
    Object state = data.get("state");
    if (AuditAction.WRITE.equals(action)
        && state != null
        && BookingState.CANCELLED.name().equals(state.toString())) {
      return label.apply("Cancelled");
    }
    if (AuditAction.DELETE.equals(action)
        && state != null
        && BookingConfigurationState.ARCHIVED.name().equals(state.toString())) {
      return label.apply("Archived");
    }
    return action.toString();
  }

  private static boolean isPermanentDelete(HistoricData event) {
    return AuditAction.DELETE.equals(event.getAction())
        && event.getDescription() != null
        && PERMANENT_DELETE.matcher(event.getDescription()).find();
  }

  /**
   * The recorded description for display: a delegated change's {@code subject=<username>} reads "On
   * behalf of", and the permanent-delete marker, which the action already states, is dropped.
   */
  static String readableDescription(
      String description, MessageSourceUtils messages, Locale locale) {
    if (StringUtils.isEmpty(description)) {
      return description;
    }
    String subject = null;
    List<String> parts = new ArrayList<>();
    for (String raw : description.split(";")) {
      String part = raw.trim();
      if (part.startsWith(SUBJECT_PREFIX)) {
        subject = part.substring(SUBJECT_PREFIX.length());
      } else if (!part.isEmpty() && !PERMANENT_DELETE_MARKER.equals(part)) {
        parts.add(part);
      }
    }
    if (subject != null) {
      parts.add(
          messages.getMessage("export.audit.booking.onBehalfOf", new Object[] {subject}, locale));
    }
    return String.join("; ", parts);
  }

  /**
   * The page link of a booking or of a configuration whose target is an instrument, or null for any
   * other recorded resource.
   */
  static String resourceHref(Map<String, Object> data) {
    if (!(data.get("id") instanceof String id)) {
      return null;
    }
    Matcher booking = BOOKING_ID.matcher(id);
    if (booking.matches() && isLongId(booking.group(1))) {
      return "/booking/calendar/bookings/" + booking.group(1);
    }
    Matcher configuration = CONFIGURATION_ID.matcher(id);
    if (configuration.matches()
        && isLongId(configuration.group(1))
        && data.get("target") instanceof Map<?, ?> target
        && "INSTRUMENT".equals(target.get("type"))) {
      String targetId = positiveLongId(target.get("id"));
      return targetId == null
          ? null
          : "/booking/bookable-items/" + GlobalIdPrefix.IN.name() + targetId + "/details";
    }
    return null;
  }

  private static String positiveLongId(Object id) {
    if (id instanceof Integer || id instanceof Long) {
      long value = ((Number) id).longValue();
      return value > 0 && value <= MAX_SAFE_INTEGER ? Long.toString(value) : null;
    }
    return id instanceof String digits && digits.matches("[1-9][0-9]*") && isLongId(digits)
        ? digits
        : null;
  }

  // JavaScript's Number.MAX_SAFE_INTEGER: larger recorded numbers were never exact.
  private static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;

  private static boolean isLongId(String digits) {
    return digits.length() < 19
        || (digits.length() == 19 && digits.compareTo(Long.toString(Long.MAX_VALUE)) <= 0);
  }

  static Map<String, Object> payload(HistoricData event) {
    return event.getData() == null || event.getData().getData() == null
        ? Map.of()
        : event.getData().getData();
  }

  /** The recorded snapshot except its identifier, or an empty string when there is nothing else. */
  static String format(Map<String, Object> data, MessageSourceUtils messages, Locale locale) {
    return format(data, messages, locale, false);
  }

  /**
   * As {@link #format(Map, MessageSourceUtils, Locale)}; {@code forDisplay} also words known
   * states, event kinds and booleans. The CSV keeps the raw values as its stable format.
   */
  static String format(
      Map<String, Object> data, MessageSourceUtils messages, Locale locale, boolean forDisplay) {
    Stream<String> known =
        LABELS.stream()
            .filter(label -> data.containsKey(label.getKey()))
            .map(
                label ->
                    messages.getMessageForLocale(LABEL_PREFIX + label.getValue(), locale)
                        + ": "
                        + value(
                            label.getKey(),
                            data.get(label.getKey()),
                            locale,
                            messages,
                            forDisplay));
    Stream<String> other =
        data.keySet().stream()
            .filter(
                key ->
                    !"id".equals(key)
                        && !"defaultSharedWith".equals(key)
                        && LABELS.stream().noneMatch(label -> label.getKey().equals(key)))
            .sorted()
            .map(key -> key + ": " + value(key, data.get(key), locale, messages, forDisplay));
    return Stream.concat(known, other).collect(joining("; "));
  }

  /** Details followed by the recorded description, each omitted when blank. */
  static String combine(String details, String recorded) {
    return Stream.of(details, recorded).filter(StringUtils::isNotBlank).collect(joining("; "));
  }

  private static String value(
      String key, Object value, Locale locale, MessageSourceUtils messages, boolean forDisplay) {
    if (value == null) {
      return "—";
    }
    if (forDisplay && value instanceof Boolean flag) {
      return messages.getMessageForLocale(
          flag ? "common:actions.yes" : "common:actions.no", locale);
    }
    if (forDisplay
        && ("state".equals(key) || "kind".equals(key))
        && DISPLAY_VALUES.containsKey(value)) {
      return messages.getMessageForLocale(DISPLAY_VALUES.get(value), locale);
    }
    if (("start".equals(key) || "end".equals(key)) && value instanceof Number epochMillis) {
      return Instant.ofEpochMilli(epochMillis.longValue()).toString();
    }
    if ("target".equals(key)
        && value instanceof Map<?, ?> target
        && "INSTRUMENT".equals(target.get("type"))
        && target.get("id") instanceof Number id) {
      return "IN" + id;
    }
    if ("openingHours".equals(key)
        && value instanceof List<?> openingHours
        && openingHours.stream().allMatch(BookingAuditDetails::isOpeningHoursEntry)) {
      return openingHours.isEmpty()
          ? "—"
          : openingHours.stream()
              .map(Map.class::cast)
              .map(
                  entry ->
                      weekday(entry.get("dayOfWeek"), locale)
                          + " "
                          + entry.get("start")
                          + "–"
                          + displayEnd((String) entry.get("end")))
              .collect(joining(", "));
    }
    return value instanceof Map || value instanceof List
        ? JacksonUtil.toJson(value)
        : value.toString();
  }

  // Read-outs print a closing midnight as 00:00.
  private static String displayEnd(String end) {
    return "24:00".equals(end) ? "00:00" : end;
  }

  private static boolean isWeekday(Object day) {
    return day instanceof Integer number && number >= 1 && number <= 7;
  }

  private static boolean isOpeningHoursEntry(Object entry) {
    return entry instanceof Map<?, ?> map
        && isWeekday(map.get("dayOfWeek"))
        && map.get("start") instanceof String
        && map.get("end") instanceof String;
  }

  private static String weekday(Object day, Locale locale) {
    return DayOfWeek.of((Integer) day).getDisplayName(TextStyle.FULL, locale);
  }
}
