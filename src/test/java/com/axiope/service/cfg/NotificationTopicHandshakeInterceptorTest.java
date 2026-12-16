package com.axiope.service.cfg;

import static com.researchspace.session.SessionAttributeUtils.AUTHENTICATED_USER_ID;
import static com.researchspace.session.SessionAttributeUtils.USER_INFO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.model.dto.UserPublicInfo;
import com.researchspace.service.UserManager;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.socket.WebSocketHandler;

@ExtendWith(MockitoExtension.class)
class NotificationTopicHandshakeInterceptorTest {

  @Mock private UserManager userManager;

  @InjectMocks private NotificationTopicHandshakeInterceptor interceptor;

  @Test
  void beforeHandshake_capturesStableUserIdFromAuthenticatedSession() {
    ServerHttpRequest request = request("alice", userInfo(123L, "alice"), 123L);
    when(userManager.exists(123L)).thenReturn(true);
    Map<String, Object> attributes = new HashMap<>();

    assertTrue(handshake(request, attributes));
    assertEquals(123L, attributes.get(AUTHENTICATED_USER_ID));
  }

  @Test
  void deletedUsersSessionCannotBindSocketToReplacementUser() {
    ServerHttpRequest deletedUsersSession = request("alice", userInfo(456L, "alice"), 123L);
    ServerHttpRequest replacementUsersSession = request("alice", userInfo(456L, "alice"), 456L);
    when(userManager.exists(456L)).thenReturn(true);
    Map<String, Object> deletedUserAttributes = new HashMap<>();
    Map<String, Object> replacementUserAttributes = new HashMap<>();

    assertFalse(handshake(deletedUsersSession, deletedUserAttributes));
    assertTrue(handshake(replacementUsersSession, replacementUserAttributes));
    assertFalse(deletedUserAttributes.containsKey(AUTHENTICATED_USER_ID));
    assertEquals(456L, replacementUserAttributes.get(AUTHENTICATED_USER_ID));
  }

  @Test
  void beforeHandshake_rejectsDeletedAuthenticatedUser() {
    ServerHttpRequest request = request("alice", userInfo(123L, "alice"), 123L);
    when(userManager.exists(123L)).thenReturn(false);

    assertFalse(handshake(request, new HashMap<>()));
  }

  @Test
  void beforeHandshake_rejectsMissingPrincipal() {
    ServerHttpRequest request = request(null, userInfo(123L, "alice"), 123L);

    assertFalse(handshake(request, new HashMap<>()));
    verifyNoInteractions(userManager);
  }

  @Test
  void beforeHandshake_rejectsMissingAuthenticatedSessionIdentity() {
    ServerHttpRequest request = request("alice", userInfo(123L, "alice"), null);

    assertFalse(handshake(request, new HashMap<>()));
    verifyNoInteractions(userManager);
  }

  @Test
  void beforeHandshake_rejectsSessionIdentityThatDoesNotMatchPrincipal() {
    ServerHttpRequest request = request("alice", userInfo(123L, "bob"), 123L);

    assertFalse(handshake(request, new HashMap<>()));
    verifyNoInteractions(userManager);
  }

  private boolean handshake(ServerHttpRequest request, Map<String, Object> attributes) {
    return interceptor.beforeHandshake(
        request, mock(ServerHttpResponse.class), mock(WebSocketHandler.class), attributes);
  }

  private static ServerHttpRequest request(
      String principalName, UserPublicInfo userInfo, Long authenticatedUserId) {
    MockHttpServletRequest servletRequest = new MockHttpServletRequest();
    if (principalName != null) {
      servletRequest.setUserPrincipal(() -> principalName);
    }
    if (userInfo != null) {
      servletRequest.getSession().setAttribute(USER_INFO, userInfo);
    }
    if (authenticatedUserId != null) {
      servletRequest.getSession().setAttribute(AUTHENTICATED_USER_ID, authenticatedUserId);
    }
    return new ServletServerHttpRequest(servletRequest);
  }

  private static UserPublicInfo userInfo(long id, String username) {
    UserPublicInfo userInfo = new UserPublicInfo();
    userInfo.setId(id);
    userInfo.setUsername(username);
    return userInfo;
  }
}
