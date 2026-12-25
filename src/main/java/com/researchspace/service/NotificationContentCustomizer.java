package com.researchspace.service;

import com.researchspace.model.User;
import com.researchspace.model.comms.Notification;
import com.researchspace.model.comms.NotificationType;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.MessageSourceResolvable;

/**
 * Lets a feature render its own notification types. A notification whose type no customizer
 * supports keeps the default email content and its stored dashboard message.
 */
public interface NotificationContentCustomizer {

  /** Whether this customizer renders notifications of {@code type}. */
  boolean supports(NotificationType type);

  /** The message key and arguments of the email subject for a supported notification. */
  MessageSourceResolvable emailSubject(Notification notification);

  /**
   * Entries added to the email model of a supported notification. A {@code notificationHeader}
   * entry replaces the template's default header line, so it must be HTML-safe.
   *
   * @param baseUrl the absolute URL prefix used for links in the email
   */
  Map<String, Object> emailModel(
      Notification notification, String baseUrl, MessageSourceUtils messages, Locale locale);

  /**
   * HTML-safe dashboard messages for {@code viewer}, keyed by notification ID. The dashboard shows
   * the stored message for any notification missing from the result.
   *
   * @param notifications supported notifications only
   * @param browserZone the viewer's browser time zone from the session, or null
   * @param acceptLanguage the request's {@code Accept-Language} header, or null
   */
  Map<Long, String> dashboardMessages(
      List<Notification> notifications,
      User viewer,
      Locale locale,
      ZoneId browserZone,
      String acceptLanguage);
}
