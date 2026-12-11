package com.researchspace.service;

import static com.researchspace.core.util.MediaUtils.AUDIO_MEDIA_FLDER_NAME;
import static com.researchspace.core.util.MediaUtils.IMAGES_MEDIA_FLDER_NAME;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v1.controller.FilesApiController;
import com.researchspace.api.v1.controller.ImportsApiController;
import com.researchspace.api.v1.model.ApiDocument;
import com.researchspace.api.v1.service.RecordApiManager;
import com.researchspace.model.User;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.FormType;
import com.researchspace.model.record.RSForm;
import com.researchspace.service.impl.ApiUploadTargetFolderLocator;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Concurrent first-time API inbox lookups for one user, with real commits. Test users get their
 * Workspace and Images inboxes at initialisation, so creation races are exercised through the
 * Audios Gallery inbox, the time-rotated Images subfolder and a hidden Workspace inbox.
 */
class ApiUploadTargetFolderLocatorIT extends RealTransactionSpringTestBase {

  private static final int THREADS = 10;

  private @Autowired ApiUploadTargetFolderLocator locator;
  private @Autowired RecordApiManager recordApiManager;
  private @Autowired FilesApiController filesApi;
  private @Autowired ImportsApiController importsApi;

  @BeforeEach
  void setup() throws Exception {
    super.setUp();
  }

  @Test
  void concurrentFirstLookupsCreateOneInbox() throws Exception {
    User user = createInitAndLoginAnyUser();
    assertTrue(apiInbox(AUDIO_MEDIA_FLDER_NAME, user).isEmpty());

    List<Callable<Folder>> lookups = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      lookups.add(() -> locator.getApiUploadTargetFolder(AUDIO_MEDIA_FLDER_NAME, user, null));
    }
    Set<Long> folderIds = runTogether(lookups);

    assertEquals(1, folderIds.size());
    assertEquals(folderIds.iterator().next(), apiInbox(AUDIO_MEDIA_FLDER_NAME, user).get().getId());
  }

  @Test
  void concurrentLookupsCreateOneTimeRotatedSubfolder() throws Exception {
    User user = createInitAndLoginAnyUser();
    Object folderManagerImpl = AopTestUtils.getTargetObject(folderMgr);
    ReflectionTestUtils.setField(
        folderManagerImpl, "useTimeRotatedGalleryApiInboxSubFolders", true);
    try {
      List<Callable<Folder>> lookups = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        lookups.add(() -> locator.getApiUploadTargetFolder(IMAGES_MEDIA_FLDER_NAME, user, null));
      }
      Set<Long> folderIds = runTogether(lookups);

      // the subfolder name is the current minute, so a run that straddles a minute makes two
      assertThat(folderIds).hasSizeBetween(1, 2);
      Folder inbox = apiInbox(IMAGES_MEDIA_FLDER_NAME, user).get();
      List<String> subfolderNames =
          doInTransaction(
              () ->
                  sessionFactory
                      .getCurrentSession()
                      .createQuery(
                          "select f.editInfo.name from Folder f join f.parents p"
                              + " where p.folder.id = :inboxId",
                          String.class)
                      .setParameter("inboxId", inbox.getId())
                      .list());
      assertThat(subfolderNames).doesNotHaveDuplicates().hasSize(folderIds.size());
    } finally {
      ReflectionTestUtils.setField(
          folderManagerImpl, "useTimeRotatedGalleryApiInboxSubFolders", false);
    }
  }

  @Test
  void documentImportAndFileEntryPointsShareOneInboxEach() throws Exception {
    User user = createInitAndLoginAnyUser();
    hideInitialisedWorkspaceInbox(user);
    assertTrue(apiInbox(user.getUsername(), user).isEmpty());
    assertTrue(apiInbox(AUDIO_MEDIA_FLDER_NAME, user).isEmpty());
    RSForm basicForm = formMgr.retrieveFormForApiForm(user, null, FormType.NORMAL);
    byte[] audio = RSpaceTestUtils.getResourceAsByteArray("mpthreetest.mp3");
    byte[] word = RSpaceTestUtils.getResourceAsByteArray("PowerPasteTesting_RSpace.docx");
    Subject subject = SecurityUtils.getSubject();

    List<Callable<Folder>> calls = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      calls.add(
          subject.associateWith(
              () -> {
                ApiDocument document = new ApiDocument();
                document.setName("concurrent");
                recordApiManager.createNewDocument(document, basicForm, user);
                return null;
              }));
      calls.add(
          subject.associateWith(
              () -> {
                importsApi.importWord(
                    null, null, new MockMultipartFile("file", "word.docx", null, word), user);
                return null;
              }));
      calls.add(
          subject.associateWith(
              () -> {
                filesApi.uploadFiles(
                    null, "", null, new MockMultipartFile("file", "audio.mp3", null, audio), user);
                return null;
              }));
    }
    runTogether(calls);

    assertTrue(apiInbox(user.getUsername(), user).isPresent());
    assertTrue(apiInbox(AUDIO_MEDIA_FLDER_NAME, user).isPresent());
  }

  /**
   * Test initialisation creates the Workspace Api Inbox, so rename it out of the inbox lookup to
   * race its creation through the API entry points.
   */
  private void hideInitialisedWorkspaceInbox(User user) throws Exception {
    Long inboxId = apiInbox(user.getUsername(), user).get().getId();
    doInTransaction(
        () -> {
          sessionFactory
              .getCurrentSession()
              .createMutationQuery(
                  "update BaseRecord set editInfo.name = 'initialised inbox' where id = :id")
              .setParameter("id", inboxId)
              .executeUpdate();
        });
  }

  /** Fails with a non-unique result if a duplicate inbox was committed. */
  private Optional<Folder> apiInbox(String parentFolderName, User user) throws Exception {
    return doInTransaction(() -> folderDao.getApiFolderForContentType(parentFolderName, user));
  }

  private Set<Long> runTogether(List<Callable<Folder>> calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(calls.size());
    Set<Long> folderIds = new HashSet<>();
    try {
      List<Future<Folder>> results = new ArrayList<>();
      for (Callable<Folder> call : calls) {
        results.add(
            executor.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      for (Future<Folder> result : results) {
        Folder folder = result.get(60, SECONDS);
        if (folder != null) {
          folderIds.add(folder.getId());
        }
      }
    } finally {
      start.countDown();
      executor.shutdownNow();
    }
    return folderIds;
  }
}
