package com.axiope.service.cfg;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.webapp.filter.OriginRefererChecker;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;

@ExtendWith(MockitoExtension.class)
class WebSocketConfigTest {

  @Mock private OriginRefererChecker originRefererChecker;
  @Mock private NotificationTopicHandshakeInterceptor notificationTopicHandshakeInterceptor;
  @Mock private NotificationTopicAuthorizationInterceptor notificationTopicAuthorizationInterceptor;
  @Mock private ChannelRegistration channelRegistration;
  @Mock private StompEndpointRegistry endpointRegistry;
  @Mock private StompWebSocketEndpointRegistration endpointRegistration;

  @InjectMocks private WebSocketConfig webSocketConfig;

  @Test
  void registersNotificationAuthorizationInterceptorOnInboundMessages() {
    webSocketConfig.configureClientInboundChannel(channelRegistration);

    verify(channelRegistration).interceptors(notificationTopicAuthorizationInterceptor);
  }

  @Test
  void registersNotificationIdentityInterceptorOnHandshake() {
    when(originRefererChecker.listAcceptedDomains()).thenReturn(List.of("https://example.com"));
    when(endpointRegistry.addEndpoint("/ws")).thenReturn(endpointRegistration);
    when(endpointRegistration.addInterceptors(notificationTopicHandshakeInterceptor))
        .thenReturn(endpointRegistration);
    when(endpointRegistration.setAllowedOrigins("https://example.com"))
        .thenReturn(endpointRegistration);

    webSocketConfig.registerStompEndpoints(endpointRegistry);

    verify(endpointRegistration).addInterceptors(notificationTopicHandshakeInterceptor);
    verify(endpointRegistration).setAllowedOrigins("https://example.com");
    verify(endpointRegistration).withSockJS();
  }
}
