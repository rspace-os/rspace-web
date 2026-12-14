package com.researchspace.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.json.webtoken.JsonWebSignature;
import com.google.api.client.json.webtoken.JsonWebToken;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.researchspace.googleauth.ExternalProfile;
import java.io.StringWriter;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GoogleSignInTokenVerifierTest {

  private static final String RSPACE_CLIENT_ID = "rspace.apps.googleusercontent.com";
  private static final String KEY_ID = "test-key";
  private static final JsonFactory JSON = GsonFactory.getDefaultInstance();

  private static KeyPair keys;
  private static GoogleSignInTokenVerifier verifier;

  @BeforeAll
  static void setUpGoogleKeys() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    keys = generator.generateKeyPair();
    String certsJson = JSON.toString(Map.of(KEY_ID, selfSignedCertPem(keys)));
    MockHttpTransport transport =
        new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(
                new MockLowLevelHttpResponse()
                    .setContentType("application/json")
                    .addHeader("Cache-Control", "public, max-age=3600")
                    .setContent(certsJson))
            .build();
    verifier = new GoogleSignInTokenVerifier(new GooglePublicKeysManager(transport, JSON));
  }

  @Test
  void acceptsTokenForRSpaceClientWithEitherGoogleIssuer() throws Exception {
    for (String issuer : new String[] {"https://accounts.google.com", "accounts.google.com"}) {
      Optional<ExternalProfile> profile =
          verifier.verify(RSPACE_CLIENT_ID, signedToken(p -> p.setIssuer(issuer)));

      assertTrue(profile.isPresent(), issuer);
      assertEquals("user@example.com", profile.get().getEmail());
      assertEquals("Ann Lee", profile.get().getName());
      assertEquals("https://example.com/ann.png", profile.get().getPictureUrl());
      assertEquals("en-GB", profile.get().getLocale());
      assertEquals("Lee", profile.get().getFamilyName());
      assertEquals("Ann", profile.get().getGivenName());
    }
  }

  @Test
  void rejectsEveryTokenWhenClientIdIsNotConfigured() throws Exception {
    String token = signedToken(p -> {});

    assertTrue(verifier.verify("", token).isEmpty());
    assertTrue(verifier.verify(null, token).isEmpty());
  }

  @Test
  void rejectsTokenIssuedToAnotherApp() throws Exception {
    String token = signedToken(p -> p.setAudience("other-app.apps.googleusercontent.com"));

    assertTrue(verifier.verify(RSPACE_CLIENT_ID, token).isEmpty());
  }

  @Test
  void rejectsTokenWithUnverifiedOrMissingEmailVerified() throws Exception {
    assertTrue(
        verifier
            .verify(RSPACE_CLIENT_ID, signedToken(p -> p.set("email_verified", false)))
            .isEmpty());
    assertTrue(
        verifier.verify(RSPACE_CLIENT_ID, signedToken(p -> p.remove("email_verified"))).isEmpty());
  }

  @Test
  void rejectsExpiredToken() throws Exception {
    long anHourAgo = Instant.now().minusSeconds(3600).getEpochSecond();
    String token =
        signedToken(
            p -> p.setIssuedAtTimeSeconds(anHourAgo - 3600).setExpirationTimeSeconds(anHourAgo));

    assertTrue(verifier.verify(RSPACE_CLIENT_ID, token).isEmpty());
  }

  @Test
  void rejectsTokenSignedByAnotherKey() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    String token = sign(generator.generateKeyPair(), validPayload());

    assertTrue(verifier.verify(RSPACE_CLIENT_ID, token).isEmpty());
  }

  @Test
  void rejectsMalformedTokenWithoutThrowing() {
    for (String token : new String[] {"", "not-a-jwt", "a.b.c", "x&access_token=y"}) {
      assertTrue(verifier.verify(RSPACE_CLIENT_ID, token).isEmpty(), token);
    }
  }

  @Test
  void rejectsTokenWithMissingOrWrongTypeClaimsWithoutThrowing() throws Exception {
    String noExpiry = signedToken(p -> p.setExpirationTimeSeconds(null));
    String noIssuedAt = signedToken(p -> p.setIssuedAtTimeSeconds(null));
    String objectAudience = signedToken(p -> p.setAudience(Map.of()));

    assertTrue(verifier.verify(RSPACE_CLIENT_ID, noExpiry).isEmpty());
    assertTrue(verifier.verify(RSPACE_CLIENT_ID, noIssuedAt).isEmpty());
    assertTrue(verifier.verify(RSPACE_CLIENT_ID, objectAudience).isEmpty());
  }

  private static JsonWebToken.Payload validPayload() {
    long now = Instant.now().getEpochSecond();
    JsonWebToken.Payload payload =
        new JsonWebToken.Payload()
            .setIssuer("https://accounts.google.com")
            .setAudience(RSPACE_CLIENT_ID)
            .setSubject("1234567890")
            .setIssuedAtTimeSeconds(now)
            .setExpirationTimeSeconds(now + 3600);
    payload.set("email", "user@example.com");
    payload.set("email_verified", true);
    payload.set("name", "Ann Lee");
    payload.set("picture", "https://example.com/ann.png");
    payload.set("locale", "en-GB");
    payload.set("given_name", "Ann");
    payload.set("family_name", "Lee");
    return payload;
  }

  private static String signedToken(Consumer<JsonWebToken.Payload> change) throws Exception {
    JsonWebToken.Payload payload = validPayload();
    change.accept(payload);
    return sign(keys, payload);
  }

  private static String sign(KeyPair signer, JsonWebToken.Payload payload) throws Exception {
    JsonWebSignature.Header header =
        new JsonWebSignature.Header().setAlgorithm("RS256").setKeyId(KEY_ID);
    return JsonWebSignature.signUsingRsaSha256(signer.getPrivate(), JSON, header, payload);
  }

  private static String selfSignedCertPem(KeyPair keyPair) throws Exception {
    X500Name name = new X500Name("CN=test");
    Date now = new Date();
    X509CertificateHolder cert =
        new JcaX509v3CertificateBuilder(
                name,
                BigInteger.ONE,
                now,
                new Date(now.getTime() + 86_400_000L),
                name,
                keyPair.getPublic())
            .build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate()));
    StringWriter pem = new StringWriter();
    try (JcaPEMWriter writer = new JcaPEMWriter(pem)) {
      writer.writeObject(cert);
    }
    return pem.toString();
  }
}
