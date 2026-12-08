package com.axiope.webapp.taglib;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Guards the render cost of the default SiteMesh decorator, which wraps every legacy page: no
 * unminified Bootstrap, no fade-in delay, and no extra request on every page load.
 */
class DefaultDecoratorTest {

  private static final Path DECORATOR = Path.of("src/main/webapp/WEB-INF/decorators/default.jsp");

  private String decorator;

  @BeforeEach
  void readDecorator() throws IOException {
    decorator = Files.readString(DECORATOR);
  }

  @Test
  void decoratorLoadsMinifiedBootstrap() {
    assertTrue(decorator.contains("bootstrap/dist/js/bootstrap.min.js"));
    assertFalse(decorator.contains("bootstrap/dist/js/bootstrap.js'"));
  }

  @Test
  void pageIsShownWithoutFade() {
    assertFalse(decorator.contains("fadeIn("));
  }

  @Test
  void decoratorMakesNoDeploymentPropertyRequest() {
    assertFalse(decorator.contains("deploymentproperties/ajax/property"));
  }
}
