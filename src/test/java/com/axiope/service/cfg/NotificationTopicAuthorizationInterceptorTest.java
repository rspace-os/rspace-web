package com.axiope.service.cfg;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.service.UserManager;
import java.security.Principal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

@ExtendWith(MockitoExtension.class)
class NotificationTopicAuthorizationInterceptorTest {

  @Mock private UserManager userManager;

  @Mock private User authenticatedUser;

  @InjectMocks private NotificationTopicAuthorizationInterceptor interceptor;

  @ParameterizedTest
  @ValueSource(longs = {123L, -1L})
  void preSend_allowsAuthenticatedUsersOwnNotificationTopic(long userId) {
    when(userManager.getUserByUsernameNoSession("alice")).thenReturn(authenticatedUser);
    when(authenticatedUser.getId()).thenReturn(userId);
    Message<?> message =
        frame(StompCommand.SUBSCRIBE, "/topic/notifications/" + userId, principal("alice"));

    assertSame(message, interceptor.preSend(message, mock(MessageChannel.class)));

    verify(userManager).getUserByUsernameNoSession("alice");
  }

  @Test
  void preSend_rejectsAnotherUsersNotificationTopic() {
    when(userManager.getUserByUsernameNoSession("alice")).thenReturn(authenticatedUser);
    when(authenticatedUser.getId()).thenReturn(123L);
    Message<?> message =
        frame(StompCommand.SUBSCRIBE, "/topic/notifications/456", principal("alice"));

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
    Message<?> message = frame(StompCommand.SUBSCRIBE, destination, principal("alice"));

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));

    verifyNoInteractions(userManager);
  }

  @Test
  void preSend_rejectsMissingDestination() {
    Message<?> message = frame(StompCommand.SUBSCRIBE, null, principal("alice"));

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));

    verifyNoInteractions(userManager);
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
    Message<?> message = frame(StompCommand.SUBSCRIBE, destination, principal("alice"));

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));

    verifyNoInteractions(userManager);
  }

  @ParameterizedTest
  @EnumSource(
      value = StompCommand.class,
      names = {"SEND", "MESSAGE"})
  void preSend_rejectsInboundMessageFrames(StompCommand command) {
    Message<?> message = frame(command, "/topic/notifications/456", principal("alice"));

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));

    verifyNoInteractions(userManager);
  }

  @Test
  void preSend_rejectsNotificationSubscriptionWithoutAuthenticatedPrincipal() {
    Message<?> message = frame(StompCommand.SUBSCRIBE, "/topic/notifications/123", null);

    assertNull(interceptor.preSend(message, mock(MessageChannel.class)));

    verifyNoInteractions(userManager);
  }

  private static Message<byte[]> frame(
      StompCommand command, String destination, Principal principal) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
    accessor.setDestination(destination);
    accessor.setUser(principal);
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }

  private static Principal principal(String name) {
    return () -> name;
  }
}
