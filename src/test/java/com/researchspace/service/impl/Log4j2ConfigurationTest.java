package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.xml.XmlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Loads the production log4j2.xml explicitly, since tests otherwise run with log4j2-dev.xml, and
 * checks which files each dedicated logger writes to.
 */
class Log4j2ConfigurationTest {

  private static final String LOGGING_DIR_PROPERTY = "loggingDirectory";
  private static final String ERROR_LOG = "error.log";

  /** Dedicated loggers that must not also write to error.log, mapped to their own file. */
  private static final Map<String, String> NON_ADDITIVE_LOGGERS =
      Map.of(
          "com.researchspace.webapp.controller.LoggingInterceptor", "httpRequests.log",
          "com.researchspace.api.v1.service.impl.ApiRequestLogger", "ApiRequests.txt",
          "com.researchspace.model.audittrail.AuditTrailService", "RSLogs.txt",
          "com.researchspace.webapp.controller.PerformanceLoggingInterceptor", "SlowRequests.txt");

  private static final String FAILED_EMAIL_LOGGER =
      "com.researchspace.service.impl.FailedEmailLogger";

  @TempDir Path logDir;
  private String previousLoggingDir;
  private LoggerContext context;

  @BeforeEach
  void startProductionConfiguration() throws IOException {
    previousLoggingDir = System.getProperty(LOGGING_DIR_PROPERTY);
    System.setProperty(LOGGING_DIR_PROPERTY, logDir.toString());
    context = new LoggerContext("log4j2-config-test");
    ConfigurationSource source =
        ConfigurationSource.fromResource("log4j2.xml", getClass().getClassLoader());
    context.start(new XmlConfiguration(context, source));
  }

  @AfterEach
  void restore() {
    if (context.isStarted()) {
      context.stop();
    }
    if (previousLoggingDir == null) {
      System.clearProperty(LOGGING_DIR_PROPERTY);
    } else {
      System.setProperty(LOGGING_DIR_PROPERTY, previousLoggingDir);
    }
  }

  @Test
  void dedicatedLoggersDoNotWriteToErrorLog() {
    // slow requests are logged at WARN, which must not reach error.log either
    NON_ADDITIVE_LOGGERS
        .keySet()
        .forEach(name -> context.getLogger(name).log(Level.WARN, marker(name)));
    context.getLogger(FAILED_EMAIL_LOGGER).warn(marker(FAILED_EMAIL_LOGGER));
    context.stop();

    String errorLog = read(ERROR_LOG);
    NON_ADDITIVE_LOGGERS.forEach(
        (name, file) -> {
          assertThat(errorLog).doesNotContain(marker(name));
          assertThat(read(file)).contains(marker(name));
        });
    // failed emails stay additive so admins see them in the error log page
    assertThat(read("emailErrors.txt")).contains(marker(FAILED_EMAIL_LOGGER));
    assertThat(errorLog).contains(marker(FAILED_EMAIL_LOGGER));
  }

  @Test
  void loggingInitializerLinesAppearOnceInErrorLog() {
    String name = LoggingInitializer.class.getName();
    context.getLogger(name).info(marker(name));
    context.stop();

    assertEquals(1, StringUtils.countMatches(read(ERROR_LOG), marker(name)));
  }

  private static String marker(String loggerName) {
    return "s8-marker-" + loggerName;
  }

  private String read(String fileName) {
    try {
      return Files.readString(logDir.resolve(fileName));
    } catch (IOException e) {
      throw new IllegalStateException("Could not read " + fileName, e);
    }
  }
}
