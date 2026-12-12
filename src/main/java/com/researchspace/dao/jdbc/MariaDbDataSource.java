package com.researchspace.dao.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.dbcp2.BasicDataSource;
import org.mariadb.jdbc.Driver;

/**
 * Connection pool for the MariaDB Connector/J driver that keeps the connection behaviour of the
 * MySQL Connector/J settings existing deployments carry in their <code>deployment.properties</code>
 * :
 *
 * <ul>
 *   <li><code>jdbc:mysql:</code> URLs and MySQL driver class names are rewritten, with a
 *       deprecation warning.
 *   <li>MySQL TLS options are translated. With no TLS option at all, the connection is encrypted
 *       whenever the server offers TLS, as MySQL Connector/J's default <code>PREFERRED</code> mode
 *       did; MariaDB Connector/J would otherwise connect unencrypted.
 *   <li>Loading local files (<code>LOAD DATA LOCAL INFILE</code>) stays off unless configured, as
 *       it was with MySQL Connector/J.
 * </ul>
 *
 * Options are read from both the URL and <code>jdbc.connectionProperties</code> and resolved the
 * way MySQL Connector/J resolved them. A <code>jdbc:mariadb:</code> URL was written for MariaDB
 * Connector/J, so its native options (<code>sslMode</code>, <code>allowLocalInfile</code>) follow
 * MariaDB's rules instead. The result is written back where the option was found, so the MariaDB
 * driver, which lets URL options override properties, sees no conflicting copy.
 *
 * <p>Kept out of {@code com.researchspace.dao} itself, whose public methods {@code
 * ServiceLoggerAspct} advises: the pool would be replaced by a JDK proxy.
 */
@Slf4j
public class MariaDbDataSource extends BasicDataSource {

  static final String MARIADB_DRIVER = "org.mariadb.jdbc.Driver";
  private static final String MYSQL_SCHEME = "jdbc:mysql:";
  private static final String MARIADB_SCHEME = "jdbc:mariadb:";
  private static final List<String> TLS_OPTIONS =
      List.of("sslMode", "useSSL", "requireSSL", "verifyServerCertificate");
  private static final String LOCAL_INFILE = "allowLocalInfile";
  private static final String MYSQL_LOCAL_INFILE = "allowLoadLocalInfile";
  private static final String NO_SERVER_TLS = "ssl not enabled in the server";

  // BasicDataSource keeps its connection properties package-private, so track them here
  private final Properties configured = new Properties();
  private volatile boolean optionsResolved;
  private boolean mysqlUrl;

  /** Returns the URL with a deprecated <code>jdbc:mysql:</code> scheme replaced. */
  public static String toMariaDbScheme(String url) {
    if (url != null && url.startsWith(MYSQL_SCHEME)) {
      return MARIADB_SCHEME + url.substring(MYSQL_SCHEME.length());
    }
    return url;
  }

  @Override
  public synchronized void setUrl(String url) {
    if (url != null && url.startsWith(MYSQL_SCHEME)) {
      // don't log the URL itself, it may contain credentials
      log.warn(
          "jdbc.url uses the deprecated '{}' scheme; change it to '{}'."
              + " Support for '{}' will be removed in a future release.",
          MYSQL_SCHEME,
          MARIADB_SCHEME,
          MYSQL_SCHEME);
    }
    mysqlUrl = url != null && url.startsWith(MYSQL_SCHEME);
    super.setUrl(toMariaDbScheme(url));
  }

  @Override
  public synchronized void setDriverClassName(String driverClassName) {
    if ("com.mysql.cj.jdbc.Driver".equals(driverClassName)
        || "com.mysql.jdbc.Driver".equals(driverClassName)) {
      log.warn(
          "jdbc.driverClassName '{}' is no longer bundled with RSpace, using '{}' instead."
              + " Remove the jdbc.driverClassName setting from deployment.properties.",
          driverClassName,
          MARIADB_DRIVER);
      driverClassName = MARIADB_DRIVER;
    }
    super.setDriverClassName(driverClassName);
  }

  @Override
  public void setConnectionProperties(String connectionProperties) {
    super.setConnectionProperties(connectionProperties);
    // same "key=value;key=value" format BasicDataSource parses
    configured.clear();
    for (String entry : connectionProperties.split(";")) {
      if (!entry.isEmpty()) {
        int eq = entry.indexOf('=');
        configured.setProperty(
            eq > 0 ? entry.substring(0, eq) : entry, eq > 0 ? entry.substring(eq + 1) : "");
      }
    }
  }

  @Override
  public void addConnectionProperty(String name, String value) {
    super.addConnectionProperty(name, value);
    configured.setProperty(name, value);
  }

  @Override
  public void removeConnectionProperty(String name) {
    super.removeConnectionProperty(name);
    configured.remove(name);
  }

  @Override
  protected DataSource createDataSource() throws SQLException {
    if (!optionsResolved) {
      synchronized (this) {
        if (!optionsResolved) {
          resolveOptions();
          optionsResolved = true;
        }
      }
    }
    return super.createDataSource();
  }

  private void resolveOptions() throws SQLException {
    UrlQuery url = UrlQuery.parse(getUrl());
    Map<String, String> properties = new LinkedHashMap<>();
    configured.stringPropertyNames().forEach(k -> properties.put(k, configured.getProperty(k)));

    String sslMode = translateLegacyOptions(url, properties, mysqlUrl);

    String resolvedUrl = url.toUrl();
    if (!resolvedUrl.equals(getUrl())) {
      super.setUrl(resolvedUrl);
    }
    configured.stringPropertyNames().stream()
        .filter(k -> !properties.containsKey(k))
        .forEach(this::removeConnectionProperty);
    properties.forEach(this::addConnectionProperty);

    if (sslMode == null) {
      sslMode = preferTls();
      addConnectionProperty("sslMode", sslMode);
      log.info(
          "No database TLS mode set; using sslMode={} because the server {}."
              + " Set sslMode explicitly to choose.",
          sslMode,
          "trust".equals(sslMode) ? "offers TLS" : "does not offer TLS");
    }
  }

  /**
   * Rewrites MySQL Connector/J options in the URL query and connection properties to MariaDB
   * Connector/J options with the same meaning, and turns off loading local files unless it is
   * configured.
   *
   * @param mysqlUrl whether the URL had the <code>jdbc:mysql:</code> scheme
   * @return the <code>sslMode</code> now set, or null if none is: MySQL's <code>PREFERRED</code>,
   *     which MariaDB Connector/J does not have
   */
  static String translateLegacyOptions(
      UrlQuery url, Map<String, String> properties, boolean mysqlUrl) throws SQLException {
    boolean legacy =
        url.has(MYSQL_LOCAL_INFILE)
            || find(properties, MYSQL_LOCAL_INFILE) != null
            || TLS_OPTIONS.stream()
                .filter(k -> !"sslMode".equals(k))
                .anyMatch(k -> url.has(k) || find(properties, k) != null)
            || "PREFERRED".equalsIgnoreCase(sslModeValue(url, properties, mysqlUrl));
    if (legacy) {
      log.warn(
          "Database connection options use MySQL Connector/J names or values;"
              + " update them as described in Migrating-RSpace-to-MariaDB-Connector-J.md.");
    }

    warnMisspelt(url, properties, mysqlUrl);

    String localInfile =
        url.hasMariaDb(LOCAL_INFILE) || find(properties, LOCAL_INFILE) != null
            ? null
            : String.valueOf(
                mysqlBoolean(
                    MYSQL_LOCAL_INFILE, mysqlValue(url, properties, MYSQL_LOCAL_INFILE), false));
    replace(url, properties, List.of(MYSQL_LOCAL_INFILE), LOCAL_INFILE, localInfile);

    String sslMode = mysqlSslMode(url, properties, mysqlUrl);
    replace(url, properties, TLS_OPTIONS, "sslMode", sslMode);
    return sslMode;
  }

  /**
   * The TLS mode MySQL Connector/J 8 would use, as a MariaDB <code>sslMode</code>; null for <code>
   * PREFERRED</code>. An explicit <code>sslMode</code> wins over the legacy flags, and MySQL names
   * such as <code>REQUIRED</code> are aliases in MariaDB Connector/J.
   */
  private static String mysqlSslMode(UrlQuery url, Map<String, String> properties, boolean mysqlUrl)
      throws SQLException {
    String sslMode = sslModeValue(url, properties, mysqlUrl);
    if (sslMode != null) {
      return "PREFERRED".equalsIgnoreCase(sslMode) ? null : sslMode;
    }
    String useSsl = mysqlValue(url, properties, "useSSL");
    String verify = mysqlValue(url, properties, "verifyServerCertificate");
    String require = mysqlValue(url, properties, "requireSSL");
    if (!mysqlBoolean("useSSL", useSsl, true)) {
      return "disable";
    }
    if (mysqlBoolean("verifyServerCertificate", verify, false)) {
      return "verify-ca";
    }
    if (mysqlBoolean("requireSSL", require, false)) {
      return "trust";
    }
    return null;
  }

  /**
   * MySQL Connector/J lets connection properties override URL options, and matches these option
   * names exactly.
   */
  private static String mysqlValue(UrlQuery url, Map<String, String> properties, String key) {
    return properties.containsKey(key) ? properties.get(key) : url.lastMysql(key);
  }

  /**
   * <code>sslMode</code> as MySQL Connector/J read it, or for a <code>jdbc:mariadb:</code> URL as
   * MariaDB Connector/J reads it: names matched case-insensitively, URL options winning.
   */
  private static String sslModeValue(
      UrlQuery url, Map<String, String> properties, boolean mysqlUrl) {
    if (mysqlUrl) {
      return mysqlValue(url, properties, "sslMode");
    }
    String fromUrl = url.lastMariaDb("sslMode");
    String fromProperties = find(properties, "sslMode");
    return fromUrl != null
        ? fromUrl
        : fromProperties != null ? properties.get(fromProperties) : null;
  }

  /**
   * MySQL Connector/J ignored its TLS and local-file options unless spelt exactly; they are removed
   * with the others, so MariaDB Connector/J doesn't read them either.
   */
  private static void warnMisspelt(UrlQuery url, Map<String, String> properties, boolean mysqlUrl) {
    List<String> keys = new ArrayList<>(TLS_OPTIONS);
    keys.add(MYSQL_LOCAL_INFILE);
    if (!mysqlUrl) {
      keys.remove("sslMode");
    }
    Stream.concat(url.names(), properties.keySet().stream())
        .filter(n -> keys.stream().anyMatch(k -> k.equalsIgnoreCase(n) && !k.equals(n)))
        .distinct()
        .forEach(
            n ->
                log.warn(
                    "Ignoring database option {}, as MySQL Connector/J did: option names are"
                        + " case-sensitive.",
                    n));
  }

  private static boolean mysqlBoolean(String key, String value, boolean unset) throws SQLException {
    if (value == null) {
      return unset;
    }
    switch (value.toLowerCase()) {
      case "true":
      case "yes":
        return true;
      case "false":
      case "no":
        return false;
      default:
        throw new SQLException(
            "Database option " + key + " must be true, false, yes or no, not '" + value + "'");
    }
  }

  /**
   * Removes the given options from both sources and sets <code>key=value</code> (unless value is
   * null) in the URL if it had any of them, otherwise in the properties.
   */
  private static void replace(
      UrlQuery url, Map<String, String> properties, List<String> keys, String key, String value) {
    boolean inUrl = url.replace(keys, key, value);
    for (String k : keys) {
      String found;
      while ((found = find(properties, k)) != null) {
        properties.remove(found);
      }
    }
    if (value != null && !inUrl) {
      properties.put(key, value);
    }
  }

  /** MariaDB Connector/J matches option names case-insensitively. */
  private static String find(Map<String, String> properties, String key) {
    return properties.keySet().stream().filter(key::equalsIgnoreCase).findFirst().orElse(null);
  }

  /** Opens one connection with TLS; falls back to plaintext only if the server has no TLS. */
  private String preferTls() throws SQLException {
    Properties probe = new Properties();
    probe.putAll(configured);
    if (getUsername() != null) {
      probe.setProperty("user", getUsername());
    }
    if (getPassword() != null) {
      probe.setProperty("password", getPassword());
    }
    probe.setProperty("sslMode", "trust");
    try (Connection connection = new Driver().connect(getUrl(), probe)) {
      if (connection == null) {
        throw new SQLException("jdbc.url is not a MariaDB Connector/J URL");
      }
      return "trust";
    } catch (SQLException e) {
      if (e.getMessage() != null && e.getMessage().contains(NO_SERVER_TLS)) {
        return "disable";
      }
      throw e;
    }
  }

  /**
   * The options of a JDBC URL, split the way MariaDB Connector/J splits them: after the first
   * <code>?</code>, on <code>&amp;</code> and the first <code>=</code>, without decoding, the last
   * of a repeated option winning. A JDBC URL is not a URI (<code>replication:</code> URLs, host
   * lists), so the part before the options is kept as written, as are options left unchanged.
   */
  static final class UrlQuery {
    private final String base;
    private final List<String> options = new ArrayList<>();

    private UrlQuery(String base) {
      this.base = base;
    }

    static UrlQuery parse(String url) {
      int start = url == null ? -1 : url.indexOf('?');
      if (start < 0) {
        return new UrlQuery(url);
      }
      UrlQuery query = new UrlQuery(url.substring(0, start));
      for (String option : url.substring(start + 1).split("&")) {
        if (!option.isEmpty()) {
          query.options.add(option);
        }
      }
      return query;
    }

    boolean has(String key) {
      return names().anyMatch(key::equalsIgnoreCase);
    }

    Stream<String> names() {
      return options.stream().map(UrlQuery::name);
    }

    /** Whether MariaDB Connector/J reads the option: untrimmed name, matched case-insensitively. */
    boolean hasMariaDb(String key) {
      return options.stream().anyMatch(o -> key.equalsIgnoreCase(rawName(o)));
    }

    /** The value of the last option MariaDB Connector/J reads as <code>key</code>. */
    String lastMariaDb(String key) {
      String value = null;
      for (String option : options) {
        if (key.equalsIgnoreCase(rawName(option))) {
          int eq = option.indexOf('=');
          value = eq < 0 ? "" : option.substring(eq + 1);
        }
      }
      return value;
    }

    /** The value of the last option named exactly <code>key</code>, trimmed as MySQL does. */
    String lastMysql(String key) {
      String value = null;
      for (String option : options) {
        if (key.equals(name(option))) {
          int eq = option.indexOf('=');
          value = eq < 0 ? "" : option.substring(eq + 1).trim();
        }
      }
      return value;
    }

    /**
     * Removes the given options; if there were any, puts <code>key=value</code> (unless value is
     * null) where the first one was.
     *
     * @return whether the URL had any of the options
     */
    boolean replace(List<String> keys, String key, String value) {
      int first = -1;
      for (int i = options.size() - 1; i >= 0; i--) {
        String name = name(options.get(i));
        if (keys.stream().anyMatch(name::equalsIgnoreCase)) {
          options.remove(i);
          first = i;
        }
      }
      if (first >= 0 && value != null) {
        options.add(first, key + "=" + value);
      }
      return first >= 0;
    }

    String toUrl() {
      return options.isEmpty() ? base : base + "?" + String.join("&", options);
    }

    private static String name(String option) {
      return rawName(option).trim();
    }

    private static String rawName(String option) {
      int eq = option.indexOf('=');
      return eq < 0 ? option : option.substring(0, eq);
    }
  }
}
