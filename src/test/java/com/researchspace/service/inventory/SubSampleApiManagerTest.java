package com.researchspace.service.inventory;

import static com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.CHANGE_OWNER;
import static com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.LIMITED_READ;
import static com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.READ;
import static com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction.UPDATE;
import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.axiope.search.SearchUtils;
import com.researchspace.Constants;
import com.researchspace.api.v1.auth.ApiRuntimeException;
import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiContainerLocation;
import com.researchspace.api.v1.model.ApiExtraField;
import com.researchspace.api.v1.model.ApiExtraField.ExtraFieldTypeEnum;
import com.researchspace.api.v1.model.ApiInventoryEditLock;
import com.researchspace.api.v1.model.ApiInventoryEditLock.ApiInventoryEditLockStatus;
import com.researchspace.api.v1.model.ApiInventoryEntityField;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiQuantityInfo;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSampleWithoutSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.api.v1.model.ApiSubSampleInfo;
import com.researchspace.api.v1.model.ApiSubSampleInfoWithSampleInfo;
import com.researchspace.api.v1.model.ApiSubSampleNote;
import com.researchspace.api.v1.model.ApiSubSampleSearchResult;
import com.researchspace.core.util.SortOrder;
import com.researchspace.dao.SampleTemplateDao;
import com.researchspace.dao.SubSampleDao;
import com.researchspace.model.Community;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.events.InventoryAccessEvent;
import com.researchspace.model.events.InventoryCreationEvent;
import com.researchspace.model.events.InventoryDeleteEvent;
import com.researchspace.model.events.InventoryEditingEvent;
import com.researchspace.model.events.InventoryMoveEvent;
import com.researchspace.model.inventory.ContainerLocation;
import com.researchspace.model.inventory.InventoryFile;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.inventory.field.ExtraField;
import com.researchspace.model.inventory.field.ExtraLinkField;
import com.researchspace.model.inventory.field.InventoryAttachmentField;
import com.researchspace.model.inventory.field.InventoryChoiceFieldDef;
import com.researchspace.model.inventory.field.InventoryEntityField;
import com.researchspace.model.inventory.field.InventoryLink;
import com.researchspace.model.inventory.field.InventoryLinkField;
import com.researchspace.model.inventory.field.InventoryRadioFieldDef;
import com.researchspace.model.units.QuantityInfo;
import com.researchspace.model.units.RSUnitDef;
import com.researchspace.service.inventory.impl.InventoryEditLockTracker;
import com.researchspace.service.inventory.impl.SubSampleDuplicateConfig;
import com.researchspace.testutils.SpringTransactionalTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

public class SubSampleApiManagerTest extends SpringTransactionalTest {

  private @Autowired InventoryEditLockTracker invLockTracker;
  private @Autowired SampleTemplateDao sampleTemplateDao;
  private ApplicationEventPublisher mockPublisher;

  private User testUser;
  private @Autowired SubSampleDao dao;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();

    sampleTemplateDao.resetDefaultTemplateOwner();
    testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser);
    assertTrue(testUser.isContentInitialized());

    mockPublisher = Mockito.mock(ApplicationEventPublisher.class);
    sampleApiMgr.setPublisher(mockPublisher);
    subSampleApiMgr.setPublisher(mockPublisher);
  }

  @Test
  public void subSampleRetrievalAndPagination() {
    /* let's create another user, as first one ever created may be creator of
     * default templates which would break pagination assertions */
    testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser);

    // create two samples with 6 subsamples each
    ApiSampleWithFullSubSamples newSample1 = new ApiSampleWithFullSubSamples("mySample 1");
    newSample1.setSubSamples(Collections.nCopies(6, new ApiSubSample()));
    sampleApiMgr.createNewApiSample(newSample1, testUser);

    ApiSampleWithFullSubSamples newSample2 = new ApiSampleWithFullSubSamples("mySample 2");
    newSample2.setSubSamples(Collections.nCopies(6, new ApiSubSample()));
    sampleApiMgr.createNewApiSample(newSample2, testUser);

    // default pagination criteria
    ApiSubSampleSearchResult defaultSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser);
    assertEquals(12, defaultSubSamplesResult.getTotalHits().intValue());
    assertThat(defaultSubSamplesResult.getSubSamples()).hasSize(10);
    assertEquals(0, defaultSubSamplesResult.getPageNumber().intValue());
    assertEquals("mySample 2.06", defaultSubSamplesResult.getSubSamples().get(0).getName());
    assertEquals("mySample 1.03", defaultSubSamplesResult.getSubSamples().get(9).getName());

    // delete one of the subsamples
    subSampleApiMgr.markSubSampleAsDeleted(
        defaultSubSamplesResult.getSubSamples().get(0).getId(), testUser, false);

    // try retrieving all active subsamples
    PaginationCriteria<SubSample> pgCrit =
        PaginationCriteria.createDefaultForClass(SubSample.class);
    pgCrit.setGetAllResults();
    ApiSubSampleSearchResult allSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(pgCrit, null, null, testUser);
    assertEquals(11, allSubSamplesResult.getTotalHits().intValue());
    assertThat(allSubSamplesResult.getSubSamples()).hasSize(11);
    assertEquals(0, allSubSamplesResult.getPageNumber().intValue());
    assertEquals("mySample 2.05", allSubSamplesResult.getSubSamples().get(0).getName());
    assertEquals("mySample 1.01", allSubSamplesResult.getSubSamples().get(10).getName());

    // ordered by global id asc, including deleted items
    pgCrit.setOrderBy(SearchUtils.ORDER_BY_GLOBAL_ID);
    pgCrit.setSortOrder(SortOrder.ASC);
    allSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(
            pgCrit, null, InventorySearchDeletedOption.INCLUDE, testUser);
    assertEquals(12, allSubSamplesResult.getTotalHits().intValue());
    assertThat(allSubSamplesResult.getSubSamples()).hasSize(12);
    assertEquals(0, allSubSamplesResult.getPageNumber().intValue());
    assertEquals("mySample 1.01", allSubSamplesResult.getSubSamples().get(0).getName());
    assertEquals("mySample 2.06", allSubSamplesResult.getSubSamples().get(11).getName());
  }

  @Test
  public void subSampleListLoadsParentSampleFieldsInFixedStatements() throws Exception {
    ListingCounts fiveSamples = listSubSamplesAfterAddingComplexSamples(5, 5);
    ListingCounts tenSamples = listSubSamplesAfterAddingComplexSamples(5, 10);

    for (ListingCounts counts : List.of(fiveSamples, tenSamples)) {
      assertEquals(1, counts.fetches(SampleEntity.class, "fields"));
      assertEquals(1, counts.fetches(SampleEntity.class, "extraFields"));
      assertEquals(1, counts.fetches(InventoryAttachmentField.class, "files"));
      // Each collection uses one batch for either page size, including eager to-ones.
      assertEquals(0, counts.fetches(InventoryEntityField.class));
      assertEquals(0, counts.fetches(InventoryLink.class));
      assertEquals(0, counts.fetches(InventoryChoiceFieldDef.class));
      assertEquals(0, counts.fetches(InventoryRadioFieldDef.class));
      assertEquals(0, counts.fetchesOfSubtypes(EcatMediaFile.class));
    }
    // Other per-sample loads are left to RSDEV-1754 and RSDEV-1752, so only they may grow.
    assertThat(tenSamples.statements() - fiveSamples.statements())
        .isLessThanOrEqualTo(tenSamples.outOfScopeFetches() - fiveSamples.outOfScopeFetches());
  }

  @Test
  public void deletedAttachmentFieldsShareTheFilesBatchOfActiveOnes() throws IOException {
    Long sampleWithActiveField = createComplexSampleForUser(testUser).getId();
    attachGalleryFile(sampleWithActiveField);
    Long activeFieldId = attachmentFieldOf(sampleWithActiveField).getId();
    Long sampleWithDeletedField = createComplexSampleForUser(testUser).getId();
    attachGalleryFile(sampleWithDeletedField);
    InventoryAttachmentField deletedField = attachmentFieldOf(sampleWithDeletedField);
    deletedField.setDeleted(true);
    Long deletedFieldId = deletedField.getId();
    sessionFactory.getCurrentSession().flush();
    clearSessionAndEvictAll();

    Statistics stats = sessionFactory.getStatistics();
    boolean statsWereEnabled = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    stats.clear();
    try {
      ApiSubSampleSearchResult result =
          subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser);
      ListingCounts counts = new ListingCounts(stats);

      // The batch also loads the deleted field's file history, but in the same statement.
      assertEquals(1, counts.fetches(InventoryAttachmentField.class, "files"));
      assertEquals(0, counts.fetchesOfSubtypes(EcatMediaFile.class));
      assertThat(listedFieldsOf(result, sampleWithActiveField))
          .filteredOn(f -> activeFieldId.equals(f.getId()))
          .singleElement()
          .satisfies(f -> assertNotNull(f.getAttachment()));
      assertThat(listedFieldsOf(result, sampleWithDeletedField))
          .isNotEmpty()
          .noneMatch(f -> deletedFieldId.equals(f.getId()));
    } finally {
      stats.setStatisticsEnabled(statsWereEnabled);
    }
  }

  /**
   * Adds complex samples (one subsample each, with a link field and a link extra field) until the
   * user has {@code totalSamples}, then lists the subsamples with Hibernate statistics on. Each
   * sample's attachment field held a file that was then replaced; the current file is, in turn, an
   * upload with no Gallery link, a Gallery document or a Gallery image.
   */
  private ListingCounts listSubSamplesAfterAddingComplexSamples(int toAdd, int totalSamples)
      throws Exception {
    int fieldCount = findComplexSampleTemplate(testUser).getActiveFields().size() + 1;
    for (int i = 0; i < toAdd; i++) {
      Long sampleId = createComplexSampleForUser(testUser).getId();
      addLinkFields(sampleId);
      attachReplacedFile(sampleId, totalSamples - toAdd + i);
    }
    sessionFactory.getCurrentSession().flush();
    clearSessionAndEvictAll();

    Statistics stats = sessionFactory.getStatistics();
    boolean statsWereEnabled = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    stats.clear();
    try {
      ApiSubSampleSearchResult result =
          subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser);

      assertThat(result.getSubSamples()).hasSize(totalSamples);
      assertThat(result.getSubSamples())
          .extracting(ss -> ss.getSampleInfo().getId())
          .doesNotHaveDuplicates();
      assertThat(result.getSubSamples())
          .allSatisfy(
              ss -> {
                ApiSampleWithoutSubSamples sample = ss.getSampleInfo();
                assertParentSampleBagsHaveNoDuplicateElements(sample.getId());
                assertThat(sample.getFields())
                    .hasSize(fieldCount)
                    .anySatisfy(f -> assertNotNull(f.getLink()))
                    .anySatisfy(f -> assertNotNull(f.getDefinition()))
                    .anySatisfy(
                        f -> {
                          InventoryFile expected = currentAttachments.get(sample.getId());
                          assertNotNull(f.getAttachment());
                          assertEquals(expected.getId(), f.getAttachment().getId());
                          assertEquals(
                              expected.getMediaFileGlobalIdentifier(),
                              f.getAttachment().getMediaFileGlobalId());
                        });
                assertThat(sample.getExtraFields())
                    .hasSize(2)
                    .anySatisfy(f -> assertNotNull(f.getLink()));
              });
      return new ListingCounts(stats);
    } finally {
      stats.setStatisticsEnabled(statsWereEnabled);
    }
  }

  private void assertParentSampleBagsHaveNoDuplicateElements(Long sampleId) {
    Sample sample = sessionFactory.getCurrentSession().get(Sample.class, sampleId);
    assertThat(sample.getActiveFields())
        .extracting(InventoryEntityField::getId)
        .doesNotHaveDuplicates();
    assertThat(sample.getActiveExtraFields()).extracting(ExtraField::getId).doesNotHaveDuplicates();
    for (InventoryEntityField field : sample.getActiveFields()) {
      if (field instanceof InventoryAttachmentField attachmentField) {
        assertThat(attachmentField.getFiles())
            .extracting(InventoryFile::getId)
            .doesNotHaveDuplicates()
            .hasSize(2);
      }
    }
  }

  private void addLinkFields(Long sampleId) {
    Sample sample = sessionFactory.getCurrentSession().get(Sample.class, sampleId);
    InventoryLinkField linkField = new InventoryLinkField("linkField");
    linkField.setLink(newLink());
    sample.addSampleField(linkField);
    ExtraLinkField extraLinkField = new ExtraLinkField();
    extraLinkField.setCreatedBy(testUser.getUsername());
    extraLinkField.setModifiedBy(testUser.getUsername());
    extraLinkField.setLink(newLink());
    sample.addExtraField(extraLinkField);
  }

  private void attachGalleryFile(Long sampleId) throws IOException {
    addGalleryFileToInventoryItem(attachmentFieldOf(sampleId).getOid(), testUser);
  }

  /** Current attachment of each sample added by {@link #attachReplacedFile}, by sample id. */
  private final Map<Long, InventoryFile> currentAttachments = new HashMap<>();

  private void attachReplacedFile(Long sampleId, int shape) throws Exception {
    GlobalIdentifier fieldOid = attachmentFieldOf(sampleId).getOid();
    addGalleryFileToInventoryItem(fieldOid, testUser);
    InventoryFile current =
        switch (shape % 3) {
          case 0 -> addFileAttachmentToInventoryItem(fieldOid, testUser);
          case 1 ->
              inventoryFileApiMgr.attachGalleryFileToInventoryRecord(
                  fieldOid, addDocumentToGallery(testUser).getOid(), testUser);
          default -> addGalleryFileToInventoryItem(fieldOid, testUser);
        };
    currentAttachments.put(sampleId, current);
  }

  private List<ApiInventoryEntityField> listedFieldsOf(
      ApiSubSampleSearchResult result, Long sampleId) {
    return result.getSubSamples().stream()
        .filter(ss -> sampleId.equals(ss.getSampleInfo().getId()))
        .findFirst()
        .orElseThrow()
        .getSampleInfo()
        .getFields();
  }

  private InventoryAttachmentField attachmentFieldOf(Long sampleId) {
    Sample sample = sessionFactory.getCurrentSession().get(Sample.class, sampleId);
    return sample.getActiveFields().stream()
        .filter(InventoryAttachmentField.class::isInstance)
        .map(InventoryAttachmentField.class::cast)
        .findFirst()
        .orElseThrow();
  }

  private InventoryLink newLink() {
    InventoryLink link = new InventoryLink();
    link.setGlobalIdTarget(new GlobalIdentifier("SA1"));
    link.setRelationType("References");
    return link;
  }

  /** A snapshot of the statement count and the non-zero lazy collection and entity fetches. */
  private record ListingCounts(
      long statements, Map<String, Long> collectionFetches, Map<String, Long> entityFetches) {
    ListingCounts(Statistics stats) {
      this(
          stats.getPrepareStatementCount(),
          nonZero(
              stats.getCollectionRoleNames(),
              role -> stats.getCollectionStatistics(role).getFetchCount()),
          nonZero(stats.getEntityNames(), e -> stats.getEntityStatistics(e).getFetchCount()));
    }

    private static Map<String, Long> nonZero(String[] names, ToLongFunction<String> count) {
      return Arrays.stream(names)
          .filter(name -> count.applyAsLong(name) > 0)
          .collect(Collectors.toMap(name -> name, count::applyAsLong));
    }

    /** Per-sample loads that RSDEV-1754 (files, barcodes, identifiers) and RSDEV-1752 cover. */
    long outOfScopeFetches() {
      long collections =
          Stream.of("files", "barcodes", "identifiers", "subSamples")
                  .mapToLong(role -> fetches(SampleEntity.class, role))
                  .sum()
              + Stream.of("files", "barcodes", "identifiers", "extraFields")
                  .mapToLong(role -> fetches(SubSample.class, role))
                  .sum();
      return collections + fetches(ContainerLocation.class);
    }

    long fetches(Class<?> owner, String collection) {
      return collectionFetches.getOrDefault(owner.getName() + "." + collection, 0L);
    }

    long fetches(Class<?> entity) {
      return entityFetches.getOrDefault(entity.getName(), 0L);
    }

    long fetchesOfSubtypes(Class<?> type) {
      return entityFetches.entrySet().stream()
          .filter(e -> isSubtype(e.getKey(), type))
          .mapToLong(Map.Entry::getValue)
          .sum();
    }

    private static boolean isSubtype(String entityName, Class<?> type) {
      try {
        return type.isAssignableFrom(Class.forName(entityName));
      } catch (ClassNotFoundException e) {
        return false;
      }
    }
  }

  @Test
  public void groupOwnedSubSampleVisibilityInsideAndOutsideGroup() {

    // create a pi, with a group
    User pi = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, testUser);

    // add the group to a new community managed by commAdmin
    User commAdmin = createAndSaveAdminUser();
    Community comm = createAndSaveCommunity(commAdmin, getRandomAlphabeticString("newCommunity"));
    logoutAndLoginAs(commAdmin);
    communityMgr.addGroupToCommunity(group.getId(), comm.getId(), commAdmin);

    // create user outside group
    User otherUser = createAndSaveUserIfNotExists("other");
    initialiseContentWithEmptyContent(otherUser);

    // create basic sample for each user
    ApiSubSample testUserSubSample =
        createBasicSampleForUser(testUser, "testUser's sample").getSubSamples().get(0);
    ApiSubSample piSubSample = createBasicSampleForUser(pi, "pi's sample").getSubSamples().get(0);
    ApiSubSample otherUserSubSample =
        createBasicSampleForUser(otherUser, "otherUser's sample").getSubSamples().get(0);

    /*
     * check visibility for 'testUser' group member
     */

    // testUser see pi's subsample in default listing
    ApiSubSampleSearchResult testUserSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser);
    assertEquals(2, testUserSubSamplesResult.getTotalHits().intValue());
    ApiSubSampleInfo retrievedTestUserSubSample =
        testUserSubSamplesResult.getSubSamples().stream()
            .filter(subSample -> subSample.getId().equals(testUserSubSample.getId()))
            .findFirst()
            .orElseThrow();
    assertEquals(testUserSubSample.getName(), retrievedTestUserSubSample.getName());
    ApiSubSampleInfo retrievedPiSubSample =
        testUserSubSamplesResult.getSubSamples().stream()
            .filter(subSample -> subSample.getId().equals(piSubSample.getId()))
            .findFirst()
            .orElseThrow();
    assertEquals(piSubSample.getName(), retrievedPiSubSample.getName());
    // testUser can query full details of pi's subsample
    ApiSubSample fullPiSubSample =
        subSampleApiMgr.getApiSubSampleById(retrievedPiSubSample.getId(), testUser);
    assertFalse(fullPiSubSample.isClearedForPublicView());

    // testUser have update permission to pi's subsample
    assertThat(fullPiSubSample.getPermittedActions()).contains(UPDATE);
    assertThat(fullPiSubSample.getPermittedActions()).contains(READ);
    assertThat(fullPiSubSample.getPermittedActions()).doesNotContain(CHANGE_OWNER);
    // testUser can only see public details of other user's subsample
    ApiSubSample subSampleRetrievedByTestUser =
        subSampleApiMgr.getApiSubSampleById(otherUserSubSample.getId(), testUser);
    assertTrue(subSampleRetrievedByTestUser.isClearedForPublicView());

    /*
     * check visibility for 'pi' group member
     */

    // pi see user's subsample in default listing
    ApiSubSampleSearchResult piSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, pi);
    assertEquals(2, piSubSamplesResult.getTotalHits().intValue());
    retrievedTestUserSubSample =
        piSubSamplesResult.getSubSamples().stream()
            .filter(subSample -> subSample.getId().equals(testUserSubSample.getId()))
            .findFirst()
            .orElseThrow();
    assertEquals(testUserSubSample.getName(), retrievedTestUserSubSample.getName());
    retrievedPiSubSample =
        piSubSamplesResult.getSubSamples().stream()
            .filter(subSample -> subSample.getId().equals(piSubSample.getId()))
            .findFirst()
            .orElseThrow();
    assertEquals(piSubSample.getName(), retrievedPiSubSample.getName());
    // pi can query full details of testUsers's subsample
    ApiSubSample fullTestUserSubSample =
        subSampleApiMgr.getApiSubSampleById(retrievedTestUserSubSample.getId(), pi);
    assertEquals(testUserSubSample.getName(), fullTestUserSubSample.getName());
    // pi have update and transfer permission to user's subsample
    assertThat(fullTestUserSubSample.getPermittedActions())
        .containsExactlyInAnyOrder(UPDATE, CHANGE_OWNER, READ);
    // pi only see public details of other user's subsample
    ApiSubSample subSampleRetrievedByPi =
        subSampleApiMgr.getApiSubSampleById(otherUserSubSample.getId(), pi);
    assertTrue(subSampleRetrievedByPi.isClearedForPublicView());

    /*
     * check visibility for 'other user' who is outside any group
     */

    // other user only see own subsample in default listing
    ApiSubSampleSearchResult otherUserSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, otherUser);
    assertEquals(1, otherUserSamplesResult.getTotalHits().intValue());
    assertEquals(
        otherUserSubSample.getName(), otherUserSamplesResult.getSubSamples().get(0).getName());
    // will only have public details for other subsample
    ApiSubSample subSampleRetrievedByOtherUser =
        subSampleApiMgr.getApiSubSampleById(testUserSubSample.getId(), otherUser);
    assertTrue(subSampleRetrievedByOtherUser.isClearedForPublicView());
    subSampleRetrievedByOtherUser =
        subSampleApiMgr.getApiSubSampleById(piSubSample.getId(), otherUser);
    assertTrue(subSampleRetrievedByOtherUser.isClearedForPublicView());

    /*
     * check visibility for community admin administering the group
     */

    // community admin see all subsamples in the community
    ApiSubSampleSearchResult commAdminSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, commAdmin);
    assertEquals(2, commAdminSubSamplesResult.getTotalHits().intValue());
    // community admin can limit to individual user's subsample
    commAdminSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, testUser.getUsername(), null, commAdmin);
    assertEquals(1, commAdminSubSamplesResult.getTotalHits().intValue());
    assertEquals(
        testUserSubSample.getName(), commAdminSubSamplesResult.getSubSamples().get(0).getName());
    // community admin can query details of a subsample within community
    fullTestUserSubSample =
        subSampleApiMgr.getApiSubSampleById(testUserSubSample.getId(), commAdmin);
    assertEquals(testUserSubSample.getName(), fullTestUserSubSample.getName());
    // community admin only have read access to subsample within community
    assertThat(fullTestUserSubSample.getPermittedActions()).hasSize(1);
    assertThat(fullTestUserSubSample.getPermittedActions()).contains(READ);
    // community admin will only have public details for subsample of user outside the community
    ApiSubSample subSampleRetrievedByCommAdmin =
        subSampleApiMgr.getApiSubSampleById(otherUserSubSample.getId(), commAdmin);
    assertTrue(subSampleRetrievedByCommAdmin.isClearedForPublicView());

    /*
     * check visibility for system admin
     */
    User sysadmin = createAndSaveSysadminUser();
    // system admin see all subsamples in the system
    ApiSubSampleSearchResult systemAdminSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, sysadmin);
    assertTrue(systemAdminSubSamplesResult.getTotalHits().intValue() > 2);
    // system admin can limit to individual user's subsamples
    systemAdminSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(null, testUser.getUsername(), null, sysadmin);
    assertEquals(1, systemAdminSubSamplesResult.getTotalHits().intValue());
    assertEquals(
        testUserSubSample.getName(), systemAdminSubSamplesResult.getSubSamples().get(0).getName());
    // system admin can query details of any subsample
    fullTestUserSubSample =
        subSampleApiMgr.getApiSubSampleById(testUserSubSample.getId(), sysadmin);
    assertEquals(testUserSubSample.getName(), fullTestUserSubSample.getName());
    ApiSubSample fullOtherUserSubSample =
        subSampleApiMgr.getApiSubSampleById(otherUserSubSample.getId(), sysadmin);
    assertEquals(otherUserSubSample.getName(), fullOtherUserSubSample.getName());
    // system admin have only read access to any subsample
    assertThat(fullOtherUserSubSample.getPermittedActions()).containsExactly(READ);
  }

  @Test
  public void whitelistedSubSampleVisibilityInGroups() {
    // create users and two groups
    User pi1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi"), Constants.PI_ROLE);
    User pi2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("pi2"), Constants.PI_ROLE);
    User user1 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user1"));
    User user2 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user2"));
    User user3 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user3"));
    User user4 = createAndSaveUserIfNotExists(getRandomAlphabeticString("user4"));
    initialiseContentWithEmptyContent(pi1, pi2, user1, user2, user3, user4);

    Group groupA = createGroup("groupA", pi1);
    addUsersToGroup(pi1, groupA, user1, user2);
    Group groupB = createGroup("groupB", pi2);
    addUsersToGroup(pi2, groupB, user3, user4);

    // add lab admins with and without view all permissions to group1
    User labAdminForGroupA = createAndSaveUserIfNotExists("labAdmin");
    User labAdminForGroupAWithViewAll = createAndSaveUserIfNotExists("labAdminWithViewAll1");
    initialiseContentWithEmptyContent(labAdminForGroupA, labAdminForGroupAWithViewAll);
    logoutAndLoginAs(pi1);
    grpMgr.addMembersToGroup(
        groupA.getId(),
        Arrays.asList(new User[] {labAdminForGroupA}),
        "",
        labAdminForGroupA.getUsername(),
        pi1);
    grpMgr.addMembersToGroup(
        groupA.getId(),
        Arrays.asList(new User[] {labAdminForGroupAWithViewAll}),
        "",
        labAdminForGroupAWithViewAll.getUsername(),
        pi1);
    labAdminForGroupAWithViewAll =
        grpMgr.authorizeLabAdminToViewAll(
            labAdminForGroupAWithViewAll.getId(), pi1, groupA.getId(), true);

    // create (sub)sample owned by user1, whitelisted just for groupB
    ApiSubSampleInfo user1SubSample =
        createBasicSampleForUser(user1, "user1 sample", "user1 subsample", List.of(groupB))
            .getSubSamples()
            .get(0);
    assertNotNull(user1SubSample.getGlobalId());
    assertEquals(
        ApiInventoryRecordInfo.ApiInventorySharingMode.WHITELIST, user1SubSample.getSharingMode());
    // create (sub)sample owned by user3, group-shared by default
    ApiSubSampleInfo user3SubSample =
        createBasicSampleForUser(user3, "user3 sample", "user3 subsample", null)
            .getSubSamples()
            .get(0);
    assertNotNull(user3SubSample.getGlobalId());
    assertEquals(
        ApiInventoryRecordInfo.ApiInventorySharingMode.OWNER_GROUPS,
        user3SubSample.getSharingMode());
    // create (sub)sample owned by user4, whitelisted as private
    ApiSubSampleInfo user4SubSample =
        createBasicSampleForUser(
                user4, "user4 private sample", "user4 private subsample", List.of())
            .getSubSamples()
            .get(0);
    assertNotNull(user4SubSample.getGlobalId());
    assertEquals(
        ApiInventoryRecordInfo.ApiInventorySharingMode.WHITELIST, user4SubSample.getSharingMode());

    // user1 should find own subsample fine
    ApiSubSampleSearchResult visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class), null, null, user1);
    assertEquals(1, visibleSubSamples.getTotalHits());
    assertEquals(
        user1SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(0).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(0).getPermittedActions())
        .hasSize(3); // read/edit/transfer

    // user2 is in groupA, shouldn't see any subsamples
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class), null, null, user2);
    assertEquals(0, visibleSubSamples.getTotalHits());

    // user3 is in groupB, should see own subsample and user1's which is whitelisted for groupB
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class), null, null, user3);
    assertEquals(2, visibleSubSamples.getTotalHits());
    assertEquals(
        user3SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(0).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(0).getPermittedActions())
        .hasSize(3); // read/edit/transfer
    assertEquals(
        user1SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(1).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(1).getPermittedActions())
        .hasSize(2); // read/update

    // user4 is in groupB, should see own subsample, user3's which is group-shared, and user1's
    // which is whitelisted for groupB
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class), null, null, user4);
    assertEquals(3, visibleSubSamples.getTotalHits());
    assertEquals(
        user4SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(0).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(0).getPermittedActions())
        .hasSize(3); // read/edit/transfer
    assertEquals(
        user3SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(1).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(1).getPermittedActions())
        .hasSize(2); // read/update
    assertEquals(
        user1SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(2).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(2).getPermittedActions())
        .hasSize(2); // read/update

    // pi1 should see user1's subsample, because they are the user's PI
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class), null, null, pi1);
    assertEquals(1, visibleSubSamples.getTotalHits());
    assertEquals(
        user1SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(0).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(0).getPermittedActions())
        .hasSize(2); // read/transfer

    // pi2 should see user3's and user4's subsample, because they are PI of their group, and user1's
    // subsample, as it's whitelisted
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class), null, null, pi2);
    assertEquals(3, visibleSubSamples.getTotalHits());
    assertEquals(
        user4SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(0).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(0).getPermittedActions())
        .hasSize(2); // read/transfer
    assertEquals(
        user3SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(1).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(1).getPermittedActions())
        .hasSize(3); // read/edit/transfer
    assertEquals(
        user1SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(2).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(2).getPermittedActions())
        .hasSize(2); // read/edit

    // labAdmin is treated as a regular member of groupA, shouldn't see any subsamples
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class),
            null,
            null,
            labAdminForGroupA);
    assertEquals(0, visibleSubSamples.getTotalHits());

    // labAdminWithViewAll1 should see user1's subsample, same as PI of group1
    visibleSubSamples =
        subSampleApiMgr.getSubSamplesForUser(
            PaginationCriteria.createDefaultForClass(SubSample.class),
            null,
            null,
            labAdminForGroupAWithViewAll);
    assertEquals(1, visibleSubSamples.getTotalHits());
    assertEquals(
        user1SubSample.getGlobalId(), visibleSubSamples.getSubSamples().get(0).getGlobalId());
    assertThat(visibleSubSamples.getSubSamples().get(0).getPermittedActions())
        .hasSize(2); // read/transfer
  }

  @Test
  public void templateSubSampleIgnoredBySearch() {

    User user = createInitAndLoginAnyUser();

    // create two samples, one from newly created template
    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(user);
    ApiSampleWithFullSubSamples sampleFromCustomTemplate = createBasicSampleTemplateAndSample(user);

    // search for all subsamples should match subsamples of both samples, but not one from template
    // (PRT-553)
    PaginationCriteria<SubSample> pgCrit =
        PaginationCriteria.createDefaultForClass(SubSample.class);
    pgCrit.setGetAllResults();
    ApiSubSampleSearchResult allSubSamplesResult =
        subSampleApiMgr.getSubSamplesForUser(pgCrit, null, null, user);
    assertEquals(2, allSubSamplesResult.getTotalHits().intValue());
    assertThat(allSubSamplesResult.getSubSamples()).hasSize(2);
    assertEquals(0, allSubSamplesResult.getPageNumber().intValue());
    assertEquals(
        "sample from junit test template.01", allSubSamplesResult.getSubSamples().get(0).getName());
    assertEquals("mySubSample", allSubSamplesResult.getSubSamples().get(1).getName());
  }

  @Test
  public void saveUpdateNewBasicSubSample() {
    ApiSampleWithFullSubSamples createdSample = createBasicSampleForUser(testUser);
    assertThat(createdSample.getSubSamples()).hasSize(1);
    ApiSubSampleInfo createdSubSample = createdSample.getSubSamples().get(0);
    assertEquals("mySubSample", createdSubSample.getName());
    Long subSampleId = createdSubSample.getId();
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));

    assertTrue(subSampleApiMgr.exists(subSampleId));
    ApiSubSample retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertNotNull(retrievedSubSample.getSampleInfo());
    assertEquals(createdSample.getGlobalId(), retrievedSubSample.getSampleInfo().getGlobalId());
    assertThat(retrievedSubSample.getNotes()).isEmpty();
    assertEquals("5 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(testUser.getFullName(), retrievedSubSample.getModifiedByFullName());
    assertEquals(1L, retrievedSubSample.getVersion());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryAccessEvent.class));

    // update metadata information
    ApiSubSample subSampleUpdates = new ApiSubSample();
    subSampleUpdates.setId(retrievedSubSample.getId());
    subSampleUpdates.setName("subsample renamed");
    subSampleApiMgr.updateApiSubSample(subSampleUpdates, testUser);
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryEditingEvent.class));

    // add two notes
    subSampleApiMgr.addSubSampleNote(subSampleId, new ApiSubSampleNote("note #1"), testUser);
    subSampleApiMgr.addSubSampleNote(subSampleId, new ApiSubSampleNote("note #2"), testUser);
    Mockito.verify(mockPublisher, Mockito.times(3))
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // register usage
    QuantityInfo quantity1mg = QuantityInfo.of(BigDecimal.ONE, RSUnitDef.MILLI_GRAM);
    subSampleApiMgr.registerApiSubSampleUsage(retrievedSubSample.getId(), quantity1mg, testUser);
    Mockito.verify(mockPublisher, Mockito.times(4))
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // retrieve updated subsample
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("subsample renamed", retrievedSubSample.getName());
    assertThat(retrievedSubSample.getNotes()).hasSize(2);
    assertEquals("4.999 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(testUser.getFullName(), retrievedSubSample.getModifiedByFullName());
    // content edits bump the user-facing version, but at most once per transaction: the rename
    // and the usage decrement (RSDEV-1318) are one bump here (RSDEV-1319); notes never bump
    assertEquals(2L, retrievedSubSample.getVersion());
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryAccessEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void saveUsagesOfSubSample() {
    ApiSampleWithFullSubSamples createdSample = createBasicSampleForUser(testUser);
    assertThat(createdSample.getSubSamples()).hasSize(1);
    ApiSubSampleInfo createdSubSample = createdSample.getSubSamples().get(0);
    Long subSampleId = createdSubSample.getId();

    ApiSubSample retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("5 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(1L, retrievedSubSample.getVersion());

    // registering a zero usage is a complete no-op: no quantity change, no version bump
    subSampleApiMgr.registerApiSubSampleUsage(
        retrievedSubSample.getId(), QuantityInfo.of(BigDecimal.ZERO, RSUnitDef.GRAM), testUser);
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("5 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(1L, retrievedSubSample.getVersion());

    // ... including a zero written with a non-zero scale (BigDecimal "0.00" != ZERO by equals)
    subSampleApiMgr.registerApiSubSampleUsage(
        retrievedSubSample.getId(),
        QuantityInfo.of(new BigDecimal("0.00"), RSUnitDef.GRAM),
        testUser);
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("5 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(1L, retrievedSubSample.getVersion());

    // ... and a null usage (e.g. list-of-materials update sent without usedQuantity)
    subSampleApiMgr.registerApiSubSampleUsage(subSampleId, null, testUser);
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("5 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(1L, retrievedSubSample.getVersion());

    // register usage
    QuantityInfo quantity1dot5555mg = QuantityInfo.of(new BigDecimal("1.5555"), RSUnitDef.GRAM);
    subSampleApiMgr.registerApiSubSampleUsage(
        retrievedSubSample.getId(), quantity1dot5555mg, testUser);

    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("3.444 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    // a non-zero usage decrement is a content edit and bumps the version (RSDEV-1318). This whole
    // test runs in one transaction, and Envers writes one revision per entity per transaction, so
    // every later decrement below leaves the version at 2 (RSDEV-1319)
    assertEquals(2L, retrievedSubSample.getVersion());

    // register another usage
    QuantityInfo quantity45mg = QuantityInfo.of(new BigDecimal("45"), RSUnitDef.MILLI_GRAM);
    subSampleApiMgr.registerApiSubSampleUsage(retrievedSubSample.getId(), quantity45mg, testUser);

    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("3.399 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(2L, retrievedSubSample.getVersion());

    // register usage greater than the remaining value - that should zero remaining quantity
    QuantityInfo quantity5g = QuantityInfo.of(new BigDecimal("5"), RSUnitDef.GRAM);
    Mockito.clearInvocations(mockPublisher);
    subSampleApiMgr.registerApiSubSampleUsage(retrievedSubSample.getId(), quantity5g, testUser);

    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("0 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    // the clamp to zero still changed the stored quantity, but the version was already bumped in
    // this transaction
    assertEquals(2L, retrievedSubSample.getVersion());
    // the version is pinned for the rest of this transaction, so it can no longer tell a real edit
    // from a no-op. The edit event can: it is published only when the stored quantity changes
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryEditingEvent.class));

    // usage against already-empty stock leaves the quantity at zero, so it is not an edit at all
    Mockito.clearInvocations(mockPublisher);
    subSampleApiMgr.registerApiSubSampleUsage(retrievedSubSample.getId(), quantity5g, testUser);
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("0 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(2L, retrievedSubSample.getVersion());
    Mockito.verify(mockPublisher, Mockito.never())
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // same in a different unit: the stored quantity must keep its unit, not relabel to "0 mg"
    Mockito.clearInvocations(mockPublisher);
    subSampleApiMgr.registerApiSubSampleUsage(retrievedSubSample.getId(), quantity45mg, testUser);
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(subSampleId, testUser);
    assertEquals("0 g", retrievedSubSample.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(2L, retrievedSubSample.getVersion());
    Mockito.verify(mockPublisher, Mockito.never())
        .publishEvent(Mockito.any(InventoryEditingEvent.class));

    // the guard is per subsample, so a different subsample in the same transaction still bumps
    ApiSubSampleInfo otherSubSample = createBasicSampleForUser(testUser).getSubSamples().get(0);
    subSampleApiMgr.registerApiSubSampleUsage(otherSubSample.getId(), quantity45mg, testUser);
    assertEquals(
        2L, subSampleApiMgr.getApiSubSampleById(otherSubSample.getId(), testUser).getVersion());
  }

  @Test
  public void registerUsageRequiresEditPermission() {
    // a pi with two groups; testUser in groupA, otherUser in groupB
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);
    Group groupB = createGroup("groupB", piUser);
    addUsersToGroup(piUser, groupB, otherUser);

    // testUser's subsample in a container shared with groupB: otherUser can see it, not edit it
    ApiContainer apiContainer = createBasicContainerForUser(testUser, "c1", List.of(groupB));
    ApiSubSample apiSubSample = createComplexSampleForUser(testUser).getSubSamples().get(0);
    moveSubSampleIntoListContainer(apiSubSample.getId(), apiContainer.getId(), testUser);

    QuantityInfo usage = QuantityInfo.of(BigDecimal.ONE, RSUnitDef.GRAM);
    Long subSampleId = apiSubSample.getId();
    assertThrows(
        RuntimeException.class,
        () -> subSampleApiMgr.registerApiSubSampleUsage(subSampleId, usage, otherUser));

    // the owner's subsample is untouched
    ApiSubSample retrieved = subSampleApiMgr.getApiSubSampleById(apiSubSample.getId(), testUser);
    assertEquals(
        apiSubSample.getQuantity().toQuantityInfo().toPlainString(),
        retrieved.getQuantity().toQuantityInfo().toPlainString());
    assertEquals(1L, retrieved.getVersion());
  }

  @Test
  public void moveSubSampleBetweenContainers() throws Exception {
    User testUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(testUser);

    ApiContainer listContainer = createBasicContainerForUser(testUser);
    ApiContainer gridContainer = createBasicGridContainerForUser(testUser, 4, 4);
    ApiContainer imageContainer = createBasicImageContainerForUser(testUser);

    ApiContainer workbench = getWorkbenchForUser(testUser);
    int initialWorkbenchCount = workbench.getContentSummary().getTotalCount();
    assertEquals(3, initialWorkbenchCount);

    // subsample to move around
    ApiSampleWithFullSubSamples createdSample = createBasicSampleForUser(testUser);
    assertThat(createdSample.getSubSamples()).hasSize(1);
    Mockito.verify(mockPublisher, Mockito.times(2))
        .publishEvent(Mockito.any(InventoryCreationEvent.class));

    ApiSubSampleInfo subSampleInfo = createdSample.getSubSamples().get(0);
    ApiSubSample subSample = subSampleApiMgr.getApiSubSampleById(subSampleInfo.getId(), testUser);
    // starts at workbech
    assertEquals(workbench.getId(), subSample.getParentContainer().getId());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryAccessEvent.class));

    // move to list container
    ApiSubSample updateRequest = new ApiSubSample();
    updateRequest.setId(subSampleInfo.getId());
    updateRequest.setParentContainer(listContainer);
    ApiSubSample updatedSubSample = subSampleApiMgr.updateApiSubSample(updateRequest, testUser);
    assertEquals(listContainer.getId(), updatedSubSample.getParentContainer().getId());
    // a move-only update does not bump the user-facing version
    assertEquals(1L, updatedSubSample.getVersion());
    Mockito.verify(mockPublisher).publishEvent(Mockito.any(InventoryMoveEvent.class));

    // verify target container updated
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    assertEquals(1, listContainer.getContentSummary().getTotalCount());
    workbench = getWorkbenchForUser(testUser);
    assertEquals(initialWorkbenchCount, workbench.getContentSummary().getTotalCount());

    // move to grid container
    updateRequest.setParentContainer(gridContainer);
    updateRequest.setParentLocation(new ApiContainerLocation(2, 3));
    updatedSubSample = subSampleApiMgr.updateApiSubSample(updateRequest, testUser);
    assertEquals(gridContainer.getId(), updatedSubSample.getParentContainer().getId());
    assertEquals(2, updatedSubSample.getParentLocation().getCoordX());
    assertEquals(3, updatedSubSample.getParentLocation().getCoordY());

    // verify source and target containers updated
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    assertEquals(0, listContainer.getContentSummary().getTotalCount());
    gridContainer = containerApiMgr.getApiContainerById(gridContainer.getId(), testUser);
    assertEquals(1, gridContainer.getContentSummary().getTotalCount());

    // move to image container
    updateRequest.setParentContainer(imageContainer);
    updateRequest.setParentLocation(imageContainer.getLocations().get(0));
    updatedSubSample = subSampleApiMgr.updateApiSubSample(updateRequest, testUser);
    assertEquals(imageContainer.getId(), updatedSubSample.getParentContainer().getId());

    // verify source and target containers updated
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    assertEquals(0, listContainer.getContentSummary().getTotalCount());
    imageContainer = containerApiMgr.getApiContainerById(imageContainer.getId(), testUser);
    assertEquals(1, imageContainer.getContentSummary().getTotalCount());

    // move back to workbench
    updateRequest.setParentContainer(workbench);
    updatedSubSample = subSampleApiMgr.updateApiSubSample(updateRequest, testUser);
    assertEquals(workbench.getId(), subSample.getParentContainer().getId());

    // verify container now empty
    imageContainer = containerApiMgr.getApiContainerById(imageContainer.getId(), testUser);
    assertEquals(0, imageContainer.getContentSummary().getTotalCount());
    workbench = getWorkbenchForUser(testUser);
    assertEquals(initialWorkbenchCount + 1, workbench.getContentSummary().getTotalCount());

    // move back to list container
    updateRequest.setParentContainer(listContainer);
    updateRequest.setParentLocation(null);
    updatedSubSample = subSampleApiMgr.updateApiSubSample(updateRequest, testUser);
    assertEquals(listContainer.getId(), updatedSubSample.getParentContainer().getId());

    // verify list container now has item
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    assertEquals(1, listContainer.getContentSummary().getTotalCount());
    workbench = getWorkbenchForUser(testUser);
    assertEquals(initialWorkbenchCount, workbench.getContentSummary().getTotalCount());

    // delete subsample
    ApiSubSample deletedSubSample =
        subSampleApiMgr.markSubSampleAsDeleted(subSampleInfo.getId(), testUser, false);
    assertNull(deletedSubSample.getParentContainer());
    // five moves and a delete: still version 1
    assertEquals(1L, deletedSubSample.getVersion());
    listContainer = containerApiMgr.getApiContainerById(listContainer.getId(), testUser);
    assertEquals(0, listContainer.getContentSummary().getTotalCount());

    // moves didn't cause 'edit' event, just move
    Mockito.verify(mockPublisher, Mockito.times(5))
        .publishEvent(Mockito.any(InventoryMoveEvent.class));
    Mockito.verify(mockPublisher, Mockito.never())
        .publishEvent(Mockito.any(InventoryEditingEvent.class));
    Mockito.verify(mockPublisher, Mockito.times(1))
        .publishEvent(Mockito.any(InventoryDeleteEvent.class));

    Mockito.verifyNoMoreInteractions(mockPublisher);
  }

  @Test
  public void deleteSubSample() {
    ApiSampleWithFullSubSamples newSample = new ApiSampleWithFullSubSamples();
    newSample.setName("mySample");
    ApiSubSample subSample1 = new ApiSubSample();
    subSample1.setName("mySubSample #1");
    ApiSubSample subSample2 = new ApiSubSample();
    subSample2.setName("mySubSample #2");
    ApiSubSample subSample3 = new ApiSubSample();
    subSample2.setName("mySubSample #3");
    newSample.setSubSamples(Arrays.asList(subSample1, subSample2, subSample3));

    ApiSampleWithFullSubSamples createdSample =
        sampleApiMgr.createNewApiSample(newSample, testUser);
    assertNotNull(createdSample);
    assertFalse(createdSample.getDeleted());
    assertNull(createdSample.getDeletedDate());
    assertEquals("3 ml", createdSample.getQuantity().toQuantityInfo().toPlainString());
    assertThat(createdSample.getSubSamples()).hasSize(3);
    ApiSubSample createdSubSample1 = createdSample.getSubSamples().get(0);
    assertNotNull(createdSubSample1.getId());
    assertFalse(createdSubSample1.getDeleted());
    assertNull(createdSubSample1.getDeletedDate());
    ApiSubSample createdSubSample2 = createdSample.getSubSamples().get(1);
    assertNotNull(createdSubSample2.getId());
    assertFalse(createdSubSample2.getDeleted());
    assertNull(createdSubSample2.getDeletedDate());
    ApiSubSample createdSubSample3 = createdSample.getSubSamples().get(2);
    assertNotNull(createdSubSample3.getId());
    assertFalse(createdSubSample3.getDeleted());
    assertNull(createdSubSample3.getDeletedDate());

    // delete one of the subsamples explicitly
    subSampleApiMgr.markSubSampleAsDeleted(createdSubSample1.getId(), testUser, false);
    ApiSubSample reloadedSubSample1 =
        subSampleApiMgr.getApiSubSampleById(createdSubSample1.getId(), testUser);
    assertTrue(reloadedSubSample1.getDeleted());
    assertNotNull(reloadedSubSample1.getDeletedDate());

    ApiSample sampleWithDeletedSubSamples =
        sampleApiMgr.getApiSampleById(createdSample.getId(), testUser);
    assertFalse(sampleWithDeletedSubSamples.getDeleted());
    assertThat(sampleWithDeletedSubSamples.getSubSamples()).hasSize(2);
    assertEquals(
        createdSubSample2.getId(), sampleWithDeletedSubSamples.getSubSamples().get(0).getId());
    assertEquals(
        "2 ml", sampleWithDeletedSubSamples.getQuantity().toQuantityInfo().toPlainString());

    // delete sample - active subsamples are marked deleted, but are still listed
    ApiSample deletedSample =
        sampleApiMgr.markSampleAsDeleted(createdSample.getId(), false, testUser);
    assertTrue(deletedSample.getDeleted());
    assertThat(deletedSample.getSubSamples()).hasSize(2);
    assertTrue(deletedSample.getSubSamples().get(0).getDeleted());
    assertTrue(deletedSample.getSubSamples().get(0).getDeletedOnSampleDeletion());
    assertTrue(deletedSample.getSubSamples().get(1).getDeleted());
    assertTrue(deletedSample.getSubSamples().get(1).getDeletedOnSampleDeletion());

    // undelete one of the subsamples
    ApiSubSample restoredSubSample1 =
        subSampleApiMgr.restoreDeletedSubSample(createdSubSample1.getId(), testUser, false);
    assertFalse(restoredSubSample1.getDeleted());
    assertNull(restoredSubSample1.getDeletedDate());
    assertTrue(restoredSubSample1.getParentContainer().isWorkbench());
    // should also undelete parent sample
    sampleWithDeletedSubSamples = sampleApiMgr.getApiSampleById(createdSample.getId(), testUser);
    assertFalse(sampleWithDeletedSubSamples.getDeleted());
    // but just the subsample marked for undeletion, not other subsamples
    assertThat(sampleWithDeletedSubSamples.getSubSamples()).hasSize(1);
    assertEquals(
        createdSubSample1.getId(), sampleWithDeletedSubSamples.getSubSamples().get(0).getId());
    assertEquals(
        "1 ml", sampleWithDeletedSubSamples.getQuantity().toQuantityInfo().toPlainString());

    // other subsamples stay deleted
    ApiSubSample reloadedSubSample2 =
        subSampleApiMgr.getApiSubSampleById(createdSubSample2.getId(), testUser);
    assertTrue(reloadedSubSample2.getDeleted());
    assertNotNull(reloadedSubSample2.getDeletedDate());
    // but 'deleted on sample deletion' flag is reset now when sample was restored
    assertFalse(reloadedSubSample2.getDeletedOnSampleDeletion());

    // delete the only undeleted subsample
    subSampleApiMgr.markSubSampleAsDeleted(createdSubSample1.getId(), testUser, false);
    sampleWithDeletedSubSamples = sampleApiMgr.getApiSampleById(createdSample.getId(), testUser);
    assertFalse(sampleWithDeletedSubSamples.getDeleted());
    assertThat(sampleWithDeletedSubSamples.getSubSamples()).isEmpty();
    assertNotNull(
        sampleWithDeletedSubSamples
            .getQuantity()); // prt-648, quantity should show 0 rather than null
    assertEquals(
        "0 ml", sampleWithDeletedSubSamples.getQuantity().toQuantityInfo().toPlainString());
  }

  @Test
  public void subSampleBehaviourAfterSampleDeletion() {

    Long initSubSampleCount =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser).getTotalHits();

    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    ApiSubSampleInfo basicSubSample = basicSample.getSubSamples().get(0);

    Long currentSubSampleCount =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser).getTotalHits();
    assertEquals(initSubSampleCount + 1, currentSubSampleCount);

    ApiSubSample retrievedSubSample =
        subSampleApiMgr.getApiSubSampleById(basicSubSample.getId(), testUser);
    assertFalse(retrievedSubSample.getDeleted());
    assertNull(retrievedSubSample.getDeletedDate());
    assertFalse(retrievedSubSample.getDeletedOnSampleDeletion());

    // mark sample deleted
    sampleApiMgr.markSampleAsDeleted(basicSample.getId(), false, testUser);

    // retrieve sample
    ApiSample deletedSample = sampleApiMgr.getApiSampleById(basicSample.getId(), testUser);
    assertTrue(deletedSample.getDeleted());

    // subsample still present on sample listing
    assertThat(deletedSample.getSubSamples()).hasSize(1);
    ApiSubSampleInfo subSampleOfDeletedSample = deletedSample.getSubSamples().get(0);
    assertTrue(subSampleOfDeletedSample.getDeleted());
    assertNotNull(subSampleOfDeletedSample.getDeletedDate());
    assertTrue(subSampleOfDeletedSample.getDeletedOnSampleDeletion());

    // but subsample is not listed on general listing
    currentSubSampleCount =
        subSampleApiMgr.getSubSamplesForUser(null, null, null, testUser).getTotalHits();
    assertEquals(initSubSampleCount, currentSubSampleCount);

    // ... unless deleted are included
    currentSubSampleCount =
        subSampleApiMgr
            .getSubSamplesForUser(null, null, InventorySearchDeletedOption.INCLUDE, testUser)
            .getTotalHits();
    assertEquals(initSubSampleCount + 1, currentSubSampleCount);

    // can be queried directly though
    retrievedSubSample = subSampleApiMgr.getApiSubSampleById(basicSubSample.getId(), testUser);
    assertTrue(retrievedSubSample.getDeleted());
    assertNotNull(retrievedSubSample.getDeletedDate());
    assertTrue(retrievedSubSample.getDeletedOnSampleDeletion());

    // sysadmin can search subsamples too
    User sysadmin = logoutAndLoginAsSysAdmin();
    currentSubSampleCount =
        subSampleApiMgr
            .getSubSamplesForUser(null, null, InventorySearchDeletedOption.DELETED_ONLY, sysadmin)
            .getTotalHits();
    assertTrue(currentSubSampleCount > 0);
  }

  @Test
  public void duplicateSubsample() {
    User testUser = createInitAndLoginAnyUser();
    ApiSampleWithFullSubSamples createdSample = createBasicSampleForUser(testUser);
    ApiSubSampleInfo createdSubSample = createdSample.getSubSamples().get(0);
    Long subSampleId = createdSubSample.getId();

    // add 2 notes and extra field
    subSampleApiMgr.addSubSampleNote(subSampleId, new ApiSubSampleNote("note #1"), testUser);
    subSampleApiMgr.addSubSampleNote(subSampleId, new ApiSubSampleNote("note #2"), testUser);
    addTestExtraField(createdSubSample, testUser);

    ApiSubSample copy = subSampleApiMgr.duplicate(subSampleId, testUser);
    assertEquals("mySubSample_COPY", copy.getName());
    assertThat(copy.getNotes()).hasSize(2);
    assertThat(copy.getExtraFields()).hasSize(1);
    assertFalse(copy.getId().equals(createdSubSample.getId()));
    assertEquals(
        10,
        sampleApiMgr
            .getSampleById(createdSample.getId(), testUser)
            .getQuantityInfo()
            .getNumericValue()
            .intValue());

    // sysadmin cannot duplicate user's subsample - requires edit permission
    User sysAdminUser = getSysAdminUser();
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> subSampleApiMgr.duplicate(subSampleId, sysAdminUser));
    assertThat(iae.getMessage()).endsWith("cannot be edited by current User");
  }

  private void addTestExtraField(ApiSubSampleInfo apiSubSample, User user) {
    ApiExtraField extraField = new ApiExtraField(ExtraFieldTypeEnum.TEXT);
    extraField.setContent("fielddata");
    extraField.setParentGlobalId(apiSubSample.getGlobalId());
    extraField.setNewFieldRequest(true);
    ApiSubSample subSampleUpdate = new ApiSubSample();
    subSampleUpdate.setId(apiSubSample.getId());
    subSampleUpdate.setExtraFields(Arrays.asList(extraField));
    subSampleApiMgr.updateApiSubSample(subSampleUpdate, user);
  }

  @Test
  public void splitSubsample() throws InterruptedException {
    User testUser = createInitAndLoginAnyUser();
    ApiSampleWithFullSubSamples createdSample = createBasicSampleForUser(testUser);
    assertEquals("5 g", createdSample.getQuantity().toQuantityInfo().toPlainString());

    ApiSubSampleInfo originalSubSample = createdSample.getSubSamples().get(0);
    assertEquals("5 g", originalSubSample.getQuantity().toQuantityInfo().toPlainString());

    // wait a moment, to verify modification date on a split subsample
    Thread.sleep(100);

    final int requiredTotal = 8;
    List<ApiSubSample> copies =
        subSampleApiMgr.split(
            SubSampleDuplicateConfig.split(originalSubSample.getId(), requiredTotal), testUser);
    // 7 copies are expected
    assertThat(copies).hasSize(requiredTotal - 1);

    ApiSubSampleInfoWithSampleInfo modifiedOriginal =
        subSampleApiMgr.getApiSubSampleById(originalSubSample.getId(), testUser);
    assertEquals("625 mg", modifiedOriginal.getQuantity().toQuantityInfo().toPlainString());
    assertNotEquals(modifiedOriginal.getCreatedMillis(), modifiedOriginal.getLastModifiedMillis());

    // copies all have same amount as modified original
    assertThat(copies).allMatch(ss -> ss.getQuantity().equals(modifiedOriginal.getQuantity()));

    // total quantity of the sample remains the same in this case time
    ApiSample retrievedSample = sampleApiMgr.getApiSampleById(createdSample.getId(), testUser);
    assertEquals("5 g", retrievedSample.getQuantity().toQuantityInfo().toPlainString());

    // assert naming rsinv-148
    SampleEntity reloadedSample = sampleApiMgr.getSampleById(createdSample.getId(), testUser);
    IntStream.range(0, reloadedSample.getActiveSubSamplesCount())
        .forEach(
            i -> {
              String sname = reloadedSample.getActiveSubSamples().get(i).getName();
              assertThat(sname)
                  .as(String.format("failed at %d for %s : ", i, sname))
                  .endsWith("." + (i + 1));
            });

    // assert that subsample quantity of 0 behaves gracefully RSINV-91
    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    Long subSampleId = basicSample.getSubSamples().get(0).getId();
    SubSample saved = dao.get(subSampleId);
    saved.setQuantity(QuantityInfo.zero(RSUnitDef.getUnitById(saved.getUnitId())));
    dao.save(saved);

    List<ApiSubSample> copies2 =
        subSampleApiMgr.split(SubSampleDuplicateConfig.split(subSampleId, requiredTotal), testUser);
    assertThat(copies2).hasSize(7);
    assertThat(copies2)
        .allMatch(
            ss ->
                ss.getQuantity() != null
                    && ss.getQuantity().getNumericValue().equals(BigDecimal.ZERO));

    // sysadmin cannot split user's subsample - requires edit permission
    User sysAdminUser = getSysAdminUser();
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class,
            () -> subSampleApiMgr.duplicate(subSampleId, sysAdminUser));
    assertThat(iae.getMessage()).endsWith("cannot be edited by current User");
  }

  @Test
  public void checkSplittingNonEmptySubSampleNeverCreatesZeroCopies() {
    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    Long subSampleId = basicSample.getSubSamples().get(0).getId();
    SubSample saved = dao.get(subSampleId);
    saved.setQuantity(QuantityInfo.of(BigDecimal.valueOf(0.002), RSUnitDef.PICO_GRAM));
    dao.save(saved);

    // new quantity saved as sample's total quantity
    ApiSample retrievedSample = sampleApiMgr.getApiSampleById(basicSample.getId(), testUser);
    assertEquals("0.002 pg", retrievedSample.getQuantity().toQuantityInfo().toPlainString());

    // try split into 5 subsamples
    SubSampleDuplicateConfig splitConfig = SubSampleDuplicateConfig.split(subSampleId, 5);
    IllegalArgumentException iae =
        assertThrows(
            IllegalArgumentException.class, () -> subSampleApiMgr.split(splitConfig, testUser));
    assertEquals(
        "Can't split 0.002 pg into 5 subsamples: resulting subsamples would have quantity equal to"
            + " 0.",
        iae.getMessage());

    // try split into 3 subsamples - rounding will create 0.001 copies which is acceptable
    List<ApiSubSample> copies =
        subSampleApiMgr.split(SubSampleDuplicateConfig.split(subSampleId, 3), testUser);
    assertThat(copies).hasSize(2);
    assertEquals("0.001 pg", copies.get(0).getQuantity().toQuantityInfo().toPlainString());

    // total quantity of sample will raise after split operation - that's rounding effect and is
    // fine
    retrievedSample = sampleApiMgr.getApiSampleById(basicSample.getId(), testUser);
    assertEquals("0.003 pg", retrievedSample.getQuantity().toQuantityInfo().toPlainString());
  }

  @Test
  public void subSampleEditedByTwoUsers() {

    // create a pi, with a group
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(piUser);
    Group group = createGroup("group", piUser);
    addUsersToGroup(piUser, group, testUser);

    // create a subsample
    ApiSampleWithFullSubSamples createdSample = createBasicSampleForUser(testUser);
    ApiSubSample apiSubSample =
        subSampleApiMgr.getApiSubSampleById(createdSample.getSubSamples().get(0).getId(), testUser);

    // lock subsample by pi
    ApiInventoryEditLock apiLock =
        invLockTracker.attemptToLockForEdit(apiSubSample.getGlobalId(), piUser);
    assertEquals(ApiInventoryEditLockStatus.LOCKED_OK, apiLock.getStatus());

    apiSubSample.setName("updated name");
    InventoryEditLockHeldException held =
        assertThrows(
            InventoryEditLockHeldException.class,
            () -> subSampleApiMgr.updateApiSubSample(apiSubSample, testUser));
    assertEquals(apiSubSample.getGlobalId(), held.getGlobalId());
    assertEquals(piUser.getUsername(), held.getOwner().getUsername());

    // try delete by testUser
    Long subSampleId = apiSubSample.getId();
    held =
        assertThrows(
            InventoryEditLockHeldException.class,
            () -> subSampleApiMgr.markSubSampleAsDeleted(subSampleId, testUser, false));
    assertEquals(apiSubSample.getGlobalId(), held.getGlobalId());

    // pi can edit fine
    ApiSubSample updatedSubSample = subSampleApiMgr.updateApiSubSample(apiSubSample, piUser);
    assertEquals("updated name", updatedSubSample.getName());

    // pi unlocks
    invLockTracker.attemptToUnlock(apiSubSample.getGlobalId(), piUser);

    // testUser can now edit fine
    apiSubSample.setName("updated name 2");
    updatedSubSample = subSampleApiMgr.updateApiSubSample(apiSubSample, testUser);
    assertEquals("updated name 2", updatedSubSample.getName());
  }

  @Test
  public void subSampleActionsWithinGroup() {

    // create pi with a sample, and a group with test user
    User pi = createAndSaveUserIfNotExists("pi" + getRandomName(8), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(pi);
    ApiContainer piWorkbench = getWorkbenchForUser(pi);
    ApiSampleWithFullSubSamples piSample = createBasicSampleForUser(pi, "pi's sample");
    ApiSubSample piSubSample = piSample.getSubSamples().get(0);
    assertEquals(piWorkbench.getGlobalId(), piSubSample.getParentContainer().getGlobalId());
    Group group = createGroup("group", pi);
    addUsersToGroup(pi, group, testUser);

    // user can duplicate pi's subsample, copied subsample will be placed at user's workbench
    ApiContainer testUserWorkbench = getWorkbenchForUser(testUser);
    ApiSubSample copiedPiSubSample = subSampleApiMgr.duplicate(piSubSample.getId(), testUser);
    assertEquals(
        testUserWorkbench.getGlobalId(), copiedPiSubSample.getParentContainer().getGlobalId());
    assertEquals("mySubSample_COPY", copiedPiSubSample.getName());
    assertEquals(testUser.getUsername(), copiedPiSubSample.getCreatedBy());
    assertEquals(testUser.getUsername(), copiedPiSubSample.getModifiedBy());
    // pi stays as an owner of a subsample, because they keep owning a sample
    assertEquals(pi.getUsername(), copiedPiSubSample.getOwner().getUsername());

    // user can move the duplicated subsample back into pi's container
    ApiSubSample moveRequest = new ApiSubSample();
    moveRequest.setId(copiedPiSubSample.getId());
    moveRequest.setParentContainer(piWorkbench);
    ApiSubSample movedSubSample = subSampleApiMgr.updateApiSubSample(moveRequest, testUser);
    assertEquals(copiedPiSubSample.getId(), movedSubSample.getId());
    assertEquals(piWorkbench.getGlobalId(), movedSubSample.getParentContainer().getGlobalId());

    // cannot move into unrelated user's workbench though
    User otherUser = createAndSaveUserIfNotExists("pi" + getRandomName(8), Constants.PI_ROLE);
    initialiseContentWithEmptyContent(otherUser);
    ApiContainer otherUserWorkbench = getWorkbenchForUser(otherUser);
    moveRequest.setParentContainer(otherUserWorkbench);
    ApiRuntimeException iae =
        assertThrows(
            ApiRuntimeException.class,
            () -> subSampleApiMgr.updateApiSubSample(moveRequest, testUser));
    assertEquals("errors.inventory.move.targetContainer.unavailable", iae.getMessage());
  }

  @Test
  public void addNewApiSubSampleToExistingSample() {
    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    assertEquals(1, basicSample.getSubSamplesCount());
    assertEquals("5 g", basicSample.getQuantity().toQuantityInfo().toPlainString());

    ApiSubSample subSampleToSave = new ApiSubSample("addedSubSample");
    ApiSubSample savedSubSample =
        subSampleApiMgr.addNewApiSubSampleToSample(subSampleToSave, basicSample.getId(), testUser);
    assertEquals(subSampleToSave.getName(), savedSubSample.getName());
    assertEquals(basicSample.getGlobalId(), savedSubSample.getSampleInfo().getGlobalId());
    assertTrue(savedSubSample.getParentContainer().isWorkbench());
    assertEquals("1 g", savedSubSample.getQuantity().toQuantityInfo().toPlainString());

    // new subsample present in sample
    ApiSample reloadedSample = sampleApiMgr.getApiSampleById(basicSample.getId(), testUser);
    assertEquals(2, reloadedSample.getSubSamplesCount());
    assertEquals("6 g", reloadedSample.getQuantity().toQuantityInfo().toPlainString());
  }

  @Test
  public void createNewSubSamplesInExistingSample() {
    ApiSampleWithFullSubSamples basicSample = createBasicSampleForUser(testUser);
    assertEquals(1, basicSample.getSubSamplesCount());
    assertEquals("5 g", basicSample.getQuantity().toQuantityInfo().toPlainString());

    // create 2 new subsamples, 3 mg quantity each
    List<ApiSubSample> newSubSamples =
        subSampleApiMgr.createNewSubSamplesForSample(
            basicSample.getId(),
            9,
            new ApiQuantityInfo(BigDecimal.valueOf(3), RSUnitDef.MILLI_GRAM),
            testUser);
    assertThat(newSubSamples).hasSize(9);
    // naming should start with 2, as the sample had one subsample before
    assertEquals("mySample.02", newSubSamples.get(0).getName());
    assertEquals("mySample.03", newSubSamples.get(1).getName());
    assertEquals("mySample.10", newSubSamples.get(8).getName());

    // new subsample present in sample
    ApiSample reloadedSample = sampleApiMgr.getApiSampleById(basicSample.getId(), testUser);
    assertEquals(10, reloadedSample.getSubSamplesCount());
    assertEquals("5.027 g", reloadedSample.getQuantity().toQuantityInfo().toPlainString());
  }

  @Test
  public void checkLimitedReadSubSampleActions() {

    // create a pi and other user
    User piUser = createAndSaveUserIfNotExists(getRandomName(10), Constants.PI_ROLE);
    User otherUser = createAndSaveUserIfNotExists(getRandomAlphabeticString("api"));
    initialiseContentWithEmptyContent(piUser, otherUser);

    // groupA with pi and test user
    Group groupA = createGroup("groupA", piUser);
    addUsersToGroup(piUser, groupA, testUser);
    // groupB with pi and other user
    Group groupB = createGroup("groupB", piUser);
    addUsersToGroup(piUser, groupB, otherUser);

    // create a container shared with groupB, with a subcontainer
    ApiContainer apiContainer = createBasicContainerForUser(testUser, "c1", List.of(groupB));
    ApiSubSample apiSubSample = createComplexSampleForUser(testUser).getSubSamples().get(0);
    moveSubSampleIntoListContainer(apiSubSample.getId(), apiContainer.getId(), testUser);

    // as otherUser try retrieving the shared container
    ApiContainer containerAsSeenByOtherUser =
        containerApiMgr.getApiContainerById(apiContainer.getId(), otherUser);
    assertThat(containerAsSeenByOtherUser.getPermittedActions()).hasSize(2);
    assertEquals(READ, containerAsSeenByOtherUser.getPermittedActions().get(0));
    assertEquals(UPDATE, containerAsSeenByOtherUser.getPermittedActions().get(1));
    ApiSubSampleInfo subSampleInfoAsSeenByOtherUser =
        (ApiSubSampleInfo) containerAsSeenByOtherUser.getStoredContent().get(0);
    assertThat(subSampleInfoAsSeenByOtherUser.getPermittedActions()).hasSize(1);
    assertEquals(LIMITED_READ, subSampleInfoAsSeenByOtherUser.getPermittedActions().get(0));
    assertNotNull(subSampleInfoAsSeenByOtherUser.getName());
    assertNotNull(subSampleInfoAsSeenByOtherUser.getBarcodes());
    assertNotNull(subSampleInfoAsSeenByOtherUser.getParentContainers());
    assertNull(subSampleInfoAsSeenByOtherUser.getModifiedBy()); // unavailable in limited view
    assertTrue(
        ((ApiSubSampleInfoWithSampleInfo) subSampleInfoAsSeenByOtherUser)
            .getSampleInfo()
            .isClearedForLimitedView());

    // as otherUser try retrieving the subSample
    ApiSubSample subSampleAsSeenByOtherUser =
        subSampleApiMgr.getApiSubSampleById(apiSubSample.getId(), otherUser);
    assertThat(subSampleAsSeenByOtherUser.getPermittedActions()).hasSize(1);
    assertEquals(LIMITED_READ, subSampleAsSeenByOtherUser.getPermittedActions().get(0));
    // assert only some fields populated
    assertNotNull(subSampleAsSeenByOtherUser.getName());
    assertNotNull(subSampleAsSeenByOtherUser.getBarcodes());
    assertNotNull(subSampleAsSeenByOtherUser.getParentContainers());
    assertNull(subSampleAsSeenByOtherUser.getModifiedBy());
    assertNull(subSampleAsSeenByOtherUser.getExtraFields());
    assertNull(subSampleAsSeenByOtherUser.getNotes());

    // the parent sample is only limited-readable too, so it is embedded in its limited view
    ApiSampleWithoutSubSamples sampleAsSeenByOtherUser = subSampleAsSeenByOtherUser.getSampleInfo();
    assertNotNull(sampleAsSeenByOtherUser.getName());
    assertNull(sampleAsSeenByOtherUser.getExtraFields());
    assertNull(sampleAsSeenByOtherUser.getFields());
    assertNull(sampleAsSeenByOtherUser.getAttachments());
    assertNull(sampleAsSeenByOtherUser.getQuantity());
    assertNull(sampleAsSeenByOtherUser.getSharingMode());
    assertNull(sampleAsSeenByOtherUser.getSharedWith());
    assertTrue(sampleAsSeenByOtherUser.isClearedForLimitedView());
    // the subsample page links to the parent sample using these
    assertNotNull(sampleAsSeenByOtherUser.getSubSampleAlias());
    assertNotNull(sampleAsSeenByOtherUser.getSubSamplesCount());

    // compare with subcontainer as seen by the owner
    ApiSubSample subSampleAsSeenByTestUser =
        subSampleApiMgr.getApiSubSampleById(apiSubSample.getId(), testUser);
    assertThat(subSampleAsSeenByTestUser.getPermittedActions()).hasSize(3);
    assertNotNull(subSampleAsSeenByTestUser.getModifiedBy());
    assertNotNull(subSampleAsSeenByTestUser.getExtraFields());
    assertNotNull(subSampleAsSeenByTestUser.getNotes());
    assertNotNull(subSampleAsSeenByTestUser.getSampleInfo().getExtraFields());
  }
}
