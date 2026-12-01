package com.researchspace.webapp.controller;

import static com.researchspace.core.util.TransformerUtils.toList;
import static com.researchspace.service.IntegrationsHandler.DATAVERSE_APP_NAME;
import static com.researchspace.service.IntegrationsHandler.FIGSHARE_APP_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.model.User;
import com.researchspace.model.apps.App;
import com.researchspace.model.apps.AppConfigElement;
import com.researchspace.model.apps.AppConfigElementDescriptor;
import com.researchspace.model.apps.AppConfigElementSet;
import com.researchspace.model.apps.UserAppConfig;
import com.researchspace.model.dto.IntegrationInfo;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.repository.LinkedDMP;
import com.researchspace.model.repository.RepoUIConfigInfo;
import com.researchspace.repository.spi.RepositoryOperationResult;
import com.researchspace.repository.spi.properties.RepoProperty;
import com.researchspace.repository.spi.properties.StringRepoProperty;
import com.researchspace.service.IntegrationsHandler;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.RepositoryDepositHandler;
import com.researchspace.service.UserAppConfigManager;
import com.researchspace.service.UserManager;
import com.researchspace.service.impl.DMPUpdateHandler;
import com.researchspace.testutils.TestFactory;
import java.net.MalformedURLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.shiro.authz.AuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RepositoryConfigurationControllerTest {

  @Mock private RepositoryDepositHandler repositoryDepositHandler;
  @Mock private UserAppConfigManager appCfgMgr;
  @Mock private IntegrationsHandler integrationsHandler;
  @Mock private UserManager userManager;
  @Mock private IPermissionUtils permissionUtils;
  @Mock private DMPUpdateHandler dmpUpdateHandler;

  @InjectMocks private RepositoryConfigurationController repositoryConfigurationController;

  User exporter = null;

  @BeforeEach
  public void setUp() throws Exception {
    exporter = TestFactory.createAnyUser("anyUser");
    when(userManager.getAuthenticatedUserInSession()).thenReturn(exporter);
    repositoryConfigurationController.setMessageSource(
        new MessageSourceUtils(new JsonMessageSource()));
  }

  @Test
  void testRepositoryRejectsUnreadableConfigurationBeforeConnecting() {
    UserAppConfig appConfig = createValidDataverseApp();
    appConfig.setUser(TestFactory.createAnyUser("otherUser"));
    AppConfigElementSet configSet = appConfig.getAppConfigElementSets().iterator().next();
    when(appCfgMgr.findByAppConfigElementSetId(1L)).thenReturn(Optional.of(configSet));
    AuthorizationException denied = new AuthorizationException("No read permission");
    doThrow(denied)
        .when(permissionUtils)
        .assertIsPermitted(eq(appConfig), eq(PermissionType.READ), eq(exporter), anyString());

    AuthorizationException thrown =
        assertThrows(
            AuthorizationException.class,
            () -> repositoryConfigurationController.testRepository(1L));

    assertSame(denied, thrown);
    verifyNoInteractions(repositoryDepositHandler);
  }

  @Test
  void testRepositoryChecksReadPermissionBeforeConnecting() throws MalformedURLException {
    UserAppConfig appConfig = createValidDataverseApp();
    AppConfigElementSet configSet = appConfig.getAppConfigElementSets().iterator().next();
    when(appCfgMgr.findByAppConfigElementSetId(1L)).thenReturn(Optional.of(configSet));
    when(repositoryDepositHandler.testDataverseConnection(configSet))
        .thenReturn(new RepositoryOperationResult(true, "connected", null, null));

    assertEquals("Success! connected", repositoryConfigurationController.testRepository(1L));

    InOrder authorizationFirst = inOrder(permissionUtils, repositoryDepositHandler);
    authorizationFirst
        .verify(permissionUtils)
        .assertIsPermitted(eq(appConfig), eq(PermissionType.READ), eq(exporter), anyString());
    authorizationFirst.verify(repositoryDepositHandler).testDataverseConnection(configSet);
  }

  @Test
  void getOtherProperties() throws Exception {

    RepoProperty repoProperty = new StringRepoProperty("test", false, "testValue");
    RepoUIConfigInfo info = new RepoUIConfigInfo("A repo", null, null, toList(repoProperty));

    mockRepoConfigInfo(info);
    UserAppConfig appCfg = createValidDataverseApp();
    when(appCfgMgr.getByAppName("app.dataverse", exporter)).thenReturn(appCfg);
    IntegrationInfo datverseIntegrationInfo = createEnabledAvailableInfo(DATAVERSE_APP_NAME);
    addDataverseConfig(datverseIntegrationInfo);
    when(integrationsHandler.getIntegration(eq(exporter), eq(DATAVERSE_APP_NAME)))
        .thenReturn(datverseIntegrationInfo);

    List<RepoUIConfigInfo> activeRepos =
        repositoryConfigurationController.getAllActiveRepositories();
    assertThat(activeRepos).hasSize(1);
    assertEquals("test", activeRepos.get(0).getOtherProperties().get(0).getName());
  }

  @Test
  void getDataverseOptions() throws Exception {

    RepoUIConfigInfo info = new RepoUIConfigInfo("A repo", null, null, null);
    mockRepoConfigInfo(info);
    UserAppConfig appCfg = createValidDataverseApp();
    when(appCfgMgr.getByAppName("app.dataverse", exporter)).thenReturn(appCfg);
    IntegrationInfo datverseIntegrationInfo = createEnabledAvailableInfo(DATAVERSE_APP_NAME);
    addDataverseConfig(datverseIntegrationInfo);
    when(integrationsHandler.getIntegration(eq(exporter), eq(DATAVERSE_APP_NAME)))
        .thenReturn(datverseIntegrationInfo);

    List<RepoUIConfigInfo> activeRepos =
        repositoryConfigurationController.getAllActiveRepositories();
    assertThat(activeRepos).hasSize(1);
    assertThat(activeRepos.get(0).getOptions()).hasSize(1);
    Map<String, Object> dataverseUIConfigOptions = activeRepos.get(0).getOptions();
    Map<String, Object> configOptionsMap = (Map<String, Object>) dataverseUIConfigOptions.get("1");
    assertThat(configOptionsMap).hasSize(1);
    assertNull(configOptionsMap.get("metadataLanguages"));

    repositoryConfigurationController.setMetadataLanguagesMap(
        "[{\"title\": \"English\", \"locale\": \"en\"}, {\"title\": \"Hungarian\", \"locale\":"
            + " \"hu\"}]");
    activeRepos = repositoryConfigurationController.getAllActiveRepositories();
    assertThat(activeRepos).hasSize(1);
    assertThat(activeRepos.get(0).getOptions()).hasSize(1);
    dataverseUIConfigOptions = activeRepos.get(0).getOptions();
    configOptionsMap = (Map<String, Object>) dataverseUIConfigOptions.get("1");
    assertThat(configOptionsMap).hasSize(2);
    assertThat(configOptionsMap)
        .containsEntry(
            "metadataLanguages",
            List.of(
                Map.of("title", "English", "locale", "en"),
                Map.of("title", "Hungarian", "locale", "hu")));
  }

  // this test mocks out calls to underlying repositories and integrations
  @Test
  void getAllActiveReposDetectsAppConfigs() throws Exception {

    RepoProperty repoProperty = new StringRepoProperty("test", false, "testValue");
    RepoUIConfigInfo uiCfgInfo = new RepoUIConfigInfo("A repo", null, null, toList(repoProperty));

    Map<String, Object> options = new HashMap<>();
    options.put("op", "value");
    uiCfgInfo.setOptions(options);
    mockRepoConfigInfo(uiCfgInfo);
    setupApp();

    // this is inactive for dataverse - no items configured
    IntegrationInfo datverseIntegrationInfo = createEnabledAvailableInfo(DATAVERSE_APP_NAME);
    // initially inactive for figshare - not oauthconnec

    when(integrationsHandler.getIntegration(exporter, DATAVERSE_APP_NAME))
        .thenReturn(datverseIntegrationInfo);
    List<RepoUIConfigInfo> activeRepos =
        repositoryConfigurationController.getAllActiveRepositories();
    assertThat(activeRepos).isEmpty();

    addDataverseConfig(datverseIntegrationInfo);
    activeRepos = repositoryConfigurationController.getAllActiveRepositories();
    assertThat(activeRepos).hasSize(1);
  }

  private void setupApp() {
    UserAppConfig appCfg = createValidDataverseApp();
    when(appCfgMgr.getByAppName("app.dataverse", exporter)).thenReturn(appCfg);
  }

  private UserAppConfig createValidDataverseApp() {
    App app = new App("app.dataverse", "dataverse", true);
    UserAppConfig appCfg = new UserAppConfig(exporter, app, true);
    AppConfigElementSet s = new AppConfigElementSet();
    s.addConfigElement(new AppConfigElement(new AppConfigElementDescriptor()));
    appCfg.addConfigSet(s);
    return appCfg;
  }

  @Test
  void getAllActiveReposDetectsOAuthConnected() throws Exception {
    // initially inactive for figshare - not oauthconnec
    IntegrationInfo figshareIntegrationInfo = createEnabledAvailableInfo(FIGSHARE_APP_NAME);
    when(integrationsHandler.getIntegration(eq(exporter), anyString()))
        .thenAnswer(
            invocation ->
                FIGSHARE_APP_NAME.equals(invocation.getArgument(1))
                    ? figshareIntegrationInfo
                    : null);
    RepoUIConfigInfo uiCfgInfo =
        new RepoUIConfigInfo("A repo", null, null, Collections.emptyList());
    when(repositoryDepositHandler.getFigshareRepoUIConfigInfo(any(User.class)))
        .thenReturn(uiCfgInfo);
    assertThat(repositoryConfigurationController.getAllActiveRepositories()).hasSize(1);
    figshareIntegrationInfo.setOauthConnected(false);
    assertThat(repositoryConfigurationController.getAllActiveRepositories()).isEmpty();
  }

  private void mockUICfgInfo() throws MalformedURLException {
    RepoUIConfigInfo uiCfgInfo =
        new RepoUIConfigInfo("A repo", null, null, Collections.emptyList());
    mockRepoConfigInfo(uiCfgInfo);
  }

  private void mockRepoConfigInfo(RepoUIConfigInfo mockResult) throws MalformedURLException {
    when(repositoryDepositHandler.getDataverseRepoUIConfigInfo(
            any(AppConfigElementSet.class), any(User.class)))
        .thenReturn(mockResult);
  }

  private void addDataverseConfig(IntegrationInfo datverseIntegrationInfo) {
    // now set to be active (has >1 config set)
    Map<String, Object> config = new HashMap<>();
    config.put("1", new HashMap<>(Map.of("someKey", "someValue")));
    datverseIntegrationInfo.setOptions(config);
  }

  @Test
  void linkablePlansAreCopiedOntoEachRepository() throws MalformedURLException {
    givenDataverseActive();
    List<LinkedDMP> plans = List.of(new LinkedDMP(1L, "title1", "id1", "DMPTool", "OK"));
    when(dmpUpdateHandler.linkablePlans(exporter)).thenReturn(plans);

    List<RepoUIConfigInfo> activeRepos =
        repositoryConfigurationController.getAllActiveRepositories();

    assertThat(activeRepos).hasSize(1);
    assertEquals(plans, activeRepos.get(0).getLinkedDMPs());
  }

  @Test
  void failedPlanLookupStillListsTheRepositories() throws MalformedURLException {
    givenDataverseActive();
    when(dmpUpdateHandler.linkablePlans(exporter)).thenThrow(new IllegalStateException("db down"));

    List<RepoUIConfigInfo> activeRepos =
        repositoryConfigurationController.getAllActiveRepositories();

    assertThat(activeRepos).hasSize(1);
    assertNull(activeRepos.get(0).getLinkedDMPs());
  }

  @Test
  void plansAreNotLookedUpWithoutAnActiveRepository() throws MalformedURLException {
    when(integrationsHandler.getIntegration(eq(exporter), anyString())).thenReturn(null);

    assertThat(repositoryConfigurationController.getAllActiveRepositories()).isEmpty();
    verifyNoInteractions(dmpUpdateHandler);
  }

  private void givenDataverseActive() throws MalformedURLException {
    IntegrationInfo dataverse = createEnabledAvailableInfo(DATAVERSE_APP_NAME);
    dataverse.setOptions(new HashMap<>(Map.of("op", "value")));
    when(integrationsHandler.getIntegration(eq(exporter), anyString()))
        .thenAnswer(
            invocation -> DATAVERSE_APP_NAME.equals(invocation.getArgument(1)) ? dataverse : null);
    setupApp();
    mockUICfgInfo();
  }

  private IntegrationInfo createEnabledAvailableInfo(String name) {
    IntegrationInfo integrationInfo = new IntegrationInfo();
    integrationInfo.setAvailable(true);
    integrationInfo.setEnabled(true);
    integrationInfo.setName(name);
    integrationInfo.setOauthConnected(true);
    integrationInfo.setDisplayName("Display name");
    return integrationInfo;
  }
}
