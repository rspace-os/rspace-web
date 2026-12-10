package com.axiope.service.cfg;

import com.researchspace.model.User;
import com.researchspace.service.UserManager;
import java.security.Principal;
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

  private final UserManager userManager;

  public NotificationTopicAuthorizationInterceptor(UserManager userManager) {
    this.userManager = userManager;
  }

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

    Principal principal = accessor.getUser();
    if (principal == null || !StringUtils.hasText(principal.getName())) {
      return null;
    }

    User authenticatedUser = userManager.getUserByUsernameNoSession(principal.getName());
    return authenticatedUser != null && topicUserId.get().equals(authenticatedUser.getId())
        ? message
        : null;
  }
}
