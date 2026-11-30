package com.researchspace.auth;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.researchspace.googleauth.ExternalAuthTokenVerifier;
import com.researchspace.googleauth.ExternalProfile;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * Verifies Google Sign-In ID tokens locally against Google's signing keys. Never logs the token,
 * since a valid one can be replayed until it expires.
 */
@Slf4j
public class GoogleSignInTokenVerifier implements ExternalAuthTokenVerifier {

  private final GooglePublicKeysManager googleKeys;

  public GoogleSignInTokenVerifier() {
    this(new GooglePublicKeysManager(new NetHttpTransport(), GsonFactory.getDefaultInstance()));
  }

  GoogleSignInTokenVerifier(GooglePublicKeysManager googleKeys) {
    this.googleKeys = googleKeys;
  }

  /**
   * @param clientId RSpace's own Google client ID from server configuration; never a value from the
   *     request, or a token issued to another app would pass
   */
  @Override
  public Optional<ExternalProfile> verify(String clientId, String idTokenString) {
    if (StringUtils.isBlank(clientId)) {
      log.error("Google ID token rejected: google.signin.client.id is not configured");
      return Optional.empty();
    }
    // The builder's default issuers accept both "accounts.google.com" and
    // "https://accounts.google.com"
    GoogleIdTokenVerifier verifier =
        new GoogleIdTokenVerifier.Builder(googleKeys).setAudience(List.of(clientId)).build();
    GoogleIdToken idToken;
    try {
      idToken = verifier.verify(idTokenString);
    } catch (GeneralSecurityException | IOException | RuntimeException e) {
      // The library throws unchecked exceptions for malformed input, e.g. an NPE for a token
      // without "exp" or "iat", so anything it throws means the token is rejected
      log.warn("Could not verify Google ID token: {}", e.toString());
      return Optional.empty();
    }
    if (idToken == null) {
      log.warn("Google ID token rejected: bad signature, audience, issuer or expiry");
      return Optional.empty();
    }
    GoogleIdToken.Payload payload = idToken.getPayload();
    if (!Boolean.TRUE.equals(payload.getEmailVerified())) {
      log.warn("Google ID token rejected: email not verified for subject {}", payload.getSubject());
      return Optional.empty();
    }
    return Optional.of(
        new ExternalProfile(
            payload.getEmail(),
            (String) payload.get("name"),
            (String) payload.get("picture"),
            (String) payload.get("locale"),
            (String) payload.get("family_name"),
            (String) payload.get("given_name")));
  }
}
