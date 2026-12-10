package com.researchspace.netfiles.sftp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.SftpException;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsFolderDetails;
import com.researchspace.netfiles.NfsResourceDetails;
import com.researchspace.netfiles.NfsTarget;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** JSch reads *, ? and \ in a path as a pattern, so these names need a real server to prove. */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows file names cannot hold *, ? or \\")
class SftpClientLiteralNamesIT {

  private static final String USER = "tester";
  private static final String PASSWORD = "testerpass";

  @TempDir static Path root;

  private static SshServer server;
  private static String hostKey;

  private SftpClient client;

  @BeforeAll
  static void startServer() throws Exception {
    seed(root.resolve("up"));
    SimpleGeneratorHostKeyProvider hostKeys = new SimpleGeneratorHostKeyProvider();
    hostKeys.setAlgorithm(KeyUtils.EC_ALGORITHM);
    server = SshServer.setUpDefaultServer();
    server.setHost("localhost");
    server.setPort(0);
    server.setKeyPairProvider(hostKeys);
    server.setPasswordAuthenticator(
        (user, password, session) -> USER.equals(user) && PASSWORD.equals(password));
    server.setSubsystemFactories(List.of(new SftpSubsystemFactory()));
    server.setFileSystemFactory(new VirtualFileSystemFactory(root));
    server.start();
    String publicKey =
        PublicKeyEntry.toString(hostKeys.loadKeys(null).iterator().next().getPublic());
    hostKey = publicKey.split(" ")[1];
  }

  private static void seed(Path up) throws IOException {
    write(up.resolve("case1/a*b"), "literal-star");
    write(up.resolve("case2/a*b"), "literal-star");
    write(up.resolve("case2/axb"), "sibling");
    write(up.resolve("case4/data1/other.txt"), "other");
    write(up.resolve("case5/a\\b"), "backslash");
    write(up.resolve("case5/ab"), "plain");
    write(up.resolve("case6/axb"), "only-sibling");
    write(up.resolve("case7/a\\b"), "backslash-alone");
    write(up.resolve("case8/a?b"), "literal-question");
    write(up.resolve("case8/axb"), "sibling");
    write(up.resolve("case9/dxr/other.txt"), "other");
    write(up.resolve("case11/end\\"), "trailing-backslash");
    write(up.resolve("case12/a\\*b"), "backslash-star");
    write(up.resolve("plain/file.txt"), "plain-file");
    for (String folder :
        List.of("case3/data?", "case4/data?", "case9/d*r", "case10/d\\r", "plain/sub")) {
      write(up.resolve(folder).resolve("inner.txt"), "inner");
    }
  }

  private static void write(Path file, String content) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  @AfterAll
  static void stopServer() throws IOException {
    server.stop();
  }

  @BeforeEach
  void logIn() {
    client = new SftpClient(USER, PASSWORD, "localhost:" + server.getPort(), hostKey);
  }

  @AfterEach
  void logOut() {
    client.closeSession();
  }

  private String download(String path) throws IOException {
    NfsFileDetails file = client.queryNfsFileForDownload(new NfsTarget(path));
    try (InputStream content = file.getRemoteInputStream()) {
      return new String(content.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  static Stream<Arguments> files() {
    return Stream.of(
        arguments("/up/case1/a*b", "literal-star"),
        arguments("/up/case2/a*b", "literal-star"),
        arguments("up/case2/a*b", "literal-star"),
        arguments("/up/case8/a?b", "literal-question"),
        arguments("/up/case5/a\\b", "backslash"),
        arguments("/up/case7/a\\b", "backslash-alone"),
        arguments("/up/case12/a\\*b", "backslash-star"),
        arguments("/up/case11/end\\", "trailing-backslash"),
        arguments("/up/case10/d\\r/inner.txt", "inner"),
        arguments("/up/plain/file.txt", "plain-file"),
        arguments("up/plain/file.txt", "plain-file"));
  }

  @ParameterizedTest
  @MethodSource("files")
  void downloadReturnsTheNamedFile(String path, String content) throws IOException {
    assertEquals(content, download(path));
  }

  @Test
  void aRemovedFileIsNotFoundDespiteAMatchingSibling() {
    NfsTarget removed = new NfsTarget("/up/case6/a*b");

    NfsException notFound =
        assertThrows(NfsException.class, () -> client.queryNfsFileForDownload(removed));
    SftpException cause = assertInstanceOf(SftpException.class, notFound.getCause());
    assertEquals(ChannelSftp.SSH_FX_NO_SUCH_FILE, cause.id);
    assertNull(client.queryForNfsFile(removed));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/up/case3/data?",
        "/up/case4/data?",
        "/up/case9/d*r",
        "/up/case10/d\\r",
        "/up/plain/sub"
      })
  void browsingAFolderListsItsOwnContent(String path) throws IOException {
    NfsFileTreeNode tree = client.createFileTree(path, null, null);

    assertEquals(path, tree.getNodePath());
    assertThat(tree.getNodes())
        .extracting(NfsFileTreeNode::getNodePath)
        .containsExactly(path + "/inner.txt");
  }

  @Test
  void theTypeIsReadFromTheNamedItem() throws IOException {
    assertTrue(client.isFolder(new NfsTarget("/up/case4/data?")));
    assertFalse(client.isFolder(new NfsTarget("/up/case2/a*b")));
  }

  @Test
  void aRelativePathResolvesUnderALoginFolderWithASpecialCharacter() throws Exception {
    // stands in for a login whose home folder has such a name; cd takes a JSch-escaped path
    client.getSftpChannel().cd("/up/case10/d\\\\r");

    assertEquals("inner", download("inner.txt"));
    assertThat(client.createFileTree("", null, null).getNodes())
        .extracting(NfsFileTreeNode::getNodePath)
        .containsExactly("inner.txt");
  }

  @Test
  void exportQueriesDescribeTheNamedItem() throws IOException {
    NfsFileDetails file = client.queryForNfsFile(new NfsTarget("/up/case2/a*b"));
    assertNotNull(file);
    assertEquals("a*b", file.getName());
    assertEquals(12L, file.getSize());

    NfsFolderDetails folder = client.queryForNfsFolder(new NfsTarget("/up/case4/data?"));
    assertThat(folder.getContent())
        .extracting(NfsResourceDetails::getFileSystemFullPath)
        .containsExactly("/up/case4/data?/inner.txt");
  }
}
