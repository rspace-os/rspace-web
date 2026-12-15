package com.researchspace.webapp.controller;

import com.researchspace.model.RecordGroupSharing;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.session.SessionAttributeUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.HashMap;
import java.util.Map;
import org.apache.shiro.SecurityUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Serves the client-side analytics configuration. It sits under {@code /public} so published
 * documents and notebooks can record pageviews for visitors who are not signed in; {@code loggedIn}
 * lets analytics tell those visits apart.
 */
@Controller
@RequestMapping("/public")
public class AnalyticsPropertiesController {

  private final IPropertyHolder properties;
  private final String analyticsServerType;
  private final String analyticsServerHost;
  private final String analyticsServerKey;

  public AnalyticsPropertiesController(
      IPropertyHolder properties,
      @Value("${analytics.server.type}") String analyticsServerType,
      @Value("${analytics.server.host}") String analyticsServerHost,
      @Value("${analytics.server.key}") String analyticsServerKey) {
    this.properties = properties;
    this.analyticsServerType = analyticsServerType;
    this.analyticsServerHost = analyticsServerHost;
    this.analyticsServerKey = analyticsServerKey;
  }

  @GetMapping("/analyticsProperties")
  @ResponseBody
  public Map<String, Object> getAnalyticsProperties(HttpServletRequest request) {
    boolean analyticsEnabled = Boolean.parseBoolean(properties.getAnalyticsEnabled());
    Map<String, Object> result = new HashMap<>();
    result.put("analyticsEnabled", analyticsEnabled);
    if (analyticsEnabled) {
      // Opening a publication signs visitors in as the shared anonymous guest, which doesn't
      // count as signed in. Read the Shiro subject rather than the session user, so that no
      // session is created for anonymous visitors.
      Object principal = SecurityUtils.getSubject().getPrincipal();
      boolean loggedIn =
          principal != null && !RecordGroupSharing.ANONYMOUS_USER.equals(principal);
      result.put("loggedIn", loggedIn);
      HttpSession session = request.getSession(false);
      if (loggedIn && session != null) {
        result.put(
            "analyticsUserId", session.getAttribute(SessionAttributeUtils.ANALYTICS_USER_ID));
      }
      result.put("analyticsServerKey", analyticsServerKey);
      result.put("analyticsServerType", analyticsServerType);
      result.put("analyticsServerHost", analyticsServerHost);
    }
    return result;
  }
}
