package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.model.comms.Communication;
import com.researchspace.service.EmailBroadcast;
import com.researchspace.service.EmailContent;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.text.ParseException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.apache.commons.lang3.time.DateFormatUtils;
import org.apache.commons.lang3.time.FastDateFormat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Async;
import org.springframework.test.util.ReflectionTestUtils;

public class EmailBroadcastVanillaJunitTest {
  // this oracle comes from the library class whose function we are testing.
  // a little circular but will detect regressions.
  static final FastDateFormat EMAIL_DATE_FORMAT = DateFormatUtils.SMTP_DATETIME_FORMAT;
  EmailBroadcastImpl emailerBroadcastImpl = new EmailBroadcastImpl(5, 25);

  private static final List<String> SMTP_TIMEOUT_KEYS =
      List.of("mail.smtp.connectiontimeout", "mail.smtp.timeout", "mail.smtp.writetimeout");
  private final Map<String, String> originalSmtpTimeouts = new HashMap<>();

  // the JVM may have been started with SMTP timeout overrides; isolate the tests from them
  @BeforeEach
  void clearSmtpTimeoutSystemProperties() {
    for (String key : SMTP_TIMEOUT_KEYS) {
      originalSmtpTimeouts.put(key, System.clearProperty(key));
    }
  }

  @AfterEach
  void restoreSmtpTimeoutSystemProperties() {
    originalSmtpTimeouts.forEach(
        (key, value) -> {
          if (value == null) {
            System.clearProperty(key);
          } else {
            System.setProperty(key, value);
          }
        });
  }

  @Test
  public void testDateHeaderMatchesRFC2822() throws MessagingException, ParseException {
    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    MimeMessage message = new MimeMessage(Session.getInstance(System.getProperties(), null));
    emailerBroadcastImpl.setDateHeader(message, now);
    // parse date
    Date parsedHeader = EMAIL_DATE_FORMAT.parse(message.getHeader("Date")[0]);
    // ignore nanos as these get discarded in email Header
    assertEquals(now, Instant.ofEpochMilli(parsedHeader.getTime()));
  }

  @Test
  public void createMessagePart() throws MessagingException, ParseException, IOException {
    EmailBroadcastImpl.EmailConfig plainTextConfig =
        new EmailBroadcastImpl.EmailConfig(
            List.of(), new EmailContent("subject", "<html>hello</html>", "hello"), null);
    Multipart multi = emailerBroadcastImpl.generateMultipartContent(plainTextConfig);
    assertThat(multi.getBodyPart(0).getContentType()).startsWith("text/plain");
    assertEquals("text/html; charset=UTF-8", multi.getBodyPart(1).getContentType());
    assertThat(multi.getBodyPart(0).getContent()).hasToString("hello");
  }

  @Test
  public void emailContentRejectsMissingPlainText() {
    assertThrows(
        NullPointerException.class, () -> new EmailContent("subject", "<html>hello</html>", null));
  }

  @Test
  public void emailContentRejectsMissingSubject() {
    assertThrows(
        NullPointerException.class, () -> new EmailContent(null, "<html>hello</html>", "hello"));
  }

  @Test
  public void sendEmailIsAnnotatedAsync() throws NoSuchMethodException {
    Annotation asynch =
        EmailBroadcast.class
            .getMethod("sendEmail", EmailContent.class, List.class, Communication.class)
            .getAnnotation(Async.class);
    assertNotNull(asynch);
  }

  @Test
  public void emailConfigFiltersImmutableRecipientListsWithoutMutatingThem() {
    List<String> recipients =
        List.of("user@example.com", "missing" + EmailBroadcast.UNKNOWN_EMAIL_SUFFIX);

    EmailBroadcastImpl.EmailConfig config =
        new EmailBroadcastImpl.EmailConfig(
            recipients, new EmailContent("subject", "<p>hello</p>", "hello"), null);

    assertEquals(List.of("user@example.com"), config.addresses());
    assertThat(recipients).hasSize(2);
  }

  private void setRequiredMailFields() {
    ReflectionTestUtils.setField(emailerBroadcastImpl, "emailAccount", "account");
    ReflectionTestUtils.setField(emailerBroadcastImpl, "password", "secret");
    ReflectionTestUtils.setField(emailerBroadcastImpl, "emailHost", "smtp.example.com");
    ReflectionTestUtils.setField(emailerBroadcastImpl, "port", "587");
  }

  @Test
  public void smtpTimeoutsDefaultWhenNotConfigured() {
    setRequiredMailFields();
    Properties props = emailerBroadcastImpl.readEmailProperties();
    assertEquals("10000", props.getProperty("mail.smtp.connectiontimeout"));
    assertEquals("30000", props.getProperty("mail.smtp.timeout"));
    assertEquals("30000", props.getProperty("mail.smtp.writetimeout"));
  }

  @Test
  public void smtpTimeoutsUseConfiguredValues() {
    setRequiredMailFields();
    ReflectionTestUtils.setField(emailerBroadcastImpl, "readTimeoutMillis", 5000);
    assertEquals(
        "5000", emailerBroadcastImpl.readEmailProperties().getProperty("mail.smtp.timeout"));
  }

  @Test
  public void smtpTimeoutSystemPropertyOverridesDefault() {
    setRequiredMailFields();
    System.setProperty("mail.smtp.timeout", "1234");
    assertEquals(
        "1234", emailerBroadcastImpl.readEmailProperties().getProperty("mail.smtp.timeout"));
  }
}
