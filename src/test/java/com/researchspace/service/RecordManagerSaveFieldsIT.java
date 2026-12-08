package com.researchspace.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import com.researchspace.files.service.FileStore;
import com.researchspace.linkedelements.RichTextUpdater;
import com.researchspace.model.EcatChemistryFile;
import com.researchspace.model.EcatDocumentFile;
import com.researchspace.model.FileProperty;
import com.researchspace.model.RSChemElement;
import com.researchspace.model.User;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.service.PreparedChemData.Kind;
import com.researchspace.service.PreparedFieldContent.PendingChemElement;
import com.researchspace.service.chemistry.ApiChemElementPreparer;
import com.researchspace.service.chemistry.RecordingChemistryProvider;
import com.researchspace.service.chemistry.RecordingChemistryProvider.IndexWrite;
import com.researchspace.service.impl.RecordEditorTracker;
import com.researchspace.testutils.RSpaceTestUtils;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link RecordManager#saveFieldContentsAndDocument} with real commits: a rejected or failed save
 * leaves no field, link, attachment, chemistry or image write behind.
 */
public class RecordManagerSaveFieldsIT extends RealTransactionSpringTestBase {

  private @Autowired RecordEditorTracker editorTracker;
  private @Autowired RichTextUpdater richTextUpdater;
  private @Autowired ApiChemElementPreparer apiChemElementPreparer;
  private @Autowired @Qualifier("compositeFileStore") FileStore fileStore;

  private JdbcTemplate jdbc;
  private User user;
  private RSForm form;
  private StructuredDocument doc;
  private Object recordManagerTarget;
  private Object chemElementManagerTarget;
  private final List<FileProperty> writtenFiles = new ArrayList<>();

  @BeforeEach
  void setUpDocument() throws Exception {
    jdbc = new JdbcTemplate(dataSource);
    user = createInitAndLoginAnyUser();
    form = formMgr.save(recordFactory.createExperimentForm("exp", "", user), user);
    doc =
        recordMgr.createNewStructuredDocument(
            getRootFolderForUser(user).getId(), form.getId(), user);
    recordManagerTarget = AopTestUtils.getUltimateTargetObject(recordMgr);
    chemElementManagerTarget = AopTestUtils.getUltimateTargetObject(rsChemElementManager);
  }

  @AfterEach
  void restoreCollaborators() {
    ReflectionTestUtils.setField(recordManagerTarget, "tracker", editorTracker);
    ReflectionTestUtils.setField(chemElementManagerTarget, "fileStore", fileStore);
    ReflectionTestUtils.setField(chemElementManagerTarget, "chemistryProvider", chemistryProvider);
    RSpaceTestUtils.logout();
  }

  /** Another user holds the edit lock: from the first check, or only at the late check. */
  private void anotherUserEdits(boolean lateOnly) {
    RecordEditorTracker lockSpy = spy(editorTracker);
    if (lateOnly) {
      doReturn(Optional.empty())
          .doReturn(Optional.of("someoneElse"))
          .when(lockSpy)
          .isEditing(any());
    } else {
      doReturn(Optional.of("someoneElse")).when(lockSpy).isEditing(any());
    }
    ReflectionTestUtils.setField(recordManagerTarget, "tracker", lockSpy);
  }

  /** Records every file property the chemistry manager stores; optionally fails chem images. */
  private void recordFileStoreWrites(boolean failChemImages) {
    FileStore recording =
        mock(
            FileStore.class,
            invocation -> {
              if (failChemImages
                  && invocation.getMethod().getName().equals("createAndSaveFileProperty")) {
                throw new IOException("disk full");
              }
              try {
                Object result = invocation.getMethod().invoke(fileStore, invocation.getArguments());
                if (result instanceof FileProperty written) {
                  writtenFiles.add(written);
                }
                return result;
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
    ReflectionTestUtils.setField(chemElementManagerTarget, "fileStore", recording);
  }

  private Map<String, Object> persistedState() {
    long fieldOne = doc.getFields().get(0).getId();
    long fieldTwo = doc.getFields().get(1).getId();
    Map<String, Object> state = new LinkedHashMap<>();
    state.put(
        "fieldData",
        jdbc.queryForList(
            "select concat(coalesce(data, ''), '|', coalesce(rtfData, '')) from Field where id in"
                + " (?, ?) order by id",
            String.class,
            fieldOne,
            fieldTwo));
    state.put(
        "links",
        jdbc.queryForObject(
            "select count(*) from InternalLink where source_id = ?", Long.class, doc.getId()));
    state.put(
        "attachments",
        jdbc.queryForObject(
            "select count(*) from FieldAttachment where field_id in (?, ?)",
            Long.class,
            fieldOne,
            fieldTwo));
    state.put(
        "chemElements",
        jdbc.queryForObject(
            "select count(*) from RSChemElement where parentId in (?, ?)",
            Long.class,
            fieldOne,
            fieldTwo));
    state.put(
        "history",
        jdbc.queryForObject(
            "select count(*) from StructuredDocument_AUD where id = ?", Long.class, doc.getId()));
    state.put(
        "autosaveLog",
        jdbc.queryForObject(
            "select count(*) from FieldAutosaveLog where fieldID in (?, ?)",
            Long.class,
            fieldOne,
            fieldTwo));
    return state;
  }

  private EcatChemistryFile saveChemistryFile() throws IOException {
    File chemFile = RSpaceTestUtils.getResource("Aminoglutethimide.mol");
    return mediaMgr.saveNewChemFile(
        chemFile.getName(), new FileInputStream(chemFile), user, null, null);
  }

  private RSChemElement saveGalleryElement(EcatChemistryFile chemistryFile) throws IOException {
    return rsChemElementManager.save(
        RSChemElement.builder()
            .ecatChemFileId(chemistryFile.getId())
            .chemElements("gallery")
            .chemElementsFormat(chemistryProvider.defaultFormat())
            .build(),
        user);
  }

  private static PreparedFieldContent withChemistry(
      String text, EcatChemistryFile chemistryFile, PreparedChemData data) {
    String token = "<!--chem-" + chemistryFile.getId() + "-->";
    return new PreparedFieldContent(
        text + token, List.of(new PendingChemElement(token, chemistryFile.getId(), data)));
  }

  private static Path pathOf(FileProperty written) {
    return Path.of(URI.create(written.getAbsolutePathUri().replace('\\', '/')));
  }

  @Test
  void lateEditLockConflictRollsBackEverything() throws Exception {
    StructuredDocument linkTarget = createBasicDocumentInRootFolderWithText(user, "target");
    EcatDocumentFile attachment = addDocumentToGallery(user);
    Map<Long, PreparedFieldContent> contents = new LinkedHashMap<>();
    contents.put(
        doc.getFields().get(0).getId(),
        PreparedFieldContent.of(
            "linked " + richTextUpdater.generateURLStringForInternalLink(linkTarget)));
    contents.put(
        doc.getFields().get(1).getId(),
        PreparedFieldContent.of("attached " + richTextUpdater.generateURLString(attachment)));
    Map<String, Object> before = persistedState();

    for (boolean lateOnly : new boolean[] {false, true}) {
      anotherUserEdits(lateOnly);

      assertThrows(
          DocumentAlreadyEditedException.class,
          () -> recordMgr.saveFieldContentsAndDocument(doc.getId(), contents, user),
          "late only: " + lateOnly);

      assertEquals(before, persistedState(), "late only: " + lateOnly);
    }
  }

  @Test
  void fallbackToNewConversionThenRollbackDeletesPng() throws Exception {
    EcatChemistryFile chemistryFile = saveChemistryFile();
    RSChemElement galleryElement = saveGalleryElement(chemistryFile);
    PreparedChemData prepared = apiChemElementPreparer.prepare(chemistryFile.getId(), user);
    assertEquals(Kind.GALLERY_REUSE, prepared.kind());
    // committed elsewhere before the save: no gallery and no linked element remain
    jdbc.update("delete from RSChemElement where id = ?", galleryElement.getId());
    recordFileStoreWrites(false);
    anotherUserEdits(true);
    Map<String, Object> before = persistedState();

    assertThrows(
        DocumentAlreadyEditedException.class,
        () ->
            recordMgr.saveFieldContentsAndDocument(
                doc.getId(),
                Map.of(
                    doc.getFields().get(0).getId(),
                    withChemistry("chem ", chemistryFile, prepared)),
                user));

    assertEquals(1, writtenFiles.size(), "the fallback wrote one new PNG");
    FileProperty png = writtenFiles.get(0);
    assertFalse(Files.exists(pathOf(png)));
    assertEquals(
        0,
        jdbc.queryForObject(
            "select count(*) from FileProperty where id = ?", Long.class, png.getId()));
    assertEquals(
        0,
        jdbc.queryForObject(
            "select count(*) from RSChemElement where ecatChemFileId = ?",
            Long.class,
            chemistryFile.getId()));
    assertEquals(before, persistedState());
  }

  @Test
  void chemistryIOExceptionRollsBackEarlierFields() throws Exception {
    EcatChemistryFile chemistryFile = saveChemistryFile();
    PreparedChemData prepared = apiChemElementPreparer.prepare(chemistryFile.getId(), user);
    assertEquals(Kind.NEW_CONVERSION, prepared.kind());
    recordFileStoreWrites(true);
    Map<Long, PreparedFieldContent> contents = new LinkedHashMap<>();
    contents.put(doc.getFields().get(0).getId(), PreparedFieldContent.of("changed"));
    contents.put(doc.getFields().get(1).getId(), withChemistry("chem ", chemistryFile, prepared));
    Map<String, Object> before = persistedState();
    long chemImagesBefore = countChemImages();

    UncheckedIOException thrown =
        assertThrows(
            UncheckedIOException.class,
            () -> recordMgr.saveFieldContentsAndDocument(doc.getId(), contents, user));

    assertSame(IOException.class, thrown.getCause().getClass());
    assertEquals(before, persistedState());
    assertEquals(
        0,
        jdbc.queryForObject(
            "select count(*) from RSChemElement where ecatChemFileId = ?",
            Long.class,
            chemistryFile.getId()));
    assertEquals(chemImagesBefore, countChemImages());
  }

  @Test
  void committedRequiresNewSaveKeepsItsImageAndIndexWriteWhenTheOuterSaveRollsBack()
      throws Exception {
    StructuredDocument innerDoc =
        recordMgr.createNewStructuredDocument(
            getRootFolderForUser(user).getId(), form.getId(), user);
    EcatChemistryFile outerFile = saveChemistryFile();
    EcatChemistryFile innerFile = saveChemistryFile();
    PreparedChemData outerData = apiChemElementPreparer.prepare(outerFile.getId(), user);
    PreparedChemData innerData = apiChemElementPreparer.prepare(innerFile.getId(), user);
    recordFileStoreWrites(false);
    RecordingChemistryProvider provider = new RecordingChemistryProvider();
    provider.setCommittedCheck(
        id ->
            jdbc.queryForObject("select count(*) from RSChemElement where id = ?", Long.class, id)
                > 0);
    ReflectionTestUtils.setField(chemElementManagerTarget, "chemistryProvider", provider);
    TransactionTemplate outer = new TransactionTemplate(getTxMger());
    TransactionTemplate inner = new TransactionTemplate(getTxMger());
    inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    assertThrows(
        IllegalStateException.class,
        () ->
            outer.executeWithoutResult(
                outerStatus -> {
                  saveExpectingNoConflict(
                      doc.getId(),
                      Map.of(
                          doc.getFields().get(0).getId(),
                          withChemistry("outer ", outerFile, outerData)));
                  inner.executeWithoutResult(
                      innerStatus ->
                          saveExpectingNoConflict(
                              innerDoc.getId(),
                              Map.of(
                                  innerDoc.getFields().get(0).getId(),
                                  withChemistry("inner ", innerFile, innerData))));
                  throw new IllegalStateException("outer save fails after the inner commit");
                }));

    assertEquals(2, writtenFiles.size(), "one new PNG per save");
    assertFalse(Files.exists(pathOf(writtenFiles.get(0))), "outer PNG deleted on rollback");
    assertTrue(Files.exists(pathOf(writtenFiles.get(1))), "inner PNG kept after its commit");
    assertEquals(
        0,
        jdbc.queryForObject(
            "select count(*) from RSChemElement where ecatChemFileId = ?",
            Long.class,
            outerFile.getId()));
    Long innerElementId =
        jdbc.queryForObject(
            "select id from RSChemElement where ecatChemFileId = ?", Long.class, innerFile.getId());
    assertEquals(List.of(new IndexWrite(innerElementId, true)), provider.indexWrites());
  }

  private void saveExpectingNoConflict(long docId, Map<Long, PreparedFieldContent> contents) {
    try {
      recordMgr.saveFieldContentsAndDocument(docId, contents, user);
    } catch (DocumentAlreadyEditedException e) {
      throw new AssertionError("no other editor is set up", e);
    }
  }

  private long countChemImages() {
    return jdbc.queryForObject(
        "select count(*) from FileProperty where relPath like '%chemImages%'", Long.class);
  }
}
