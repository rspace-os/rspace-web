package com.researchspace.webapp.controller;

import static com.researchspace.webapp.controller.UsernameReminderByEmailHandler.MAX_REMINDERS_PER_EMAIL_PER_HOUR;

import com.researchspace.auth.password.NewPasswordEncodeGate;
import com.researchspace.core.util.RequestUtil;
import com.researchspace.model.TokenBasedVerification;
import com.researchspace.model.TokenBasedVerificationType;
import com.researchspace.model.dtos.UserValidator;
import com.researchspace.model.permissions.SecurityLogger;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.EmailBroadcast;
import com.researchspace.service.EmailContent;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import com.researchspace.service.impl.EmailContentGenerator;
import com.researchspace.service.impl.PasswordResetApplier;
import com.researchspace.service.impl.PasswordResetApplier.ResetAttempt;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

/** Base class for password/verification-password reset by email */
public abstract class PasswordResetByEmailHandlerBase {
  protected static final Logger SECURITY_LOG = LoggerFactory.getLogger(SecurityLogger.class);

  @Autowired UserManager userManager;
  @Autowired IPropertyHolder properties;

  @Autowired
  @Qualifier("emailBroadcast")
  EmailBroadcast emailer;

  @Autowired UserValidator userValidator;
  @Autowired NewPasswordEncodeGate encodeGate;
  @Autowired PasswordResetApplier resetApplier;
  @Autowired MessageSourceUtils messages;
  private @Autowired EmailContentGenerator emailContentGenerator;
  Map<String, RateLimiter> resetsPerMinutePerUser = new ConcurrentHashMap<String, RateLimiter>();

  /** Generates a reset token and sends an email with the token if the given email address exists */
  protected void sendChangeCredentialsEmail(HttpServletRequest request, String email) {
    String remoteIpAddress = RequestUtil.remoteAddr(request);

    TokenBasedVerification upc =
        userManager.createTokenBasedVerificationRequest(
            null, email, remoteIpAddress, TokenBasedVerificationType.PASSWORD_CHANGE);

    // upc = null when the email address is not registered with RSpace
    if (upc != null) {
      RateLimiter rlForEmail =
          resetsPerMinutePerUser.computeIfAbsent(email, k -> createRateLimiter(email));
      try {
        rlForEmail.executeRunnable(
            () -> {
              Map<String, Object> velocityModel = new HashMap<>();
              velocityModel.put("resetLink", getResetLink(upc.getToken()));
              velocityModel.put("ipAddress", remoteIpAddress);
              velocityModel.put("passwordType", getPasswordType());

              EmailContent emailContent =
                  emailContentGenerator.renderFor(
                      upc.getUser(),
                      getEmailSubjectKey(),
                      null,
                      "passwordResetMessage.vm",
                      velocityModel);
              emailer.sendEmail(emailContent, List.of(email), null);

              SECURITY_LOG.info(
                  "Password reset request from [{}] sent to email [{}]", remoteIpAddress, email);
            });
      } catch (RequestNotPermitted e) {
        throw new IllegalStateException(
            messages.getMessage(
                "errors.rateLimitExceeded",
                new Object[] {messages.getMessage("requestType.passwordReminder")}));
      }
    } else {
      SECURITY_LOG.warn(
          "Password reset request for a non-existing email [{}], from {}", email, remoteIpAddress);
    }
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
            e -> SECURITY_LOG.info("Password reminder request blocked from email [{}]", email));
    return rld;
  }

  /** Given a reset token, returns the correct view to set the password */
  protected ModelAndView getResetPage(@RequestParam("token") String token) {
    if (StringUtils.isBlank(token)) {
      return new ModelAndView("passwordReset/resetPasswordFail");
    }
    TokenBasedVerification change = userManager.getUserVerificationToken(token);
    if (isUsableResetToken(change, token)) {
      ModelAndView mav = new ModelAndView("passwordReset/resetPassword");
      PasswordResetCommand command = new PasswordResetCommand();
      command.setToken(change.getToken());
      mav.addObject("passwordResetCommand", command);
      return mav;
    } else {
      return new ModelAndView("passwordReset/resetPasswordFail");
    }
  }

  protected ModelAndView submitResetPage(
      PasswordResetCommand cmd, BindingResult errors, HttpServletRequest request) {

    TokenBasedVerification change =
        StringUtils.isBlank(cmd.getToken())
            ? null
            : userManager.getUserVerificationToken(cmd.getToken());
    if (!isUsableResetToken(change, cmd.getToken())) {
      SECURITY_LOG.warn(
          "Reset password attempt with a used, expired or unknown token, from {}",
          RequestUtil.remoteAddr(request));
      return new ModelAndView("passwordReset/resetPasswordFail");
    }
    Optional<String> usernameOpt = userManager.getUsernameByToken(cmd.getToken());
    if (usernameOpt.isEmpty()) {
      SECURITY_LOG.warn(
          "Invalid reset password attempt, with token, from {}", RequestUtil.remoteAddr(request));
      return new ModelAndView("passwordReset/resetPasswordFail");
    }
    String username = usernameOpt.get();
    userValidator.validatePasswords(cmd.getPassword(), cmd.getConfirmPassword(), username, errors);
    if (errors.hasErrors()) {
      return new ModelAndView("passwordReset/resetPassword");
    }
    if (!encodeGate.tryAcquire()) {
      SECURITY_LOG.warn(
          "Reset of {} for [{}] from {} refused: no free new-password hashing slot",
          getPasswordType(),
          username,
          RequestUtil.remoteAddr(request));
      errors.reject("errors.passwordReset.rateLimited");
      return new ModelAndView("passwordReset/resetPassword");
    }
    // update pwd, set as closed
    ResetAttempt attempt;
    try {
      attempt = resetApplier.apply(cmd.getToken(), () -> applyPasswordChange(cmd));
    } finally {
      encodeGate.release();
    }
    switch (attempt.outcome()) {
      case CONFLICT -> {
        SECURITY_LOG.warn(
            "Reset of {} for [{}] from {} not applied: a concurrent change conflicted (another"
                + " reset submit or an update to the account)",
            getPasswordType(),
            username,
            RequestUtil.remoteAddr(request));
        return new ModelAndView("passwordReset/resetPasswordFail");
      }
      case REFUSED -> {
        SECURITY_LOG.warn(
            "Reset of {} for [{}] from {} refused at the moment of change: token used, expired or"
                + " claimed by a concurrent submit",
            getPasswordType(),
            username,
            RequestUtil.remoteAddr(request));
        return new ModelAndView("passwordReset/resetPasswordFail");
      }
      case APPLIED -> {}
    }
    TokenBasedVerification upc = attempt.change();
    sendPasswordChangeCompleteEmail(upc);
    SECURITY_LOG.info(
        "Completed password reset for user with email [{}] from IP address [{}]",
        upc.getEmail(),
        upc.getIpAddressOfRequestor());
    return new ModelAndView("passwordReset/resetPasswordComplete");
  }

  private boolean isUsableResetToken(TokenBasedVerification change, String token) {
    return change != null && change.isValidLink(token, TokenBasedVerificationType.PASSWORD_CHANGE);
  }

  protected void sendPasswordChangeCompleteEmail(TokenBasedVerification upc) {
    Map<String, Object> velocityModel = new HashMap<>();
    velocityModel.put("passwordType", getPasswordType());

    EmailContent emailContent =
        emailContentGenerator.renderFor(
            upc.getUser(),
            getCompletionEmailSubjectKey(),
            null,
            "passwordResetComplete.vm",
            velocityModel);
    emailer.sendEmail(emailContent, List.of(upc.getEmail()), null);
  }

  protected String getResetLink(String token) {
    return String.format(getResetLinkFormat(), properties.getServerUrl(), token);
  }

  abstract TokenBasedVerification applyPasswordChange(PasswordResetCommand cmd);

  abstract String getPasswordType();

  abstract String getResetLinkFormat();

  abstract String getCompletionEmailSubjectKey();

  abstract String getEmailSubjectKey();
}
