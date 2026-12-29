package com.researchspace.webapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.axiope.userimport.IPostUserSignup;
import com.researchspace.auth.LoginHelper;
import com.researchspace.auth.password.LoginVerificationBusyException;
import com.researchspace.auth.password.NewPasswordEncodeGate;
import com.researchspace.core.util.TransformerUtils;
import com.researchspace.googleauth.ExternalAuthTokenVerifier;
import com.researchspace.googleauth.ExternalProfile;
import com.researchspace.model.User;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.ISignupHandlerPolicy;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RoleManager;
import com.researchspace.service.UserEnablementUtils;
import com.researchspace.service.UserExistsException;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.CommunityTestContext;
import com.researchspace.testutils.TestFactory;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

@CommunityTestContext
@ExtendWith(MockitoExtension.class)
public class ExternalOAuthControllerTest {

  @Mock RoleManager roleMgr;
  @Mock ExternalAuthTokenVerifier verifier;
  @Mock LoginHelper login;
  @Mock IPostUserSignup signup;
  @Mock UserManager userMgr;
  @Mock ISignupHandlerPolicy policy;
  @Mock UserEnablementUtils userEnablementUtils;
  @Mock IPropertyHolder properties;
  @Spy NewPasswordEncodeGate encodeGate = new NewPasswordEncodeGate(1);

  @InjectMocks ExternalAuthController signupCtrller;
  String clientId = "client";
  String token = "token";

  @BeforeEach
  public void setUp() throws Exception {
    signupCtrller.messages = new MessageSourceUtils(new JsonMessageSource());
    when(properties.getGoogleSigninClientId()).thenReturn(clientId);
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void testExternalLoginUnverifiedTokenReturnsError() throws UserExistsException {
    when(verifier.verify(clientId, token)).thenReturn(Optional.empty());
    AjaxReturnObject<String> rc = signupCtrller.externalLogin(token, new MockHttpServletRequest());
    assertNotNull(rc.getError());
    assertNoLogin();
  }

  @Test
  public void testExternalLoginHappyCase() throws UserExistsException {
    ExternalProfile profile = createEXternalPRofile();
    when(verifier.verify(clientId, token)).thenReturn(Optional.of(profile));
    User u = TestFactory.createAnyUser("any");
    when(userMgr.getUserByEmail(profile.getEmail())).thenReturn(TransformerUtils.toList(u));
    AjaxReturnObject<String> rc = signupCtrller.externalLogin(token, new MockHttpServletRequest());
    assertEquals(WorkspaceController.ROOT_URL, rc.getData());
    assertLogin();
  }

  @Test
  public void testNonexistentEmail() {
    ExternalProfile profile = createEXternalPRofile();
    when(verifier.verify(clientId, token)).thenReturn(Optional.of(profile));
    String email = profile.getEmail();
    when(userMgr.getUserByEmail(email)).thenReturn(Collections.emptyList());
    MockHttpServletRequest request = new MockHttpServletRequest();

    assertThrows(IllegalStateException.class, () -> signupCtrller.externalLogin(token, request));
    assertNoLogin();
  }

  /** Like the real verifier: accepts the token only when checked against its own audience. */
  private void stubVerifierToAcceptOnlyAudience(String tokenAudience) {
    when(verifier.verify(anyString(), eq(token)))
        .thenAnswer(
            inv ->
                tokenAudience.equals(inv.getArgument(0))
                    ? Optional.of(createEXternalPRofile())
                    : Optional.empty());
  }

  @Test
  public void loginRejectsTokenIssuedToAnotherAppEvenWhenRequestNamesThatApp() {
    String otherApp = "other-app.apps.googleusercontent.com";
    stubVerifierToAcceptOnlyAudience(otherApp);

    AjaxReturnObject<String> rc = signupCtrller.externalLogin(token, requestNaming(otherApp));

    assertNotNull(rc.getError());
    assertNoLogin();
  }

  @Test
  public void signupRejectsTokenIssuedToAnotherAppEvenWhenRequestNamesThatApp()
      throws UserExistsException {
    String otherApp = "other-app.apps.googleusercontent.com";
    stubVerifierToAcceptOnlyAudience(otherApp);

    AjaxReturnObject<String> rc = signupCtrller.externalSignup(token, requestNaming(otherApp));

    assertNotNull(rc.getError());
    assertNoSignup();
  }

  private MockHttpServletRequest requestNaming(String clientIdFromBrowser) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setParameter("clientId", clientIdFromBrowser);
    return request;
  }

  private ExternalProfile createEXternalPRofile() {
    ExternalProfile profile = new ExternalProfile();
    profile.setEmail("a@b.com");
    return profile;
  }

  private void assertNoLogin() {
    verifyNoInteractions(login);
    verifyNoInteractions(userEnablementUtils);
  }

  private void assertLogin() {
    verify(login, Mockito.times(1))
        .login(
            Mockito.any(User.class),
            Mockito.anyString(),
            Mockito.any(MockHttpServletRequest.class));
  }

  @Test
  public void testExternalSignupUnverifiedTokenReturnsError() throws UserExistsException {
    when(properties.isCloud()).thenReturn(true);
    when(verifier.verify(clientId, token)).thenReturn(Optional.empty());
    AjaxReturnObject<String> rc = signupCtrller.externalSignup(token, consentingRequest());
    assertNotNull(rc.getError());
    assertNoSignup();
  }

  private MockHttpServletRequest consentingRequest() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addParameter("termsAccepted", "true");
    return request;
  }

  private void assertNoSignup() throws UserExistsException {
    verifyNoInteractions(policy);
    verifyNoInteractions(userEnablementUtils);
  }

  @Test
  public void testExternalSignupHappyCase() throws UserExistsException {
    when(properties.isCloud()).thenReturn(true);
    ExternalProfile profile = createEXternalPRofile();
    when(verifier.verify(clientId, token)).thenReturn(Optional.of(profile));
    when(signup.getRedirect(Mockito.any(User.class))).thenReturn("redirect:/workspace");
    when(policy.saveUser(Mockito.any(User.class), Mockito.any(MockHttpServletRequest.class)))
        .thenReturn(TestFactory.createAnyUser("any"));
    AjaxReturnObject<String> rc = signupCtrller.externalSignup(token, consentingRequest());
    assertNotNull(rc.getData());
    verify(userEnablementUtils, times(1)).checkLicenseForUserInRole(anyInt(), any());
  }

  @Test
  public void externalSignupWithNoFreeEncodePermitReturnsBusyWithoutSaving() throws Exception {
    when(properties.isCloud()).thenReturn(true);
    when(verifier.verify(clientId, token)).thenReturn(Optional.of(createEXternalPRofile()));
    assertTrue(encodeGate.tryAcquire());

    AjaxReturnObject<String> rc = signupCtrller.externalSignup(token, consentingRequest());

    assertNotNull(rc.getError());
    assertEquals(
        signupCtrller.messages.getMessage("errors.signup.rateLimited"),
        rc.getError().getErrorMessages().get(0));
    verifyNoInteractions(policy);
    verify(signup, never()).postUserCreate(any(), any(), any());

    encodeGate.release();
    when(signup.getRedirect(any(User.class))).thenReturn("redirect:/workspace");
    when(policy.saveUser(any(User.class), any(MockHttpServletRequest.class)))
        .thenReturn(TestFactory.createAnyUser("any"));
    assertNotNull(signupCtrller.externalSignup(token, consentingRequest()).getData());
  }

  @Test
  public void busyPostSignupLoginKeepsTheAccountAndSendsTheUserToTheLoginPage() throws Exception {
    when(properties.isCloud()).thenReturn(true);
    when(verifier.verify(clientId, token)).thenReturn(Optional.of(createEXternalPRofile()));
    User saved = TestFactory.createAnyUser("any");
    when(policy.saveUser(any(User.class), any(MockHttpServletRequest.class))).thenReturn(saved);
    doThrow(new LoginVerificationBusyException("busy"))
        .when(signup)
        .postUserCreate(any(), any(), any());

    AjaxReturnObject<String> rc = signupCtrller.externalSignup(token, consentingRequest());

    assertEquals("/login?" + SignupController.ACCOUNT_CREATED_LOGIN_BUSY_PARAM, rc.getData());
    assertNull(rc.getError());
    verify(policy, times(1)).saveUser(any(User.class), any(MockHttpServletRequest.class));
    verify(signup, never()).getRedirect(any());

    doThrow(new IllegalStateException("other")).when(signup).postUserCreate(any(), any(), any());
    MockHttpServletRequest request = consentingRequest();
    assertThrows(IllegalStateException.class, () -> signupCtrller.externalSignup(token, request));
  }

  @Test
  public void existingUserReleasesTheEncodePermit() throws Exception {
    when(properties.isCloud()).thenReturn(true);
    when(verifier.verify(clientId, token)).thenReturn(Optional.of(createEXternalPRofile()));
    when(policy.saveUser(any(User.class), any(MockHttpServletRequest.class)))
        .thenThrow(new UserExistsException("exists"));
    MockHttpServletRequest request = consentingRequest();

    assertThrows(UserExistsException.class, () -> signupCtrller.externalSignup(token, request));

    assertTrue(encodeGate.tryAcquire());
  }

  @Test
  public void unverifiedTokenDoesNotTakeAnEncodePermit() throws Exception {
    when(properties.isCloud()).thenReturn(true);
    when(verifier.verify(clientId, token)).thenReturn(Optional.empty());
    signupCtrller.externalSignup(token, consentingRequest());

    assertTrue(encodeGate.tryAcquire());
  }
}
