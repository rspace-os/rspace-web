package com.researchspace.service.impl;

import com.researchspace.model.comms.Communication;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.MessageType;
import com.researchspace.model.comms.Notification;
import com.researchspace.service.EmailContent;
import com.researchspace.service.NotificationContentCustomizer;
import com.researchspace.service.NotificationTypeMessages;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.velocity.tools.generic.EscapeTool;
import org.springframework.context.MessageSourceResolvable;

/** Selects and renders the email content for a communication. */
class CommunicationEmailContentGenerator {

  private final EmailContentGenerator contentGenerator;
  private final String htmlDomainPrefix;
  private final List<NotificationContentCustomizer> customizers;

  CommunicationEmailContentGenerator(
      EmailContentGenerator contentGenerator,
      String htmlDomainPrefix,
      List<NotificationContentCustomizer> customizers) {
    this.contentGenerator = contentGenerator;
    this.htmlDomainPrefix = htmlDomainPrefix;
    this.customizers = List.copyOf(customizers);
  }

  EmailContent generate(Communication communication) {
    if (communication instanceof Notification notification) {
      Optional<NotificationContentCustomizer> customizer =
          customizers.stream()
              .filter(candidate -> candidate.supports(notification.getNotificationType()))
              .findFirst();
      if (customizer.isPresent()) {
        return customized(notification, customizer.get());
      }
    }
    if (communication.isNotification()) {
      return contentGenerator.render(
          "email.notification.subject", "notification.vm", velocityModelFor(communication));
    }
    if (communication instanceof MessageOrRequest messageOrRequest) {
      MessageType messageType = messageOrRequest.getMessageType();
      boolean simpleMessage = MessageType.SIMPLE_MESSAGE.equals(messageType);
      return contentGenerator.render(
          simpleMessage ? "email.message.subject" : "email.request.subject",
          simpleMessage ? "message.vm" : "request.vm",
          velocityModelFor(communication));
    }
    throw new IllegalArgumentException(
        "Unsupported communication type: " + communication.getClass().getName());
  }

  private EmailContent customized(
      Notification notification, NotificationContentCustomizer customizer) {
    Map<String, Object> model = velocityModelFor(notification);
    model.putAll(
        customizer.emailModel(
            notification,
            htmlDomainPrefix,
            contentGenerator.getMessages(),
            contentGenerator.getLocale()));
    MessageSourceResolvable subject = customizer.emailSubject(notification);
    return contentGenerator.render(
        subject.getCodes()[0], subject.getArguments(), "notification.vm", model);
  }

  private Map<String, Object> velocityModelFor(Communication communication) {
    Map<String, Object> model = new HashMap<>();
    model.put("cmm", communication);
    model.put("esc", new EscapeTool());
    model.put("baseURL", htmlDomainPrefix);
    model.put("dateOb", new Date());
    model.put("date", new LocaleAwareDateTool(contentGenerator.getLocale()));
    if (communication instanceof Notification notification) {
      model.put(
          "notificationTypeKey",
          NotificationTypeMessages.keyFor(notification.getNotificationType()));
    }
    return model;
  }
}
