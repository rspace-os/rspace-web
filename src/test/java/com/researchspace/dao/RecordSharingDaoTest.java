package com.researchspace.dao;

import static com.researchspace.core.util.TransformerUtils.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.Constants;
import com.researchspace.core.testutil.CoreTestUtils;
import com.researchspace.core.util.SortOrder;
import com.researchspace.core.util.StringAbbreviationUtils;
import com.researchspace.model.AbstractUserOrGroupImpl;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.TaggableElnRecord;
import com.researchspace.model.User;
import com.researchspace.model.dtos.SharedRecordSearchCriteria;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.ObjectToIdPropertyTransformer;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.Record;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.impl.CustomFormAppInitialiser;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class RecordSharingDaoTest extends BaseDaoTestCase {

  private @Autowired RecordDao recordDao;
  private @Autowired RecordGroupSharingDao rShareDao;
  private @Autowired GroupDao grpDao;
  private @Autowired FolderDao folderDao;
  private @Autowired FormDao formDao;

  private User user;

  @BeforeEach
  public void setUp() throws Exception {
    String randomName = CoreTestUtils.getRandomName(10);
    user = createAndSaveUserIfNotExists(randomName, Constants.PI_ROLE);
  }

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void testIsRecordAlreadySharedInGroup() {
    Group grp = TestFactory.createAnyGroup(user, new User[] {});
    grp.setUniqueName("any");
    grp = grpDao.save(grp);
    Record anyRecord = TestFactory.createAnyRecord(user);

    recordDao.save(anyRecord);

    boolean isShared = rShareDao.isRecordAlreadySharedInGroup(grp.getId(), anyRecord.getId());
    assertFalse(isShared);
    RecordGroupSharing rgs = new RecordGroupSharing(grp, anyRecord);
    assertNull(rgs.getCreationDate());
    rgs = rShareDao.save(rgs);
    flush(); // this is needed to get hibernate to set the creation date using
    // @CreationTimestamp
    assertNotNull(rgs.getCreationDate());
    isShared = rShareDao.isRecordAlreadySharedInGroup(grp.getId(), anyRecord.getId());
    assertTrue(isShared);
    // this methods returns the shared records, not objects
    assertEquals(
        anyRecord,
        rShareDao.findRecordsSharedWithUserOrGroup(grp.getId(), toList(anyRecord.getId())).get(0));
    // unshared record id returns empty set
    assertThat(rShareDao.findRecordsSharedWithUserOrGroup(grp.getId(), toList(-200L))).isEmpty();
  }

  @Test
  public void testSharedRecordByUserAndGroup() {
    // create 2 groups, share with both only
    Group grp = TestFactory.createAnyGroup(user, new User[] {});
    grp.setUniqueName("any1");
    grp = grpDao.save(grp);
    Group grp2 = TestFactory.createAnyGroup(user, new User[] {});
    grp2.setUniqueName("any2");
    grp2 = grpDao.save(grp2);
    Record anyRecord = TestFactory.createAnyRecord(user);

    recordDao.save(anyRecord);
    RecordGroupSharing rgs1 = new RecordGroupSharing(grp, anyRecord);
    rShareDao.save(rgs1);
    RecordGroupSharing rgs2 = new RecordGroupSharing(grp2, anyRecord);
    rShareDao.save(rgs2);

    assertThat(rShareDao.getRecordsSharedByUserToGroup(user, grp2)).hasSize(1);
    assertThat(rShareDao.getRecordsSharedByUserToGroup(user, grp)).hasSize(1);

    // but only 1 record shared
    assertThat(rShareDao.getSharedRecordsForUser(user)).hasSize(1);

    // when asked about all users or groups with access should return both
    assertThat(rShareDao.getUsersOrGroupsWithRecordAccess(anyRecord.getId())).hasSize(2);

    // when asked about sharing status should also return both groups
    assertThat(rShareDao.getRecordGroupSharingsForRecord(anyRecord.getId())).hasSize(2);

    // confirm multi-id method variant
    assertThat(rShareDao.getRecordGroupSharingsForRecordIds(List.of(anyRecord.getId()))).hasSize(2);
    assertThat(rShareDao.getRecordGroupSharingsForRecordIds(List.of())).isEmpty();
  }

  @Test
  public void listRecords() throws InterruptedException {
    Group grp2 = TestFactory.createAnyGroup(user, new User[] {});
    grp2.setUniqueName("any2");
    grp2 = grpDao.save(grp2);

    // ensure creationDate and name sort are distinguishable

    RecordGroupSharing rgs = createAndShareRecord(grp2, "xyyyz");
    flush();
    Thread.sleep(1001);
    RecordGroupSharing rg2s = createAndShareRecord(grp2, "abcdyyyefgh");
    flush();

    Thread.sleep(1001);
    RecordGroupSharing rg3s = createAndShareRecord(grp2, "mmyyymmm");

    PaginationCriteria<RecordGroupSharing> pg =
        PaginationCriteria.createDefaultForClass(RecordGroupSharing.class);
    SharedRecordSearchCriteria srchCrit = new SharedRecordSearchCriteria();
    srchCrit.setAllFields("abcd");
    pg.setSearchCriteria(srchCrit);

    assertEquals(1, rShareDao.listSharedRecordsForUser(user, pg).getTotalHits().intValue());
    srchCrit.setAllFields("bcdefddddd");
    assertEquals(0, rShareDao.listSharedRecordsForUser(user, pg).getTotalHits().intValue());
    String globalIdString = rgs.getShared().getGlobalIdentifier();
    srchCrit.setAllFields(rgs.getShared().getGlobalIdentifier());
    assertEquals(1, rShareDao.listSharedRecordsForUser(user, pg).getTotalHits().intValue());
    // requires exact match to global ID
    srchCrit.setAllFields(
        StringAbbreviationUtils.abbreviate(globalIdString, globalIdString.length() - 1));
    assertEquals(0, rShareDao.listSharedRecordsForUser(user, pg).getTotalHits().intValue());

    srchCrit.setAllFields(globalIdString + "ddd");
    assertEquals(0, rShareDao.listSharedRecordsForUser(user, pg).getTotalHits().intValue());

    srchCrit.setAllFields("");
    assertEquals(3, rShareDao.listSharedRecordsForUser(user, pg).getTotalHits().intValue());
    // search name asc/desc
    pg.setSortOrder(SortOrder.DESC);
    assertFirstHitNameStartsWith(pg, "x");
    pg.setSortOrder(SortOrder.ASC);
    assertFirstHitNameStartsWith(pg, "a");

    // now include search as well
    srchCrit.setAllFields("yyy"); // matches all names
    pg.setSortOrder(SortOrder.DESC);
    assertFirstHitNameStartsWith(pg, "x");
    pg.setSortOrder(SortOrder.ASC);
    assertFirstHitNameStartsWith(pg, "a");
    // rspac-1887
    pg.setOrderBy("creationDate");
    assertFirstHitNameStartsWith(pg, "x");
    pg.setSortOrder(SortOrder.DESC);
    assertFirstHitNameStartsWith(pg, "m");
  }

  private RecordGroupSharing createAndShareRecord(Group grp, String docname) {
    Record anyRecord = TestFactory.createAnyRecord(user);
    anyRecord.setName(docname);
    recordDao.save(anyRecord);
    RecordGroupSharing rgs1 = new RecordGroupSharing(grp, anyRecord);
    return rShareDao.save(rgs1);
  }

  private void assertFirstHitNameStartsWith(
      PaginationCriteria<RecordGroupSharing> pg, String prefix) {
    assertThat(rShareDao.listSharedRecordsForUser(user, pg).getFirstResult().getShared().getName())
        .startsWith(prefix);
  }

  @Test
  public void identifySharedRecords() {

    Group grp2 = TestFactory.createAnyGroup(user, new User[] {});
    grp2.setUniqueName("any2");
    grp2 = grpDao.save(grp2);
    Record r = TestFactory.createAnyRecord(user);

    recordDao.save(r);
    List<Long> recordIds =
        toList(r).stream().map(new ObjectToIdPropertyTransformer()).collect(Collectors.toList());
    List<Long> ids = rShareDao.findSharedRecords(recordIds);
    assertThat(ids).isEmpty();

    RecordGroupSharing rgs2 = new RecordGroupSharing(grp2, r);
    rShareDao.save(rgs2);
    assertNotNull(rShareDao.get(rgs2.getId()));
    // assertEquals(1, rShareDao.getRecordsSharedByGroup(grp2.getId()));
    ids = rShareDao.findSharedRecords(recordIds);
    assertThat(ids).hasSize(1);
    assertEquals(ids.get(0), r.getId());
  }

  @Test
  public void sharedTagMetaDataMatchesEntityLoadForDocumentsAndFolders() {
    User sharee = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group grp = TestFactory.createAnyGroup(user, sharee);
    grp.setUniqueName(CoreTestUtils.getRandomName(8));
    grp = grpDao.save(grp);

    shareDocWithTag(grp, "alpha,beta", "meta-alpha");
    shareDocWithTag(grp, "Alpha", "meta-Alpha-upper");
    shareDocWithTag(grp, "100%_done", "meta-percent");
    shareDocWithTag(grp, "1000done", "meta-no-percent");
    shareDocWithTag(grp, "", "meta-empty-tag");
    shareDocWithTag(grp, null, "meta-null-tag");
    shareDocWithTag(grp, "same", "meta-identical");
    shareDocWithTag(grp, "same", "meta-identical");
    shareDocWithTag(grp, "plain", "meta-onlyInMetadata");
    Record deleted = shareDocWithTag(grp, "gone", "meta-deleted");
    deleted.setRecordDeleted(true);
    recordDao.save(deleted);
    Record sharedTwice = shareDocWithTag(grp, "twice", "meta-twice");
    rShareDao.save(new RecordGroupSharing(sharee, sharedTwice));
    shareFolderWithTag(grp, "alphaFolder", "meta-folder");
    shareFolderWithTag(grp, null, "meta-folder-null-tag");
    Record ownedBySharee = TestFactory.createAnyRecord(sharee);
    ((StructuredDocument) ownedBySharee).setDocTag("alpha");
    ((StructuredDocument) ownedBySharee).setTagMetaData("meta-own");
    recordDao.save(ownedBySharee);
    rShareDao.save(new RecordGroupSharing(grp, ownedBySharee));
    flush();

    for (String filter :
        new String[] {null, "", "  ", "alpha", "Alpha", "%", "_", "100%_", "onlyInMetadata"}) {
      List<String> actual = rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, filter);
      assertThat(actual)
          .as("filter '%s'", filter)
          .containsExactlyInAnyOrderElementsOf(tagMetaDataByEntityLoad(sharee, filter));
    }
    assertThat(rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, null))
        .containsExactlyInAnyOrder(
            "meta-alpha",
            "meta-Alpha-upper",
            "meta-percent",
            "meta-no-percent",
            "meta-identical",
            "meta-identical",
            "meta-onlyInMetadata",
            "meta-deleted",
            "meta-twice",
            "meta-folder");
    assertThat(rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, "  "))
        .containsExactlyInAnyOrderElementsOf(
            rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, null));
    assertThat(rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, "%"))
        .containsExactly("meta-percent");
    assertThat(rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, "onlyInMetadata"))
        .isEmpty();
  }

  @Test
  public void sharedTagMetaDataUsesThreeStatementsWithoutLoadingEntities() {
    User sharee = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group grp = TestFactory.createAnyGroup(user, sharee);
    grp.setUniqueName(CoreTestUtils.getRandomName(8));
    grp = grpDao.save(grp);
    for (int i = 0; i < 10; i++) {
      shareDocWithTag(grp, "tag" + i, "meta" + i);
      shareFolderWithTag(grp, "ftag" + i, "folderMeta" + i);
    }
    flush();

    Statistics stats = sessionFactory.getStatistics();
    boolean wasEnabled = stats.isStatisticsEnabled();
    stats.clear();
    stats.setStatisticsEnabled(true);
    try {
      assertThat(rShareDao.getTagsMetaDataForRecordsSharedWithUser(sharee, "tag")).hasSize(20);
      assertEquals(
          3,
          stats.getPrepareStatementCount(),
          "one sharee id lookup and one projection per taggable type");
      assertEquals(0, stats.getEntityLoadCount());
    } finally {
      stats.setStatisticsEnabled(wasEnabled);
      stats.clear();
    }
  }

  @Test
  public void sharedWithUserIncludesDirectAndGroupSharesOnly() {
    User sharee = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User other = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group grp = TestFactory.createAnyGroup(user, sharee);
    grp.setUniqueName(CoreTestUtils.getRandomName(8));
    grp = grpDao.save(grp);

    Record direct = saveAndShare(user, sharee);
    Record viaGroup = saveAndShare(user, grp);
    saveAndShare(user, other);
    saveAndShare(sharee, grp);
    pointSharesAtUnknownSharee(saveAndShare(user, other));
    flush();

    assertThat(rShareDao.getSharedRecordsWithUser(sharee))
        .containsExactlyInAnyOrder(direct, viaGroup);
    assertThat(rShareDao.getSharedRecordIdsWithUser(sharee))
        .containsExactlyInAnyOrderElementsOf(
            rShareDao
                .getRecordGroupSharingsForRecordIds(List.of(direct.getId(), viaGroup.getId()))
                .stream()
                .map(RecordGroupSharing::getId)
                .collect(Collectors.toList()));
  }

  @Test
  public void sharedOntologiesIncludeDirectAndGroupSharesOnly() {
    User sharee = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    User other = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group grp = TestFactory.createAnyGroup(user, sharee);
    grp.setUniqueName(CoreTestUtils.getRandomName(8));
    grp = grpDao.save(grp);
    RSForm ontologyForm =
        new RSForm(
            CustomFormAppInitialiser.ONTOLOGY_FORM_NAME,
            "desc",
            createAndSaveUserIfNotExists("sysadmin1", Constants.SYSADMIN_ROLE));
    ontologyForm.setCurrent(true);
    ontologyForm.addFieldForm(TestFactory.createTextFieldForm());
    formDao.save(ontologyForm);

    StructuredDocument direct = shareOntology(ontologyForm, user, sharee, "direct");
    StructuredDocument viaGroup = shareOntology(ontologyForm, user, grp, "group");
    shareOntology(ontologyForm, user, other, "other");
    shareOntology(ontologyForm, sharee, grp, "own");
    pointSharesAtUnknownSharee(shareOntology(ontologyForm, user, other, "unknown sharee"));
    flush();

    assertThat(rShareDao.getTextDataFromOntologiesSharedWithUser(sharee))
        .containsExactlyInAnyOrder("direct", "group");
    assertThat(rShareDao.getOntologiesFilesSharedWithUser(sharee))
        .containsExactlyInAnyOrder(direct, viaGroup);
    assertThat(
            rShareDao.getTextDataFromOntologiesSharedWithUserIfSharedWithAGroup(
                sharee, new Long[] {viaGroup.getId()}))
        .containsExactly("group");
  }

  private Record saveAndShare(User owner, AbstractUserOrGroupImpl sharee) {
    Record record = TestFactory.createAnyRecord(owner);
    recordDao.save(record);
    rShareDao.save(new RecordGroupSharing(sharee, record));
    return record;
  }

  private StructuredDocument shareOntology(
      RSForm form, User owner, AbstractUserOrGroupImpl sharee, String text) {
    StructuredDocument doc = TestFactory.createAnySDForUser(form, owner);
    doc.getFields().get(0).setFieldData(text);
    recordDao.save(doc);
    rShareDao.save(new RecordGroupSharing(sharee, doc));
    return doc;
  }

  /**
   * Points the shares of {@code shared} at an id no user or group has (sharee_id has no foreign
   * key). Documents that such shares are not returned; not a check against the old join.
   */
  private void pointSharesAtUnknownSharee(Record shared) {
    flush();
    sessionFactory
        .getCurrentSession()
        .createNativeQuery(
            "update RecordGroupSharing set sharee_id = (select max(id) + 1000000 from User)"
                + " where shared_id = :id")
        .setParameter("id", shared.getId())
        .executeUpdate();
  }

  /** The implementation before RSDEV-2039: load every shared record and filter in Java. */
  private List<String> tagMetaDataByEntityLoad(User subject, String tagFilter) {
    return rShareDao.getSharedRecordsWithUser(subject).stream()
        .filter(
            br -> br.isTaggable() && StringUtils.isNotEmpty(((TaggableElnRecord) br).getDocTag()))
        .filter(
            br ->
                StringUtils.isBlank(tagFilter)
                    || ((TaggableElnRecord) br).getDocTag().contains(tagFilter))
        .map(br -> ((TaggableElnRecord) br).getTagMetaData())
        .collect(Collectors.toList());
  }

  private Record shareDocWithTag(Group grp, String docTag, String tagMetaData) {
    StructuredDocument doc = (StructuredDocument) TestFactory.createAnyRecord(user);
    doc.setDocTag(docTag);
    doc.setTagMetaData(tagMetaData);
    recordDao.save(doc);
    rShareDao.save(new RecordGroupSharing(grp, doc));
    return doc;
  }

  private void shareFolderWithTag(Group grp, String docTag, String tagMetaData) {
    Folder folder = TestFactory.createAFolder(CoreTestUtils.getRandomName(8), user);
    folder.setDocTag(docTag);
    folder.setTagMetaData(tagMetaData);
    folderDao.save(folder);
    rShareDao.save(new RecordGroupSharing(grp, folder));
  }
}
