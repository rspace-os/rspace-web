package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

class DepositFailureReasonTest {

  private static final String GENERIC =
      "an unexpected error occurred. Ask your administrator to check the server log.";
  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());

  @Test
  void httpErrorReplyIsShown() {
    Exception e =
        HttpClientErrorException.create(
            "400 Bad Request: refused", HttpStatus.BAD_REQUEST, "Bad Request", null, null, null);
    assertEquals("400 Bad Request: refused", DepositFailureReason.of(messages, e));
  }

  @Test
  void clientBuiltReplyIsShown() {
    Exception e = new RestClientException("Error code returned 400 with message [refused]");
    assertEquals(
        "Error code returned 400 with message [refused]", DepositFailureReason.of(messages, e));
  }

  @Test
  void validationMessageIsShown() {
    Exception e = new DepositValidationException("DMPTool and Argos cannot both be enabled");
    assertEquals("DMPTool and Argos cannot both be enabled", DepositFailureReason.of(messages, e));
  }

  @Test
  void connectionAndFileErrorsGetTheGenericReason() {
    Exception missingFile = new NoSuchFileException("/srv/rspace/archives/export.zip");
    Exception wrappedMissingFile =
        new ResourceAccessException(
            "I/O error: /srv/rspace/archives/export.zip", new IOException());
    assertEquals(GENERIC, DepositFailureReason.of(messages, missingFile));
    assertEquals(GENERIC, DepositFailureReason.of(messages, wrappedMissingFile));
  }
}
