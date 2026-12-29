package com.researchspace.service.inventory;

import static com.researchspace.dao.hibernate.ContainerDaoHibernateImpl.MAX_LOCATION_COORD_X_HQL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.researchspace.api.v1.controller.InventoryBulkOperationsApiController.InventoryBulkOperationConfig;
import com.researchspace.api.v1.controller.InventoryImportApiController.ApiInventoryImportSamplesSettings;
import com.researchspace.api.v1.controller.InventoryImportApiController.ApiInventoryImportSettingsPost;
import com.researchspace.api.v1.controller.InventoryImportPostFullValidator.ApiInventoryImportPostFull;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationPost.BulkApiOperationType;
import com.researchspace.api.v1.model.ApiInventoryBulkOperationResult;
import com.researchspace.api.v1.model.ApiInventoryOperationRequests;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSampleTemplatePost;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.dao.ContainerDao;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Container.ContainerType;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.units.RSUnitDef;
import com.researchspace.service.inventory.WorkbenchAppendContext.Holder;
import com.researchspace.service.inventory.impl.InventoryBulkOperationHandler;
import com.researchspace.service.inventory.operations.AliquotOperation;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import com.researchspace.testutils.RecordingStatementInspector;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.hibernate.Hibernate;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.MatchAlwaysTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;

/**
 * Creates that start their own transaction append to the workbench without loading its locations
 * (RSDEV-1974). Committed transactions throughout: the fast path needs a transaction started by the
 * manager's advice, and the locations must stay unloaded through flush and commit.
 */
public class WorkbenchAppendIT extends RealTransactionSpringTestBase {

  private static final String LOCATIONS_ROLE = Container.class.getName() + ".locations";

  private @Autowired WorkbenchAppendContext workbenchAppendContext;
  private @Autowired InventoryBulkOperationHandler bulkOperationHandler;
  private @Autowired ContainerDao containerDao;
  private @Autowired InventoryImportManager inventoryImportManager;
  private @Autowired InventoryOperationManager inventoryOperationManager;
  private @Autowired AliquotOperation aliquotOperation;
  private @Autowired WorkbenchAppendContext.EntryInterceptor entryInterceptor;

  private User user;
  private Long workbenchId;
  private JdbcTemplate jdbc;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    user = createAndSaveUser(getRandomAlphabeticString("wbappend"));
    initUsers(user);
    logoutAndLoginAs(user);
    jdbc = new JdbcTemplate(dataSource);
    sampleApiMgr.createNewApiSample(sampleWithSubSamples("seed", 60), user);
    workbenchId =
        jdbc.queryForObject(
            "select id from Container where owner_id=? and containerType='WORKBENCH'",
            Long.class,
            user.getId());
  }

  @Test
  public void createAppendsWithoutLoadingWorkbenchLocations() {
    Statistics stats = startStatistics();
    try {
      sampleApiMgr.createNewApiSample(sampleWithSubSamples("three", 3), user);

      assertEquals(0, stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount());
      long subSampleLoads = stats.getEntityStatistics(SubSample.class.getName()).getLoadCount();
      assertTrue(subSampleLoads < 10, "SubSample loads: " + subSampleLoads);
      assertEquals(1, stats.getQueryStatistics(MAX_LOCATION_COORD_X_HQL).getExecutionCount());
    } finally {
      stats.setStatisticsEnabled(false);
    }
    assertEquals(63, counter("contentCountSubSamples"));
    assertEquals(63, counter("contentCount"));
    assertEquals(List.of(61, 62, 63), coordXOfSample("three"));
    assertCountersMatchStoredRecords();
  }

  /**
   * The deployed application wraps each manager in a second proxy with the same advisors, whose
   * transaction advice begins the transaction that the inner advice joins; see
   * WorkbenchAppendContext.
   */
  @Test
  public void createThroughDoubleTransactionProxyAppends() {
    ProxyFactory factory = new ProxyFactory();
    factory.setTarget(sampleApiMgr);
    factory.setInterfaces(SampleApiManager.class);
    factory.addAdvice(entryInterceptor);
    factory.addAdvice(
        new TransactionInterceptor(getTxMger(), new MatchAlwaysTransactionAttributeSource()));
    SampleApiManager doubleProxied = (SampleApiManager) factory.getProxy();
    Statistics stats = startStatistics();
    RecordingStatementInspector.start();
    try {
      doubleProxied.createNewApiSample(sampleWithSubSamples("doubleProxied", 3), user);

      assertEquals(0, stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount());
    } finally {
      assertFirstStatementLocksTheWorkbench(RecordingStatementInspector.stop());
      stats.setStatisticsEnabled(false);
    }
    assertEquals(List.of(61, 62, 63), coordXOfSample("doubleProxied"));
    assertCountersMatchStoredRecords();
  }

  /**
   * A transaction begun outside the entry point is refused even when it carries the name the entry
   * point's own advice would give it, since it may have read before the lock.
   */
  @Test
  public void namedTemplateThatReadsFirstBindsNoHolder() throws Exception {
    TransactionTemplate template = new TransactionTemplate(getTxMger());
    template.setName(
        ClassUtils.getQualifiedMethodName(
            SampleApiManager.class.getMethod(
                "createNewApiSample", ApiSampleWithFullSubSamples.class, User.class),
            AopUtils.getTargetClass(sampleApiMgr)));
    List<Object> returned = new ArrayList<>();
    List<String> transactionNames = new ArrayList<>();
    WorkbenchAppendContext spy = Mockito.spy(workbenchAppendContext);
    doAnswer(
            invocation -> {
              transactionNames.add(TransactionSynchronizationManager.getCurrentTransactionName());
              Object holder = invocation.callRealMethod();
              returned.add(holder);
              return holder;
            })
        .when(spy)
        .lockWorkbench(any());
    Statistics stats = startStatistics();
    List<String> statements;
    try {
      withSpy(
          spy,
          () -> {
            sampleApiMgr.createNewApiSample(sampleWithSubSamples("plain", 1), user);
            RecordingStatementInspector.start();
            template.executeWithoutResult(
                tx -> {
                  sessionFactory
                      .getCurrentSession()
                      .createNativeQuery("select count(*) from Sample")
                      .uniqueResult();
                  sampleApiMgr.createNewApiSample(sampleWithSubSamples("named", 1), user);
                });
          });
      assertTrue(stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount() > 0);
    } finally {
      statements = RecordingStatementInspector.stop();
      stats.setStatisticsEnabled(false);
    }
    // the advice names its own transaction exactly as the template is named
    assertEquals(List.of(template.getName(), template.getName()), transactionNames);
    assertTrue(((Optional<?>) returned.get(0)).isPresent());
    assertEquals(Optional.empty(), returned.get(1));
    assertTrue(statements.get(0).toLowerCase().contains("from sample"));
    assertTrue(
        statements.stream()
            .map(String::toLowerCase)
            .anyMatch(sql -> sql.contains("for update") && sql.contains("workbench")));
    assertEquals(List.of(62), coordXOfSample("named"));
    assertCountersMatchStoredRecords();
  }

  @Test
  public void lockIsFirstStatement() {
    RecordingStatementInspector.start();
    sampleApiMgr.createNewApiSample(sampleWithSubSamples("single", 1), user);
    assertFirstStatementLocksTheWorkbench(RecordingStatementInspector.stop());

    RecordingStatementInspector.start();
    inventoryBulkOpApiMgr.runBulkOperation(atomicCreate(newSamples("bulk", 2)));
    assertFirstStatementLocksTheWorkbench(RecordingStatementInspector.stop());
  }

  @Test
  public void appendAfterGapUsesMaxPlusOne() {
    jdbc.update(
        "update ContainerLocation set coordX=100 where container_id=? and coordX=60", workbenchId);

    sampleApiMgr.createNewApiSample(sampleWithSubSamples("afterGap", 1), user);

    assertEquals(List.of(101), coordXOfSample("afterGap"));
  }

  @Test
  public void reentryReusesHolder() {
    List<Optional<Holder>> returned = new ArrayList<>();
    List<Integer> cursorAtLock = new ArrayList<>();
    WorkbenchAppendContext spy = recordingSpy(returned, cursorAtLock, null);

    withSpy(spy, () -> inventoryBulkOpApiMgr.runBulkOperation(atomicCreate(newSamples("re", 3))));

    assertEquals(4, returned.size(), "the bulk manager and each of the 3 creates lock");
    Holder holder = returned.get(0).orElseThrow();
    returned.forEach(r -> assertSame(holder, r.orElseThrow()));
    assertEquals(Arrays.asList(null, null, 62, 63), cursorAtLock);
    assertEquals(64, holder.getNextCoordX());
    assertTrue(workbenchAppendContext.current(workbenchId).isEmpty());
  }

  @Test
  public void bareTemplateBindsNoHolder() {
    new TransactionTemplate(getTxMger())
        .executeWithoutResult(
            tx -> {
              RecordingStatementInspector.start();
              Optional<Holder> holder = workbenchAppendContext.lockWorkbench(user);
              assertFirstStatementLocksTheWorkbench(RecordingStatementInspector.stop());
              assertTrue(holder.isEmpty());
              assertTrue(workbenchAppendContext.current(workbenchId).isEmpty());

              sampleApiMgr.createNewApiSample(sampleWithSubSamples("bare", 1), user);
              Container workbench = containerDao.get(workbenchId);
              assertTrue(Hibernate.isInitialized(workbench.getLocations()));
            });
    assertEquals(List.of(61), coordXOfSample("bare"));
    assertCountersMatchStoredRecords();
  }

  @Test
  public void atomicBulkCreateUsesOneHolder() {
    Statistics stats = startStatistics();
    try {
      ApiInventoryBulkOperationResult result =
          inventoryBulkOpApiMgr.runBulkOperation(atomicCreate(newSamples("atomic", 5)));
      assertEquals(5, result.getSuccessCount());

      assertEquals(1, stats.getQueryStatistics(MAX_LOCATION_COORD_X_HQL).getExecutionCount());
      assertEquals(0, stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount());
    } finally {
      stats.setStatisticsEnabled(false);
    }
    assertCoordinatesContiguous(65);
    assertCountersMatchStoredRecords();
  }

  @Test
  public void atomicBulkCreateOfSampleAndListContainerAppends() {
    List<ApiInventoryRecordInfo> records =
        List.of(
            sampleWithSubSamples("mixed", 2), new ApiContainer("mixedList", ContainerType.LIST));
    Statistics stats = startStatistics();
    try {
      ApiInventoryBulkOperationResult result =
          inventoryBulkOpApiMgr.runBulkOperation(atomicCreate(new ArrayList<>(records)));
      assertEquals(2, result.getSuccessCount());

      assertEquals(1, stats.getQueryStatistics(MAX_LOCATION_COORD_X_HQL).getExecutionCount());
      assertEquals(0, stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount());
    } finally {
      stats.setStatisticsEnabled(false);
    }
    assertCoordinatesContiguous(63);
    assertEquals(1, counter("contentCountContainers"));
    assertCountersMatchStoredRecords();
  }

  /** Bulk CREATE accepts only samples and containers, so instruments reach the fast path here. */
  @Test
  public void atomicBulkDuplicateOfSampleContainerAndInstrumentAppends() {
    ApiSampleWithFullSubSamples sample =
        sampleApiMgr.createNewApiSample(sampleWithSubSamples("toCopy", 2), user);
    ApiContainer container = createBasicContainerForUser(user, "listToCopy");
    ApiInstrument instrument = createBasicInstrumentForUser(user, "instrumentToCopy");
    Statistics stats = startStatistics();
    try {
      ApiInventoryBulkOperationResult result =
          inventoryBulkOpApiMgr.runBulkOperation(
              new InventoryBulkOperationConfig(
                  BulkApiOperationType.DUPLICATE,
                  new ArrayList<>(List.of(sample, container, instrument)),
                  true,
                  user));
      assertEquals(3, result.getSuccessCount());

      assertEquals(1, stats.getQueryStatistics(MAX_LOCATION_COORD_X_HQL).getExecutionCount());
      assertEquals(0, stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount());
    } finally {
      stats.setStatisticsEnabled(false);
    }
    // a sample duplicate has one subsample
    assertCoordinatesContiguous(67);
    assertEquals(2, counter("contentCountContainers"));
    assertEquals(2, counter("contentCountInstruments"));
    assertCountersMatchStoredRecords();
  }

  /** CSV import reads before it creates, so its creates lock and then load the locations. */
  @Test
  public void csvImportRowLocksAndLoadsLocations() {
    ApiSampleTemplatePost templateInfo = new ApiSampleTemplatePost();
    templateInfo.setName("csvTemplate");
    ApiInventoryImportSamplesSettings sampleSettings = new ApiInventoryImportSamplesSettings();
    sampleSettings.setFieldMappings(Map.of("Name", "name"));
    sampleSettings.setTemplateInfo(templateInfo);
    ApiInventoryImportSettingsPost settings = new ApiInventoryImportSettingsPost();
    settings.setSampleSettings(sampleSettings);
    MockMultipartFile csv =
        new MockMultipartFile(
            "samplesFile",
            "samples.csv",
            "text/csv",
            "Name\ncsvRow\n".getBytes(StandardCharsets.UTF_8));

    assertInnerCreateLockedAndLoaded(
        () ->
            inventoryImportManager.importInventoryCsvFiles(
                new ApiInventoryImportPostFull(settings, null, csv, null, null), user));

    // the import puts its rows into a new list container, which goes on the workbench
    assertEquals(List.of(1), coordXOfSample("csvRow"));
    assertEquals(1, counter("contentCountContainers"));
    assertCoordinatesContiguous(61);
    assertCountersMatchStoredRecords();
  }

  /** An Inventory operation updates its origin before it creates, so it also loads them. */
  @Test
  public void inventoryOperationCreateLocksAndLoadsLocations() {
    ApiSubSample origin = createBasicSampleForUser(user, "origin").getSubSamples().get(0);
    ApiInventoryOperationRequests.Origin requestOrigin = new ApiInventoryOperationRequests.Origin();
    requestOrigin.setGlobalId(origin.getGlobalId());
    requestOrigin.setAmountTaken(new ApiQuantityInfo(BigDecimal.ONE, RSUnitDef.GRAM));
    ApiInventoryOperationRequests.Aliquot request = new ApiInventoryOperationRequests.Aliquot();
    request.setSampleName("aliquoted");
    request.setEachAmount(new ApiQuantityInfo(BigDecimal.ONE, RSUnitDef.GRAM));
    request.setOrigin(requestOrigin);

    assertInnerCreateLockedAndLoaded(
        () ->
            inventoryOperationManager.performOperation(
                aliquotOperation, request, List.of(origin.getId()), user));

    assertEquals(List.of(62), coordXOfSample("aliquoted"));
    assertCoordinatesContiguous(62);
    assertCountersMatchStoredRecords();
  }

  @Test
  public void perRecordBulkCreateUsesOneHolderPerRecord() {
    Statistics stats = startStatistics();
    try {
      ApiInventoryBulkOperationResult result =
          bulkOperationHandler.runBulkOperation(
              new InventoryBulkOperationConfig(
                  BulkApiOperationType.CREATE, newSamples("perRecord", 5), false, user));
      assertEquals(5, result.getSuccessCount());

      assertEquals(5, stats.getQueryStatistics(MAX_LOCATION_COORD_X_HQL).getExecutionCount());
      assertEquals(0, stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount());
    } finally {
      stats.setStatisticsEnabled(false);
    }
    assertCoordinatesContiguous(65);
    assertCountersMatchStoredRecords();
  }

  @Test
  public void suspendAndResumeKeepTheOuterHolder() {
    List<Optional<Holder>> returned = new ArrayList<>();
    List<Integer> cursorAtLock = new ArrayList<>();
    AtomicReference<Optional<Holder>> insideNewTransaction = new AtomicReference<>();
    Runnable afterFirstItem =
        () ->
            new TransactionTemplate(
                    getTxMger(),
                    new DefaultTransactionDefinition(
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW))
                .executeWithoutResult(
                    tx -> insideNewTransaction.set(workbenchAppendContext.current(workbenchId)));
    WorkbenchAppendContext spy = recordingSpy(returned, cursorAtLock, afterFirstItem);

    withSpy(spy, () -> inventoryBulkOpApiMgr.runBulkOperation(atomicCreate(newSamples("susp", 2))));

    assertTrue(insideNewTransaction.get().isEmpty());
    assertEquals(3, returned.size());
    assertSame(returned.get(1).orElseThrow(), returned.get(2).orElseThrow());
    int firstCoordX = coordXOfSample("susp0").get(0);
    assertEquals(firstCoordX + 1, cursorAtLock.get(2));
    assertTrue(workbenchAppendContext.current(workbenchId).isEmpty());
    assertCountersMatchStoredRecords();
  }

  @Test
  public void rollbackClearsHolder() {
    ApiSampleWithFullSubSamples missingTemplate = new ApiSampleWithFullSubSamples("broken");
    missingTemplate.setTemplateId(Long.MAX_VALUE);
    List<ApiInventoryRecordInfo> records =
        new ArrayList<>(List.of(new ApiSampleWithFullSubSamples("rolledBack"), missingTemplate));

    assertThrows(
        RuntimeException.class,
        () -> inventoryBulkOpApiMgr.runBulkOperation(atomicCreate(records)));

    assertTrue(workbenchAppendContext.current(workbenchId).isEmpty());
    assertEquals(60, counter("contentCountSubSamples"));
    assertEquals(60, maxCoordX());
    sampleApiMgr.createNewApiSample(sampleWithSubSamples("next", 1), user);
    assertEquals(List.of(61), coordXOfSample("next"));
  }

  @Test
  public void existingCounterDiscrepancyIsCarriedThenHealedByRemoval() {
    ApiContainer shelf = createBasicContainerForUser(user, "shelf");
    jdbc.update(
        "update Container set contentCountSubSamples=contentCountSubSamples+2,"
            + " contentCount=contentCount+2 where id=?",
        workbenchId);
    int storedBefore = counter("contentCountSubSamples");

    sampleApiMgr.createNewApiSample(sampleWithSubSamples("carried", 1), user);
    // the fast path adds one to the stored value, so the discrepancy is carried
    assertEquals(storedBefore + 1, counter("contentCountSubSamples"));

    ApiSubSample move = new ApiSubSample();
    move.setId(subSampleIdsOfSample("carried").get(0));
    move.setParentContainer(shelf);
    subSampleApiMgr.updateApiSubSample(move, user);
    // a removal recounts the workbench
    assertCountersMatchStoredRecords();
  }

  /**
   * Runs a public entry point whose transaction reads before its nested sample create: every create
   * it makes still takes the workbench lock, gets no holder, and loads the locations.
   */
  private void assertInnerCreateLockedAndLoaded(Callable<?> entryPoint) {
    List<Optional<Holder>> returned = new ArrayList<>();
    WorkbenchAppendContext spy = recordingSpy(returned, new ArrayList<>(), null);
    Statistics stats = startStatistics();
    List<String> statements;
    RecordingStatementInspector.start();
    try {
      withSpy(
          spy,
          () -> {
            try {
              entryPoint.call();
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          });
      assertTrue(stats.getCollectionStatistics(LOCATIONS_ROLE).getFetchCount() > 0);
    } finally {
      statements = RecordingStatementInspector.stop();
      stats.setStatisticsEnabled(false);
    }
    assertFalse(returned.isEmpty(), "the nested sample create locks");
    returned.forEach(holder -> assertTrue(holder.isEmpty()));
    assertTrue(
        statements.stream()
            .map(String::toLowerCase)
            .anyMatch(sql -> sql.contains("for update") && sql.contains("workbench")));
  }

  private void assertFirstStatementLocksTheWorkbench(List<String> statements) {
    assertFalse(statements.isEmpty());
    String first = statements.get(0).toLowerCase();
    assertTrue(
        first.contains("for update") && first.contains("workbench"),
        "first statement: " + statements.get(0));
  }

  private Statistics startStatistics() {
    Statistics stats = sessionFactory.getStatistics();
    stats.clear();
    stats.setStatisticsEnabled(true);
    return stats;
  }

  /**
   * A spy on the append context that records every holder {@code lockWorkbench} returns and the
   * cursor it held at that moment. {@code beforeSecondItem}, if given, runs just before the third
   * lock call, i.e. after the first item of an atomic bulk create has been placed.
   */
  @SuppressWarnings("unchecked")
  private WorkbenchAppendContext recordingSpy(
      List<Optional<Holder>> returned, List<Integer> cursorAtLock, Runnable beforeSecondItem) {
    WorkbenchAppendContext spy = Mockito.spy(workbenchAppendContext);
    doAnswer(
            invocation -> {
              if (beforeSecondItem != null && returned.size() == 2) {
                beforeSecondItem.run();
              }
              Optional<Holder> holder = (Optional<Holder>) invocation.callRealMethod();
              returned.add(holder);
              cursorAtLock.add(holder.map(Holder::getNextCoordX).orElse(null));
              return holder;
            })
        .when(spy)
        .lockWorkbench(any());
    return spy;
  }

  private void withSpy(WorkbenchAppendContext spy, Runnable action) {
    Object sampleManager = AopTestUtils.getUltimateTargetObject(sampleApiMgr);
    Object bulkManager = AopTestUtils.getUltimateTargetObject(inventoryBulkOpApiMgr);
    ReflectionTestUtils.setField(sampleManager, "workbenchAppendContext", spy);
    ReflectionTestUtils.setField(bulkManager, "workbenchAppendContext", spy);
    try {
      action.run();
    } finally {
      ReflectionTestUtils.setField(sampleManager, "workbenchAppendContext", workbenchAppendContext);
      ReflectionTestUtils.setField(bulkManager, "workbenchAppendContext", workbenchAppendContext);
    }
  }

  private InventoryBulkOperationConfig atomicCreate(List<ApiInventoryRecordInfo> records) {
    return new InventoryBulkOperationConfig(BulkApiOperationType.CREATE, records, true, user);
  }

  private static List<ApiInventoryRecordInfo> newSamples(String prefix, int count) {
    List<ApiInventoryRecordInfo> samples = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      samples.add(new ApiSampleWithFullSubSamples(prefix + i));
    }
    return samples;
  }

  static ApiSampleWithFullSubSamples sampleWithSubSamples(String name, int count) {
    ApiSampleWithFullSubSamples sample = new ApiSampleWithFullSubSamples(name);
    sample.setSubSamples(new ArrayList<>(Stream.generate(ApiSubSample::new).limit(count).toList()));
    return sample;
  }

  private int counter(String column) {
    return jdbc.queryForObject(
        "select " + column + " from Container where id=?", Integer.class, workbenchId);
  }

  private int maxCoordX() {
    return jdbc.queryForObject(
        "select max(coordX) from ContainerLocation where container_id=?",
        Integer.class,
        workbenchId);
  }

  private List<Integer> coordXOfSample(String sampleName) {
    return jdbc.queryForList(
        "select cl.coordX from ContainerLocation cl join SubSample ss on ss.parentLocation_id=cl.id"
            + " join Sample s on ss.sample_id=s.id where s.name=? and s.owner_id=?"
            + " order by cl.coordX",
        Integer.class,
        sampleName,
        user.getId());
  }

  private List<Long> subSampleIdsOfSample(String sampleName) {
    return jdbc.queryForList(
        "select ss.id from SubSample ss join Sample s on ss.sample_id=s.id"
            + " where s.name=? and s.owner_id=?",
        Long.class,
        sampleName,
        user.getId());
  }

  private void assertCoordinatesContiguous(int expectedCount) {
    List<Integer> coords =
        jdbc.queryForList(
            "select coordX from ContainerLocation where container_id=? order by coordX",
            Integer.class,
            workbenchId);
    assertEquals(IntStream.rangeClosed(1, expectedCount).boxed().toList(), coords);
  }

  private void assertCountersMatchStoredRecords() {
    assertWorkbenchCountersMatchStoredRecords(jdbc, workbenchId);
  }

  /** Each workbench counter equals an SQL count of the locations holding that type. */
  static void assertWorkbenchCountersMatchStoredRecords(JdbcTemplate jdbc, Long workbenchId) {
    int subSamples = countStored(jdbc, "SubSample", workbenchId);
    int containers = countStored(jdbc, "Container", workbenchId);
    int instruments = countStored(jdbc, "InstrumentEntity", workbenchId);
    assertEquals(
        List.of(subSamples + containers + instruments, subSamples, containers, instruments),
        jdbc.queryForObject(
            "select contentCount, contentCountSubSamples, contentCountContainers,"
                + " contentCountInstruments from Container where id=?",
            (rs, row) -> List.of(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
            workbenchId));
  }

  private static int countStored(JdbcTemplate jdbc, String table, Long workbenchId) {
    return jdbc.queryForObject(
        "select count(*) from "
            + table
            + " r join ContainerLocation cl on r.parentLocation_id=cl.id where cl.container_id=?",
        Integer.class,
        workbenchId);
  }
}
