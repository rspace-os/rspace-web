package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.researchspace.model.User;
import com.researchspace.model.comms.Communication;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.model.comms.MessageType;
import com.researchspace.service.EmailBroadcast;
import com.researchspace.service.EmailContent;
import com.researchspace.testutils.TestFactory;
import jakarta.mail.Address;
import jakarta.mail.Message.RecipientType;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.text.ParseException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import org.apache.commons.lang3.time.DateFormatUtils;
import org.apache.commons.lang3.time.FastDateFormat;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.test.util.ReflectionTestUtils;

public class EmailBroadcastVanillaJunitTest {
  // this oracle comes from the library class whose function we are testing.
  // a little circular but will detect regressions.
  static final FastDateFormat EMAIL_DATE_FORMAT = DateFormatUtils.SMTP_DATETIME_FORMAT;
  EmailBroadcastImpl emailerBroadcastImpl = new EmailBroadcastImpl(5, 25);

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

  @Test
  public void multiRecipientEmailIsDeliveredOnlyToItsBatchNotToTheVisibleTo()
      throws MessagingException {
    ReflectionTestUtils.setField(emailerBroadcastImpl, "from", "rspace@example.com");
    ReflectionTestUtils.setField(emailerBroadcastImpl, "replyTo", "noreply@example.com");
    // an LDAP user with no email address gets a placeholder that the relay may reject
    User originator = TestFactory.createAnyUser("ldapUser");
    originator.setEmail("ldapUser" + EmailBroadcast.UNKNOWN_EMAIL_SUFFIX);
    MessageOrRequest comm = new MessageOrRequest(MessageType.SIMPLE_MESSAGE);
    comm.setOriginator(originator);
    MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
    Transport transport = mock(Transport.class);

    emailerBroadcastImpl.send(
        transport,
        message,
        new EmailBroadcastImpl.EmailConfig(
            List.of("a@example.com", "b@example.com"),
            new EmailContent("subject", "<p>hello</p>", "hello"),
            comm));

    ArgumentCaptor<Address[]> envelope = ArgumentCaptor.forClass(Address[].class);
    verify(transport).sendMessage(eq(message), envelope.capture());
    assertThat(envelope.getValue())
        .extracting(Address::toString)
        .containsExactly("a@example.com", "b@example.com");
    assertEquals(originator.getEmail(), message.getRecipients(RecipientType.TO)[0].toString());
  }
}
