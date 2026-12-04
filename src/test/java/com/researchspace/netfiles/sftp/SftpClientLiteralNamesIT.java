package com.researchspace.netfiles.sftp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsFolderDetails;
import com.researchspace.netfiles.NfsResourceDetails;
import com.researchspace.netfiles.NfsTarget;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.GenericContainer;

/** JSch reads *, ? and \ in a path as a pattern, so these names need a real server to prove. */
class SftpClientLiteralNamesIT {

  private static final String USER = "tester";
  private static final String PASSWORD = "testerpass";

  private static final String SEED =
      """
      set -e
      cd /home/tester/up
      mkdir -p case1 case2 case5 case6 case7 case8 case11 case12 plain/sub
      mkdir -p 'case3/data?' 'case4/data?' case4/data1 'case9/d*r' case9/dxr 'case10/d\\r'
      printf literal-star > 'case1/a*b'
      printf literal-star > 'case2/a*b'
      printf sibling > case2/axb
      printf backslash > 'case5/a\\b'
      printf plain > case5/ab
      printf only-sibling > case6/axb
      printf backslash-alone > 'case7/a\\b'
      printf literal-question > 'case8/a?b'
      printf sibling > case8/axb
      printf trailing-backslash > 'case11/end\\'
      printf backslash-star > 'case12/a\\*b'
      printf plain-file > plain/file.txt
      for d in 'case3/data?' 'case4/data?' 'case9/d*r' 'case10/d\\r' plain/sub; do
        printf inner > "$d/inner.txt"
      done
      printf other > case4/data1/other.txt
      printf other > case9/dxr/other.txt
      chown -R 1001:1001 .
      """;

  private static GenericContainer<?> server;
  private static String hostKey;

  private SftpClient client;

  @BeforeAll
  static void startServer() throws Exception {
    server =
        new GenericContainer<>("atmoz/sftp:alpine")
            .withCommand(USER + ":" + PASSWORD + ":1001:1001:up")
            .withExposedPorts(22);
    server.start();
    assertEquals(0, server.execInContainer("sh", "-c", SEED).getExitCode());
    hostKey =
        server
            .execInContainer("cut", "-d", " ", "-f2", "/etc/ssh/ssh_host_ed25519_key.pub")
            .getStdout()
            .trim();
  }

  @AfterAll
  static void stopServer() {
    server.stop();
  }

  @BeforeEach
  void logIn() {
    String serverUrl = server.getHost() + ":" + server.getMappedPort(22);
    client = new SftpClient(USER, PASSWORD, serverUrl, hostKey);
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

    assertThrows(NfsException.class, () -> client.queryNfsFileForDownload(removed));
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
