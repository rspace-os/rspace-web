package com.researchspace.webapp.controller;

import com.researchspace.core.util.RequestUtil;
import com.researchspace.model.User;
import com.researchspace.model.permissions.SecurityLogger;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.EmailBroadcast;
import com.researchspace.service.EmailContent;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import com.researchspace.service.impl.EmailContentGenerator;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.lang3.StringUtils;
import org.apache.velocity.app.VelocityEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
public class UsernameReminderByEmailHandler {
  protected Logger SECURITY_LOG = LoggerFactory.getLogger(SecurityLogger.class);
  static final int MAX_REMINDERS_PER_EMAIL_PER_HOUR = 5;

  @Autowired IPropertyHolder properties;
  @Autowired UserManager userManager;
  @Autowired VelocityEngine velocity;
  @Autowired MessageSourceUtils messages;

  @Autowired
  @Qualifier("emailBroadcast")
  EmailBroadcast emailer;

  Map<String, RateLimiter> perMinute = new ConcurrentHashMap<String, RateLimiter>();
  private @Autowired EmailContentGenerator emailContentGenerator;

  void sendUsernameReminderEmail(HttpServletRequest request, String email) {
    String remoteIpAddress = RequestUtil.remoteAddr(request);

    if (StringUtils.isBlank(email)) {
      throw new IllegalArgumentException(
          messages.getMessage(
              "errors.emptyString.polite", new Object[] {messages.getMessage("label.email")}));
    }

    List<User> users = userManager.getUserByEmail(email);
    if (users == null || users.isEmpty()) {
      SECURITY_LOG.warn(
          "Username reminder request for unknown email [{}], from {}", email, remoteIpAddress);
      return;
    }

    RateLimiter rlForEmail = perMinute.computeIfAbsent(email, k -> createRateLimiter(email));
    try {
      rlForEmail.executeRunnable(
          () -> {
            for (User user : users) {
              Map<String, Object> velocityModel = new HashMap<>();
              velocityModel.put("ipAddress", remoteIpAddress);
              velocityModel.put("username", user.getUsername());
              velocityModel.put("loginLink", properties.getServerUrl() + "/login");

              EmailContent emailContent =
                  emailContentGenerator.renderFor(
                      user,
                      "email.account.usernameReminderMessage.subject",
                      null,
                      "usernameReminderMessage.vm",
                      velocityModel);
              emailer.sendEmail(emailContent, List.of(email), null);
            }
          });
    } catch (RequestNotPermitted e) {
      throw new IllegalStateException(
          messages.getMessage(
              "errors.rateLimitExceeded",
              new Object[] {messages.getMessage("requestType.usernameReminder")}));
    }

    SECURITY_LOG.info("Username reminder request from {} sent to [{}]", remoteIpAddress, email);
  }

  // 5 per hour
  private RateLimiter createRateLimiter(String email) {
    RateLimiterConfig cfg =
        RateLimiterConfig.custom()
            .limitForPeriod(MAX_REMINDERS_PER_EMAIL_PER_HOUR)
            .limitRefreshPeriod(Duration.of(1, ChronoUnit.HOURS))
            .timeoutDuration(Duration.of(1, ChronoUnit.SECONDS))
            .build();
    RateLimiter rld = RateLimiter.of(email, cfg);

    rld.getEventPublisher()
        .onFailure(
            e -> SECURITY_LOG.info("Username reminder request blocked from email [{}]", email));

    return rld;
  }
}
