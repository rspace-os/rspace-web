package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.RollingFileAppender;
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

  private static final String AUDIT_TRAIL_LOGGER =
      "com.researchspace.model.audittrail.AuditTrailService";

  /** A logger with no configuration of its own, so it only reaches the root logger. */
  private static final String ROOT_ONLY_LOGGER = "log4j2-config-test.root";

  /** A logger routed to each gzip-rolled appender, mapped to that appender's name and file. */
  private static final Map<String, String[]> GZIP_ROLLED_LOGGERS =
      Map.of(
          "com.researchspace.webapp.controller.LoggingInterceptor",
          new String[] {"HttpRequestLogger", "httpRequests.log"},
          "com.researchspace.api.v1.service.impl.ApiRequestLogger",
          new String[] {"ApiRequestLogAppender", "ApiRequests.txt"},
          ROOT_ONLY_LOGGER,
          new String[] {"ROOT_LOGGER", "error.log"},
          "com.researchspace.model.permissions.SecurityLogger",
          new String[] {"SecurityEventLogAppender", "SecurityEvents.txt"},
          "com.researchspace.webapp.controller.PerformanceLoggingInterceptor",
          new String[] {"SlowRequestsLogAppender", "SlowRequests.txt"},
          "com.researchspace.service.impl.FailedEmailLogger",
          new String[] {"FailedEmailLogAppender", "emailErrors.txt"});

  private static final long ROLLOVER_TIMEOUT_MILLIS = 10_000;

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
  void rolledFilesAreGzippedExceptAuditTrail() throws Exception {
    for (Map.Entry<String, String[]> entry : GZIP_ROLLED_LOGGERS.entrySet()) {
      String loggerName = entry.getKey();
      String appenderName = entry.getValue()[0];
      String fileName = entry.getValue()[1];
      context.getLogger(loggerName).error(marker(loggerName));
      roll(appenderName);

      Path rolled = logDir.resolve(fileName + ".1.gz");
      // the plain .1 file is removed once compression has finished
      waitFor(() -> Files.exists(rolled) && !Files.exists(logDir.resolve(fileName + ".1")));
      assertThat(gunzip(rolled)).contains(marker(loggerName));
    }

    context.getLogger(AUDIT_TRAIL_LOGGER).info(marker(AUDIT_TRAIL_LOGGER));
    roll("auditTrailLogger");
    Path rolledAudit = logDir.resolve("RSLogs.txt.1");
    waitFor(() -> Files.exists(rolledAudit));
    assertThat(Files.readString(rolledAudit)).contains(marker(AUDIT_TRAIL_LOGGER));
    assertFalse(Files.exists(logDir.resolve("RSLogs.txt.1.gz")));
  }

  private void roll(String appenderName) {
    RollingFileAppender appender = context.getConfiguration().getAppender(appenderName);
    appender.getManager().rollover();
  }

  private static void waitFor(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.currentTimeMillis() + ROLLOVER_TIMEOUT_MILLIS;
    while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
      Thread.sleep(50);
    }
    assertTrue(condition.getAsBoolean(), "rollover did not finish in time");
  }

  private static String gunzip(Path file) throws IOException {
    try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String marker(String loggerName) {
    return "s8-marker-" + loggerName;
  }
}
