package com.axiope.service.cfg;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.service.IMessageAndNotificationTracker;
import java.security.Principal;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

@ExtendWith(MockitoExtension.class)
class WebSocketEventListenerTest {

  @Mock private IMessageAndNotificationTracker tracker;

  @InjectMocks private WebSocketEventListener listener;

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "/topic/messages/123",
        "/topic/notifications",
        "/topic/notifications/",
        "/topic/notifications/not-a-user-id",
        "/topic/notifications/123/extra"
      })
  void handleSubscribeEvent_ignoresMalformedOrUnrelatedDestinations(String destination) {
    listener.handleSubscribeEvent(eventWithDestination(destination));

    verifyNoInteractions(tracker);
  }

  @ParameterizedTest
  @ValueSource(strings = {"123", "456789", "-1"})
  void handleSubscribeEvent_sendsNotificationUpdateForValidDestination(String userId) {
    listener.handleSubscribeEvent(eventWithDestination("/topic/notifications/" + userId));

    verify(tracker).sendNotificationUpdate(Long.valueOf(userId));
  }

  private SessionSubscribeEvent eventWithDestination(String destination) {
    Map<String, Object> headers = new HashMap<>();
    if (destination != null) {
      headers.put(SimpMessageHeaderAccessor.DESTINATION_HEADER, destination);
    }
    MessageHeaders messageHeaders = new MessageHeaders(headers);
    Message<byte[]> message = mock(Message.class);
    when(message.getHeaders()).thenReturn(messageHeaders);
    return new SessionSubscribeEvent(this, message, mock(Principal.class));
  }
}
