package com.axiope.service.cfg;

import com.researchspace.webapp.filter.OriginRefererChecker;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private final OriginRefererChecker originRefererChecker;
  private final NotificationTopicHandshakeInterceptor notificationTopicHandshakeInterceptor;
  private final NotificationTopicAuthorizationInterceptor notificationTopicAuthorizationInterceptor;

  public WebSocketConfig(
      OriginRefererChecker originRefererChecker,
      NotificationTopicHandshakeInterceptor notificationTopicHandshakeInterceptor,
      NotificationTopicAuthorizationInterceptor notificationTopicAuthorizationInterceptor) {
    this.originRefererChecker = originRefererChecker;
    this.notificationTopicHandshakeInterceptor = notificationTopicHandshakeInterceptor;
    this.notificationTopicAuthorizationInterceptor = notificationTopicAuthorizationInterceptor;
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry config) {
    config.enableSimpleBroker("/topic");
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(notificationTopicAuthorizationInterceptor);
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    List<String> acceptedDomains = originRefererChecker.listAcceptedDomains();
    registry
        .addEndpoint("/ws")
        .addInterceptors(notificationTopicHandshakeInterceptor)
        .setAllowedOrigins(acceptedDomains.toArray(new String[0]))
        .withSockJS();
  }
}
