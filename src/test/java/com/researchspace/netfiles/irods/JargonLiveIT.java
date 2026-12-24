// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v1.model.ApiExternalStorageOperationInfo;
import com.researchspace.api.v1.model.ApiExternalStorageOperationResult;
import com.researchspace.model.netfiles.NfsAuthenticationType;
import com.researchspace.model.netfiles.NfsClientType;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.netfiles.NfsException;
import com.researchspace.netfiles.NfsFactory;
import com.researchspace.netfiles.NfsFileDetails;
import com.researchspace.netfiles.NfsFileTreeNode;
import com.researchspace.netfiles.NfsTarget;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.apache.commons.io.IOUtils;
import org.irods.jargon.core.exception.AuthenticationException;
import org.irods.jargon.core.exception.InvalidUserException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * Logs in to a real iRODS zone through the Jargon connector, built the way RSpace builds it. Runs
 * only when given the zone's host, so never in CI:
 *
 * <pre>
 * ./gradlew integrationTest -Dtest=JargonLiveIT -Djava-version=17 -Dirods.jargon.host=... \
 *   -Dirods.jargon.port=... -Dirods.jargon.zone=... -Dirods.jargon.user=... \
 *   -Dirods.jargon.password=... -Dirods.jargon.home=...
 * </pre>
 *
 * It writes one file under the home and removes it again.
 */
@EnabledIfSystemProperty(named = "irods.jargon.host", matches = ".+")
class JargonLiveIT {

  private static final String HOME = System.getProperty("irods.jargon.home");
  private static final String USER = System.getProperty("irods.jargon.user");
  private static final String PASSWORD = System.getProperty("irods.jargon.password");

  @Test
  void theRightPasswordLogsInAndAFileIsStoredListedReadAndRemoved(@TempDir Path dir)
      throws Exception {
    IRODSClient client = client(USER, PASSWORD);
    byte[] content = new byte[64 * 1024];
    new Random(2140).nextBytes(content);
    String name = "rspace-live-" + System.currentTimeMillis() + ".bin";
    File source = Files.write(dir.resolve(name), content).toFile();
    String path = HOME + "/" + name;

    client.tryConnectAndReadTarget("");
    try {
      ApiExternalStorageOperationResult moved = client.uploadFilesToNfs(HOME, Map.of(1L, source));
      Set<ApiExternalStorageOperationInfo> stored = moved.getSucceededRecords();
      assertThat(stored).as(moved.toString()).hasSize(1);
      Long id = stored.iterator().next().getExternalStorageId();

      assertTrue(client.isFolder(new NfsTarget(HOME)));
      assertFalse(client.isFolder(new NfsTarget(path)));
      assertThat(client.createFileTree(HOME, null, null).getNodes())
          .extracting(NfsFileTreeNode::getFileName)
          .contains(name);
      NfsFileDetails download = client.queryNfsFileForDownload(new NfsTarget(path, id));
      try (InputStream in = download.getRemoteInputStream()) {
        // not readAllBytes(): Jargon answers a zero-length read with end of stream, and
        // readAllBytes() makes one after its first 8 KiB
        assertArrayEquals(content, IOUtils.toByteArray(in));
      }
    } finally {
      client.deleteFilesFromNfs(Set.of(path));
    }
    assertFalse(client.iRodsFileExists(path));
  }

  @Test
  void aWrongPasswordIsRefused() {
    IRODSClient client = client(USER, PASSWORD + "-wrong");

    NfsException refused =
        assertThrows(NfsException.class, () -> client.tryConnectAndReadTarget(""));
    assertInstanceOf(AuthenticationException.class, refused.getCause());
  }

  @Test
  void anUnknownUserIsRefused() {
    IRODSClient client = client(USER + "-nobody", PASSWORD);

    NfsException refused =
        assertThrows(NfsException.class, () -> client.tryConnectAndReadTarget(""));
    // iRODS 5.1 answers an unknown user as it answers a wrong password; 4.3.x says invalid user
    Throwable cause = refused.getCause();
    assertTrue(
        cause instanceof AuthenticationException || cause instanceof InvalidUserException,
        () -> "unexpected cause: " + cause);
  }

  private static IRODSClient client(String user, String password) {
    NfsFileSystem fileSystem = new NfsFileSystem();
    fileSystem.setClientType(NfsClientType.IRODS);
    fileSystem.setAuthType(NfsAuthenticationType.PASSWORD);
    fileSystem.setUrl(System.getProperty("irods.jargon.host"));
    fileSystem.setClientOptions(
        "IRODS_ZONE="
            + System.getProperty("irods.jargon.zone")
            + "\nIRODS_HOME_DIR="
            + HOME
            + "\nIRODS_PORT="
            + System.getProperty("irods.jargon.port")
            + "\nIRODS_AUTH=NATIVE\n");
    return (IRODSClient) new NfsFactory().getNfsClient(user, password, fileSystem);
  }
}
