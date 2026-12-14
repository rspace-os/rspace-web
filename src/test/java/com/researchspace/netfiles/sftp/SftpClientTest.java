package com.researchspace.netfiles.sftp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SftpException;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsTarget;
import com.researchspace.testutils.RSpaceTestUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class SftpClientTest {

  private SftpClient sftpClient;

  private String testUsername = "testSftpUsername";

  @BeforeEach
  public void setUp() {
    sftpClient = new SftpClient(testUsername, "test", "sftp://test", "");
  }

  @AfterEach
  public void tearDown() {
    if (sftpClient != null) {
      sftpClient.closeSession();
    }
  }

  @Test
  public void sftpClientCanBeSerialized() {
    RSpaceTestUtils.assertObjectSerializable(sftpClient);
  }

  @Test
  public void testTargetPathIsProperlySanitised() {
    assertEquals(".", sftpClient.sanitiseLsPath(""));
    assertEquals("/", sftpClient.sanitiseLsPath("/"));
    assertEquals("/test", sftpClient.sanitiseLsPath("//test"));

    // this should be blocked too:
    // assertEquals("testFolder", sftpClient.sanitisePath("testFolder/.."));
  }

  @Test
  public void testUserFolderPathIsProperlyConcatenated() {
    assertEquals("testFile", sftpClient.getCanonicalPathToTarget("testFile", "."));
    assertEquals("test/testFile", sftpClient.getCanonicalPathToTarget("testFile", "test"));
    assertEquals(
        "test/test2/testFile", sftpClient.getCanonicalPathToTarget("testFile", "test/test2/"));
  }

  @Test
  public void testFileNameIsProperlyTakenFromPath() {
    assertEquals("testFile.txt", sftpClient.getFileNameFromFullPath("csce/testFile.txt"));
    assertEquals("testFile.txt", sftpClient.getFileNameFromFullPath("/csce/testFile.txt"));
  }

  @Test
  public void testUserLoggedIn() {
    sftpClient.isUserLoggedIn();
  }

  @Test
  public void sftpClientKnowsCorrectUsername() {
    assertEquals(testUsername, sftpClient.getUsername(), "client should know the username");
  }

  // @Test
  public void testConnectionTested() throws NfsException {
    sftpClient.tryConnectAndReadTarget(null);
  }

  // @Test
  public void testTreeCreated() throws IOException {
    sftpClient.createFileTree(null, null, null);
  }

  // @Test
  public void testFileDetailsForDownloadCorrect() throws IOException {
    sftpClient.queryNfsFileForDownload(null);
  }

  private SftpClient clientOn(ChannelSftp channel) {
    return new SftpClient(testUsername, "test", "sftp://test", "") {
      @Override
      protected ChannelSftp getSftpChannel() {
        return channel;
      }
    };
  }

  private static SftpATTRS attributesOf(boolean isDir) {
    SftpATTRS attributes = mock(SftpATTRS.class);
    when(attributes.isDir()).thenReturn(isDir);
    return attributes;
  }

  @Test
  public void isFolderReadsWhatASymbolicLinkPointsAt() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    SftpATTRS folder = attributesOf(true);
    SftpATTRS file = attributesOf(false);
    // stat follows a link; lstat and the parent's listing report the link itself
    when(channel.stat("/data/sublink")).thenReturn(folder);
    when(channel.stat("/data/filelink")).thenReturn(file);
    SftpClient client = clientOn(channel);

    assertTrue(client.isFolder(new NfsTarget("/data/sublink")));
    assertFalse(client.isFolder(new NfsTarget("/data/filelink")));
    verify(channel, never()).lstat(anyString());
    verify(channel, never()).ls(anyString());
  }

  @Test
  public void isFolderRefusesABrokenLink() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    when(channel.stat("/data/broken"))
        .thenThrow(new SftpException(ChannelSftp.SSH_FX_NO_SUCH_FILE, "No such file"));
    SftpClient client = clientOn(channel);

    assertThrows(NfsException.class, () -> client.isFolder(new NfsTarget("/data/broken")));
  }

  @Test
  public void literalPathEscapesWhatJSchReadsAsAPattern() {
    assertEquals("/up/a\\*b", SftpClient.literalPath("/up/a*b"));
    assertEquals("/up/data\\?", SftpClient.literalPath("/up/data?"));
    assertEquals("/up/a\\\\b", SftpClient.literalPath("/up/a\\b"));
    assertEquals("/up/a\\\\\\*b", SftpClient.literalPath("/up/a\\*b"));
    assertEquals("/up/end\\\\", SftpClient.literalPath("/up/end\\"));
    assertEquals("/d\\?r/inner.txt", SftpClient.literalPath("/d?r/inner.txt"));
    assertEquals("/plain/name.txt", SftpClient.literalPath("/plain/name.txt"));
    assertEquals(".", SftpClient.literalPath("."));
  }

  @Test
  public void downloadAsksForTheLiteralNameAndReportsItUnescaped() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    InputStream content = new ByteArrayInputStream(new byte[0]);
    when(channel.get("/up/case2/a\\*b")).thenReturn(content);
    SftpClient client = clientOn(channel);

    NfsFileDetails file = client.queryNfsFileForDownload(new NfsTarget("/up/case2/a*b"));

    assertSame(content, file.getRemoteInputStream());
    assertEquals("a*b", file.getName());
    assertEquals("/up/case2/a*b", file.getFileSystemFullPath());
    assertEquals("/up/case2", file.getFileSystemParentPath());
  }

  @Test
  public void isFolderAsksForTheLiteralName() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    SftpATTRS folder = attributesOf(true);
    when(channel.stat("/up/case4/data\\?")).thenReturn(folder);
    SftpClient client = clientOn(channel);

    assertTrue(client.isFolder(new NfsTarget("/up/case4/data?")));
  }

  @Test
  public void browsingAsksForTheLiteralFolderAndReportsItUnescaped() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    when(channel.ls(anyString())).thenReturn(new Vector<>());
    SftpClient client = clientOn(channel);

    NfsFileTreeNode tree = client.createFileTree("/up/case4/data?", null, null);

    verify(channel).ls("/up/case4/data\\?");
    assertEquals("/up/case4/data?", tree.getNodePath());
  }

  @Test
  public void aRelativePathIsJoinedToTheLoginFolderBeforeEscaping() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    SftpATTRS file = attributesOf(false);
    when(channel.pwd()).thenReturn("/home/DOM\\user");
    when(channel.stat(anyString())).thenReturn(file);
    SftpClient client = clientOn(channel);

    assertFalse(client.isFolder(new NfsTarget("docs/a.txt")));

    verify(channel).stat("/home/DOM\\\\user/docs/a.txt");
  }

  @Test
  public void anEmptyPathIsNotJoinedToTheLoginFolder() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    when(channel.stat(""))
        .thenThrow(new SftpException(ChannelSftp.SSH_FX_NO_SUCH_FILE, "No such file"));
    SftpClient client = clientOn(channel);

    assertThrows(NfsException.class, () -> client.isFolder(new NfsTarget("")));
    verify(channel, never()).pwd();
  }

  @Test
  public void aRelativePathUnderARootLoginFolderGetsOneSlash() throws Exception {
    ChannelSftp channel = mock(ChannelSftp.class);
    SftpATTRS file = attributesOf(false);
    when(channel.pwd()).thenReturn("/");
    when(channel.stat(anyString())).thenReturn(file);
    SftpClient client = clientOn(channel);

    assertFalse(client.isFolder(new NfsTarget("docs/a.txt")));

    verify(channel).stat("/docs/a.txt");
  }
}
