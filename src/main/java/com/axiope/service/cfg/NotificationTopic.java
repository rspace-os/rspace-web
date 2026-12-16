package com.axiope.service.cfg;

import java.util.Optional;
import java.util.regex.Pattern;

final class NotificationTopic {

  private static final String DESTINATION_PREFIX = "/topic/notifications";
  private static final Pattern USER_ID_PATTERN = Pattern.compile("-?[1-9][0-9]*");

  private NotificationTopic() {}

  static boolean isNotificationDestination(String destination) {
    return destination != null
        && (destination.equals(DESTINATION_PREFIX)
            || destination.startsWith(DESTINATION_PREFIX + "/"));
  }

  static Optional<Long> parseUserId(String destination) {
    if (!isNotificationDestination(destination) || destination.equals(DESTINATION_PREFIX)) {
      return Optional.empty();
    }

    String userId = destination.substring(DESTINATION_PREFIX.length() + 1);
    if (!USER_ID_PATTERN.matcher(userId).matches()) {
      return Optional.empty();
    }

    try {
      return Optional.of(Long.valueOf(userId));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }
}
