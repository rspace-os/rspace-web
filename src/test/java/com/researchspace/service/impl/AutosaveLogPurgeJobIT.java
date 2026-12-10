package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.model.User;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.AutosaveLogManager;
import com.researchspace.testutils.MutableClock;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class AutosaveLogPurgeJobIT extends RealTransactionSpringTestBase {

  private static final int RANGE_SIZE = 100;

  private @Autowired AutosaveLogManager autosaveLogManager;
  private @Autowired JdbcTemplate jdbcTemplate;

  // creationDate is a whole-second datetime, so the clock is aligned to a whole second
  private final MutableClock clock =
      new MutableClock(Instant.now().truncatedTo(ChronoUnit.SECONDS));
  private long fieldId;

  @BeforeEach
  void setUpField() {
    jdbcTemplate.update("delete from FieldAutosaveLog");
    User user = createInitAndLoginAnyUser();
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(user, "text");
    fieldId = doc.getFields().get(0).getId();
  }

  @Test
  void sweepDeletesExpiredRowsAcrossRangesWithFixedCutoffAndHighWaterId() {
    List<Long> recentLowIds = insertAgedDays(1, RANGE_SIZE);
    List<Long> expired = insertAgedDays(120, 1200);
    long agedSeventyFiveDaysId = insertAgedDays(75, 1).get(0);
    List<Long> writtenDuringSweep = new ArrayList<>();
    AutosaveLogPurgeJob job =
        new AutosaveLogPurgeJob(
            autosaveLogManager,
            clock,
            RANGE_SIZE,
            1000,
            nextId -> {
              if (writtenDuringSweep.isEmpty()) {
                clock.advance(Duration.ofDays(30));
                writtenDuringSweep.addAll(insertAgedDays(0, 1));
                writtenDuringSweep.addAll(insertAgedDays(200, 1));
              }
            });

    assertEquals(1200, job.purgeExpiredAutosaveLogs());

    assertThat(remainingIds(expired)).isEmpty();
    assertThat(remainingIds(recentLowIds)).isEqualTo(recentLowIds);
    assertThat(remainingIds(List.of(agedSeventyFiveDaysId))).containsExactly(agedSeventyFiveDaysId);
    assertThat(remainingIds(writtenDuringSweep)).hasSize(2);
  }

  @Test
  void cappedRunResumesWhereThePreviousRunStopped() {
    List<Long> expired = insertAgedDays(120, 1000);
    long lowestId = expired.get(0);
    AutosaveLogPurgeJob job =
        new AutosaveLogPurgeJob(autosaveLogManager, clock, RANGE_SIZE, 3, n -> {});

    job.purgeExpiredAutosaveLogs();
    assertThat(remainingIds(expired)).isEqualTo(idsFrom(expired, lowestId + 3 * RANGE_SIZE));

    job.purgeExpiredAutosaveLogs();
    assertThat(remainingIds(expired)).isEqualTo(idsFrom(expired, lowestId + 6 * RANGE_SIZE));
  }

  private static List<Long> idsFrom(List<Long> ids, long fromId) {
    return ids.stream().filter(id -> id >= fromId).toList();
  }

  @Test
  void secondSweepDeletesRowsThatExpiredAfterTheFirst() {
    long agedEightyNineDaysId = insertAgedDays(89, 1).get(0);
    long agedNinetyOneDaysId = insertAgedDays(91, 1).get(0);
    AutosaveLogPurgeJob job =
        new AutosaveLogPurgeJob(autosaveLogManager, clock, RANGE_SIZE, 1000, n -> {});

    assertEquals(1, job.purgeExpiredAutosaveLogs());
    assertThat(remainingIds(List.of(agedEightyNineDaysId, agedNinetyOneDaysId)))
        .containsExactly(agedEightyNineDaysId);

    clock.advance(Duration.ofDays(2));
    assertEquals(1, job.purgeExpiredAutosaveLogs());
    assertThat(remainingIds(List.of(agedEightyNineDaysId))).isEmpty();
  }

  @Test
  void rowExactlyAtTheCutoffIsKeptAndOneSecondOlderIsDeleted() {
    Instant cutoff = clock.instant().minus(AutosaveLogPurgeJob.RETENTION);
    long oneSecondBeforeCutoffId = insertCreatedAt(cutoff.minusSeconds(1), 1).get(0);
    long atCutoffId = insertCreatedAt(cutoff, 1).get(0);
    AutosaveLogPurgeJob job =
        new AutosaveLogPurgeJob(autosaveLogManager, clock, RANGE_SIZE, 1000, n -> {});

    assertEquals(1, job.purgeExpiredAutosaveLogs());
    assertThat(remainingIds(List.of(oneSecondBeforeCutoffId, atCutoffId)))
        .containsExactly(atCutoffId);
  }

  private List<Long> insertAgedDays(int days, int count) {
    return insertCreatedAt(clock.instant().minus(Duration.ofDays(days)), count);
  }

  private List<Long> insertCreatedAt(Instant createdAt, int count) {
    Timestamp created = Timestamp.from(createdAt);
    List<Object[]> rows = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      rows.add(new Object[] {fieldId, created, "<p>autosave</p>", fieldId});
    }
    Long before = jdbcTemplate.queryForObject("select max(id) from FieldAutosaveLog", Long.class);
    jdbcTemplate.batchUpdate(
        "insert into FieldAutosaveLog (tempField_id, creationDate, fieldData, fieldID)"
            + " values (?, ?, ?, ?)",
        rows);
    return jdbcTemplate.queryForList(
        "select id from FieldAutosaveLog where id > ? order by id",
        Long.class,
        before == null ? 0 : before);
  }

  private List<Long> remainingIds(List<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return jdbcTemplate.queryForList(
        "select id from FieldAutosaveLog where id in ("
            + String.join(",", ids.stream().map(String::valueOf).toList())
            + ") order by id",
        Long.class);
  }
}
