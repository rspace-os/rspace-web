package com.researchspace.api.v1.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.api.v1.model.ApiDocumentField;
import com.researchspace.dao.RecordDao;
import com.researchspace.dao.RecordGroupSharingDao;
import com.researchspace.model.Group;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import com.researchspace.testutils.TestGroup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;

/**
 * Concurrent API creates by two members of one group that share into that group, with real
 * commits. The API controllers call a copy of {@link RecordApiManager} without transaction advice,
 * so each step commits on its own; the unproxied bean reproduces that here.
 */
class RecordApiManagerConcurrentShareIT extends RealTransactionSpringTestBase {

  private static final int CREATES_PER_MEMBER = 5;

  private @Autowired RecordApiManager recordApiManager;
  private @Autowired RecordDao recordDao;
  private @Autowired RecordGroupSharingDao recordGroupSharingDao;

  private RecordApiManager unadvisedApiManager;

  @BeforeEach
  void setup() throws Exception {
    super.setUp();
    unadvisedApiManager = AopTestUtils.getUltimateTargetObject(recordApiManager);
  }

  @Test
  void concurrentCreatesIntoOneSharedGroupFolderAreAllShared() throws Exception {
    TestGroup testGroup = createTestGroup(2);
    Group group = testGroup.getGroup();
    Long sharedFolderId = group.getCommunalGroupFolderId();
    List<User> members = List.of(testGroup.u1(), testGroup.u2());

    Map<Long, String> contentById = createTogether(members, sharedFolderId);

    Map<Long, Long> folderById = new HashMap<>();
    contentById.keySet().forEach(id -> folderById.put(id, sharedFolderId));
    assertCommitted(contentById, folderById, group);
  }

  @Test
  void concurrentCreatesByAutosharingMembersAreAllAutoshared() throws Exception {
    TestGroup testGroup = createTestGroup(2);
    Group group = testGroup.getGroup();
    List<User> members = new ArrayList<>();
    Map<String, Long> autoshareFolderByUsername = new HashMap<>();
    for (User member : List.of(testGroup.u1(), testGroup.u2())) {
      logoutAndLoginAs(member);
      group = grpMgr.enableAutoshareForUser(member, group.getId());
      Folder autoshareFolder = grpMgr.createAutoshareFolder(member, group, "autoshare");
      autoshareFolderByUsername.put(member.getUsername(), autoshareFolder.getId());
      members.add(userMgr.getUserByUsername(member.getUsername()));
    }

    Map<Long, String> contentById = createTogether(members, null);

    Map<Long, Long> folderById = new HashMap<>();
    for (Long id : contentById.keySet()) {
      String owner = doInTransaction(() -> recordDao.get(id).getOwner().getUsername());
      folderById.put(id, autoshareFolderByUsername.get(owner));
    }
    assertCommitted(contentById, folderById, group);
  }

  /**
   * Creates {@link #CREATES_PER_MEMBER} documents per member, all released by one latch. Each
   * member logs in once on this thread: concurrent logins of one user race on its user row.
   */
  private Map<Long, String> createTogether(List<User> members, Long parentFolderId)
      throws Exception {
    RSForm form = formMgr.getBasicDocumentForm();
    List<Callable<Long>> creates = new ArrayList<>();
    List<String> contents = new ArrayList<>();
    for (User member : members) {
      Subject subject = new Subject.Builder(SecurityUtils.getSecurityManager()).buildSubject();
      subject.login(new UsernamePasswordToken(member.getUsername(), TESTPASSWD));
      for (int i = 0; i < CREATES_PER_MEMBER; i++) {
        String content = "content " + member.getUsername() + " " + i;
        ApiDocument document = document(content, parentFolderId);
        contents.add(content);
        creates.add(
            subject.associateWith(
                () -> unadvisedApiManager.createNewDocument(document, form, member)));
      }
    }

    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(creates.size());
    Map<Long, String> contentById = new HashMap<>();
    List<String> failures = new ArrayList<>();
    try {
      List<Future<Long>> results = new ArrayList<>();
      for (Callable<Long> create : creates) {
        results.add(
            executor.submit(
                () -> {
                  start.await();
                  return create.call();
                }));
      }
      start.countDown();
      for (int i = 0; i < results.size(); i++) {
        try {
          contentById.put(results.get(i).get(60, SECONDS), contents.get(i));
        } catch (ExecutionException e) {
          failures.add(String.valueOf(e.getCause()));
        }
      }
    } finally {
      start.countDown();
      executor.shutdownNow();
      // the database cleaner must not run while a create is still writing
      executor.awaitTermination(60, SECONDS);
    }
    assertThat(failures).isEmpty();
    assertEquals(creates.size(), contentById.size());
    return contentById;
  }

  private static ApiDocument document(String content, Long parentFolderId) {
    ApiDocumentField field = new ApiDocumentField();
    field.setContent(content);
    ApiDocument document = new ApiDocument();
    document.setName("concurrent");
    document.setFields(List.of(field));
    document.setParentFolderId(parentFolderId);
    return document;
  }

  /** Checks, from a fresh transaction, each document's content, folder and group share. */
  private void assertCommitted(
      Map<Long, String> contentById, Map<Long, Long> folderById, Group group) throws Exception {
    List<Long> ids = new ArrayList<>(contentById.keySet());
    for (Long id : ids) {
      String fieldData =
          doInTransaction(
              () -> ((StructuredDocument) recordDao.get(id)).getFields().get(0).getFieldData());
      List<Long> parentIds =
          doInTransaction(
              () ->
                  recordDao.get(id).getParentFolders().stream()
                      .map(BaseRecord::getId)
                      .toList());
      assertThat(fieldData).contains(contentById.get(id));
      assertThat(parentIds).contains(folderById.get(id));
    }
    List<Long> idsSharedWithGroup =
        doInTransaction(
            () ->
                recordGroupSharingDao.getRecordGroupSharingsForRecordIds(ids).stream()
                    .filter(share -> share.getSharee().isGroup())
                    .filter(share -> share.getSharee().getId().equals(group.getId()))
                    .map(RecordGroupSharing::getShared)
                    .map(BaseRecord::getId)
                    .toList());
    assertThat(idsSharedWithGroup).containsExactlyInAnyOrderElementsOf(ids);
  }
}
