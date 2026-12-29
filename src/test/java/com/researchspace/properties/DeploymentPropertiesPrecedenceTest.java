package com.researchspace.properties;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.testutils.WithSpringContext;
import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

@WithSpringContext
@ContextConfiguration(locations = "classpath:applicationContext-resources.xml")
class DeploymentPropertiesPrecedenceTest {

  @Autowired private ConfigurableApplicationContext context;

  @Test
  void defaultDeploymentValueWinsOverInlineDefault() throws IOException {
    Properties defaults = load("deployments/defaultDeployment.properties");
    assertAll(
        defaults.stringPropertyNames().stream()
            .map(
                key ->
                    (Executable)
                        () ->
                            assertEquals(
                                resolve("${" + key + "}"),
                                resolve("${" + key + ":inline-default}"),
                                key)));
  }

  @Test
  void deploymentPropertiesOverrideDefaultDeployment() throws IOException {
    Properties deployment = load("deployments/dev/deployment.properties");
    assertAll(
        deployment.stringPropertyNames().stream()
            .filter(key -> !deployment.getProperty(key).contains("${"))
            // -D options and environment variables beat the files, e.g. jdbc.url from
            // TestDatabaseExtension
            .filter(key -> !context.getEnvironment().containsProperty(key))
            .map(
                key ->
                    (Executable)
                        () ->
                            assertEquals(
                                deployment.getProperty(key),
                                resolve("${" + key + ":inline-default}"),
                                key)));
  }

  @Nested
  @TestPropertySource(properties = "slow.request.time=1")
  class EnvironmentOverride {

    @Autowired private ConfigurableApplicationContext context;

    @Test
    void environmentValueWinsOverPropertyFiles() {
      assertEquals(
          "1",
          context.getBeanFactory().resolveEmbeddedValue("${slow.request.time:inline-default}"));
    }
  }

  private static Properties load(String classpathLocation) throws IOException {
    return PropertiesLoaderUtils.loadProperties(new ClassPathResource(classpathLocation));
  }

  private String resolve(String placeholder) {
    return context.getBeanFactory().resolveEmbeddedValue(placeholder);
  }
}
