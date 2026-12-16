package com.researchspace.properties;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.support.GenericXmlApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

class DeploymentPropertiesPrecedenceTest {

  private static GenericXmlApplicationContext context;
  private static ConfigurableBeanFactory beanFactory;

  @BeforeAll
  static void loadPropertyPlaceholders() {
    context = new GenericXmlApplicationContext("classpath:applicationContext-resources.xml");
    beanFactory = context.getBeanFactory();
  }

  @AfterAll
  static void close() {
    context.close();
  }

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

  private static Properties load(String classpathLocation) throws IOException {
    return PropertiesLoaderUtils.loadProperties(new ClassPathResource(classpathLocation));
  }

  private static String resolve(String placeholder) {
    return beanFactory.resolveEmbeddedValue(placeholder);
  }
}
