package com.researchspace.dao.hibernate;

import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.dialect.MariaDBDialect;

/**
 * MariaDB dialect pinned to version 10.6, replacing Hibernate's {@code MariaDB106Dialect} (removed
 * in ORM 7).
 *
 * <p>MariaDB Connector/J reports the real server version, so plain {@link MariaDBDialect} would
 * work. The pin keeps Hibernate's SQL the same on every supported server (10.11 and later) and
 * unchanged from {@code MariaDB106Dialect}; raising it is a separate change. Hibernate uses a
 * {@code DialectResolutionInfo} constructor when a dialect has one, so this class must keep only
 * the no-arg constructor for the pin to hold.
 */
public class RSpaceMariaDBDialect extends MariaDBDialect {

  public RSpaceMariaDBDialect() {
    super(DatabaseVersion.make(10, 6));
  }
}
