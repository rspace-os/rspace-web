package com.researchspace.googleauth.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken.Payload;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.researchspace.googleauth.ExternalAuthTokenVerifier;
import com.researchspace.googleauth.ExternalProfile;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class GoogleTokenVerifier implements ExternalAuthTokenVerifier {

  public Optional<ExternalProfile> verify(String clientId, String idTokenString) {
    // The builder's default issuers already cover both forms Google uses, with and without https.
    GoogleIdTokenVerifier verifier =
        new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), new GsonFactory())
            .setAudience(Collections.singletonList(clientId))
            .build();

    try {
      GoogleIdToken idToken = verifier.verify(idTokenString);
      if (idToken == null) {
        log.warn("ID token failed verification");
        return Optional.empty();
      }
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
    } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
      log.warn("Error verifying ID token: {}", e.getClass().getSimpleName());
    }
    return Optional.empty();
  }
}
