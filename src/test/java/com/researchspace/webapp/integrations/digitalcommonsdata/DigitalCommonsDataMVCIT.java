package com.researchspace.webapp.integrations.digitalcommonsdata;

import static com.researchspace.service.IntegrationsHandler.DIGITAL_COMMONS_DATA_APP_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.researchspace.api.v1.controller.API_MVC_TestBase;
import com.researchspace.model.User;
import com.researchspace.model.oauth.UserConnection;
import com.researchspace.service.UserConnectionManager;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MvcResult;

@WebAppConfiguration
@EnabledIfSystemProperty(named = "digitalCommons.realConnectionTests", matches = "true")
public class DigitalCommonsDataMVCIT extends API_MVC_TestBase {

  private @Autowired UserConnectionManager userConnectionManager;
  private User user;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    user = createInitAndLoginAnyUser();
  }

  @Test
  public void testGetAccessToken() throws Exception {
    MvcResult result =
        mockMvc
            .perform(post("/apps/digitalcommonsdata/connect").principal(user::getUsername))
            .andExpect(status().is(302))
            .andReturn();

    assertThat(result.getResponse().getRedirectedUrl())
        .contains("https://auth.data.mendeley.com/oauth2/authorize?response_type=code");

    String accessToken =
        userConnectionManager
            .findByUserNameProviderName(user.getUsername(), DIGITAL_COMMONS_DATA_APP_NAME)
            .get()
            .getAccessToken();
    assertNotNull(accessToken);
    assertThat(accessToken).isNotBlank();
    assertEquals("TEMP", accessToken);
  }

  @Test
  public void testConnectController() throws Exception {
    MvcResult result =
        mockMvc
            .perform(post("/apps/digitalcommonsdata/connect").principal(user::getUsername))
            .andExpect(status().is(302))
            .andReturn();

    String redirectUrlString = result.getResponse().getRedirectedUrl();
    Map<String, String> parameters = getUrlQueryMap(redirectUrlString);

    assertNotNull(redirectUrlString);
    Optional<UserConnection> optUserConn =
        userConnectionManager.findByUserNameProviderName(
            user.getUsername(), DIGITAL_COMMONS_DATA_APP_NAME);
    assertThat(optUserConn).isPresent();
    assertThat(optUserConn.get().getSecret()).isNotBlank();
    result =
        mockMvc
            .perform(
                get("/apps/digitalcommonsdata/callback")
                    .param("code", parameters.get("code"))
                    .param("state", parameters.get("state"))
                    .principal(user::getUsername))
            .andExpect(status().is2xxSuccessful())
            .andReturn();
    redirectUrlString = result.getResponse().getForwardedUrl();

    // since there is no user login, the Mendeley end point returns an internal server error
    assertThat(redirectUrlString).contains("connect/connected");

    optUserConn =
        userConnectionManager.findByUserNameProviderName(
            user.getUsername(), DIGITAL_COMMONS_DATA_APP_NAME);
    assertThat(optUserConn).isPresent();
    assertThat(optUserConn.get().getSecret()).isNotBlank();

    // since there is no user login the token has not been updated
    assertThat(optUserConn.get().getAccessToken()).startsWith("TEMP");
  }

  public static Map<String, String> getUrlQueryMap(String query) {
    String[] params = query.split("&");
    Map<String, String> map = new HashMap<String, String>();

    for (String param : params) {
      String name = param.split("=")[0];
      String value = param.split("=")[1];
      map.put(name, value);
    }
    return map;
  }
}
