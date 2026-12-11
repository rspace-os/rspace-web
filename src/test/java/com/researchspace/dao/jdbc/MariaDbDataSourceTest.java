package com.researchspace.dao.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.dao.jdbc.MariaDbDataSource.UrlQuery;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MariaDbDataSourceTest {

  private static final String DB = "jdbc:mariadb://db:3306/rspace";
  private static final String MYSQL_DB = "jdbc:mysql://db:3306/rspace";

  @Test
  void rewritesDeprecatedMysqlScheme() throws Exception {
    try (MariaDbDataSource ds = new MariaDbDataSource()) {
      ds.setUrl("jdbc:mysql://localhost:3306/rspace?sslMode=DISABLED");
      assertEquals("jdbc:mariadb://localhost:3306/rspace?sslMode=DISABLED", ds.getUrl());
    }
  }

  @Test
  void keepsMariadbUrl() throws Exception {
    try (MariaDbDataSource ds = new MariaDbDataSource()) {
      ds.setUrl(DB);
      assertEquals(DB, ds.getUrl());
    }
  }

  @Test
  void replacesMysqlDriverClasses() throws Exception {
    try (MariaDbDataSource ds = new MariaDbDataSource()) {
      ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
      assertEquals(MariaDbDataSource.MARIADB_DRIVER, ds.getDriverClassName());
      ds.setDriverClassName("com.mysql.jdbc.Driver");
      assertEquals(MariaDbDataSource.MARIADB_DRIVER, ds.getDriverClassName());
    }
  }

  // MySQL Connector/J 8.4 DefaultPropertySet: useSSL=false -> DISABLED, else
  // verifyServerCertificate=true -> VERIFY_CA, else requireSSL=true -> REQUIRED, else PREFERRED
  @Test
  void legacyTlsFlagsKeepMysqlMeaning() throws SQLException {
    assertEquals("trust", resolve("", "requireSSL=true").sslMode);
    assertEquals("disable", resolve("?useSSL=false&requireSSL=true", "").sslMode);
    assertEquals("verify-ca", resolve("", "verifyServerCertificate=yes").sslMode);
    assertNull(resolve("?useSSL=true", "").sslMode, "useSSL=true alone was PREFERRED");
    assertNull(resolve("?sslMode=PREFERRED", "").sslMode);
  }

  @Test
  void tlsFlagsSplitAcrossUrlAndPropertiesAreResolvedTogether() throws SQLException {
    Resolved resolved = resolve("?useSSL=true", "verifyServerCertificate=true");
    assertEquals("verify-ca", resolved.sslMode);
    assertEquals(DB + "?sslMode=verify-ca", resolved.url);
    assertEquals(Map.of("allowLocalInfile", "false"), resolved.properties);
  }

  @Test
  void explicitSslModeWinsOverLegacyFlags() throws SQLException {
    // MariaDB Connector/J would let a leftover useSSL override sslMode, so the flags are removed
    Resolved preferred = resolve("?sslMode=PREFERRED&useSSL=false", "");
    assertNull(preferred.sslMode);
    assertEquals(DB, preferred.url);
    // MySQL mode names are aliases in MariaDB Connector/J
    assertEquals("VERIFY_IDENTITY", resolve("?useSSL=true", "sslMode=VERIFY_IDENTITY").sslMode);
  }

  @Test
  void propertiesOverrideUrlOptionsAsInMysqlConnectorJ() throws SQLException {
    assertEquals("disable", resolveUrl(MYSQL_DB + "?sslMode=REQUIRED", "sslMode=disable").sslMode);
  }

  @Test
  void misspeltOptionsAreIgnoredAsInMysqlConnectorJ() throws SQLException {
    Resolved resolved = resolveUrl(MYSQL_DB + "?sslMode=VERIFY_IDENTITY", "sslmode=DISABLED");
    assertEquals("VERIFY_IDENTITY", resolved.sslMode);
    assertEquals(Map.of("allowLocalInfile", "false"), resolved.properties);
  }

  @Test
  void mariadbUrlKeepsMariadbSpellingOfNativeOptions() throws SQLException {
    Resolved resolved = resolve("?sslmode=verify-full", "");
    assertEquals("verify-full", resolved.sslMode);
    assertEquals(DB + "?sslMode=verify-full", resolved.url);
    // MariaDB Connector/J doesn't trim option names, so it ignores this one
    Resolved spaced = resolve("?allowLocalInfile =true", "");
    assertEquals("false", spaced.properties.get("allowLocalInfile"));
  }

  @Test
  void legacyUrlOptionsAreTrimmedAsInMysqlConnectorJ() throws SQLException {
    Resolved resolved = resolve("?useSSL=false &connectTimeout=1000 ", "");
    assertEquals("disable", resolved.sslMode);
    assertEquals(DB + "?sslMode=disable&connectTimeout=1000 ", resolved.url);
  }

  @Test
  void otherUrlFormsAndOptionsAreKeptAsWritten() throws SQLException {
    String url =
        "jdbc:mariadb:replication://h1,h2/rspace?connectTimeout=1&useSSL=false&connectTimeout=2";
    Resolved resolved = resolveUrl(url, "");
    assertEquals(
        "jdbc:mariadb:replication://h1,h2/rspace?connectTimeout=1&sslMode=disable&connectTimeout=2",
        resolved.url);
  }

  @Test
  void lastRepeatedOptionWins() throws SQLException {
    assertEquals("disable", resolve("?useSSL=true&useSSL=false", "").sslMode);
  }

  @Test
  void localFileLoadingIsOffUnlessConfigured() throws SQLException {
    assertEquals("false", resolve("", "").properties.get("allowLocalInfile"));
    Resolved legacy = resolve("?allowLoadLocalInfile=yes", "");
    assertEquals(DB + "?allowLocalInfile=true", legacy.url);
    assertEquals("true", resolve("", "allowLocalInfile=true").properties.get("allowLocalInfile"));
  }

  @Test
  void invalidLegacyBooleanFails() {
    assertThrows(SQLException.class, () -> resolve("?useSSL=maybe", ""));
  }

  private record Resolved(String url, Map<String, String> properties, String sslMode) {}

  private static Resolved resolve(String query, String properties) throws SQLException {
    return resolveUrl(DB + query, properties);
  }

  private static Resolved resolveUrl(String url, String properties) throws SQLException {
    UrlQuery query = UrlQuery.parse(MariaDbDataSource.toMariaDbScheme(url));
    Map<String, String> props = new LinkedHashMap<>();
    for (String entry : properties.split(";")) {
      if (!entry.isEmpty()) {
        String[] kv = entry.split("=", 2);
        props.put(kv[0], kv[1]);
      }
    }
    String sslMode =
        MariaDbDataSource.translateLegacyOptions(query, props, url.startsWith("jdbc:mysql:"));
    return new Resolved(query.toUrl(), props, sslMode);
  }
}
