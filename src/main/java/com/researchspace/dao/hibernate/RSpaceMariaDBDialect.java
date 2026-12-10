package com.researchspace.dao.hibernate;

import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.dialect.MariaDBDialect;

/**
 * MariaDB dialect pinned to version 10.6, replacing Hibernate's {@code MariaDB106Dialect} (removed
 * in ORM 7).
 *
 * <p>Plain {@link MariaDBDialect} cannot get a usable server version through MySQL Connector/J: on
 * MariaDB 10.x the driver reports 5.5, and on 11+ the metadata read fails and Hibernate falls back
 * to its minimum version. Hibernate uses a {@code DialectResolutionInfo} constructor when a dialect
 * has one, so this class must keep only the no-arg constructor for the pin to hold.
 */
public class RSpaceMariaDBDialect extends MariaDBDialect {

  public RSpaceMariaDBDialect() {
    super(DatabaseVersion.make(10, 6));
  }
}
