package com.axiope.service.cfg;

import static com.researchspace.session.SessionAttributeUtils.AUTHENTICATED_USER_ID;
import static com.researchspace.session.SessionAttributeUtils.USER_INFO;

import com.researchspace.model.dto.UserPublicInfo;
import com.researchspace.service.UserManager;
import jakarta.servlet.http.HttpSession;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Component
public class NotificationTopicHandshakeInterceptor implements HandshakeInterceptor {

  private final UserManager userManager;

  public NotificationTopicHandshakeInterceptor(UserManager userManager) {
    this.userManager = userManager;
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler webSocketHandler,
      Map<String, Object> attributes) {
    if (!(request instanceof ServletServerHttpRequest servletRequest)) {
      return false;
    }

    Principal principal = request.getPrincipal();
    HttpSession session = servletRequest.getServletRequest().getSession(false);
    if (principal == null || !StringUtils.hasText(principal.getName()) || session == null) {
      return false;
    }

    Object userInfoAttribute = session.getAttribute(USER_INFO);
    Object authenticatedUserId = session.getAttribute(AUTHENTICATED_USER_ID);
    if (!(userInfoAttribute instanceof UserPublicInfo userInfo)
        || !(authenticatedUserId instanceof Long userId)
        || !userId.equals(userInfo.getId())
        || !principal.getName().equals(userInfo.getUsername())
        || !userManager.exists(userId)) {
      return false;
    }

    attributes.put(AUTHENTICATED_USER_ID, userId);
    return true;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler webSocketHandler,
      Exception exception) {}
}
