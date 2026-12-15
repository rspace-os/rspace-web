package com.researchspace.webapp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

import com.researchspace.model.RecordGroupSharing;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.session.SessionAttributeUtils;
import java.util.Map;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

@ExtendWith(MockitoExtension.class)
class AnalyticsPropertiesControllerTest {

  @Mock IPropertyHolder properties;
  @Mock Subject subject;

  @AfterEach
  void unbindSubject() {
    ThreadContext.unbindSubject();
  }

  private void signedInAs(Object principal) {
    when(subject.getPrincipal()).thenReturn(principal);
    ThreadContext.bind(subject);
  }

  private AnalyticsPropertiesController controller() {
    return new AnalyticsPropertiesController(properties, "posthog", "https://ph.example", "key");
  }

  @Test
  void disabledAnalyticsReturnsOnlyTheFlag() {
    when(properties.getAnalyticsEnabled()).thenReturn("false");

    Map<String, Object> result = controller().getAnalyticsProperties(new MockHttpServletRequest());

    assertThat(result).containsOnly(Map.entry("analyticsEnabled", false));
  }

  @Test
  void anonymousVisitorIsNotLoggedInAndGetsNoSession() {
    when(properties.getAnalyticsEnabled()).thenReturn("true");
    signedInAs(null);
    MockHttpServletRequest request = new MockHttpServletRequest();

    Map<String, Object> result = controller().getAnalyticsProperties(request);

    assertEquals(false, result.get("loggedIn"));
    assertThat(result).doesNotContainKey("analyticsUserId");
    assertEquals("key", result.get("analyticsServerKey"));
    assertNull(request.getSession(false));
  }

  @Test
  void returningGuestIsNotLoggedIn() {
    when(properties.getAnalyticsEnabled()).thenReturn("true");
    signedInAs(RecordGroupSharing.ANONYMOUS_USER);
    MockHttpSession session = new MockHttpSession();
    session.setAttribute(SessionAttributeUtils.ANALYTICS_USER_ID, "guest-id");
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setSession(session);

    Map<String, Object> result = controller().getAnalyticsProperties(request);

    assertEquals(false, result.get("loggedIn"));
    assertThat(result).doesNotContainKey("analyticsUserId");
  }

  @Test
  void signedInUserIsLoggedInWithTheirAnalyticsId() {
    when(properties.getAnalyticsEnabled()).thenReturn("true");
    signedInAs("user1");
    MockHttpSession session = new MockHttpSession();
    session.setAttribute(SessionAttributeUtils.ANALYTICS_USER_ID, "42-licence");
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setSession(session);

    Map<String, Object> result = controller().getAnalyticsProperties(request);

    assertEquals(true, result.get("loggedIn"));
    assertEquals("42-licence", result.get("analyticsUserId"));
  }
}
