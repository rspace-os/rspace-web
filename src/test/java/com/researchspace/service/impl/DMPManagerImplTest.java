package com.researchspace.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.dao.DMPDao;
import com.researchspace.model.User;
import com.researchspace.model.dmps.DMPSource;
import com.researchspace.model.dmps.DMPUser;
import com.researchspace.model.dmps.DmpDto;
import com.researchspace.service.dmp.DmpSourceDetector;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class DMPManagerImplTest {

  private @Mock DMPDao dmpDao;
  private @Mock DmpSourceDetector detector;
  private @Mock PlatformTransactionManager transactionManager;
  private DMPManagerImpl manager;
  private User user;

  @BeforeEach
  void setUp() {
    manager = new DMPManagerImpl(dmpDao);
    manager.setSourceDetector(detector);
    manager.setTransactionManager(transactionManager);
    user = TestFactory.createAnyUser("any");
  }

  @Test
  void findingPlansReadsNoFileAndSavesNothing() {
    givenPlans(plan(1L, DMPSource.UNKNOWN));

    assertEquals(DMPSource.UNKNOWN, manager.findDMPsForUser(user).get(0).getSource());
    verifyNoInteractions(detector, transactionManager);
    verify(dmpDao, never()).detach(any());
  }

  @Test
  void planWithKnownSourceIsNotDetected() {
    givenPlans(plan(1L, DMPSource.DMP_ONLINE));

    assertEquals(DMPSource.DMP_ONLINE, manager.detectMissingSources(user).get(0).getSource());
    verifyNoInteractions(detector, transactionManager);
  }

  @Test
  void unknownPlanCarriesDetectedSourceAndSavesItInItsOwnTransaction() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    DMPUser storedRow = plan(1L, DMPSource.UNKNOWN);
    givenPlans(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.ARGOS);
    when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    when(dmpDao.get(1L)).thenReturn(storedRow);

    assertThat(manager.detectMissingSources(user)).containsExactly(plan);

    assertEquals(DMPSource.ARGOS, plan.getSource());
    assertEquals(DMPSource.ARGOS, storedRow.getSource());
    verify(dmpDao).detach(plan);
    ArgumentCaptor<TransactionDefinition> definition =
        ArgumentCaptor.forClass(TransactionDefinition.class);
    verify(transactionManager).getTransaction(definition.capture());
    assertEquals(
        TransactionDefinition.PROPAGATION_REQUIRES_NEW,
        definition.getValue().getPropagationBehavior());
  }

  @Test
  void failedSaveDoesNotThrowAndPlanKeepsItsSavedSource() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    givenPlans(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.DMP_TOOL);
    when(transactionManager.getTransaction(any()))
        .thenThrow(new IllegalStateException("database down"));

    assertDoesNotThrow(() -> manager.detectMissingSources(user));
    assertEquals(DMPSource.UNKNOWN, plan.getSource());
  }

  @Test
  void planStillUnknownAfterDetectionIsNotSaved() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    givenPlans(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.UNKNOWN);

    assertEquals(DMPSource.UNKNOWN, manager.detectMissingSources(user).get(0).getSource());
    verifyNoInteractions(transactionManager);
    verify(dmpDao, never()).detach(any());
  }

  @Test
  void importLocksTheUsersPlansBeforeLookingThemUp() {
    givenPlansWithId();

    importPlan(DMPSource.DMP_ONLINE);

    InOrder order = inOrder(dmpDao);
    order.verify(dmpDao).lockPlansOf(user);
    order.verify(dmpDao).findAllByDmpId("id1", user);
  }

  @Test
  void importUpdatesTheNewestPlanFromThePlatform() {
    DMPUser older = plan(1L, DMPSource.DMP_ONLINE);
    DMPUser newer = plan(2L, DMPSource.DMP_ONLINE);
    givenPlansWithId(newer, older);

    assertSame(newer, importPlan(DMPSource.DMP_ONLINE));
  }

  @Test
  void importFromOnePlatformAddsAPlanBesideAnotherPlatformsPlan() {
    DMPUser other = plan(1L, DMPSource.DMP_ONLINE);
    givenPlansWithId(other);

    DMPUser saved = importPlan(DMPSource.DMP_ASSISTANT);

    assertNotSame(other, saved);
    assertEquals(DMPSource.DMP_ASSISTANT, saved.getSource());
    assertEquals(DMPSource.DMP_ONLINE, other.getSource());
    verifyNoInteractions(detector);
  }

  @Test
  void importPrefersThePlatformsPlanToANewerUnknownOne() {
    DMPUser fromPlatform = plan(1L, DMPSource.DMP_ASSISTANT);
    DMPUser unknown = plan(2L, DMPSource.UNKNOWN);
    givenPlansWithId(unknown, fromPlatform);

    assertSame(fromPlatform, importPlan(DMPSource.DMP_ASSISTANT));
    assertEquals(DMPSource.UNKNOWN, unknown.getSource());
    verifyNoInteractions(detector);
  }

  @Test
  void importSavesAnUnknownPlanWhoseFileShowsNoOtherPlatformWithThePlatform() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    givenPlansWithId(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.UNKNOWN);

    assertSame(plan, importPlan(DMPSource.DMP_ONLINE));
    assertEquals(DMPSource.DMP_ONLINE, plan.getSource());
    verify(dmpDao).save(plan);
  }

  @Test
  void importLeavesAnUnknownPlanWhoseFileIsFromAnotherPlatform() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    givenPlansWithId(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.DMP_ONLINE);

    assertNotSame(plan, importPlan(DMPSource.DMP_ASSISTANT));
    assertEquals(DMPSource.UNKNOWN, plan.getSource());
  }

  @Test
  void importFindsAPlanByAFormerIdAndGivesItTheImportedId() {
    DMPUser legacy = plan(1L, DMPSource.UNKNOWN);
    givenPlansWithId();
    when(dmpDao.findAllByDmpId("old-id", user)).thenReturn(List.of(legacy));
    when(detector.detect(legacy)).thenReturn(DMPSource.UNKNOWN);
    when(dmpDao.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    DMPUser saved =
        manager.saveImportedPlan(
            user, imported(DMPSource.DMP_ONLINE), null, List.of("old-id"), plan -> {});

    assertSame(legacy, saved);
    assertEquals("id1", legacy.getDmpId());
  }

  @Test
  void onlyAMatchedPlanGetsTheFurtherChanges() {
    DMPUser existing = plan(1L, DMPSource.DSW);
    givenPlansWithId(existing);
    when(dmpDao.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    manager.saveImportedPlan(
        user, imported(DMPSource.DSW), null, List.of(), plan -> plan.setTitle("Renamed"));
    assertEquals("Renamed", existing.getTitle());

    givenPlansWithId();
    DMPUser added =
        manager.saveImportedPlan(
            user, imported(DMPSource.DSW), null, List.of(), plan -> plan.setTitle("Renamed"));
    assertEquals("Imported", added.getTitle());
  }

  @Test
  void reimportedUnknownPlanWhoseFileIsFromThePlatformAdoptsIt() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    givenPlansWithId(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.DMP_TOOL);

    assertTrue(manager.hasPlanAdoptingConfirmedSource("id1", user, DMPSource.DMP_TOOL));
    assertEquals(DMPSource.DMP_TOOL, plan.getSource());
    verify(dmpDao).save(plan);
  }

  @Test
  void reimportedUnknownPlanWhoseFileShowsNoPlatformIsFoundButLeftUnknown() {
    DMPUser plan = plan(1L, DMPSource.UNKNOWN);
    givenPlansWithId(plan);
    when(detector.detect(plan)).thenReturn(DMPSource.UNKNOWN);

    assertTrue(manager.hasPlanAdoptingConfirmedSource("id1", user, DMPSource.DMP_TOOL));
    assertEquals(DMPSource.UNKNOWN, plan.getSource());
    verify(dmpDao, never()).save(any());
  }

  @Test
  void planFromAnotherPlatformIsNotReported() {
    givenPlansWithId(plan(1L, DMPSource.ARGOS));

    assertFalse(manager.hasPlanAdoptingConfirmedSource("id1", user, DMPSource.DMP_TOOL));
    verifyNoInteractions(detector);
    verify(dmpDao, never()).save(any());
  }

  @Test
  void noPlanWithTheIdIsReported() {
    givenPlansWithId();

    assertFalse(manager.hasPlanAdoptingConfirmedSource("id1", user, DMPSource.DMP_TOOL));
    verifyNoInteractions(detector);
  }

  private void givenPlansWithId(DMPUser... plansNewestFirst) {
    when(dmpDao.findAllByDmpId("id1", user)).thenReturn(List.of(plansNewestFirst));
  }

  private DMPUser importPlan(DMPSource platform) {
    when(dmpDao.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    return manager.saveImportedPlan(user, imported(platform), null);
  }

  private DmpDto imported(DMPSource platform) {
    return new DmpDto("id1", "Imported", platform, null, null);
  }

  private void givenPlans(DMPUser... plans) {
    when(dmpDao.findDMPsForUser(user)).thenReturn(List.of(plans));
  }

  private DMPUser plan(long id, DMPSource source) {
    DMPUser plan = new DMPUser(user, new DmpDto("id" + id, "title" + id, source, null, null));
    ReflectionTestUtils.setField(plan, "id", id);
    return plan;
  }
}
