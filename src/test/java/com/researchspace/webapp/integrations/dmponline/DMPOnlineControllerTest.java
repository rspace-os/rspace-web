package com.researchspace.webapp.integrations.dmponline;

import static com.researchspace.service.IntegrationsHandler.DMPONLINE_APP_NAME;
import static com.researchspace.service.IntegrationsHandler.PROVIDER_USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.model.oauth.UserConnection;
import com.researchspace.model.oauth.UserConnectionId;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.rda.model.extras.DMPList;
import com.researchspace.service.DMPManager;
import com.researchspace.service.UserConnectionManager;
import com.researchspace.session.SessionAttributeUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import com.researchspace.webapp.controller.AjaxReturnObject;
import com.researchspace.webapp.integrations.helper.BaseOAuth2Controller.AccessToken;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.support.BindingAwareModelMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.view.RedirectView;

public class DMPOnlineControllerTest extends SpringTransactionalTest {

  @Autowired private DMPOnlineController dmpOnlineController;

  @Autowired private UserConnectionManager userConnectionManager;

  @Autowired private DMPManager dmpManager;

  @Value("${dmponline.client.id}")
  private String clientId;

  @Value("${dmponline.client.secret}")
  private String clientSecret;

  @Value("${dmponline.callback.base.url}")
  private String callbackBaseUrl;

  private @Autowired IPropertyHolder properties;

  private User testUser;
  private MockPrincipal principal;
  private static final String OTHER_USERNAME = "otherDmpUser";
  private static final String PLAN_URL = "https://dmponline.dmptest.dcc.ac.uk/api/v2/plans/3001";

  @Mock private RestTemplate restTemplate;

  @BeforeEach
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    dmpOnlineController.setRestTemplate(restTemplate);

    testUser = createAndSaveUserIfNotExists("testUser");
    initialiseContentWithEmptyContent(testUser);
    assertTrue(testUser.isContentInitialized());

    logoutAndLoginAs(testUser);
    principal = new MockPrincipal(testUser.getUsername());
  }

  @AfterEach
  public void tearDownConnection() {
    userConnectionManager.deleteByUserAndProvider(testUser.getUsername(), DMPONLINE_APP_NAME);
    userConnectionManager.deleteByUserAndProvider(OTHER_USERNAME, DMPONLINE_APP_NAME);
  }

  @Test
  public void testConnect() throws MalformedURLException {
    RedirectView result = dmpOnlineController.connect();

    UserConnection actualConnection = getUserConnection(testUser);
    assertThat(result.getUrl()).contains("dmponline.dmptest.dcc.ac.uk/oauth/authorize");
    assertNull(actualConnection);
  }

  @Test
  public void testCallback() throws IOException, URISyntaxException {
    dmpOnlineController.connect();
    UserConnection actualConnection = getUserConnection(testUser);
    String clientCode = "CODE_RETURNED_BY_CONNECT";

    Map<String, String> params =
        Map.of(
            "code",
            clientCode,
            "state",
            (String)
                SessionAttributeUtils.getSessionAttribute(SessionAttributeUtils.RS_OAUTH_STATE));

    AccessToken tokenObject = new AccessToken();
    tokenObject.setAccessToken("NEW_ACCESS_TOKEN");
    tokenObject.setRefreshToken("NEW_REFRESH_TOKEN");
    tokenObject.setExpiresIn(299L);

    HttpHeaders headers = new HttpHeaders();
    headers.add("Content-Type", "application/x-www-form-urlencoded");
    headers.add("Accept", "*/*");
    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
    MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
    formData.add("grant_type", "authorization_code");
    formData.add("code", clientCode);
    formData.add("redirect_uri", getCallbackUrl());
    formData.add("client_id", clientId);
    formData.add("client_secret", clientSecret);
    HttpEntity<MultiValueMap<String, String>> excpectedRequest =
        new HttpEntity<>(formData, headers);

    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token"),
            eq(HttpMethod.POST),
            eq(excpectedRequest),
            ArgumentMatchers.<Class<String>>any()))
        .thenReturn(new ResponseEntity(tokenObject, HttpStatus.OK));

    String result = dmpOnlineController.callback(params, new BindingAwareModelMap(), principal);
    actualConnection = getUserConnection(testUser);

    assertThat(result).contains("connected");
    assertEquals("DMPonline access token", actualConnection.getDisplayName());
    assertNotNull(actualConnection.getExpireTime());
    assertEquals("NEW_ACCESS_TOKEN", actualConnection.getAccessToken());
    assertEquals("NEW_REFRESH_TOKEN", actualConnection.getRefreshToken());
  }

  @Test
  public void testRefreshToken() {
    createExistingUserConnection();

    AccessToken refreshedTokenObject = new AccessToken();
    refreshedTokenObject.setAccessToken("NEW_ACCESS_TOKEN");
    refreshedTokenObject.setRefreshToken("NEW_REFRESH_TOKEN");
    refreshedTokenObject.setExpiresIn(299L);

    HttpHeaders headers = new HttpHeaders();
    headers.add("Content-Type", "application/x-www-form-urlencoded");
    headers.add("Accept", "*/*");
    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
    MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
    formData.add("grant_type", "refresh_token");
    formData.add("refresh_token", "REFRESH_TOKEN");
    formData.add("redirect_uri", getCallbackUrl());
    formData.add("client_id", clientId);
    formData.add("client_secret", clientSecret);
    HttpEntity<MultiValueMap<String, String>> excpectedRequest =
        new HttpEntity<>(formData, headers);

    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token"),
            eq(HttpMethod.POST),
            eq(excpectedRequest),
            ArgumentMatchers.<Class<String>>any()))
        .thenReturn(new ResponseEntity(refreshedTokenObject, HttpStatus.OK));

    String result = dmpOnlineController.refreshToken(new BindingAwareModelMap(), principal);
    UserConnection actualConnection = getUserConnection(testUser);

    assertThat(result).contains("connected");
    assertEquals("DMPonline refreshed access token", actualConnection.getDisplayName());
    assertNotNull(actualConnection.getExpireTime());
    assertEquals("NEW_ACCESS_TOKEN", actualConnection.getAccessToken());
    assertEquals("NEW_REFRESH_TOKEN", actualConnection.getRefreshToken());
  }

  @Test
  public void testConnectionIsAlive() {
    createExistingUserConnection();

    AccessToken connectionInfo = new AccessToken();
    connectionInfo.setExpiresIn(299L);

    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token/info"),
            eq(HttpMethod.GET),
            any(),
            ArgumentMatchers.<Class<String>>any()))
        .thenReturn(new ResponseEntity(connectionInfo, HttpStatus.OK));

    Boolean result = dmpOnlineController.isConnectionAlive(principal);
    assertTrue(result);
  }

  @Test
  public void testConnectionIsNotAlive() {
    // given: no user connection exists
    Boolean isConnectionAlive = dmpOnlineController.isConnectionAlive(principal);
    assertFalse(isConnectionAlive);

    // given: exception occurred while calling the end point
    createExistingUserConnection();

    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token/info"),
            eq(HttpMethod.DELETE),
            any(),
            ArgumentMatchers.<Class<String>>any()))
        .thenThrow(new HttpClientErrorException(HttpStatus.UNAUTHORIZED));

    isConnectionAlive = dmpOnlineController.isConnectionAlive(principal);
    assertFalse(isConnectionAlive);

    // given: the token expires in less than 120 seconds
    AccessToken connectionInfo = new AccessToken();
    connectionInfo.setExpiresIn(100L);

    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token/info"),
            eq(HttpMethod.GET),
            any(),
            ArgumentMatchers.<Class<String>>any()))
        .thenReturn(new ResponseEntity(connectionInfo, HttpStatus.OK));

    isConnectionAlive = dmpOnlineController.isConnectionAlive(principal);
    assertFalse(isConnectionAlive);
  }

  @Test
  public void importRejectsIdentifierThatIsNotAPlanUrl() throws Exception {
    createExistingUserConnection();
    AccessToken connectionInfo = new AccessToken();
    connectionInfo.setExpiresIn(299L);
    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token/info"),
            eq(HttpMethod.GET),
            any(),
            ArgumentMatchers.<Class<String>>any()))
        .thenReturn(new ResponseEntity(connectionInfo, HttpStatus.OK));

    AjaxReturnObject<JsonNode> result =
        dmpOnlineController.importDmp(
            "https://doi.org/10.48321/D1ABCD", "plan", new BindingAwareModelMap(), principal);

    assertNull(result.getData());
    assertThat(result.getError().getErrorMessages())
        .containsExactly("The plan identifier is not a DMPonline plan URL.");
    assertThat(dmpManager.findDMPsForUser(testUser)).isEmpty();
  }

  @Test
  public void reimportUpdatesThePlanInsteadOfAddingACopy() throws Exception {
    importPlans(testUser, PLAN_URL);
    Long firstId = dmpManager.findDMPsForUser(testUser).get(0).getId();

    importPlans(testUser, PLAN_URL);

    assertThat(dmpManager.findDMPsForUser(testUser))
        .extracting(DMPUser::getId)
        .containsExactly(firstId);
  }

  @Test
  public void twoUsersImportingThePlanEachGetTheirOwnCopy() throws Exception {
    User other = createAndSaveUserIfNotExists(OTHER_USERNAME);
    initialiseContentWithEmptyContent(other);

    importPlans(testUser, PLAN_URL);
    importPlans(other, PLAN_URL);
    importPlans(testUser, PLAN_URL);

    assertThat(dmpManager.findDMPsForUser(testUser)).hasSize(1);
    assertThat(dmpManager.findDMPsForUser(other)).hasSize(1);
  }

  @Test
  public void reimportUpdatesPlanSavedWithItsUrlAsId() throws Exception {
    DMPUser legacy = savePlan(PLAN_URL, DMPSource.UNKNOWN);

    importPlans(testUser, PLAN_URL);

    assertThat(dmpManager.findDMPsForUser(testUser))
        .extracting(DMPUser::getId)
        .containsExactly(legacy.getId());
    assertEquals("3001", legacy.getDmpId());
    assertEquals(DMPSource.DMP_ONLINE, legacy.getSource());
  }

  @Test
  public void planFromAnotherPlatformWithTheSameIdIsLeftAlone() throws Exception {
    DMPUser dmpToolPlan = savePlan("3001", DMPSource.DMP_TOOL);

    importPlans(testUser, PLAN_URL);

    assertThat(dmpManager.findDMPsForUser(testUser))
        .extracting(DMPUser::getSource)
        .containsExactlyInAnyOrder(DMPSource.DMP_TOOL, DMPSource.DMP_ONLINE);
    assertEquals(DMPSource.DMP_TOOL, dmpToolPlan.getSource());
    assertNull(dmpToolPlan.getDmpDownloadFile());
  }

  private void importPlans(User user, String... planUrls) throws Exception {
    logoutAndLoginAs(user);
    if (dmpOnlineController.getExistingUserConnection(user.getUsername()).isEmpty()) {
      createExistingUserConnection(user);
    }
    AccessToken connectionInfo = new AccessToken();
    connectionInfo.setExpiresIn(299L);
    when(restTemplate.exchange(
            eq("https://dmponline.dmptest.dcc.ac.uk/oauth/token/info"),
            eq(HttpMethod.GET),
            any(),
            ArgumentMatchers.<Class<String>>any()))
        .thenReturn(new ResponseEntity(connectionInfo, HttpStatus.OK));
    DMPOnlineProvider realProvider =
        (DMPOnlineProvider) ReflectionTestUtils.getField(dmpOnlineController, "dmpOnlineProvider");
    DMPOnlineProvider provider = mock(DMPOnlineProvider.class);
    when(provider.getPlanByUrlId(anyString(), anyString()))
        .thenAnswer(invocation -> planList(invocation.getArgument(0)));
    ReflectionTestUtils.setField(dmpOnlineController, "dmpOnlineProvider", provider);
    try {
      for (String planUrl : planUrls) {
        dmpOnlineController.importDmp(
            planUrl,
            "plan.json",
            new BindingAwareModelMap(),
            new MockPrincipal(user.getUsername()));
      }
    } finally {
      ReflectionTestUtils.setField(dmpOnlineController, "dmpOnlineProvider", realProvider);
    }
  }

  private DMPUser savePlan(String planUrl, DMPSource source) {
    return dmpManager.save(
        new DMPUser(testUser, new DmpDto(planUrl, "Existing plan", source, null, null)));
  }

  private DMPList planList(String planUrl) throws IOException {
    return new ObjectMapper()
        .readValue(
            "{\"items\":[{\"dmp\":{\"title\":\"Existing plan\",\"dmp_id\":{\"type\":\"url\","
                + "\"identifier\":\""
                + planUrl
                + "\"}}}]}",
            DMPList.class);
  }

  @Test
  public void testDisconnect() {
    dmpOnlineController.disconnect(principal);

    UserConnection actualConnection = getUserConnection(testUser);
    assertNull(actualConnection);
  }

  @Test
  public void testGetUserConnectionSucceed() {
    createExistingUserConnection();

    UserConnection actualConnection =
        dmpOnlineController.getExistingUserConnection(testUser.getUsername()).orElseGet(null);

    assertNotNull(actualConnection);
    assertEquals("ACCESS_TOKEN", actualConnection.getAccessToken());
    assertEquals("REFRESH_TOKEN", actualConnection.getRefreshToken());
    assertThat(actualConnection.getExpireTime()).hasToString("299");
    assertEquals("DMPonline access token", actualConnection.getDisplayName());
  }

  @Test
  public void testGetUserConnectionFails() {
    UserConnection actualConnection =
        dmpOnlineController.getExistingUserConnection("wrong_username").orElse(null);
    assertNull(actualConnection);
  }

  private UserConnection createExistingUserConnection() {
    return createExistingUserConnection(testUser);
  }

  private UserConnection createExistingUserConnection(User user) {
    UserConnection actualConnection = new UserConnection();
    actualConnection.setId(
        new UserConnectionId(user.getUsername(), DMPONLINE_APP_NAME, PROVIDER_USER_ID));
    actualConnection.setAccessToken("ACCESS_TOKEN");
    actualConnection.setRefreshToken("REFRESH_TOKEN");
    actualConnection.setExpireTime(299L);
    actualConnection.setDisplayName("DMPonline access token");
    userConnectionManager.save(actualConnection);
    return actualConnection;
  }

  private UserConnection getUserConnection(User user) {
    return userConnectionManager
        .findByUserNameProviderName(user.getUsername(), DMPONLINE_APP_NAME)
        .orElse(null);
  }

  @NotNull
  private String getCallbackUrl() {
    String base = "";
    if (StringUtils.isBlank(this.callbackBaseUrl)) {
      base = this.properties.getServerUrl();
    } else {
      base = this.callbackBaseUrl;
    }
    return base + "/apps/dmponline/callback";
  }
}
