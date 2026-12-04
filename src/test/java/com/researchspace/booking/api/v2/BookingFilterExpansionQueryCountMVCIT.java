package com.researchspace.booking.api.v2;

import static com.researchspace.testutils.BookingResourceTestFixtures.enableBookings;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.researchspace.api.v2.contract.ApiV2FilterExpansionMVCIT;
import com.researchspace.dao.InstrumentDao;
import com.researchspace.model.User;
import com.researchspace.model.record.IRecordFactory;
import com.researchspace.testutils.ApiV2Fixture;
import com.researchspace.testutils.ApiV2WebIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

/** Database-backed SQL statement bound for maximum-complexity booking configuration filters. */
@ApiV2WebIntegrationTest
@DisplayName("Booking configuration filter expansion query count")
class BookingFilterExpansionQueryCountMVCIT {

  private static final String CONFIGURATIONS = "/api/v2/booking-configurations";
  private static final int MAX_COMPARISONS = 50;
  private static final int WARMUPS = 3;
  private static final int SAMPLES = 20;

  private final WebApplicationContext context;
  private final InstrumentDao instrumentDao;
  private final IRecordFactory recordFactory;
  private final PlatformTransactionManager transactionManager;
  private final SessionFactory sessionFactory;

  @Autowired
  BookingFilterExpansionQueryCountMVCIT(
      WebApplicationContext context,
      InstrumentDao instrumentDao,
      IRecordFactory recordFactory,
      PlatformTransactionManager transactionManager,
      SessionFactory sessionFactory) {
    this.context = context;
    this.instrumentDao = instrumentDao;
    this.recordFactory = recordFactory;
    this.transactionManager = transactionManager;
    this.sessionFactory = sessionFactory;
  }

  private ApiV2Fixture fixture;
  private MockMvc mockMvc;
  private TransactionTemplate transactions;
  private Statistics statistics;
  private User owner;
  private User inaccessibleOwner;
  private String ownerKey;

  @BeforeEach
  void setUp() {
    fixture = ApiV2Fixture.in(context);
    mockMvc = fixture.mockMvc();
    enableBookings(fixture);
    transactions = new TransactionTemplate(transactionManager);
    statistics = sessionFactory.getStatistics();
    statistics.setStatisticsEnabled(true);
    owner = fixture.user();
    ownerKey = fixture.userKey();
    inaccessibleOwner = fixture.otherUser();
  }

  @AfterEach
  void tearDown() {
    if (statistics != null) {
      statistics.clear();
      statistics.setStatisticsEnabled(false);
    }
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "maximum filter complexity keeps the SQL statement count bounded as matching rows grow")
  void maximumPredicateWorkloadScalesFromOneToTwentyFiveRows() throws Exception {
    String fieldName = "Filter expansion performance " + UUID.randomUUID();
    List<PerformanceRow> rows = new ArrayList<>();
    for (int index = 0; index < 100; index++) {
      long targetId = instrument(owner, "performance " + index + " " + fixture.marker());
      addExtraField(targetId, owner, fieldName, "SCOPE-2");
      long configId = configuration(targetId, owner);
      rows.add(new PerformanceRow(configId, targetId));
    }

    String selector = runtimeSelector(fieldName, ownerKey);
    List<MeasuredRequest> oneRowList = new ArrayList<>();
    List<MeasuredRequest> oneRowCount = new ArrayList<>();
    List<MeasuredRequest> twentyFiveRowList = new ArrayList<>();
    List<MeasuredRequest> twentyFiveRowCount = new ArrayList<>();

    String oneRowWhere = maximumWhere(rows.subList(0, 1), selector);
    String twentyFiveRowWhere = maximumWhere(rows.subList(0, 25), selector);
    assertEquals(MAX_COMPARISONS, comparisonCount(oneRowWhere));
    assertEquals(MAX_COMPARISONS, comparisonCount(twentyFiveRowWhere));
    assertListAndCountForWhere(oneRowWhere, Set.of(rows.get(0).configurationId()));
    assertListAndCountForWhere(
        twentyFiveRowWhere,
        rows.subList(0, 25).stream()
            .map(PerformanceRow::configurationId)
            .collect(Collectors.toSet()));
    assertBadRequest(twentyFiveRowWhere + ";enabled==true");

    for (int warmup = 0; warmup < WARMUPS; warmup++) {
      measured(oneRowWhere, false, ownerKey);
      measured(oneRowWhere, true, ownerKey);
      measured(twentyFiveRowWhere, false, ownerKey);
      measured(twentyFiveRowWhere, true, ownerKey);
    }
    for (int sample = 0; sample < SAMPLES; sample++) {
      oneRowList.add(measured(oneRowWhere, false, ownerKey));
      oneRowCount.add(measured(oneRowWhere, true, ownerKey));
      twentyFiveRowList.add(measured(twentyFiveRowWhere, false, ownerKey));
      twentyFiveRowCount.add(measured(twentyFiveRowWhere, true, ownerKey));
    }

    assertTrue(
        medianStatements(twentyFiveRowList) <= medianStatements(oneRowList) + 1,
        () ->
            "25-row list used "
                + medianStatements(twentyFiveRowList)
                + " SQL statements versus "
                + medianStatements(oneRowList)
                + " for one row");
    assertTrue(
        medianStatements(twentyFiveRowCount) <= medianStatements(oneRowCount) + 1,
        () ->
            "25-row count used "
                + medianStatements(twentyFiveRowCount)
                + " SQL statements versus "
                + medianStatements(oneRowCount)
                + " for one row");
  }

  private String maximumWhere(List<PerformanceRow> rows, String runtimeSelector) {
    String ids =
        rows.stream()
            .map(row -> Long.toString(row.configurationId()))
            .collect(Collectors.joining(","));
    String targets =
        rows.stream().map(row -> "IN" + row.targetId()).collect(Collectors.joining(","));
    String where =
        "id=in=(" + ids + ");target=in=(" + targets + ");target." + runtimeSelector + "==SCOPE-2";
    return where + (";target." + runtimeSelector + "==SCOPE-2").repeat(MAX_COMPARISONS - 3);
  }

  private int comparisonCount(String where) {
    return where.split(";").length;
  }

  private MeasuredRequest measured(String where, boolean count, String apiKey) throws Exception {
    clearSession();
    statistics.clear();
    String path = count ? CONFIGURATIONS + "/count" : CONFIGURATIONS;
    var request = get(path).header("apiKey", apiKey).param("where", where);
    if (!count) {
      request.param("limit", "25").param("fields[booking-configurations]", "id");
    }
    MvcResult result = mockMvc.perform(request).andReturn();
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return new MeasuredRequest(statistics.getPrepareStatementCount());
  }

  private void clearSession() {
    transactions.executeWithoutResult(
        ignored -> {
          sessionFactory.getCurrentSession().flush();
          sessionFactory.getCurrentSession().clear();
        });
  }

  private static long medianStatements(List<MeasuredRequest> samples) {
    List<Long> sorted = samples.stream().map(MeasuredRequest::statements).sorted().toList();
    return sorted.get(sorted.size() / 2);
  }

  private record PerformanceRow(long configurationId, long targetId) {}

  private record MeasuredRequest(long statements) {}

  private void assertListAndCountForWhere(String where, Set<Long> expected) throws Exception {
    ApiV2FilterExpansionMVCIT.assertListAndCountForWhere(mockMvc, ownerKey, where, expected);
  }

  private void assertBadRequest(String where) throws Exception {
    ApiV2FilterExpansionMVCIT.assertBadRequest(mockMvc, ownerKey, where);
  }

  private String runtimeSelector(String fieldName, String apiKey) throws Exception {
    return ApiV2FilterExpansionMVCIT.runtimeSelector(mockMvc, fieldName, apiKey);
  }

  private long instrument(User instrumentOwner, String name) {
    return fixture.instrument(instrumentOwner, name);
  }

  private void addExtraField(long instrumentId, User fieldOwner, String name, String value) {
    ApiV2FilterExpansionMVCIT.addExtraField(
        transactions,
        instrumentDao,
        recordFactory,
        sessionFactory,
        instrumentId,
        fieldOwner,
        name,
        value);
  }

  private long configuration(long targetId, User configurationOwner) {
    return ApiV2FilterExpansionMVCIT.configuration(
        transactions, sessionFactory, targetId, configurationOwner);
  }
}
