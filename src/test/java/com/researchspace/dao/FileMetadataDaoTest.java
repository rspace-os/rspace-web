package com.researchspace.dao;

import static com.researchspace.core.testutil.CoreTestUtils.getRandomName;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SortOrder;
import com.researchspace.model.FileProperty;
import com.researchspace.model.FileStoreRoot;
import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.SpringTransactionalTest;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

public class FileMetadataDaoTest extends SpringTransactionalTest {

  private @Autowired FileMetadataDao filedao;

  private User user = null;

  @BeforeEach
  public void setUp() throws Exception {
    /* we initialize a random user, so files added to 1st user on the server,
    e.g. default inventory templates, are not polluting subsequent users' stats */
    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);
  }

  @Test
  public void testGetFileUsageForUser() {
    user = createAndSaveUserIfNotExists("fileUser");
    FileProperty fprops = createAndSaveFileProperty("12345", "any", user.getUsername());

    long usage = filedao.getTotalFileUsageForUser(user);
    assertTrue(usage == 12345L);
  }

  @Test
  public void testGetFileUsageForGroup() {
    // empty group handled gracefully
    assertEquals(0, filedao.getTotalFileUsageForGroup(new Group()).intValue());
    User pi = createAndSaveAPi();
    User inGrp = createAndSaveRandomUser();
    User other = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, inGrp, other);
    Group grp = createGroup(getRandomAlphabeticString("grp_"), pi);
    grp = addUsersToGroup(pi, grp, inGrp);
    createAndSaveFileProperty("100", "any1", pi.getUsername());
    createAndSaveFileProperty("150", "any12", inGrp.getUsername());
    createAndSaveFileProperty("190", "any13", other.getUsername());
    assertEquals(100 + 150, filedao.getTotalFileUsageForGroup(grp).intValue());
    assertNotNull(filedao.getTotalFileUsageForGroups(Arrays.asList(new Group[] {grp})));
  }

  @Test
  public void fileUsageForGroupsHandlesEmptyList() {
    assertThat(filedao.getTotalFileUsageForGroups(Collections.emptyList())).isEmpty();
  }

  @Test
  public void usageForAllLabGroupsMatchesTheGroupsListFigure() {
    User pi = createAndSaveAPi();
    User member = createAndSaveRandomUser();
    User outsider = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(pi, member, outsider);
    Group grp = createGroup(getRandomAlphabeticString("grp_"), pi);
    grp = addUsersToGroup(pi, grp, member);
    Group project = createGroup(getRandomAlphabeticString("proj_"), pi);
    project = addUsersToGroup(pi, project);
    project.setGroupType(GroupType.PROJECT_GROUP);
    grpdao.save(project);
    createAndSaveFileProperty("1000000", "any1", pi.getUsername());
    createAndSaveFileProperty("1500000", "any2", member.getUsername());
    createAndSaveFileProperty("9000000", "any3", outsider.getUsername());
    flushDatabaseState();
    final Long groupId = grp.getId();
    final Long projectId = project.getId();

    List<DatabaseUsageByGroupGroupByResult> all = filedao.getTotalFileUsageForAllLabGroups();

    DatabaseUsageByGroupGroupByResult row =
        all.stream().filter(r -> r.getGroupId().equals(groupId)).findFirst().orElseThrow();
    double fromGroupsList = filedao.getTotalFileUsageForGroups(List.of(grp)).get(0).getFileusage();
    assertEquals(fromGroupsList, row.getFileusage(), 0.0);
    assertThat(row.getFileusage()).isGreaterThanOrEqualTo(2_500_000d);
    assertThat(all).noneMatch(r -> r.getGroupId().equals(projectId));
  }

  @Test
  public void usageForAllLabGroupsIncludesALabGroupInNoCommunity() {
    User pi = createAndSaveAPi();
    initialiseContentWithEmptyContent(pi);
    Group noCommunity = new Group(getRandomAlphabeticString("nocomm_"), pi);
    noCommunity.setDisplayName(noCommunity.getUniqueName());
    noCommunity.setCommunityId(null);
    noCommunity = grpdao.save(noCommunity);
    noCommunity = addUsersToGroup(pi, noCommunity);
    createAndSaveFileProperty("1000000", "any1", pi.getUsername());
    flushDatabaseState();
    final Long groupId = noCommunity.getId();
    assertNull(grpdao.getGroupWithCommunities(groupId).getCommunity());

    assertThat(filedao.getTotalFileUsageForAllLabGroups())
        .anyMatch(r -> r.getGroupId().equals(groupId) && r.getFileusage() >= 1_000_000d);
  }

  private int getTotalFileUsage() {
    return filedao.getTotalFileUsage().intValue();
  }

  @Test
  public void testGetTotalFileUsage() {
    final int initialTotal = getTotalFileUsage();
    final int EXPECTED_ADDITIONAL_SIZE = 500;
    FileProperty fprops = createAndSaveFileProperty("200", "any1", "any");
    FileProperty fprops2 = createAndSaveFileProperty("300", "any2", "any");
    assertEquals(initialTotal + EXPECTED_ADDITIONAL_SIZE, getTotalFileUsage());
  }

  @Test
  public void testGetTotalFileUsageForGroups() {
    final int initialTotal = getTotalFileUsage();
    final int EXPECTED_ADDITIONAL_SIZE = 500;
    FileProperty fprops = createAndSaveFileProperty("200", "any1", "any");
    FileProperty fprops2 = createAndSaveFileProperty("300", "any2", "any");
    assertEquals(initialTotal + EXPECTED_ADDITIONAL_SIZE, getTotalFileUsage());
  }

  private FileProperty createAndSaveFileProperty(String size, String uri, String owner) {
    FileProperty fprops = new FileProperty();
    fprops.setFileSize(size);
    // fprops.setFileUri(uri);
    fprops.setRelPath(uri);
    fprops.setFileOwner(owner);
    filedao.save(fprops);
    return fprops;
  }

  @Test
  public void testGetFileUsageForAllUser() {
    String uname1 = getRandomName(10);
    String uname2 = getRandomName(10);
    User u1LessUsage = createAndSaveUserIfNotExists(uname1);
    User u2MoreUsage = createAndSaveUserIfNotExists(uname2);

    FileProperty fprops = setupFileProperty(u1LessUsage, 1000);
    filedao.save(fprops);
    FileProperty fprops2 = setupFileProperty(u2MoreUsage, 2000);
    filedao.save(fprops2);

    PaginationCriteria pgCrit = PaginationCriteria.createDefaultForClass(User.class);
    Map<String, DatabaseUsageByUserGroupByResult> usageForUsers =
        filedao.getTotalFileUsageForAllUsers(pgCrit);
    assertTrue(usageForUsers.size() >= 3);

    List<User> users2 = List.of(u1LessUsage, u2MoreUsage);
    Map<String, DatabaseUsageByUserGroupByResult> usageForUsers2 =
        filedao.getTotalFileUsageForUsers(users2, pgCrit);
    assertThat(usageForUsers2).hasSize(2);

    // default ordering is desc
    assertEquals(u2MoreUsage.getUsername(), usageForUsers2.keySet().iterator().next());
    final long expectedSum = 3000; // 1000 + 2000
    long actualsum = 0L;
    for (DatabaseUsageByUserGroupByResult row : usageForUsers2.values()) {
      actualsum += row.getUsage();
    }
    assertEquals(expectedSum, actualsum);

    // sort asc
    pgCrit.setSortOrder(SortOrder.ASC);
    usageForUsers2 = filedao.getTotalFileUsageForUsers(users2, pgCrit);
    assertEquals(u1LessUsage.getUsername(), usageForUsers2.keySet().iterator().next());

    // now test count
    final long currentCount = filedao.getCountOfUsersWithFilesInFileSystem().longValue();
    // now add new user - the same,  since new users has not had files initialized
    String uname3 = getRandomName(10);
    User u3 = createAndSaveUserIfNotExists(uname3);
    assertEquals(currentCount, filedao.getCountOfUsersWithFilesInFileSystem().longValue());
  }

  @Test
  public void getUsageByGroup() {
    PaginationCriteria<Group> pgCrit = PaginationCriteria.createDefaultForClass(Group.class);
    ISearchResults<DatabaseUsageByGroupGroupByResult> results =
        filedao.getTotalFileUsageForLabGroups(pgCrit);
    assertNotNull(results);
  }

  @Test
  public void filePropertyRoot() {
    String uname1 = getRandomName(10);
    User u1 = createAndSaveUserIfNotExists(uname1);

    FileProperty fprops = setupFileProperty(u1, 100);
    FileStoreRoot root = new FileStoreRoot("file://some/uri/path/to/file_store/");
    root.setCurrent(true);
    root = filedao.saveFileStoreRoot(root);
    fprops.setRoot(root);
    filedao.save(fprops);
    assertEquals(root, getSession().get(FileStoreRoot.class, root.getId()));
    Map<String, String> props = new HashMap<>();
    props.put("fileSize", 100 + "");
    FileProperty loaded = filedao.findProperties(props).get(0);
    assertEquals(root, loaded.getRoot());

    assertNull(filedao.findByFileStorePath("xyz"));
    assertNull(filedao.findByFileStorePath("file://some/uri/path/"));
    assertEquals(root, filedao.findByFileStorePath("file://some/uri/path/to/file_store/"));
    assertEquals(root, filedao.findByFileStorePath("file://some/uri/path/to/file_store"));
    assertTrue(root.isCurrent());
    filedao.resetCurrentFileStoreRoot(false);
    sessionFactory.getCurrentSession().evict(root);
    root = filedao.findByFileStorePath("file://some/uri/path/to/file_store/");
    assertFalse(root.isCurrent());
  }

  @Test
  public void findByFileStorePathMatchesOnlyTheExactRoot() {
    String base = "file:/" + getRandomName(10) + "/file_store";
    FileStoreRoot current = filedao.saveFileStoreRoot(new FileStoreRoot(base + "/"));
    FileStoreRoot archived =
        filedao.saveFileStoreRoot(new FileStoreRoot(base + "/archive/file_store/"));
    FileStoreRoot noTrailingSlash =
        filedao.saveFileStoreRoot(new FileStoreRoot(base + "/other_store"));

    assertEquals(current, filedao.findByFileStorePath(base + "/"));
    assertEquals(archived, filedao.findByFileStorePath(base + "/archive/file_store"));
    assertEquals(noTrailingSlash, filedao.findByFileStorePath(base + "/other_store/"));
    assertNull(filedao.findByFileStorePath(base.replace("file_store", "file%store") + "/"));
  }

  @Test
  public void uniqueCurrentFileStoreRootRejectsTwoCurrentInternalRoots() {
    filedao.resetCurrentFileStoreRoot(false);
    FileStoreRoot first = new FileStoreRoot("file:/" + getRandomName(10) + "/file_store/");
    first.setCurrent(true);
    filedao.saveFileStoreRoot(first);
    assertEquals(first, filedao.getUniqueCurrentFileStoreRoot(false));

    FileStoreRoot second = new FileStoreRoot("file:/" + getRandomName(10) + "/file_store/");
    second.setCurrent(true);
    filedao.saveFileStoreRoot(second);

    assertThrows(
        IncorrectResultSizeDataAccessException.class,
        () -> filedao.getUniqueCurrentFileStoreRoot(false));
    assertNotNull(filedao.getCurrentFileStoreRoot(false));
  }

  private FileProperty setupFileProperty(User u1, int fileSize) {
    FileProperty fprops = new FileProperty();
    fprops.setFileSize(fileSize + "");
    // fprops.setFileUri("aURI");
    fprops.setRelPath("relpath");
    fprops.setFileOwner(u1.getUsername());
    return fprops;
  }

  private Session getSession() {
    return sessionFactory.getCurrentSession();
  }

  @Test
  public void collectFilestoreResourcesBelongingToUser() throws FileNotFoundException, Exception {

    User user = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(user);

    List<File> paths = filedao.collectUserFilestoreResources(user);
    assertThat(paths).isEmpty();

    StructuredDocument docD1 = createBasicDocumentInRootFolderWithText(user, "test");
    addAudioFileToField(docD1.getFields().get(0), user);

    paths = filedao.collectUserFilestoreResources(user);
    assertThat(paths).hasSize(1);
    File audioFile = paths.get(0);
    assertThat(audioFile.getName())
        .as("expect audio filename but was " + audioFile.getName())
        .contains("mpthreetest");
    assertThat(audioFile).as("expected file to exist").exists();
    assertThat(audioFile).hasSize(198658);
  }

  @Test
  public void collectFilestoreResourcesSkipsNonFileUris() {
    User owner = createAndSaveRandomUser();
    FileStoreRoot externalRoot =
        new FileStoreRoot("https://files.example.test/" + getRandomName(10) + "/");
    externalRoot.setExternal(true);
    externalRoot = filedao.saveFileStoreRoot(externalRoot);
    FileProperty external = setupFileProperty(owner, 10);
    external.setRoot(externalRoot);
    filedao.save(external);

    assertThat(filedao.collectUserFilestoreResources(owner)).isEmpty();
  }
}
