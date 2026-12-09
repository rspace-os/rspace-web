package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.apps.App;
import com.researchspace.model.apps.AppConfigElementSet;
import com.researchspace.model.apps.UserAppConfig;
import com.researchspace.model.oauth.UserConnection;
import com.researchspace.model.oauth.UserConnectionId;
import com.researchspace.model.repository.RepoUIConfigInfo;
import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.RepositoryConfigurer;
import com.researchspace.service.impl.RepositoryDepositHandlerImpl;
import com.researchspace.testutils.SystemPropertyTestFactory;
import com.researchspace.testutils.TestFactory;
import com.researchspace.webapp.controller.repositories.RSpaceRepoConnectionConfig;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
public class RepositoryDepositHandlerTest {
  private static final String DATAVERSE_REPOSITORY = "dataverseRepository";
  private static final String FIGSHARE_REPOSITORY = "figshareRepository";
  private @Mock UserManager userManager;
  private @Mock RepositoryFactory repoFactory;

  private @Mock UserConnectionManager connectionRepo;
  private @Mock IntegrationsHandler integrationsHandler;
  private @Mock IRepository aRepo;
  private @Mock RepositoryConfigurer repoConfigurer;
  private @Mock IRepositoryConfigFactory repositoryConfigFactory;

  static class RepositoryDepositHandlerImplTSS extends RepositoryDepositHandlerImpl {
    boolean connectionStateChecked;

    @Override
    protected void checkConnectionState(App app, User subject) {
      this.connectionStateChecked = true;
    }
  }

  static class RepositoryDepositHandlerImplUnconnectedHandlerTSS
      extends RepositoryDepositHandlerImpl {
    boolean connectionStateChecked;

    @Override
    protected void checkConnectionState(App app, User subject) {
      this.connectionStateChecked = true;
      throw new AppNotAuthorisedException("Fail");
    }
  }

  @InjectMocks RepositoryDepositHandlerImplTSS handler;

  @InjectMocks RepositoryDepositHandlerImplUnconnectedHandlerTSS unconnectedHandlerTSS;
  private User anyUser;

  @BeforeEach
  public void setUp() throws Exception {

    handler.setRepoFactory(repoFactory);
    unconnectedHandlerTSS.setRepoFactory(repoFactory);
    anyUser = TestFactory.createAnyUser("any");
  }

  @Test
  public void getConfigInfoHappyCase() throws MalformedURLException {
    UserAppConfig appCfg =
        SystemPropertyTestFactory.createAnyAppWithConfigElements(anyUser, App.APP_FIGSHARE);
    mockGetSessionUser();
    setUpRepoExpectations(FIGSHARE_REPOSITORY);
    //		Mockito.when(appCfg.getAppConfigElementSets());
    RepoUIConfigInfo returnedInfo =
        handler.getDataverseRepoUIConfigInfo(
            appCfg.getAppConfigElementSets().iterator().next(), anyUser);
    assertEquals(App.APP_FIGSHARE, returnedInfo.getRepoName());
    verifyConfigurerCalledOK(FIGSHARE_REPOSITORY);
  }

  @Test
  public void testGetDigitalCommonsDataConfigSuccessfully() throws MalformedURLException {
    UserAppConfig appCfg =
        SystemPropertyTestFactory.createAnyAppWithConfigElements(
            anyUser, App.APP_DIGITAL_COMMONS_DATA);
    mockGetSessionUser();
    String DIGITAL_COMMONS_DATA_REPO = "digitalCommonsDataRepository";
    setUpRepoExpectations(DIGITAL_COMMONS_DATA_REPO);

    RepoUIConfigInfo returnedInfo =
        handler.getDataverseRepoUIConfigInfo(
            appCfg.getAppConfigElementSets().iterator().next(), anyUser);
    assertEquals(App.APP_DIGITAL_COMMONS_DATA, returnedInfo.getRepoName());
    verifyConfigurerCalledOK(DIGITAL_COMMONS_DATA_REPO);
  }

  private void mockGetSessionUser() {
    when(userManager.getAuthenticatedUserInSession()).thenReturn(anyUser);
  }

  private void verifyConfigurerCalledOK(String repoName) {
    verify(repoFactory.getRepository(repoName)).getConfigurer(Mockito.any(RepositoryConfig.class));
  }

  private void setUpRepoExpectations(String repoName) throws MalformedURLException {
    when(repoFactory.getRepository(repoName)).thenReturn(aRepo);
    when(aRepo.getConfigurer(Mockito.any(RepositoryConfig.class))).thenReturn(repoConfigurer);
    when(repositoryConfigFactory.createRepositoryConfigFromAppCfg(
            Mockito.any(RSpaceRepoConnectionConfig.class), Mockito.any(User.class)))
        .thenReturn(new RepositoryConfig(new URL("http://somewhere.com"), "id", "pwd", ""));
  }

  @Test
  public void getSubjectsThrowsAppNotAuthExceptionIfNoAuthConnections() throws Exception {
    UserAppConfig appCfg =
        SystemPropertyTestFactory.createAnyAppWithConfigElements(anyUser, App.APP_FIGSHARE);
    App app = appCfg.getApp();
    mockGetSessionUser();
    var config = appCfg.getAppConfigElementSets().iterator().next();
    assertThrows(
        AppNotAuthorisedException.class,
        () -> unconnectedHandlerTSS.getDataverseRepoUIConfigInfo(config, anyUser));
  }

  @Test
  public void getSubjectsDoesntThrowExceptionIfAppNotRequiresAuth() throws MalformedURLException {
    UserAppConfig appCfg =
        SystemPropertyTestFactory.createAnyAppWithConfigElements(anyUser, App.APP_DATAVERSE);
    App app = appCfg.getApp();
    mockGetSessionUser();
    setUpRepoExpectations(DATAVERSE_REPOSITORY);
    handler.getDataverseRepoUIConfigInfo(
        appCfg.getAppConfigElementSets().iterator().next(), anyUser);
    verifyConfigurerCalledOK(DATAVERSE_REPOSITORY);
  }

  @Test
  public void dataverseConfigReadsTheApiKeyFromUserConnection() throws MalformedURLException {
    UserAppConfig appCfg =
        SystemPropertyTestFactory.createAnyAppWithConfigElements(anyUser, App.APP_DATAVERSE);
    AppConfigElementSet set = appCfg.getAppConfigElementSets().iterator().next();
    ReflectionTestUtils.setField(set, "id", 42L);
    UserConnection connection =
        new UserConnection(
            new UserConnectionId(anyUser.getUsername(), "DATAVERSE", "42"), "secret");
    when(connectionRepo.findByUserNameProviderName(anyUser.getUsername(), "DATAVERSE", "42"))
        .thenReturn(Optional.of(connection));
    mockGetSessionUser();
    setUpRepoExpectations(DATAVERSE_REPOSITORY);

    handler.getDataverseRepoUIConfigInfo(set, anyUser);

    ArgumentCaptor<RSpaceRepoConnectionConfig> config =
        ArgumentCaptor.forClass(RSpaceRepoConnectionConfig.class);
    verify(repositoryConfigFactory)
        .createRepositoryConfigFromAppCfg(config.capture(), Mockito.eq(anyUser));
    assertEquals("secret", config.getValue().getApiKey());
  }
}
