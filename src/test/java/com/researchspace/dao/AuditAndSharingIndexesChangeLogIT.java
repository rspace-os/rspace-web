package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import liquibase.change.Change;
import liquibase.change.core.RawSQLChange;
import liquibase.changelog.ChangeLogHistoryServiceFactory;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.ChangeSet.ExecType;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.changelog.visitor.RollbackVisitor;
import liquibase.changelog.visitor.UpdateVisitor;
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
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;

class AuditAndSharingIndexesChangeLogIT extends RealTransactionSpringTestBase {

  private static final String CHANGELOG = "sqlUpdates/changeLog-rsdev-2040.xml";
  private static final String FIXTURE = "Rsdev2040IndexFixture";
  private static final String FIXTURE_COLUMNS =
      " (id bigint, REV int, subSample_id bigint, primary key (id, REV)";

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
  void changeSetAddsTheIndexWhenTheColumnIsNotIndexed() throws Exception {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    ExecType result =
        runOnFixture(
            "create table "
                + FIXTURE
                + FIXTURE_COLUMNS
                + ", key by_rev_and_subsample (REV, subSample_id))",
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
  void missingTableOrColumnFailsInsteadOfBeingMarkedRan() {
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    assertThrows(
        MigrationFailedException.class,
        () -> runOnFixture(null, "SubSampleNote_AUD", "Rsdev2040MissingTable"));
    try {
      assertThrows(
          MigrationFailedException.class,
          () ->
              runOnFixture(
                  "create table " + FIXTURE + " (id bigint, REV int, primary key (id, REV))",
                  "SubSampleNote_AUD",
                  FIXTURE));
    } finally {
      jdbc.execute("drop table if exists " + FIXTURE);
    }
  }

  @Test
  void rollbackDropsTheIndexTheUpgradeCreated() throws Exception {
    UpgradeAndRollback run = upgradeThenRollBack(new JdbcTemplate(dataSource), "");
    assertEquals("EXECUTED", run.execType());
    assertThat(run.afterUpgrade()).containsExactlyInAnyOrder("id,REV", "subSample_id");
    assertThat(run.afterRollback()).containsExactly("id,REV");
  }

  @Test
  void rollbackKeepsAnEquivalentIndexWithAnotherName() throws Exception {
    UpgradeAndRollback run =
        upgradeThenRollBack(
            new JdbcTemplate(dataSource), ", key existing_subsample (subSample_id)");
    assertEquals("MARK_RAN", run.execType());
    assertThat(run.afterUpgrade()).containsExactlyInAnyOrder("id,REV", "subSample_id");
    assertThat(run.afterRollback()).containsExactlyInAnyOrder("id,REV", "subSample_id");
  }

  @Test
  void rollbackKeepsAnEquivalentIndexWithTheSameName() throws Exception {
    UpgradeAndRollback run =
        upgradeThenRollBack(
            new JdbcTemplate(dataSource),
            ", key idx_SubSampleNote_AUD_subSample_id (subSample_id)");
    assertEquals("MARK_RAN", run.execType());
    assertThat(run.afterRollback()).containsExactlyInAnyOrder("id,REV", "subSample_id");
  }

  /**
   * Upgrade then rollback of the {@code SubSampleNote_AUD} changeset on a fixture table with {@code
   * extraKeys}, through the visitors Liquibase's update and rollback commands run for each
   * changeset, so the rollback sees the EXECTYPE the upgrade recorded.
   */
  private UpgradeAndRollback upgradeThenRollBack(JdbcTemplate jdbc, String extraKeys)
      throws Exception {
    String id = "2026-12-10-rsdev2040-SubSampleNote_AUD-subSample_id";
    Map<String, Object> bootRow =
        jdbc.queryForMap("select * from DATABASECHANGELOG where ID = ?", id);
    jdbc.update("delete from DATABASECHANGELOG where ID = ?", id);
    try (Connection connection = dataSource.getConnection();
        var resources = new ClassLoaderResourceAccessor()) {
      jdbc.execute("create table " + FIXTURE + FIXTURE_COLUMNS + extraKeys + ")");
      DatabaseChangeLog changeLog = parse(resources);
      ChangeSet changeSet = retargeted(changeLog, "SubSampleNote_AUD", FIXTURE);
      Database database = database(connection);
      ChangeLogHistoryServiceFactory.getInstance().resetAll();
      new UpdateVisitor(database).visit(changeSet, changeLog, database, Set.of());
      String execType =
          jdbc.queryForObject(
              "select EXECTYPE from DATABASECHANGELOG where ID = ?", String.class, id);
      List<String> afterUpgrade = indexesOn(jdbc, FIXTURE);
      new RollbackVisitor(database).visit(changeSet, changeLog, database, Set.of());
      assertEquals(
          0,
          jdbc.queryForObject(
              "select count(*) from DATABASECHANGELOG where ID = ?", Integer.class, id));
      return new UpgradeAndRollback(execType, afterUpgrade, indexesOn(jdbc, FIXTURE));
    } finally {
      jdbc.execute("drop table if exists " + FIXTURE);
      jdbc.update("delete from DATABASECHANGELOG where ID = ?", id);
      new SimpleJdbcInsert(dataSource).withTableName("DATABASECHANGELOG").execute(bootRow);
      ChangeLogHistoryServiceFactory.getInstance().resetAll();
    }
  }

  private record UpgradeAndRollback(
      String execType, List<String> afterUpgrade, List<String> afterRollback) {}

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
      return retargeted(changeLog, table, target).execute(changeLog, database(connection));
    }
  }

  /**
   * The changeset for {@code table} with its precondition and its forward and rollback SQL pointed
   * at {@code target}. The changeset id inside the rollback SQL is left as it is.
   */
  private static ChangeSet retargeted(DatabaseChangeLog changeLog, String table, String target) {
    ChangeSet changeSet =
        changeLog.getChangeSets().stream()
            .filter(cs -> table.equals(indexPrecondition(cs).getTableName()))
            .findFirst()
            .orElseThrow();
    indexPrecondition(changeSet).setTableName(target);
    List<Change> changes = new ArrayList<>(changeSet.getChanges());
    changes.addAll(changeSet.getRollback().getChanges());
    for (Change change : changes) {
      RawSQLChange sql = (RawSQLChange) change;
      sql.setSql(sql.getSql().replace("TABLE " + table + " ", "TABLE " + target + " "));
    }
    return changeSet;
  }

  private static Database database(Connection connection) throws Exception {
    return DatabaseFactory.getInstance()
        .findCorrectDatabaseImplementation(new JdbcConnection(connection));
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
  private static List<String> indexesOn(JdbcTemplate jdbc, String table) {
    List<String> indexes =
        jdbc.queryForList(
            "select group_concat(column_name order by seq_in_index) from"
                + " information_schema.statistics where table_schema = database() and table_name"
                + " = ? group by index_name",
            String.class,
            table);
    assertFalse(indexes.isEmpty(), table);
    return indexes;
  }
}
