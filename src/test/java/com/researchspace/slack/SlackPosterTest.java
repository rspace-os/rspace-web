package com.researchspace.slack;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.testutils.SpringTransactionalTest;
import java.net.URI;
import java.net.URISyntaxException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

@EnabledIfSystemProperty(named = "slack.realConnectionTests", matches = "true")
public class SlackPosterTest extends SpringTransactionalTest {

  @Value("${slack.realConnectionTest.webhookUrl}")
  private String slackTestWebhookUrl;

  @Test
  public void basicTest() throws URISyntaxException {
    RestTemplate template = new RestTemplate();
    String converted = ("Hello");
    String jsonMessage = SlackMessageTest.createAnySlackMessage(converted).toJSON();

    URI uri = new URI(slackTestWebhookUrl);
    HttpEntity<String> requestEntity = new HttpEntity<>(jsonMessage);
    ResponseEntity<String> resp = template.postForEntity(uri, requestEntity, String.class);
    assertTrue(HttpStatus.OK.equals(resp.getStatusCode()));
  }
}
