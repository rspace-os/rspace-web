package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.service.EmailContent;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import io.github.resilience4j.retry.RetryConfig;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class EmailSenderTest {

  @Mock Logger logger;

  // override default retry config to make tests faster (10ms is the minimum permitted by retry
  // library)
  private static final int RETRY_MILLIS = 10;

  @Test
  public void whenSendFailsRetryUntilMaxAttempts() {
    EmailBroadcastImpl emailSender = new FailingSenderStub(new SendFailedException("test failure"));
    emailSender.setErrorLog(logger);
    emailSender.setRetryDelayMillis(RETRY_MILLIS);
    emailSender.init();
    emailSender.sendEmail(anyHtmlBody(), List.of("user@example.com"), new MessageOrRequest());

    // one matcher per varargs argument: from Mockito 5 a single any() matches exactly one
    // argument rather than a varargs array of any length
    verify(logger, times(3)).warn(Mockito.anyString(), Mockito.any(), Mockito.any(), Mockito.any());
  }

  @Test
  public void whenAuthFailsDontRetry() {
    EmailBroadcastImpl emailSender =
        new FailingSenderStub(new AuthenticationFailedException("test failure"));
    emailSender.setErrorLog(logger);
    emailSender.setRetryDelayMillis(RETRY_MILLIS);
    emailSender.init();
    emailSender.sendEmail(anyHtmlBody(), List.of("user@example.com"), new MessageOrRequest());
    // log error once, no retries
    Mockito.verify(logger, Mockito.times(1))
        .error(Mockito.anyString(), Mockito.anyString(), Mockito.any(), Mockito.any());
  }

  @Test
  public void authTimeoutIsRetried() {
    // Angus wraps a read timeout during AUTH in an AuthenticationFailedException
    AuthenticationFailedException authTimeout =
        new AuthenticationFailedException(
            "", new MessagingException("Exception reading response", new SocketTimeoutException()));
    FailingSenderStub emailSender = new FailingSenderStub(authTimeout);
    emailSender.setErrorLog(logger);
    emailSender.setRetryDelayMillis(RETRY_MILLIS);
    emailSender.init();

    emailSender.sendEmail(anyHtmlBody(), List.of("user@example.com"), new MessageOrRequest());

    assertEquals(3, emailSender.attempts);
  }

  @Test
  public void failedQuitAfterSendIsNotRetried() throws MessagingException {
    Transport transport = mock(Transport.class);
    doThrow(new MessagingException("QUIT timed out", new SocketTimeoutException()))
        .when(transport)
        .close();
    EmailBroadcastImpl emailSender =
        new EmailBroadcastImpl(5, 25) {
          @Override
          Transport configureMailTransport(Session session) {
            return transport;
          }
        };
    ReflectionTestUtils.setField(emailSender, "from", "rspace@example.com");
    ReflectionTestUtils.setField(emailSender, "replyTo", "rspace@example.com");
    ReflectionTestUtils.setField(emailSender, "port", "587");
    ReflectionTestUtils.setField(emailSender, "emailAccount", "account");
    ReflectionTestUtils.setField(emailSender, "password", "secret");
    ReflectionTestUtils.setField(emailSender, "emailHost", "smtp.example.com");
    emailSender.setErrorLog(logger);
    emailSender.setRetryDelayMillis(RETRY_MILLIS);
    emailSender.init();

    emailSender.sendEmail(anyHtmlBody(), List.of("user@example.com"), null);

    verify(transport, times(1)).sendMessage(any(Message.class), any());
  }

  @Test
  public void batchesRecipientsByAddressLimit() {
    CountingSenderStub sender = countingSender();

    sender.sendEmail(anyHtmlBody(), addresses(7), null);
    assertEquals(3, sender.messageCount);

    sender.messageCount = 0;
    sender.sendEmail(anyHtmlBody(), addresses(3), null);
    assertEquals(1, sender.messageCount);

    sender.messageCount = 0;
    sender.sendEmail(anyHtmlBody(), List.of(), null);
    assertEquals(0, sender.messageCount);
  }

  @Test
  public void rateLimiterRejectsExcessBatches() {
    CountingSenderStub sender = countingSenderWithRateLimit(Duration.ofMillis(1));
    EmailContent htmlBody = anyHtmlBody();
    List<String> recipients = addresses(7);

    assertThrows(RequestNotPermitted.class, () -> sender.sendEmail(htmlBody, recipients, null));
  }

  @Test
  public void rateLimiterWaitsForCapacity() {
    CountingSenderStub sender = countingSenderWithRateLimit(Duration.ofSeconds(1));

    sender.sendEmail(anyHtmlBody(), addresses(7), null);

    assertEquals(3, sender.messageCount);
  }

  @Test
  public void authenticationFailuresAreNotRetried() {
    RetryConfig config = new EmailBroadcastImpl(5, 25).buildRetryConfig();

    assertFalse(config.getExceptionPredicate().test(new AuthenticationFailedException()));
    assertTrue(config.getExceptionPredicate().test(new MessagingException()));
  }

  @Test
  public void rejectsInvalidDeliveryLimits() {
    assertThrows(IllegalArgumentException.class, () -> new EmailBroadcastImpl(0, 25));
    assertThrows(IllegalArgumentException.class, () -> new EmailBroadcastImpl(5, 0));
  }

  static class FailingSenderStub extends EmailBroadcastImpl {
    private final MessagingException failure;
    int attempts;

    FailingSenderStub(MessagingException failure) {
      super(5, 25);
      this.failure = failure;
    }

    @Override
    protected void sendMailToAddresses(EmailConfig config) throws MessagingException {
      attempts++;
      throw failure;
    }
  }

  static class CountingSenderStub extends EmailBroadcastImpl {
    int messageCount;

    CountingSenderStub() {
      super(5, 25);
    }

    @Override
    protected void sendMailToAddresses(EmailConfig config) {
      messageCount++;
    }
  }

  private CountingSenderStub countingSender() {
    CountingSenderStub sender = new CountingSenderStub();
    sender.init();
    sender.setAddressChunkSize(3);
    return sender;
  }

  private CountingSenderStub countingSenderWithRateLimit(Duration timeout) {
    CountingSenderStub sender = countingSender();
    sender.setRateLimiter(
        RateLimiter.of(
            "emailLimiter",
            RateLimiterConfig.custom()
                .limitForPeriod(2)
                .limitRefreshPeriod(Duration.ofMillis(100))
                .timeoutDuration(timeout)
                .build()));
    return sender;
  }

  private List<String> addresses(int count) {
    return IntStream.range(0, count).mapToObj(i -> "user" + i + "@example.com").toList();
  }

  private EmailContent anyHtmlBody() {
    return new EmailContent("subject", "<html><body>body</body></html>", "body");
  }
}
