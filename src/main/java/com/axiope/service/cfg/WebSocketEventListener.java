package com.axiope.service.cfg;

import com.researchspace.service.IMessageAndNotificationTracker;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

@Component
public class WebSocketEventListener {

  private final IMessageAndNotificationTracker messageAndNotificationTracker;

  public WebSocketEventListener(IMessageAndNotificationTracker messageAndNotificationTracker) {
    this.messageAndNotificationTracker = messageAndNotificationTracker;
  }

  @EventListener
  public void handleSubscribeEvent(SessionSubscribeEvent event) {
    Object destination =
        event.getMessage().getHeaders().get(SimpMessageHeaderAccessor.DESTINATION_HEADER);
    if (destination instanceof String) {
      NotificationTopic.parseUserId((String) destination)
          .ifPresent(messageAndNotificationTracker::sendNotificationUpdate);
    }
  }
}
