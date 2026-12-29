package com.researchspace.service.impl;

import static org.apache.commons.text.StringEscapeUtils.escapeHtml4;

import com.researchspace.model.Group;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.comms.CommunicationStatus;
import com.researchspace.model.comms.GroupMessageOrRequest;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.MessageType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.service.LocaleBoundMessages;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserLocaleService;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.spring.VelocityEngineUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Uses Velocity Templates to generate notification messages */
@Component
public class RequestNotificationMessageGenerator {
  Logger log = LoggerFactory.getLogger(getClass());
  @Autowired VelocityEngine velocity;
  @Autowired private MessageSourceUtils messages;
  @Autowired private UserLocaleService userLocaleService;

  /**
   * The notification text telling {@code recipient} that {@code user} changed a request's status,
   * in the recipient's language.
   *
   * @param user the person who acted on the request
   * @param recipient the person the notification is for
   */
  public String generateMsgOnRequestStatusUpdate(
      User user,
      User recipient,
      CommunicationStatus newStatus,
      CommunicationStatus originalStatus,
      MessageOrRequest mor) {
    Locale recipientLocale = userLocaleService.getLocaleFor(recipient);
    if (mor.getMessageType().equals(MessageType.REQUEST_EXTERNAL_SHARE)) {
      Map<String, Object> model = userModel(user, newStatus);
      String groupName = "";
      for (UserGroup ug : user.getUserGroups()) {
        if (ug.getGroup().getMemberCount() == 0) { // this is the newly created group
          groupName = ug.getGroup().getDisplayName();
        }
      }
      model.put(
          "groupType",
          messages.getMessageForLocale("email.group.type.collaborationGroup", recipientLocale));
      model.put("groupName", escapeHtml4(groupName));
      return processTemplate(model, "collabgroupInvitationAccepted.vm", recipientLocale);
    }
    if (isJoinGroupMessage(mor.getMessageType())) {
      Map<String, Object> model = userModel(user, newStatus);
      if (mor instanceof GroupMessageOrRequest) {
        Group newGroup = ((GroupMessageOrRequest) mor).getGroup();
        model.put(
            "groupType",
            messages.getMessageForLocale(
                newGroup.isProjectGroup()
                    ? "email.group.type.projectGroup"
                    : "email.group.type.labGroup",
                recipientLocale));
        model.put("groupName", escapeHtml4(newGroup.getDisplayName()));
      }
      return processTemplate(model, "groupInvitationAccepted.vm", recipientLocale);
    }
    if (mor.getMessageType().equals(MessageType.REQUEST_RECORD_WITNESS)) {
      Map<String, Object> model = userModel(user, newStatus);
      BaseRecord record = mor.getRecord();
      model.put("recordName", record == null ? null : escapeHtml4(record.getName()));
      return processTemplate(model, "recordWitnessed.vm", recipientLocale);
    }
    // default
    return messages.getMessage(
        "email.requestStatus.updated",
        new Object[] {escapeHtml4(user.getDisplayName()), originalStatus, newStatus},
        recipientLocale);
  }

  // The output is shown as HTML, so user-entered values go into the model escaped.
  private Map<String, Object> userModel(User user, CommunicationStatus newStatus) {
    Map<String, Object> model = new HashMap<>();
    model.put("userFullName", escapeHtml4(user.getFullName()));
    model.put("userEmail", escapeHtml4(user.getEmail()));
    model.put("status", newStatus);
    return model;
  }

  private String processTemplate(Map<String, Object> model, String templateName, Locale locale) {
    try {
      model.put("msg", new LocaleBoundMessages(messages, locale));
      return VelocityEngineUtils.mergeTemplateIntoString(velocity, templateName, "UTF-8", model);
    } catch (Exception ex) {
      log.warn(ex.getMessage(), ex);
      return messages.getMessageForLocale("email.requestStatus.generationFailed", locale);
    }
  }

  private boolean isJoinGroupMessage(MessageType messageType) {
    return messageType.equals(MessageType.REQUEST_JOIN_LAB_GROUP)
        || messageType.equals(MessageType.REQUEST_JOIN_PROJECT_GROUP);
  }
}
