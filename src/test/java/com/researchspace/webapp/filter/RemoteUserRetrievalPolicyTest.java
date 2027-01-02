package com.researchspace.webapp.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.researchspace.service.UserExistsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

public class RemoteUserRetrievalPolicyTest {

  private static final String TEST_REMOTE_USERNAME = "user@institution";

  private MockHttpServletRequest req;

  @BeforeEach
  public void setUp() {
    req = new MockHttpServletRequest();
  }

  @Test
  public void checkSAMLRemoteUserRetrieval() throws UserExistsException {

    RemoteUserRetrievalPolicy policy = new SAMLRemoteUserPolicy();
    assertNull(policy.getRemoteUser(req));

    req.setAttribute(SAMLRemoteUserPolicy.SHIBBOLETH_ID_ATTRIBUTE, TEST_REMOTE_USERNAME);
    assertEquals(TEST_REMOTE_USERNAME, policy.getRemoteUser(req));
  }
}
