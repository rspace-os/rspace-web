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
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.dtos.SharedRecordSearchCriteria;
import com.researchspace.model.record.ObjectToIdPropertyTransformer;
import com.researchspace.model.record.Record;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class RecordSharingDaoTest extends BaseDaoTestCase {

  private @Autowired RecordDao recordDao;
  private @Autowired RecordGroupSharingDao rShareDao;
  private @Autowired GroupDao grpDao;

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
  public void getSharedRecordIdsWithUserReturnsRecordIds() {
    User sharee = createAndSaveUserIfNotExists(CoreTestUtils.getRandomName(10));
    Group grp = TestFactory.createAnyGroup(user, sharee);
    grp.setUniqueName(CoreTestUtils.getRandomName(10));
    grp = grpDao.save(grp);
    Record sharedTwice = recordDao.save(TestFactory.createAnyRecord(user));
    Record sharedViaGroup = recordDao.save(TestFactory.createAnyRecord(user));
    Record ownedBySharee = recordDao.save(TestFactory.createAnyRecord(sharee));
    rShareDao.save(new RecordGroupSharing(sharee, sharedTwice));
    rShareDao.save(new RecordGroupSharing(grp, sharedTwice));
    rShareDao.save(new RecordGroupSharing(grp, sharedViaGroup));
    rShareDao.save(new RecordGroupSharing(grp, ownedBySharee));
    flush();

    // three matching sharing rows for two records, so sharing row IDs cannot pass
    assertThat(rShareDao.getSharedRecordIdsWithUser(sharee))
        .containsExactlyInAnyOrder(sharedTwice.getId(), sharedViaGroup.getId());
  }
}
