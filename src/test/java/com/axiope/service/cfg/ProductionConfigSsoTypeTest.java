package com.axiope.service.cfg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.core.testutil.StringAppenderForTestLogging;
import com.researchspace.model.permissions.SecurityLogger;
import com.researchspace.webapp.filter.RemoteUserRetrievalPolicy;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter.Result;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.filter.ThresholdFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.support.TestPropertySourceUtils;

class ProductionConfigSsoTypeTest {

  @ParameterizedTest
  @CsvSource({
    "SAML, SAMLRemoteUserPolicy",
    "saml, SAMLRemoteUserPolicy",
    "openid, OpenIdRemoteUserPolicy",
    "OpenID, OpenIdRemoteUserPolicy",
    "TEST, MockRemoteUserPolicy",
    "test, MockRemoteUserPolicy"
  })
  void supportedTypeSelectsItsPolicyInAnyCase(String ssoType, String expectedPolicy) {
    for (boolean standalone : new boolean[] {true, false}) {
      RemoteUserRetrievalPolicy policy =
          configFor(ssoType, standalone, "sysadmin1").remoteUserRetrievalPolicy();

      assertEquals(expectedPolicy, policy.getClass().getSimpleName());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"EASE", "SMAL", "SAML ", "oidc"})
  void anyOtherTypeStopsStartupOnEveryInstall(String ssoType) {
    assertStartupFails(ssoType, true);
    assertStartupFails(ssoType, false);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  "})
  void emptyTypeStopsStartupOfAnSsoInstall(String ssoType) {
    assertStartupFails(ssoType, false);
  }

  private void assertStartupFails(String ssoType, boolean standalone) {
    ProductionConfig config = configFor(ssoType, standalone, "");

    IllegalStateException failure =
        assertThrows(IllegalStateException.class, config::remoteUserRetrievalPolicy);

    assertThat(failure.getMessage())
        .contains("deployment.sso.type", "'" + ssoType + "'", "SAML", "openid")
        .doesNotContain("TEST");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  "})
  void emptyTypeOnAStandaloneInstallNeverReportsARemoteUser(String ssoType) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("REMOTE_USER", "user1a");
    request.setRemoteUser("user1a");

    RemoteUserRetrievalPolicy policy = configFor(ssoType, true, "").remoteUserRetrievalPolicy();

    assertNull(policy.getRemoteUser(request));
  }

  @Test
  void testTypeOnAnSsoInstallWarnsInBothLogsNamingTheAccount() {
    StartupLogs logs = startupLogs("TEST", false, "sysadmin1");

    assertThat(logs.security())
        .contains(
            "deployment.sso.type is TEST",
            "every visitor is logged in as 'sysadmin1' (mock.remote.username)");
    List<String> block = logs.regular().strip().lines().toList();
    assertThat(block).hasSize(3);
    assertThat(block.get(0)).matches("\\*{50,}");
    assertEquals(logs.security(), block.get(1));
    assertThat(block.get(2)).matches("\\*{50,}");
  }

  @Test
  void testTypeWithoutAnAccountWarnsThatNoneIsSet() {
    StartupLogs logs = startupLogs("TEST", false, "");

    assertThat(logs.security()).contains("TEST", "mock.remote.username is not set");
    assertThat(logs.regular()).contains("***", logs.security());
  }

  @ParameterizedTest
  @CsvSource({"TEST,true", "SAML,false", "openid,false", "'',true"})
  void otherStartsLogNoWarning(String ssoType, boolean standalone) {
    StartupLogs logs = startupLogs(ssoType, standalone, "sysadmin1");

    assertThat(logs.security()).isEmpty();
    assertThat(logs.regular()).isEmpty();
  }

  private ProductionConfig configFor(
      String ssoType, boolean standalone, String mockRemoteUsername) {
    Map<String, Object> properties =
        Map.of(
            "deployment.sso.type", ssoType,
            "deployment.standalone", standalone,
            "mock.remote.username", mockRemoteUsername);
    try (var context = new AnnotationConfigApplicationContext()) {
      TestPropertySourceUtils.addPropertiesFilesToEnvironment(
          context, "classpath:deployments/defaultDeployment.properties");
      context
          .getEnvironment()
          .getPropertySources()
          .addFirst(new MapPropertySource("deployment", properties));
      context.register(DeploymentPropertyConfig.class);
      context.refresh();
      ProductionConfig config = new ProductionConfig();
      config.deploymentPropertyConfig = context.getBean(DeploymentPropertyConfig.class);
      // injects @Value fields only, so new @Autowired dependencies don't break this test
      AutowiredAnnotationBeanPostProcessor values = new AutowiredAnnotationBeanPostProcessor();
      values.setAutowiredAnnotationType(Value.class);
      values.setBeanFactory(context.getBeanFactory());
      values.processInjection(config);
      return config;
    }
  }

  private record StartupLogs(String regular, String security) {}

  private StartupLogs startupLogs(String ssoType, boolean standalone, String mockRemoteUsername) {
    ProductionConfig config = configFor(ssoType, standalone, mockRemoteUsername);
    Logger regularLog = (Logger) LogManager.getLogger(BaseConfig.class);
    Logger securityLog = (Logger) LogManager.getLogger(SecurityLogger.class);
    StringAppenderForTestLogging regular = startedWarningAppender();
    StringAppenderForTestLogging security = startedWarningAppender();
    regularLog.addAppender(regular);
    securityLog.addAppender(security);
    try {
      config.remoteUserRetrievalPolicy();
    } finally {
      regularLog.removeAppender(regular);
      securityLog.removeAppender(security);
    }
    return new StartupLogs(regular.logContents, security.logContents);
  }

  private StringAppenderForTestLogging startedWarningAppender() {
    StringAppenderForTestLogging appender = new StringAppenderForTestLogging();
    appender.addFilter(ThresholdFilter.createFilter(Level.WARN, Result.ACCEPT, Result.DENY));
    appender.start();
    return appender;
  }
}
