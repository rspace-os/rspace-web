package com.researchspace.googleauth.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.researchspace.googleauth.ExternalProfile;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class GoogleTokenVerifierTest {

  private static final String CLIENT_ID = "client-id";
  private static final String TOKEN = "header.payload.signature";
  private static final String TOKENINFO_URL =
      "https://www.googleapis.com/oauth2/v3/tokeninfo?id_token=" + TOKEN;

  private MockRestServiceServer server;
  private GoogleTokenVerifier verifier;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    verifier = new GoogleTokenVerifier(restTemplate);
  }

  @Test
  void returnsProfileForTokenIssuedToClient() {
    server
        .expect(requestTo(TOKENINFO_URL))
        .andRespond(withSuccess(tokenInfo(CLIENT_ID), MediaType.APPLICATION_JSON));

    Optional<ExternalProfile> profile = verifier.verifyByRest(CLIENT_ID, TOKEN);

    assertEquals("user@example.com", profile.orElseThrow().getEmail());
    server.verify();
  }

  @Test
  void returnsEmptyForTokenIssuedToAnotherClient() {
    server
        .expect(requestTo(TOKENINFO_URL))
        .andRespond(withSuccess(tokenInfo("other-client"), MediaType.APPLICATION_JSON));

    assertTrue(verifier.verifyByRest(CLIENT_ID, TOKEN).isEmpty());
  }

  @Test
  void returnsEmptyWhenGoogleRejectsToken() {
    server
        .expect(requestTo(TOKENINFO_URL))
        .andRespond(
            withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"invalid_token\"}"));

    assertTrue(verifier.verifyByRest(CLIENT_ID, TOKEN).isEmpty());
  }

  @Test
  void returnsEmptyWhenGoogleCannotBeReached() {
    server.expect(requestTo(TOKENINFO_URL)).andRespond(withException(new IOException("down")));

    assertTrue(verifier.verifyByRest(CLIENT_ID, TOKEN).isEmpty());
  }

  @Test
  void returnsEmptyForMalformedToken() {
    assertTrue(verifier.verify(CLIENT_ID, "not-a-token").isEmpty());
    server.verify();
  }

  private static String tokenInfo(String azp) {
    return "{\"azp\":\"" + azp + "\",\"email\":\"user@example.com\",\"given_name\":\"Ann\"}";
  }
}
