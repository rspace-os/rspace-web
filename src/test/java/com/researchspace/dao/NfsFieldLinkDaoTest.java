package com.researchspace.dao;

import static org.assertj.core.api.Assertions.assertThat;

import com.researchspace.model.User;
import com.researchspace.model.field.Field;
import com.researchspace.model.netfiles.LeadingSlashes;
import com.researchspace.model.netfiles.NfsFieldLink;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.model.record.StructuredDocument;
import com.researchspace.testutils.GalleryFilestoreTestUtils;
import com.researchspace.testutils.SpringTransactionalTest;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class NfsFieldLinkDaoTest extends SpringTransactionalTest {

  @Autowired private NfsDao nfsDao;
  @Autowired private RecordDao recordDao;

  private static final Set<LeadingSlashes> ROOTED =
      EnumSet.of(LeadingSlashes.ONE, LeadingSlashes.MORE);

  private NfsFileStore savedStore(User u, String basePath) {
    NfsFileSystem fs = GalleryFilestoreTestUtils.createS3FileSystem(null);
    nfsDao.saveNfsFileSystem(fs);
    NfsFileStore store = GalleryFilestoreTestUtils.createFileStore("s3", u, fs);
    store.setPath(basePath);
    nfsDao.saveNfsFileStore(store);
    return store;
  }

  @Test
  public void findsCurrentDocumentsLinkingAnyPathOnTheFilesystem() {
    User u = createAndSaveUserIfNotExists("nfslinkdao");
    initialiseContentWithEmptyContent(u);
    NfsFileStore store = savedStore(u, "/data");
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any");
    Field field = doc.getFields().get(0);
    nfsDao.saveFieldLink(new NfsFieldLink(field, store, "/XRD/run.dat"));
    nfsDao.saveFieldLink(new NfsFieldLink(field, store, "/XRD"));
    // another user's filestore rooted at the bucket reaches the same file through another base path
    User other = createAndSaveUserIfNotExists("nfslinkdao3");
    initialiseContentWithEmptyContent(other);
    NfsFileStore otherStore =
        GalleryFilestoreTestUtils.createFileStore("s3-root", other, store.getFileSystem());
    nfsDao.saveNfsFileStore(otherStore);
    StructuredDocument otherDoc = createBasicDocumentInRootFolderWithText(other, "any");
    nfsDao.saveFieldLink(
        new NfsFieldLink(otherDoc.getFields().get(0), otherStore, "/data/XRD/run.dat"));

    assertThat(nfsDao.getFieldLinks(field.getId())).hasSize(2);
    Long fsId = store.getFileSystem().getId();
    assertThat(
            nfsDao.getDocumentsLinkingTo(fsId, List.of("data/XRD", "data/XRD/run.dat"), null, null))
        .extracting(StructuredDocument::getId)
        .containsExactly(doc.getId(), otherDoc.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("data/XRD"), null, null))
        .extracting(StructuredDocument::getId)
        .containsExactly(doc.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("data/other.dat"), null, null)).isEmpty();
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of(), null, null)).isEmpty();
  }

  @Test
  public void matchesPathsExactlyAndOnlyOnTheGivenFilesystem() {
    User u = createAndSaveUserIfNotExists("nfslinkdao4");
    initialiseContentWithEmptyContent(u);
    NfsFileStore store = savedStore(u, "");
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any");
    Field field = doc.getFields().get(0);
    nfsDao.saveFieldLink(new NfsFieldLink(field, store, "/data/Report.csv"));
    nfsDao.saveFieldLink(new NfsFieldLink(field, store, "/data/a//b"));
    NfsFileSystem otherFs = GalleryFilestoreTestUtils.createS3FileSystem(null);
    nfsDao.saveNfsFileSystem(otherFs);
    NfsFileStore otherFsStore = GalleryFilestoreTestUtils.createFileStore("s3-other", u, otherFs);
    nfsDao.saveNfsFileStore(otherFsStore);
    StructuredDocument otherDoc = createBasicDocumentInRootFolderWithText(u, "any");
    nfsDao.saveFieldLink(
        new NfsFieldLink(otherDoc.getFields().get(0), otherFsStore, "/data/report.csv"));

    Long fsId = store.getFileSystem().getId();
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("data/report.csv"), null, null))
        .isEmpty();
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("data/a/b"), null, null)).isEmpty();
    // a trailing space names another S3 key, though padded collations compare it as equal
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("data/Report.csv "), null, null))
        .isEmpty();
    assertThat(
            nfsDao.getDocumentsLinkingTo(fsId, List.of("data/Report.csv", "data/a//b"), null, null))
        .extracting(StructuredDocument::getId)
        .containsExactly(doc.getId());
  }

  @Test
  public void anOwnerLimitsTheMatchesToLinksThroughTheirFilestores() {
    User u = createAndSaveUserIfNotExists("nfslinkdao5");
    initialiseContentWithEmptyContent(u);
    NfsFileStore store = savedStore(u, "/upload");
    NfsFileStore rootStore =
        GalleryFilestoreTestUtils.createFileStore("root", u, store.getFileSystem());
    nfsDao.saveNfsFileStore(rootStore);
    User other = createAndSaveUserIfNotExists("nfslinkdao6");
    initialiseContentWithEmptyContent(other);
    NfsFileStore otherStore =
        GalleryFilestoreTestUtils.createFileStore("other", other, store.getFileSystem());
    otherStore.setPath("/upload");
    nfsDao.saveNfsFileStore(otherStore);
    StructuredDocument viaStore = documentLinking(u, store, "/hello.txt");
    // the other user's document, linked through u's filestore: the filestore's owner decides
    StructuredDocument viaRoot = documentLinking(other, rootStore, "/upload/hello.txt");
    StructuredDocument viaOther = documentLinking(other, otherStore, "/hello.txt");
    // a filestore removed from the Gallery still reaches the same login
    rootStore.setDeleted(true);
    nfsDao.saveNfsFileStore(rootStore);
    Long fsId = store.getFileSystem().getId();

    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("upload/hello.txt"), u, ROOTED))
        .extracting(StructuredDocument::getId)
        .containsExactly(viaStore.getId(), viaRoot.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("upload/hello.txt"), null, null))
        .extracting(StructuredDocument::getId)
        .containsExactly(viaStore.getId(), viaRoot.getId(), viaOther.getId());
  }

  private StructuredDocument documentLinking(User u, NfsFileStore store, String relPath) {
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any");
    nfsDao.saveFieldLink(new NfsFieldLink(doc.getFields().get(0), store, relPath));
    return doc;
  }

  @Test
  public void aBaseUnderTheLoginsHomeIsMatchedApartFromOneAtTheRoot() {
    User u = createAndSaveUserIfNotExists("nfslinkdao7");
    initialiseContentWithEmptyContent(u);
    NfsFileStore rooted = savedStore(u, "/upload");
    NfsFileSystem fs = rooted.getFileSystem();
    NfsFileStore underHome = GalleryFilestoreTestUtils.createFileStore("home", u, fs);
    underHome.setPath("upload");
    nfsDao.saveNfsFileStore(underHome);
    NfsFileStore noBase = GalleryFilestoreTestUtils.createFileStore("no base", u, fs);
    nfsDao.saveNfsFileStore(noBase);
    StructuredDocument viaRooted = documentLinking(u, rooted, "/hello.txt");
    StructuredDocument viaHome = documentLinking(u, underHome, "/hello.txt");
    StructuredDocument viaNoBase = documentLinking(u, noBase, "/upload/hello.txt");
    // a link written without its leading slash, through no base, starts at the login's home
    StructuredDocument viaNoBaseNoSlash = documentLinking(u, noBase, "upload/hello.txt");
    List<String> path = List.of("upload/hello.txt");

    assertThat(nfsDao.getDocumentsLinkingTo(fs.getId(), path, u, ROOTED))
        .extracting(StructuredDocument::getId)
        .containsExactly(viaRooted.getId(), viaNoBase.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(fs.getId(), path, u, EnumSet.of(LeadingSlashes.NONE)))
        .extracting(StructuredDocument::getId)
        .containsExactly(viaHome.getId(), viaNoBaseNoSlash.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(fs.getId(), path, u, null))
        .extracting(StructuredDocument::getId)
        .containsExactly(
            viaRooted.getId(), viaHome.getId(), viaNoBase.getId(), viaNoBaseNoSlash.getId());
  }

  @Test
  public void twoLeadingSlashesAreMatchedApartFromOne() {
    User u = createAndSaveUserIfNotExists("nfslinkdao8");
    initialiseContentWithEmptyContent(u);
    NfsFileStore root = savedStore(u, "/");
    NfsFileSystem fs = root.getFileSystem();
    NfsFileStore share = GalleryFilestoreTestUtils.createFileStore("share", u, fs);
    share.setPath("/share");
    nfsDao.saveNfsFileStore(share);
    // SMBJ reads a first folder named like the share as the share, unless two slashes precede it
    StructuredDocument viaRoot = documentLinking(u, root, "/share/report.txt");
    StructuredDocument viaShare = documentLinking(u, share, "/report.txt");
    List<String> path = List.of("share/report.txt");

    assertThat(nfsDao.getDocumentsLinkingTo(fs.getId(), path, u, EnumSet.of(LeadingSlashes.MORE)))
        .extracting(StructuredDocument::getId)
        .containsExactly(viaRoot.getId());
    assertThat(
            nfsDao.getDocumentsLinkingTo(
                fs.getId(), path, u, EnumSet.of(LeadingSlashes.NONE, LeadingSlashes.ONE)))
        .extracting(StructuredDocument::getId)
        .containsExactly(viaShare.getId());
  }

  @Test
  public void aLinksLeadingSlashesAreReadFromItsFilestorePathAsADownloadUsesIt() {
    User u = createAndSaveUserIfNotExists("nfslinkdao9");
    initialiseContentWithEmptyContent(u);
    // a filestore path typed as "///" is saved as "//" and used as "/"
    NfsFileStore root = savedStore(u, "//");
    StructuredDocument linking = documentLinking(u, root, "share/report.txt");
    Long fsId = root.getFileSystem().getId();
    List<String> path = List.of("share/report.txt");

    assertThat(nfsDao.getDocumentsLinkingTo(fsId, path, u, EnumSet.of(LeadingSlashes.ONE)))
        .extracting(StructuredDocument::getId)
        .containsExactly(linking.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, path, u, EnumSet.of(LeadingSlashes.MORE)))
        .isEmpty();
  }

  @Test
  public void aFilestorePathIsTrimmedBeforeItsTrailingSlashIsDroppedAsADownloadUsesIt() {
    User u = createAndSaveUserIfNotExists("nfslinkdao10");
    initialiseContentWithEmptyContent(u);
    // "/ /" is saved as "/ " and "// /" as "// ": both are used as "/"
    NfsFileStore space = savedStore(u, "/ ");
    StructuredDocument underSpace = documentLinking(u, space, "/share/report.txt");
    NfsFileStore slashesSpace = savedStore(u, "// ");
    StructuredDocument underSlashesSpace = documentLinking(u, slashesSpace, "share/report.txt");
    List<String> path = List.of("share/report.txt");

    Long spaceFs = space.getFileSystem().getId();
    assertThat(nfsDao.getDocumentsLinkingTo(spaceFs, path, u, EnumSet.of(LeadingSlashes.MORE)))
        .extracting(StructuredDocument::getId)
        .containsExactly(underSpace.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(spaceFs, path, u, EnumSet.of(LeadingSlashes.ONE)))
        .isEmpty();
    Long slashesFs = slashesSpace.getFileSystem().getId();
    assertThat(nfsDao.getDocumentsLinkingTo(slashesFs, path, u, EnumSet.of(LeadingSlashes.ONE)))
        .extracting(StructuredDocument::getId)
        .containsExactly(underSlashesSpace.getId());
    assertThat(nfsDao.getDocumentsLinkingTo(slashesFs, path, u, EnumSet.of(LeadingSlashes.MORE)))
        .isEmpty();
  }

  @Test
  public void ignoresDeletedDocumentsAndDeletesRows() {
    User u = createAndSaveUserIfNotExists("nfslinkdao2");
    initialiseContentWithEmptyContent(u);
    NfsFileStore store = savedStore(u, "");
    StructuredDocument doc = createBasicDocumentInRootFolderWithText(u, "any");
    Field field = doc.getFields().get(0);
    NfsFieldLink link = new NfsFieldLink(field, store, "/run.dat");
    nfsDao.saveFieldLink(link);
    Long fsId = store.getFileSystem().getId();
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("run.dat"), null, null)).hasSize(1);

    doc.setRecordDeleted(true);
    recordDao.save(doc);
    assertThat(nfsDao.getDocumentsLinkingTo(fsId, List.of("run.dat"), null, null)).isEmpty();

    nfsDao.deleteFieldLink(link);
    assertThat(nfsDao.getFieldLinks(field.getId())).isEmpty();
  }
}
