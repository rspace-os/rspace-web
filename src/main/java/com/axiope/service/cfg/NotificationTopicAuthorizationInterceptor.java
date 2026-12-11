package com.axiope.service.cfg;

import static com.researchspace.session.SessionAttributeUtils.AUTHENTICATED_USER_ID;

import java.util.Map;
import java.util.Optional;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class NotificationTopicAuthorizationInterceptor implements ChannelInterceptor {

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
    if (accessor.getMessageType() == SimpMessageType.MESSAGE) {
      return null;
    }
    if (accessor.getCommand() != StompCommand.SUBSCRIBE) {
      return message;
    }

    String destination = accessor.getDestination();
    if (!StringUtils.hasText(destination)) {
      return null;
    }

    Optional<Long> topicUserId = NotificationTopic.parseUserId(destination);
    if (topicUserId.isEmpty()) {
      return null;
    }

    Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
    if (sessionAttributes == null) {
      return null;
    }

    Object authenticatedUserId = sessionAttributes.get(AUTHENTICATED_USER_ID);
    return topicUserId.get().equals(authenticatedUserId) ? message : null;
  }
}
