// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiExternalStorageOperationInfo;
import com.researchspace.api.v1.model.ApiExternalStorageOperationResult;
import com.researchspace.model.field.LocalizedIOException;
import com.researchspace.model.field.LocalizedUnsupportedOperationException;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.netfiles.NfsAuthException;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsFolderDetails;
import com.researchspace.netfiles.NfsResourceDetails;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.service.JsonMessageSource;
import com.researchspace.service.MessageSourceUtils;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IrodsHttpClientTest {

  private static final String HOME = "/tempZone/home/alice";

  @Mock private IrodsHttpApi api;
  private final MessageSourceUtils messages = new MessageSourceUtils(new JsonMessageSource());
  private IrodsHttpClient client;

  @BeforeEach
  void setUp() {
    client = new IrodsHttpClient("alice", HOME, api, messages);
  }

  // the cases of NfsFactoryTest.iRodsMatchesTheSpellingsItOpensAsOneObject, plus what Jargon did on
  // the server
  @ParameterizedTest
  @CsvSource({
    "report.txt, /tempZone/home/alicereport.txt",
    "/report.txt, /tempZone/home/alice/report.txt",
    "//report.txt, /tempZone/home/alice/report.txt",
    "/tempZone/home/alice/report.txt, /tempZone/home/alice/report.txt",
    "//tempZone/home/alice/report.txt, /tempZone/home/alice/tempZone/home/alice/report.txt",
    "/data/, /tempZone/home/alice/data",
    "'', /tempZone/home/alice"
  })
  void aPathIsReadAsJargonReadsIt(String path, String expected) {
    assertEquals(expected, IrodsHttpClient.absolutePath(path, HOME));
  }

  // a search path of the zone root: the root itself is "/", never an empty path
  @ParameterizedTest
  @CsvSource({"'', /", "/, /", "//, /", "/tempZone/, /tempZone"})
  void aPathUnderTheZoneRootIsReadAsJargonReadsIt(String path, String expected) {
    assertEquals(expected, IrodsHttpClient.absolutePath(path, "/"));
  }

  @Test
  void theConnectionTestLogsInAndReadsTheTarget() throws Exception {
    when(api.isCollection(HOME + "/data")).thenReturn(true);

    client.tryConnectAndReadTarget("/data");

    InOrder inOrder = inOrder(api);
    inOrder.verify(api).login();
    inOrder.verify(api).isCollection(HOME + "/data");
  }

  @Test
  void aRefusedLoginStaysAnAuthenticationFailure() throws Exception {
    doThrow(new NfsAuthException("refused", null)).when(api).login();

    assertThrows(NfsAuthException.class, () -> client.tryConnectAndReadTarget(""));
  }

  @Test
  void anUnsupportedServerKeepsItsCodedReasonAsTheCause() throws Exception {
    doThrow(new LocalizedIOException("netFileStores.irods.httpApi.unsupportedVersion"))
        .when(api)
        .login();

    NfsException refused =
        assertThrows(NfsException.class, () -> client.tryConnectAndReadTarget(""));

    assertFalse(refused instanceof NfsAuthException);
    assertThat(messages.getExceptionChainMessage(refused)).contains("is not version 0.7.0");
  }

  @Test
  void aFolderIsListedWithTheShapesTheJargonClientGives() throws Exception {
    NfsFileStore filestore = new NfsFileStore();
    filestore.setId(1L);
    filestore.setPath(HOME);
    when(api.subCollections(HOME + "/training_jpgs"))
        .thenReturn(
            List.of(
                new IrodsHttpApi.Collection(
                    10049L, HOME + "/training_jpgs/raw", HOME + "/training_jpgs", 1796997111000L)));
    when(api.dataObjects(HOME + "/training_jpgs"))
        .thenReturn(
            List.of(
                new IrodsHttpApi.DataObject(
                    10030L, "coffee+milk.jpg", HOME + "/training_jpgs", 479299L, 1796997222000L)));

    NfsFileTreeNode root = client.createFileTree(HOME + "/training_jpgs", "", filestore);

    assertEquals(HOME + "/training_jpgs", root.getNodePath());
    NfsFileTreeNode file = root.getNodes().get(0);
    // a file with a + is listed like any other
    assertEquals("coffee+milk.jpg", file.getFileName());
    assertEquals("coffee+milk.jpg", file.getNodePath());
    assertEquals("1:/training_jpgs/coffee+milk.jpg", file.getLogicPath());
    assertFalse(file.getIsFolder());
    assertEquals(479299L, file.getFileSizeBytes());
    assertEquals(1796997222000L, file.getModificationDateMillis());
    assertEquals(10030L, file.getNfsId());
    assertNotNull(file.getFileDate());
    NfsFileTreeNode folder = root.getNodes().get(1);
    assertEquals("raw", folder.getFileName());
    assertEquals(HOME + "/training_jpgs/raw", folder.getNodePath());
    assertEquals("1:/training_jpgs/raw", folder.getLogicPath());
    assertTrue(folder.getIsFolder());
    assertEquals(10049L, folder.getNfsId());
  }

  @Test
  void anEmptyTargetListsTheHome() throws Exception {
    when(api.isCollection(HOME)).thenReturn(true);

    assertEquals(HOME, client.createFileTree("", "", null).getNodePath());
    verify(api).dataObjects(HOME);
  }

  @Test
  void aFolderThatCannotBeReadFailsInsteadOfLookingEmpty() throws Exception {
    when(api.isCollection(HOME + "/secret")).thenReturn(false);

    LocalizedIOException failure =
        assertThrows(LocalizedIOException.class, () -> client.createFileTree("/secret", "", null));
    assertEquals(
        "This folder is not in iRODS, or your account cannot read it.",
        messages.getExceptionMessage(failure));
  }

  // a rodsuser cannot stat the zone's home, yet sees their own home and public in it
  @Test
  void aSearchPathTheUserCannotStatButCanSeeIntoIsBrowsable() throws Exception {
    IrodsHttpClient zoneHome = new IrodsHttpClient("alice", "/tempZone/home", api, messages);
    when(api.subCollections("/tempZone/home"))
        .thenReturn(
            List.of(
                new IrodsHttpApi.Collection(10L, "/tempZone/home/alice", "/tempZone/home", 0L),
                new IrodsHttpApi.Collection(11L, "/tempZone/home/public", "/tempZone/home", 0L)));

    NfsFileTreeNode root = zoneHome.createFileTree("", "", null);

    assertEquals(
        List.of("alice", "public"),
        root.getNodes().stream().map(NfsFileTreeNode::getFileName).toList());
    verify(api, never()).isCollection(anyString());
  }

  @Test
  void theConnectionTestAcceptsASearchPathTheUserCanSeeInto() throws Exception {
    IrodsHttpClient zoneHome = new IrodsHttpClient("alice", "/tempZone/home", api, messages);
    when(api.isCollection("/tempZone/home")).thenReturn(false);
    when(api.subCollections("/tempZone/home"))
        .thenReturn(
            List.of(
                new IrodsHttpApi.Collection(10L, "/tempZone/home/alice", "/tempZone/home", 0L)));

    zoneHome.tryConnectAndReadTarget("");

    verify(api).login();
  }

  // the password was accepted: the user is told the folder cannot be read, not "Wrong credentials?"
  @Test
  void theConnectionTestRefusesATargetWithNothingToSeeAndSaysWhy() throws Exception {
    when(api.isCollection(HOME + "/secret")).thenReturn(false);

    NfsException refused =
        assertThrows(NfsException.class, () -> client.tryConnectAndReadTarget("/secret"));

    assertFalse(refused instanceof NfsAuthException);
    assertThat(messages.getExceptionChainMessage(refused))
        .contains("cannot read the folder this file system opens");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/a+b", "/a+b/report.txt"})
  void aFolderWithAPlusInItsPathCannotBeBrowsedAndSaysWhy(String target) {
    LocalizedIOException refused =
        assertThrows(LocalizedIOException.class, () -> client.createFileTree(target, "", null));

    assertEquals("netFileStores.irods.httpApi.plusInPath", refused.getMessage());
    verifyNoInteractions(api);
  }

  @Test
  void aFileIsFoundByIdWhenTheTargetHasOneElseByPath() throws Exception {
    IrodsHttpApi.DataObject beans =
        new IrodsHttpApi.DataObject(10024L, "beans.jpg", HOME + "/training_jpgs", 1000L, 0L);
    when(api.dataObjectById(10024L)).thenReturn(Optional.of(beans));
    when(api.dataObjectByPath(HOME + "/training_jpgs/beans.jpg")).thenReturn(Optional.of(beans));

    for (NfsTarget target :
        List.of(
            new NfsTarget("beans.jpg", 10024L), new NfsTarget("/training_jpgs/beans.jpg", null))) {
      NfsFileDetails details = client.queryForNfsFile(target);
      assertEquals("beans.jpg", details.getName());
      assertEquals(10024L, details.getNfsId());
      assertEquals(1000L, details.getSize());
      assertEquals(HOME + "/training_jpgs", details.getFileSystemParentPath());
      assertEquals(HOME + "/training_jpgs/beans.jpg", details.getFileSystemFullPath());
      assertNull(details.getRemoteInputStream());
    }
  }

  @Test
  void aFileThatIsNotThereIsNullForAQueryAndAnErrorForADownload() throws Exception {
    when(api.dataObjectById(5L)).thenReturn(Optional.empty());

    assertNull(client.queryForNfsFile(new NfsTarget("x", 5L)));
    LocalizedIOException failure =
        assertThrows(
            LocalizedIOException.class,
            () -> client.queryNfsFileForDownload(new NfsTarget("x", 5L)));
    assertEquals(
        "This file is not in iRODS, or your account cannot read it.",
        messages.getExceptionMessage(failure));
  }

  @Test
  void aFolderThatIsNotThereIsAnError() throws Exception {
    when(api.collectionById(5L)).thenReturn(Optional.empty());

    LocalizedIOException failure =
        assertThrows(
            LocalizedIOException.class, () -> client.queryForNfsFolder(new NfsTarget("x", 5L)));
    assertEquals(
        "This folder is not in iRODS, or your account cannot read it.",
        messages.getExceptionMessage(failure));
  }

  @Test
  void aDownloadCarriesTheRangedStream() throws Exception {
    IrodsHttpApi.DataObject beans =
        new IrodsHttpApi.DataObject(10024L, "beans.jpg", HOME, 1000L, 0L);
    InputStream stream = new ByteArrayInputStream(new byte[0]);
    when(api.dataObjectById(10024L)).thenReturn(Optional.of(beans));
    when(api.read(beans)).thenReturn(stream);

    assertSame(
        stream,
        client.queryNfsFileForDownload(new NfsTarget("beans.jpg", 10024L)).getRemoteInputStream());
  }

  @Test
  void aFileWithAPlusFoundByItsIdIsListedButCannotBeDownloadedAndSaysWhy() throws Exception {
    IrodsHttpApi.DataObject plus = new IrodsHttpApi.DataObject(7L, "a+b.txt", HOME, 3L, 0L);
    when(api.dataObjectById(7L)).thenReturn(Optional.of(plus));

    assertEquals("a+b.txt", client.queryForNfsFile(new NfsTarget("a+b.txt", 7L)).getName());
    LocalizedIOException refused =
        assertThrows(
            LocalizedIOException.class,
            () -> client.queryNfsFileForDownload(new NfsTarget("a+b.txt", 7L)));
    assertEquals("netFileStores.irods.httpApi.plusInPath", refused.getMessage());
    verify(api, never()).read(any());
  }

  @Test
  void aFolderIsDescribedWithTheShapesTheJargonClientGives() throws Exception {
    when(api.collectionById(10045L))
        .thenReturn(Optional.of(new IrodsHttpApi.Collection(10045L, HOME + "/test", HOME, 0L)));
    when(api.subCollections(HOME + "/test"))
        .thenReturn(
            List.of(
                new IrodsHttpApi.Collection(
                    10049L, HOME + "/test/anotherFolder", HOME + "/test", 0L)));
    when(api.dataObjects(HOME + "/test"))
        .thenReturn(
            List.of(
                new IrodsHttpApi.DataObject(10030L, "coffee.jpg", HOME + "/test", 479299L, 0L)));

    NfsFolderDetails folder = client.queryForNfsFolder(new NfsTarget("", 10045L));

    assertEquals(HOME + "/test", folder.getName());
    assertEquals(HOME + "/test", folder.getFileSystemFullPath());
    assertEquals(HOME, folder.getFileSystemParentPath());
    assertEquals(10045L, folder.getNfsId());
    NfsResourceDetails subFolder = folder.getContent().get(0);
    assertTrue(subFolder.isFolder());
    assertEquals(HOME + "/test/anotherFolder", subFolder.getName());
    assertEquals(HOME + "/test/anotherFolder", subFolder.getFileSystemFullPath());
    assertEquals(HOME + "/test", subFolder.getFileSystemParentPath());
    NfsResourceDetails file = folder.getContent().get(1);
    assertTrue(file.isFile());
    assertEquals("coffee.jpg", file.getName());
    assertEquals("coffee.jpg", file.getFileSystemFullPath());
    assertEquals(HOME + "/test", file.getFileSystemParentPath());
    assertEquals(479299L, file.getSize());
    assertEquals(10030L, file.getNfsId());
  }

  @Test
  void isFolderAsksAboutThePathADownloadReads() throws Exception {
    when(api.isCollection(HOME + "/test")).thenReturn(true);

    assertTrue(client.isFolder(new NfsTarget("/test")));
    assertTrue(client.isFolder(new NfsTarget(HOME + "//test/")));
  }

  @Test
  void aClientRestoredFromASessionHasNoPasswordAndAsksForANewLogin() throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      out.writeObject(
          new IrodsHttpClient(
              "alice", HOME, new IrodsHttpApi("https://h/x", "alice", "sekret"), messages));
    }
    assertThat(bytes.toString(StandardCharsets.ISO_8859_1)).doesNotContain("sekret");
    IrodsHttpClient restored;
    try (ObjectInputStream in =
        new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      restored = (IrodsHttpClient) in.readObject();
    }
    assertFalse(restored.isUserLoggedIn());
    assertTrue(client.isUserLoggedIn());
    assertEquals("alice", restored.getUsername());
  }

  private static final String DEST = HOME + "/inbox";

  private File file(Path dir, String name, String content) throws IOException {
    return Files.writeString(dir.resolve(name), content).toFile();
  }

  private static final String TARGET = DEST + "/a.txt";
  private static final Pattern PARTIAL =
      Pattern.compile("^" + Pattern.quote(DEST) + "/rspace-move-[0-9a-f]{32}\\.part$");

  private void aFreeName(File source) throws IOException {
    aFreeNameIn(source, true);
  }

  /** The name is free in a folder where the mover would own, or not own, what they create. */
  private void aFreeNameIn(File source, boolean ownsWhatItCreates) throws IOException {
    String target = DEST + "/" + source.getName();
    when(api.isFreeForNewDataObject(target)).thenReturn(true);
    when(api.dataObjectByPath(target)).thenReturn(Optional.empty());
    when(api.ownsWhatItCreatesIn(DEST)).thenReturn(ownsWhatItCreates);
  }

  /** The name is free, and the write stores {@code size} bytes as the object with this id. */
  private void aFreeNameAndAWriteThatStores(File source, long id, long size) throws IOException {
    aFreeName(source);
    when(api.write(eq(source), anyString()))
        .thenReturn(new IrodsHttpApi.DataObject(id, "partial", DEST, size, 0L));
  }

  private void thePartialFileIsStillThere(long id) throws IOException {
    when(api.dataObjectByPath(matches(PARTIAL)))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(id, "partial", DEST, 1L, 0L)));
  }

  /** The partial path the one write of this file went to. */
  private String partialOf(File source) throws IOException {
    ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
    verify(api).write(eq(source), path.capture());
    assertThat(path.getValue()).matches(PARTIAL);
    return path.getValue();
  }

  private void onlyThePartialFileWasRemoved(String partial) throws IOException {
    verify(api).remove(partial);
    verify(api).remove(anyString());
  }

  private ApiExternalStorageOperationInfo move(File source) {
    return client.uploadFilesToNfs(DEST, Map.of(1L, source)).getFileInfoDetails().iterator().next();
  }

  @Test
  void aFileIsWrittenUnderAPartialNameThenRenamedAndComesBackWithItsIrodsId(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    when(api.dataObjectById(42L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 3L, 0L)));

    ApiExternalStorageOperationInfo info = move(source);

    assertTrue(info.getSucceeded());
    assertEquals(1L, info.getRecordId());
    assertEquals(42L, info.getExternalStorageId());
    assertEquals("a.txt", info.getFileName());
    String partial = partialOf(source);
    InOrder order = inOrder(api);
    order.verify(api).write(source, partial);
    order.verify(api).rename(partial, TARGET);
    order.verify(api).dataObjectById(42L);
    verify(api, never()).remove(anyString());
  }

  // another client created the name after the check: iRODS refuses the rename and the file is kept
  @Test
  void aFileThatAppearsAfterTheNameCheckIsKeptAndTheMoveSaysItExists(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    doThrow(new IrodsHttpApi.NameTakenException()).when(api).rename(anyString(), eq(TARGET));
    thePartialFileIsStillThere(42L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "A file with this name already exists in the destination folder.", info.getReason());
    onlyThePartialFileWasRemoved(partialOf(source));
    verify(api, never()).dataObjectById(42L);
  }

  // remove deletes for good, so an object that has taken the partial name since the write is kept
  @Test
  void anotherObjectAtThePartialNameIsNeverRemoved(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    doThrow(new IrodsHttpApi.NameTakenException()).when(api).rename(anyString(), eq(TARGET));
    thePartialFileIsStillThere(99L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "A file with this name already exists in the destination folder.", info.getReason());
    verify(api, never()).remove(anyString());
  }

  @Test
  void aRenameWhoseAnswerIsLostIsASuccessWhenTheFileIsAtItsName(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    doThrow(new IOException("timed out")).when(api).rename(anyString(), eq(TARGET));
    when(api.dataObjectById(42L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 3L, 0L)));

    ApiExternalStorageOperationInfo info = move(source);

    assertTrue(info.getSucceeded());
    assertEquals(42L, info.getExternalStorageId());
    verify(api, never()).remove(anyString());
  }

  // status 0 is no proof: only the id at the destination name is
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aFileThatIsNotAtItsNameAfterTheRenameIsAFailedMove(boolean renameFails, @TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    if (renameFails) {
      doThrow(new IOException("status -1105000")).when(api).rename(anyString(), eq(TARGET));
    }
    when(api.dataObjectById(42L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(42L, "partial", DEST, 3L, 0L)));
    thePartialFileIsStillThere(42L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "iRODS did not accept the file. The destination folder may be missing, or you may not be"
            + " allowed to write to it.",
        info.getReason());
    onlyThePartialFileWasRemoved(partialOf(source));
  }

  // whether the rename happened is unknown, so the user is told where the file may be
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aMoveThatCannotBeConfirmedSaysTheFileMayBeAtItsName(boolean renameFails, @TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    if (renameFails) {
      doThrow(new IOException("timed out")).when(api).rename(anyString(), eq(TARGET));
    }
    when(api.dataObjectById(42L)).thenThrow(new IOException("catalog unreachable"));
    thePartialFileIsStillThere(42L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "RSpace could not confirm the move. The file may have been stored in the destination"
            + " folder as a.txt; check it in iRODS before you try again.",
        info.getReason());
    onlyThePartialFileWasRemoved(partialOf(source));
  }

  @Test
  void aFileGoneAfterTheRenameIsAFailedMoveThatRemovesOnlyItsPartialFile(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    when(api.dataObjectById(42L)).thenReturn(Optional.empty());
    thePartialFileIsStillThere(42L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).startsWith("iRODS did not accept the file");
    onlyThePartialFileWasRemoved(partialOf(source));
  }

  // something cut the partial file between the size check and the rename: the destination name is
  // never removed, so the user is told what is left there
  @Test
  void aFileFoundAtItsNameWithAnotherSizeIsAnIncompleteMoveThatRemovesNothing(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    when(api.dataObjectById(42L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 1L, 0L)));

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "The file was not stored completely, and the incomplete copy was left in the destination"
            + " folder as a.txt. It must be deleted in iRODS before you try again.",
        info.getReason());
    verify(api, never()).remove(anyString());
  }

  // a name of its own per move: a second move cannot truncate or remove another's partial file
  @Test
  void everyMoveWritesUnderAPartialNameOfItsOwn(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameAndAWriteThatStores(source, 42L, 3L);
    doThrow(new IrodsHttpApi.NameTakenException()).when(api).rename(anyString(), eq(TARGET));
    thePartialFileIsStillThere(42L);

    move(source);
    move(source);

    ArgumentCaptor<String> partials = ArgumentCaptor.forClass(String.class);
    verify(api, times(2)).write(eq(source), partials.capture());
    assertThat(partials.getAllValues())
        .allSatisfy(partial -> assertThat(partial).matches(PARTIAL))
        .doesNotHaveDuplicates();
  }

  // clients are built per request, so two moves of one file (two tabs, two users) meet only here
  @Test
  void aMoveToAFileAnotherMoveIsWritingIsRefusedWithoutAskingIrods(@TempDir Path dir)
      throws Exception {
    File same = file(dir, "a.txt", "abc");
    File other = file(dir, "b.txt", "abc");
    IrodsHttpApi otherApi = mock(IrodsHttpApi.class);
    when(api.serverKey()).thenReturn("https://irods.example.org/api");
    when(otherApi.serverKey()).thenReturn("https://irods.example.org/api");
    aFreeName(same);
    when(api.dataObjectById(42L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 3L, 0L)));
    when(otherApi.isFreeForNewDataObject(DEST + "/b.txt")).thenReturn(true);
    when(otherApi.ownsWhatItCreatesIn(DEST)).thenReturn(true);
    when(otherApi.dataObjectByPath(DEST + "/b.txt")).thenReturn(Optional.empty());
    when(otherApi.write(eq(other), anyString()))
        .thenReturn(new IrodsHttpApi.DataObject(43L, "partial", DEST, 3L, 0L));
    when(otherApi.dataObjectById(43L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(43L, "b.txt", DEST, 3L, 0L)));
    CountDownLatch writing = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    doAnswer(
            call -> {
              writing.countDown();
              release.await(10, TimeUnit.SECONDS);
              return new IrodsHttpApi.DataObject(42L, "partial", DEST, 3L, 0L);
            })
        .when(api)
        .write(eq(same), anyString());
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<ApiExternalStorageOperationResult> first =
          executor.submit(() -> client.uploadFilesToNfs(DEST, Map.of(1L, same)));
      assertTrue(writing.await(10, TimeUnit.SECONDS));
      Map<Long, File> batch = new LinkedHashMap<>();
      batch.put(2L, same);
      batch.put(3L, other);

      Map<String, ApiExternalStorageOperationInfo> second =
          new IrodsHttpClient("bob", HOME, otherApi, messages)
              .uploadFilesToNfs(DEST, batch).getFileInfoDetails().stream()
                  .collect(Collectors.toMap(ApiExternalStorageOperationInfo::getFileName, i -> i));
      release.countDown();

      assertFalse(second.get("a.txt").getSucceeded());
      assertThat(second.get("a.txt").getReason()).contains("is being moved to this folder");
      verify(otherApi, never()).isFreeForNewDataObject(DEST + "/a.txt");
      verify(otherApi, never()).write(eq(same), anyString());
      assertTrue(second.get("b.txt").getSucceeded());
      assertTrue(
          first.get(10, TimeUnit.SECONDS).getFileInfoDetails().iterator().next().getSucceeded());
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void aMoveThatThrowsLeavesItsFileFreeForTheNextMove(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeName(source);
    when(api.write(eq(source), anyString())).thenThrow(new IllegalStateException("unexpected"));

    assertThrows(
        IllegalStateException.class, () -> client.uploadFilesToNfs(DEST, Map.of(1L, source)));
    assertThrows(
        IllegalStateException.class, () -> client.uploadFilesToNfs(DEST, Map.of(1L, source)));
  }

  @Test
  void anExistingFileIsNeverOverwritten(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    when(api.isFreeForNewDataObject(DEST + "/a.txt")).thenReturn(false);

    ApiExternalStorageOperationInfo info =
        client.uploadFilesToNfs(DEST, Map.of(1L, source)).getFileInfoDetails().iterator().next();

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).contains("already exists");
    verify(api, never()).write(any(), anyString());
    verify(api, never()).remove(anyString());
  }

  // the stat also answers "not a data object" when it failed, so the catalog must agree
  @Test
  void aFileTheCatalogFindsIsNeverOverwrittenWhenTheStatSaysFree(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    when(api.isFreeForNewDataObject(DEST + "/a.txt")).thenReturn(true);
    when(api.dataObjectByPath(DEST + "/a.txt"))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 9L, 0L)));

    ApiExternalStorageOperationInfo info =
        client.uploadFilesToNfs(DEST, Map.of(1L, source)).getFileInfoDetails().iterator().next();

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).contains("already exists");
    verify(api, never()).write(any(), anyString());
    verify(api, never()).remove(anyString());
  }

  @ParameterizedTest
  @CsvSource({"a+b.txt, /tempZone/home/alice/inbox", "a.txt, /tempZone/home/alice/in+box"})
  void aPlusInTheNameOrTheDestinationIsRefusedAndSaysWhy(
      String name, String destination, @TempDir Path dir) throws Exception {
    File source = file(dir, name, "abc");

    ApiExternalStorageOperationInfo info =
        client
            .uploadFilesToNfs(destination, Map.of(1L, source))
            .getFileInfoDetails()
            .iterator()
            .next();

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).contains("with a + in its name or in the path of its folder");
    verify(api, never()).dataObjectByPath(anyString());
    verify(api, never()).isFreeForNewDataObject(anyString());
    verify(api, never()).ownsWhatItCreatesIn(anyString());
    verify(api, never()).write(any(), anyString());
  }

  @Test
  void aCutUploadIsRemovedAndReportedAndTheNextFileStillGoes(@TempDir Path dir) throws Exception {
    File cut = file(dir, "cut.bin", "abcdef");
    File fine = file(dir, "fine.txt", "abc");
    // the write reports fewer bytes than the file holds
    aFreeNameAndAWriteThatStores(cut, 50L, 2L);
    thePartialFileIsStillThere(50L);
    aFreeNameAndAWriteThatStores(fine, 51L, 3L);
    when(api.dataObjectById(51L))
        .thenReturn(Optional.of(new IrodsHttpApi.DataObject(51L, "fine.txt", DEST, 3L, 0L)));
    Map<Long, File> files = new LinkedHashMap<>();
    files.put(1L, cut);
    files.put(2L, fine);

    // the result keeps its entries in a sorted set, so find each by its file name
    Map<String, ApiExternalStorageOperationInfo> byName =
        client.uploadFilesToNfs(DEST, files).getFileInfoDetails().stream()
            .collect(Collectors.toMap(ApiExternalStorageOperationInfo::getFileName, info -> info));

    assertFalse(byName.get("cut.bin").getSucceeded());
    assertThat(byName.get("cut.bin").getReason()).contains("was not stored completely");
    onlyThePartialFileWasRemoved(partialOf(cut));
    assertTrue(byName.get("fine.txt").getSucceeded());
    assertEquals(51L, byName.get("fine.txt").getExternalStorageId());
  }

  @Test
  void aPartialFileThatCannotBeRemovedIsNamedInTheReason(@TempDir Path dir) throws Exception {
    File cut = file(dir, "cut.bin", "abcdef");
    aFreeNameAndAWriteThatStores(cut, 50L, 2L);
    thePartialFileIsStillThere(50L);
    doThrow(new IOException("status -818000")).when(api).remove(anyString());

    ApiExternalStorageOperationInfo info = move(cut);

    assertFalse(info.getSucceeded());
    String partial = partialOf(cut);
    assertEquals(
        "The file was not stored completely. Please try again. RSpace could not remove the"
            + " incomplete copy it left in the destination folder, "
            + partial.substring(partial.lastIndexOf('/') + 1)
            + ". It can be deleted in iRODS.",
        info.getReason());
    verify(api, never()).rename(anyString(), anyString());
  }

  @Test
  void aChunkStoredShorterThanSentIsRemovedAndReportedAsIncomplete(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeName(source);
    when(api.write(eq(source), anyString()))
        .thenThrow(new IrodsHttpApi.IncompleteWriteException(3L, 1L, 42L));
    thePartialFileIsStillThere(42L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals("The file was not stored completely. Please try again.", info.getReason());
    onlyThePartialFileWasRemoved(partialOf(source));
  }

  // the write had confirmed part of the partial file, so only an object with that id is removed
  @ParameterizedTest
  @CsvSource({"42, true", "99, false"})
  void aWriteThatFailsAfterPartWasStoredRemovesOnlyThatObject(
      long idAtThePartialName, boolean removed, @TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeName(source);
    when(api.write(eq(source), anyString()))
        .thenThrow(new IrodsHttpApi.PartlyWrittenException(42L, new IOException("status -818000")));
    thePartialFileIsStillThere(idAtThePartialName);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "iRODS did not accept the file. The destination folder may be missing, or you may not be"
            + " allowed to write to it.",
        info.getReason());
    if (removed) {
      onlyThePartialFileWasRemoved(partialOf(source));
    } else {
      verify(api, never()).remove(anyString());
    }
  }

  @Test
  void aShortWriteKeepsAnotherObjectAtThePartialName(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeName(source);
    when(api.write(eq(source), anyString()))
        .thenThrow(new IrodsHttpApi.IncompleteWriteException(3L, 1L, 42L));
    thePartialFileIsStillThere(99L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals("The file was not stored completely. Please try again.", info.getReason());
    verify(api, never()).remove(anyString());
  }

  @Test
  void aWriteIrodsRefusesIsReportedAndCleanedUp(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeName(source);
    when(api.write(eq(source), anyString())).thenThrow(new IOException("status -175000"));
    // the partial file a refused write can leave behind
    thePartialFileIsStillThere(99L);

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).contains("iRODS did not accept the file");
    onlyThePartialFileWasRemoved(partialOf(source));
  }

  // remove deletes for good: it is sent only for a partial file a lookup has just found, never when
  // the lookup finds nothing or fails
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aFailedWriteThatLeftNothingRemovesNothing(boolean lookupFails, @TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeName(source);
    when(api.write(eq(source), anyString())).thenThrow(new IOException("status -168000"));
    if (lookupFails) {
      when(api.dataObjectByPath(matches(PARTIAL)))
          .thenThrow(new IOException("catalog unreachable"));
    } else {
      when(api.dataObjectByPath(matches(PARTIAL))).thenReturn(Optional.empty());
    }

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).startsWith("iRODS did not accept the file");
    assertEquals(lookupFails, info.getReason().contains("could not remove the incomplete copy"));
    verify(api, never()).remove(anyString());
  }

  // with inheritance on and no own, iRODS would let the mover neither rename nor remove a partial
  // file
  @Test
  void aFolderWhereTheMoverWouldNotOwnTheFileGetsADirectWrite(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameIn(source, false);
    when(api.write(source, TARGET))
        .thenReturn(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 3L, 0L));

    ApiExternalStorageOperationInfo info = move(source);

    assertTrue(info.getSucceeded());
    assertEquals(42L, info.getExternalStorageId());
    verify(api).write(eq(source), anyString());
    verify(api, never()).rename(anyString(), anyString());
    verify(api, never()).remove(anyString());
    verify(api, never()).dataObjectById(anyLong());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aDirectWriteThatIsCutLeavesTheFileAndNamesIt(boolean writeThrows, @TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameIn(source, false);
    if (writeThrows) {
      when(api.write(source, TARGET))
          .thenThrow(new IrodsHttpApi.IncompleteWriteException(3L, 1L, 42L));
    } else {
      when(api.write(source, TARGET))
          .thenReturn(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 1L, 0L));
    }

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "The file was not stored completely, and the incomplete copy was left in the destination"
            + " folder as a.txt. It must be deleted in iRODS before you try again.",
        info.getReason());
    verify(api, never()).remove(anyString());
  }

  // part of the file was stored as the mover's own object, which stays at the name; a lost answer
  // for the last chunk could even mean it is complete, so the state is unknown
  @Test
  void aDirectWriteThatFailsAfterPartWasStoredNamesTheFileItCouldNotConfirm(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameIn(source, false);
    when(api.write(source, TARGET))
        .thenThrow(new IrodsHttpApi.PartlyWrittenException(42L, new IOException("status -818000")));

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "RSpace could not confirm the move. The file may have been stored in the destination"
            + " folder as a.txt; check it in iRODS before you try again.",
        info.getReason());
    verify(api, never()).remove(anyString());
    verify(api).dataObjectByPath(anyString());
    verify(api, never()).dataObjectById(anyLong());
  }

  // iRODS accepted the first chunk but its lookup failed: a one-chunk file may be all there
  @Test
  void aDirectWriteWhoseFirstChunkCannotBeConfirmedNamesTheFile(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameIn(source, false);
    when(api.write(source, TARGET))
        .thenThrow(new IrodsHttpApi.UnconfirmedWriteException(new IOException("catalog down")));

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "RSpace could not confirm the move. The file may have been stored in the destination"
            + " folder as a.txt; check it in iRODS before you try again.",
        info.getReason());
    verify(api, never()).remove(anyString());
  }

  // without an id, what is at the name could be another client's file: nothing is claimed about it
  @Test
  void aDirectWriteIrodsRefusesRemovesNothing(@TempDir Path dir) throws Exception {
    File source = file(dir, "a.txt", "abc");
    aFreeNameIn(source, false);
    when(api.write(source, TARGET)).thenThrow(new IOException("status -818000"));

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "iRODS did not accept the file. The destination folder may be missing, or you may not be"
            + " allowed to write to it.",
        info.getReason());
    verify(api, never()).remove(anyString());
    verify(api).dataObjectByPath(anyString());
    verify(api, never()).dataObjectById(anyLong());
  }

  @Test
  void aMoveIsRefusedBeforeUploadingWhenTheFolderCannotBeChecked(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    when(api.isFreeForNewDataObject(TARGET)).thenReturn(true);
    when(api.dataObjectByPath(TARGET)).thenReturn(Optional.empty());
    when(api.ownsWhatItCreatesIn(DEST)).thenThrow(new IOException("connection reset"));

    ApiExternalStorageOperationInfo info = move(source);

    assertFalse(info.getSucceeded());
    assertEquals(
        "iRODS did not accept the file. The destination folder may be missing, or you may not be"
            + " allowed to write to it.",
        info.getReason());
    verify(api, never()).write(any(), anyString());
  }

  @Test
  void theFolderIsCheckedOncePerRequest(@TempDir Path dir) throws Exception {
    File first = file(dir, "a.txt", "abc");
    File second = file(dir, "b.txt", "abc");
    aFreeNameIn(first, false);
    aFreeNameIn(second, false);
    when(api.write(first, TARGET))
        .thenReturn(new IrodsHttpApi.DataObject(42L, "a.txt", DEST, 3L, 0L));
    when(api.write(second, DEST + "/b.txt"))
        .thenReturn(new IrodsHttpApi.DataObject(43L, "b.txt", DEST, 3L, 0L));
    Map<Long, File> files = new LinkedHashMap<>();
    files.put(1L, first);
    files.put(2L, second);

    client.uploadFilesToNfs(DEST, files);

    verify(api, times(1)).ownsWhatItCreatesIn(DEST);
  }

  @Test
  void aRefusedLoginFailsTheWholeRequestWithItsReason(@TempDir Path dir) throws Exception {
    doThrow(new NfsAuthException("refused", null)).when(api).login();
    File source = file(dir, "a.txt", "abc");

    LocalizedUnsupportedOperationException refused =
        assertThrows(
            LocalizedUnsupportedOperationException.class,
            () -> client.uploadFilesToNfs(DEST, Map.of(1L, source)));

    assertEquals(
        "iRODS did not accept the username or password.", messages.getExceptionMessage(refused));
    verify(api, never()).write(any(), anyString());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aLoginThatFailsForAnotherReasonFailsTheWholeRequestWithThatReason(
      boolean coded, @TempDir Path dir) throws Exception {
    doThrow(
            coded
                ? new LocalizedIOException("netFileStores.irods.httpApi.unsupportedVersion")
                : new IOException("connection refused"))
        .when(api)
        .login();
    File source = file(dir, "a.txt", "abc");

    LocalizedUnsupportedOperationException refused =
        assertThrows(
            LocalizedUnsupportedOperationException.class,
            () -> client.uploadFilesToNfs(DEST, Map.of(1L, source)));

    assertThat(messages.getExceptionMessage(refused))
        .startsWith(
            coded
                ? "The iRODS HTTP API server of this file system is not version 0.7.0"
                : "No iRODS HTTP API server answered");
    verify(api, never()).write(any(), anyString());
  }

  @Test
  void aFileIsNeverWrittenWhenItCannotBeCheckedForAnExistingOne(@TempDir Path dir)
      throws Exception {
    File source = file(dir, "a.txt", "abc");
    when(api.isFreeForNewDataObject(DEST + "/a.txt")).thenThrow(new IOException("status -818000"));

    ApiExternalStorageOperationInfo info =
        client.uploadFilesToNfs(DEST, Map.of(1L, source)).getFileInfoDetails().iterator().next();

    assertFalse(info.getSucceeded());
    assertThat(info.getReason()).contains("iRODS did not accept the file");
    verify(api, never()).write(any(), anyString());
    verify(api, never()).remove(anyString());
  }
}
