package com.researchspace.service.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v1.controller.SamplesApiController;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.dao.ContainerDao;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.ContainerLocation;
import com.researchspace.testutils.RecordingStatementInspector;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.List;
import java.util.stream.IntStream;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.BindException;

/**
 * A create inside a transaction that has already read keeps the RSDEV-1958 lock and loads the
 * workbench's locations (RSDEV-1974): only a transaction whose first statement is the lock may
 * append without loading them. The test's own outer transaction is that earlier-reading
 * transaction, as for CSV import and Inventory operations, which call the sample create from inside
 * theirs.
 */
public class WorkbenchAppendLegacyPathTest extends SpringTransactionalTest {

  private @Autowired WorkbenchAppendContext workbenchAppendContext;
  private @Autowired ContainerDao containerDao;
  private @Autowired SamplesApiController samplesController;

  private User user;
  private Container workbench;

  @BeforeEach
  public void setUp() throws Exception {
    user = createAndSaveUserIfNotExists(getRandomAlphabeticString("wblegacy"));
    initialiseContentWithEmptyContent(user);
    logoutAndLoginAs(user);
    createBasicSampleForUser(user);
    sessionFactory.getCurrentSession().flush();
    workbench = containerDao.getWorkbenchForUser(user);
  }

  @Test
  public void preReadOuterTransactionUsesLegacyPath() {
    int subSamplesBefore = workbench.getContentCountSubSamples();

    RecordingStatementInspector.start();
    sampleApiMgr.createNewApiSample(new ApiSampleWithFullSubSamples("legacy"), user);
    assertLockedWithoutHolder(RecordingStatementInspector.stop());

    assertLegacyPlacement(subSamplesBefore + 1);
  }

  @Test
  public void csvImportStyleCreateUsesLegacyPath() throws Exception {
    int subSamplesBefore = workbench.getContentCountSubSamples();
    ApiSampleWithFullSubSamples imported = new ApiSampleWithFullSubSamples("imported");

    RecordingStatementInspector.start();
    samplesController.createNewSample(imported, new BindException(imported, "sample"), user);
    assertLockedWithoutHolder(RecordingStatementInspector.stop());

    assertLegacyPlacement(subSamplesBefore + 1);
  }

  @Test
  public void unlockedSubSampleCreateUsesLegacyPath() {
    int subSamplesBefore = workbench.getContentCountSubSamples();
    Long sampleId = createBasicSampleForUser(user, "parent").getId();

    subSampleApiMgr.addNewApiSubSampleToSample(new ApiSubSample("extra"), sampleId, user);

    assertTrue(workbenchAppendContext.current(workbench.getId()).isEmpty());
    assertLegacyPlacement(subSamplesBefore + 2);
  }

  private void assertLockedWithoutHolder(List<String> statements) {
    assertTrue(
        statements.stream().anyMatch(sql -> sql.toLowerCase().contains("for update")),
        "the workbench lock still runs");
    assertTrue(workbenchAppendContext.current(workbench.getId()).isEmpty());
  }

  private void assertLegacyPlacement(int expectedSubSamples) {
    List<ContainerLocation> locations = workbench.getLocations();
    assertTrue(Hibernate.isInitialized(locations));
    assertEquals(expectedSubSamples, workbench.getContentCountSubSamples());
    assertEquals(
        locations.stream().filter(l -> l.getStoredRecord() != null).count(),
        workbench.getContentCount());
    assertEquals(
        IntStream.rangeClosed(1, locations.size()).boxed().toList(),
        locations.stream().map(ContainerLocation::getCoordX).sorted().toList());
  }
}
