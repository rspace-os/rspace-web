package com.researchspace.googleauth.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken.Payload;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.researchspace.googleauth.ExternalAuthTokenVerifier;
import com.researchspace.googleauth.ExternalProfile;
import com.researchspace.googleauth.GoogleAuth;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Slf4j
public class GoogleTokenVerifier implements ExternalAuthTokenVerifier {

  private static final String GOOGLE_TOKEN_VALIDATION_ENDPOINT =
      "https://www.googleapis.com/oauth2/v3/tokeninfo?id_token={token}";

  private final RestTemplate restTemplate;

  public GoogleTokenVerifier() {
    this(new RestTemplate());
  }

  GoogleTokenVerifier(RestTemplate restTemplate) {
    this.restTemplate = restTemplate;
  }

  public Optional<ExternalProfile> verify(String clientId, String idTokenString) {
    // The builder's default issuers already cover both forms Google uses, with and without https.
    GoogleIdTokenVerifier verifier =
        new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), new GsonFactory())
            .setAudience(Collections.singletonList(clientId))
            .build();

    try {
      GoogleIdToken idToken = verifier.verify(idTokenString);
      if (idToken != null) {
        Payload payload = idToken.getPayload();
        log.info("User ID: {}", payload.getSubject());
        return Optional.of(
            new ExternalProfile(
                payload.getEmail(),
                (String) payload.get("name"),
                (String) payload.get("picture"),
                (String) payload.get("locale"),
                (String) payload.get("family_name"),
                (String) payload.get("given_name")));
      }
      log.warn("ID token failed local verification, verifying by REST call");
      return verifyByRest(clientId, idTokenString);
    } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
      log.warn("Error verifying ID token: {}", e.getClass().getSimpleName());
    }
    return Optional.empty();
  }

  public Optional<ExternalProfile> verifyByRest(String clientId, String idTokenString) {
    ResponseEntity<GoogleAuth> resp;
    try {
      resp =
          restTemplate.getForEntity(
              GOOGLE_TOKEN_VALIDATION_ENDPOINT, GoogleAuth.class, idTokenString);
    } catch (RestClientException e) {
      // The exception message can contain the request URL, which holds the token.
      log.warn("Google rejected the ID token or could not be reached: {}", e.getClass().getName());
      return Optional.empty();
    }
    GoogleAuth entity = resp.getBody();
    if (!resp.getStatusCode().equals(HttpStatus.OK)
        || entity == null
        || !clientId.equals(entity.getAzp())) {
      log.warn("Bad response: {}", entity);
      return Optional.empty();
    }
    return Optional.of(
        new ExternalProfile(
            entity.getEmail(),
            entity.getName(),
            entity.getPicture(),
            entity.getLocale(),
            entity.getFamily_name(),
            entity.getGiven_name()));
  }
}
