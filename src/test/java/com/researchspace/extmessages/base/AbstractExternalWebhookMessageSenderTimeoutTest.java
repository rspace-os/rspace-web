package com.researchspace.extmessages.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.researchspace.slack.SlackMessageSender;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

class AbstractExternalWebhookMessageSenderTimeoutTest {

  @Test
  void webhookPostsAreBoundedByConnectAndReadTimeouts() {
    AbstractExternalWebhookMessageSender sender = new SlackMessageSender(null);

    RestTemplate template = sender.getRestTemplate();

    SimpleClientHttpRequestFactory factory =
        assertInstanceOf(SimpleClientHttpRequestFactory.class, template.getRequestFactory());
    assertEquals(5_000, ReflectionTestUtils.getField(factory, "connectTimeout"));
    assertEquals(10_000, ReflectionTestUtils.getField(factory, "readTimeout"));
    assertSame(template, sender.getRestTemplate());
  }
}
