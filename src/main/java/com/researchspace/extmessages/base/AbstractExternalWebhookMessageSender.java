package com.researchspace.extmessages.base;

import com.researchspace.analytics.service.AnalyticsManager;
import com.researchspace.core.util.http.TimeoutRestTemplates;
import com.researchspace.model.User;
import com.researchspace.model.apps.AppConfigElementSet;
import com.researchspace.model.comms.MessageOrRequest;
import com.researchspace.service.MessageSourceUtils;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Validate;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * Helper methods for posting external messages. <br>
 * Also defines abstract callback methods for subclasses to implement.
 */
@Slf4j
public abstract class AbstractExternalWebhookMessageSender implements ExternalMessageSender {

  /** Slack and Teams webhooks are SaaS endpoints that answer quickly or not at all. */
  static final Duration WEBHOOK_CONNECT_TIMEOUT = Duration.ofSeconds(5);

  static final Duration WEBHOOK_READ_TIMEOUT = Duration.ofSeconds(10);

  private final RestTemplate restTemplate =
      TimeoutRestTemplates.create(WEBHOOK_CONNECT_TIMEOUT, WEBHOOK_READ_TIMEOUT);

  protected @Autowired MessageSourceUtils messages;
  protected @Autowired AnalyticsManager analyticsMgr;

  @Override
  public final ResponseEntity<String> sendMessage(
      MessageDetails message, AppConfigElementSet messageConfig, User subject) {
    Validate.isTrue(
        supportsApp(messageConfig.getApp()),
        messageConfig.getApp().getName() + " is not supported!");

    if (!subject.equals(messageConfig.getUserAppConfig().getUser())) {
      throw new AuthorizationException(
          messages.getMessage(
              "errors.authorization.failure.sendExternalMessage",
              new Object[] {subject.getUsername()}));
    }
    String jsonMessage = createMessage(message);

    URI uri = getPostUrl(messageConfig).get();
    ResponseEntity<String> rc = doSendMessage(jsonMessage, uri);
    postSendMessage(rc, uri, message, subject);

    return rc;
  }

  /**
   * Performs any tidy up, notification or analytics actions after the message has been sent
   *
   * @param rc
   * @param uri
   * @param message
   * @param subject
   */
  protected abstract void postSendMessage(
      ResponseEntity<String> rc, URI uri, MessageDetails message, User subject);

  /**
   * Posts message to the supplied URI
   *
   * @param jsonMessage
   * @param uri
   */
  protected ResponseEntity<String> doSendMessage(String jsonMessage, URI uri) {
    RestTemplate template = getRestTemplate();
    HttpEntity<String> requestEntity = new HttpEntity<String>(jsonMessage, createPostHeaders());
    try {
      ResponseEntity<String> resp = template.postForEntity(uri, requestEntity, String.class);
      if (!resp.getStatusCode().is2xxSuccessful()) {
        log.warn("Status code response was not successful : {}", resp.getStatusCode());
      }
      return resp;
    } catch (RestClientException rce) {
      // not the URL: a webhook URL is a credential (RSDEV-1525)
      log.warn("Posting message to {} webhook failed", getClass().getSimpleName());
      throw rce;
    }
  }

  /*
   * Package scoped for testing
   */
  RestTemplate getRestTemplate() {
    return restTemplate;
  }

  /**
   * Creates the headers for the webhook POST.
   *
   * <p>Declares {@code application/json} so the body is sent as UTF-8. Without it, a String body is
   * sent as ISO-8859-1 and non-Latin-1 characters become {@code ?}.
   *
   * @return headers with an {@code application/json} content type
   */
  protected HttpHeaders createPostHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }

  /**
   * Creates body of message from information in the supplied {@link MessageOrRequest}
   *
   * @return
   */
  protected abstract String createMessage(MessageDetails internalMsg);

  /**
   * Queries configuration for the name of the URL property saved as a webhook.
   *
   * @param messageConfig
   * @return
   */
  protected Optional<URI> getPostUrl(AppConfigElementSet messageConfig) {
    URI uri = null;
    String webhookUrl = doGetPostUrl(messageConfig);
    try {
      uri = new URI(webhookUrl);
    } catch (URISyntaxException e) {
      log.error("Couldn't make a URI from the webhook URL: {}", e.getReason());
    }
    return Optional.ofNullable(uri);
  }

  protected abstract String doGetPostUrl(AppConfigElementSet messageConfig);

  // converts <br/> from form into newlines
  static final Pattern BR_TAG = Pattern.compile("<\\s*br\\s*/>");

  protected String convert(String string) {
    Matcher m = BR_TAG.matcher(string);
    return m.replaceAll("\n");
  }
}
