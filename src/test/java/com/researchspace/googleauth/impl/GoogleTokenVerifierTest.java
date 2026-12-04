package com.researchspace.googleauth.impl;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GoogleTokenVerifierTest {

  @Test
  void returnsEmptyForMalformedToken() {
    assertTrue(new GoogleTokenVerifier().verify("client-id", "not-a-token").isEmpty());
  }
}
