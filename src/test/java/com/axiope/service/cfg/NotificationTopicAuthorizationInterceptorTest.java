package com.axiope.service.cfg;

import static com.researchspace.session.SessionAttributeUtils.AUTHENTICATED_USER_ID;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class NotificationTopicAuthorizationInterceptorTest {

  private final NotificationTopicAuthorizationInterceptor interceptor =
      new NotificationTopicAuthorizationInterceptor();

  @ParameterizedTest
  @ValueSource(longs = {123L, -1L})
  void preSend_allowsAuthenticatedUsersOwnNotificationTopic(long userId) {
    Message<?> message = frame(StompCommand.SUBSCRIBE, "/topic/notifications/" + userId, userId);

    assertSame(message, interceptor.preSend(message, mock(MessageChannel.class)));
  }

  @Test
  void preSend_rejectsAnotherUsersNotificationTopic() {
    Message<?> message = frame(StompCommand.SUBSCRIBE, "/topic/notifications/456", 123L);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/topic/notifications",
        "/topic/notifications/",
        "/topic/notifications/not-a-user-id",
        "/topic/notifications/0",
        "/topic/notifications/-0",
        "/topic/notifications/0123",
        "/topic/notifications/-0123",
        "/topic/notifications/123/extra",
        "/topic/notifications/999999999999999999999"
      })
  void preSend_rejectsMalformedNotificationDestinations(String destination) {
    Message<?> message = frame(StompCommand.SUBSCRIBE, destination, 123L);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));
  }

  @Test
  void preSend_rejectsMissingDestination() {
    Message<?> message = frame(StompCommand.SUBSCRIBE, null, 123L);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/topic/messages/123",
        "/topic/**",
        "/topic/notifications/*",
        "/topic/notifications/**"
      })
  void preSend_rejectsUnsupportedAndPatternSubscriptions(String destination) {
    Message<?> message = frame(StompCommand.SUBSCRIBE, destination, 123L);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));
  }

  @ParameterizedTest
  @EnumSource(
      value = StompCommand.class,
      names = {"SEND", "MESSAGE"})
  void preSend_rejectsInboundMessageFrames(StompCommand command) {
    Message<?> message = frame(command, "/topic/notifications/456", 123L);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));
  }

  @Test
  void preSend_rejectsNotificationSubscriptionWithoutHandshakeUserId() {
    Message<?> message = frame(StompCommand.SUBSCRIBE, "/topic/notifications/123", null);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));
  }

  private static Message<byte[]> frame(
      StompCommand command, String destination, Long authenticatedUserId) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
    accessor.setDestination(destination);
    accessor.setSessionAttributes(
        authenticatedUserId == null
            ? Map.of()
            : Map.of(AUTHENTICATED_USER_ID, authenticatedUserId));
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }
}
