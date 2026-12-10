package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Collectors;
import liquibase.change.core.RawSQLChange;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.ChangeSet.ExecType;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.MigrationFailedException;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.precondition.core.IndexExistsPrecondition;
import liquibase.precondition.core.NotPrecondition;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class AuditAndSharingIndexesChangeLogIT extends RealTransactionSpringTestBase {

  private static final String CHANGELOG = "sqlUpdates/changeLog-rsdev-2040.xml";
  private static final String FIXTURE = "Rsdev2040IndexFixture";

  @Test
  void freshSchemaRunsEveryChangeSetAndHasEveryIndex() throws Exception {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    List<ChangeSet> changeSets = parse(new ClassLoaderResourceAccessor()).getChangeSets();
    assertThat(changeSets).isNotEmpty();
    for (ChangeSet changeSet : changeSets) {
      IndexExistsPrecondition index = indexPrecondition(changeSet);
      assertEquals(
          "EXECUTED",
          jdbc.queryForObject(
              "select EXECTYPE from DATABASECHANGELOG where ID = ?",
              String.class,
              changeSet.getId()),
          changeSet.getId());
      assertThat(indexesOn(jdbc, index.getTableName()))
          .as(changeSet.getId())
          .contains(index.getColumnNames().replace(" ", ""));
    }
  }

  @Test
  void changeSetIsMarkedRanWhenAnEquivalentIndexExists() throws Exception {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    ExecType result =
        runOnFixture(
            "create table "
                + FIXTURE
                + " (id bigint, REV int, subSample_id bigint, primary key (id, REV),"
                + " key existing_subsample (subSample_id))",
            "SubSampleNote_AUD",
            FIXTURE);
    try {
      assertEquals(ExecType.MARK_RAN, result);
      assertThat(indexesOn(jdbc, FIXTURE)).containsExactlyInAnyOrder("id,REV", "subSample_id");
    } finally {
      jdbc.execute("drop table if exists " + FIXTURE);
    }
  }

  @Test
  void changeSetAddsTheIndexWhenTheColumnIsNotIndexed() throws Exception {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    ExecType result =
        runOnFixture(
            "create table "
                + FIXTURE
                + " (id bigint, REV int, subSample_id bigint, primary key (id, REV),"
                + " key by_rev_and_subsample (REV, subSample_id))",
            "SubSampleNote_AUD",
            FIXTURE);
    try {
      assertEquals(ExecType.EXECUTED, result);
      assertThat(indexesOn(jdbc, FIXTURE))
          .containsExactlyInAnyOrder("id,REV", "REV,subSample_id", "subSample_id");
    } finally {
      jdbc.execute("drop table if exists " + FIXTURE);
    }
  }

  @Test
  void missingTableOrColumnFailsInsteadOfBeingMarkedRan() throws Exception {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    assertThrows(
        MigrationFailedException.class,
        () -> runOnFixture(null, "SubSampleNote_AUD", "Rsdev2040MissingTable"));
    assertThrows(
        MigrationFailedException.class,
        () ->
            runOnFixture(
                "create table " + FIXTURE + " (id bigint, REV int, primary key (id, REV))",
                "SubSampleNote_AUD",
                FIXTURE));
    jdbc.execute("drop table if exists " + FIXTURE);
  }

  /** Runs the changeset for {@code table} against {@code target}, created by {@code ddl}. */
  private ExecType runOnFixture(String ddl, String table, String target) throws Exception {
    try (Connection connection = dataSource.getConnection();
        var resources = new ClassLoaderResourceAccessor()) {
      if (ddl != null) {
        try (Statement statement = connection.createStatement()) {
          statement.execute(ddl);
        }
      }
      DatabaseChangeLog changeLog = parse(resources);
      ChangeSet changeSet =
          changeLog.getChangeSets().stream()
              .filter(cs -> table.equals(indexPrecondition(cs).getTableName()))
              .findFirst()
              .orElseThrow();
      indexPrecondition(changeSet).setTableName(target);
      for (var change : changeSet.getChanges()) {
        RawSQLChange sql = (RawSQLChange) change;
        sql.setSql(sql.getSql().replace(table, target));
      }
      Database database =
          DatabaseFactory.getInstance()
              .findCorrectDatabaseImplementation(new JdbcConnection(connection));
      return changeSet.execute(changeLog, database);
    }
  }

  private static DatabaseChangeLog parse(ClassLoaderResourceAccessor resources) throws Exception {
    return ChangeLogParserFactory.getInstance()
        .getParser(CHANGELOG, resources)
        .parse(CHANGELOG, new ChangeLogParameters(), resources);
  }

  private static IndexExistsPrecondition indexPrecondition(ChangeSet changeSet) {
    NotPrecondition not =
        (NotPrecondition) changeSet.getPreconditions().getNestedPreconditions().get(0);
    return (IndexExistsPrecondition) not.getNestedPreconditions().get(0);
  }

  /** Each index on {@code table} as its comma-separated columns in key order. */
  private static List<String> indexesOn(JdbcTemplate jdbc, String table) throws SQLException {
    List<String> indexes =
        jdbc.queryForList(
            "select group_concat(column_name order by seq_in_index) from"
                + " information_schema.statistics where table_schema = database() and table_name"
                + " = ? group by index_name",
            String.class,
            table);
    assertFalse(indexes.isEmpty(), table);
    return indexes.stream().collect(Collectors.toList());
  }
}
