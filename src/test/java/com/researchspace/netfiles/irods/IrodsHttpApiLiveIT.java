// Developed with funding from the Digital Research Alliance of Canada
package com.researchspace.netfiles.irods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * Talks to a real iRODS HTTP API server. Runs only when given its URL, so never in CI:
 *
 * <pre>
 * ./gradlew integrationTest -Dtest=IrodsHttpApiLiveIT -Djava-version=17 -Dirods.httpapi.url=... \
 *   -Dirods.httpapi.user=... -Dirods.httpapi.password=... -Dirods.httpapi.home=...
 * </pre>
 *
 * It writes one file under the home and removes it again.
 */
@EnabledIfSystemProperty(named = "irods.httpapi.url", matches = ".+")
class IrodsHttpApiLiveIT {

  @Test
  void aFileIsStoredFoundListedReadAndRemoved(@TempDir Path dir) throws Exception {
    String home = System.getProperty("irods.httpapi.home");
    IrodsHttpApi api =
        new IrodsHttpApi(
            System.getProperty("irods.httpapi.url"),
            System.getProperty("irods.httpapi.user"),
            System.getProperty("irods.httpapi.password"));
    // three write requests at the default body limit
    byte[] content = new byte[9 * 1024 * 1024];
    new Random(2032).nextBytes(content);
    File source = Files.write(dir.resolve("source.bin"), content).toFile();
    String path = home + "/rspace-live-" + System.currentTimeMillis() + " é.bin";

    api.login();
    try {
      assertTrue(api.isCollection(home));
      api.write(source, path);

      IrodsHttpApi.DataObject stored = api.dataObjectByPath(path).orElseThrow();
      assertEquals(content.length, stored.size());
      assertEquals(path, api.dataObjectById(stored.id()).orElseThrow().path());
      assertThat(api.dataObjects(home))
          .extracting(IrodsHttpApi.DataObject::id)
          .contains(stored.id());
      try (InputStream in = api.read(stored)) {
        assertArrayEquals(sha256(content), sha256(in.readAllBytes()));
      }

      api.remove(path);
      assertTrue(api.dataObjectByPath(path).isEmpty());
    } finally {
      removeIfLeft(api, path);
    }
  }

  private static void removeIfLeft(IrodsHttpApi api, String path) throws IOException {
    if (api.dataObjectByPath(path).isPresent()) {
      api.remove(path);
    }
  }

  private static byte[] sha256(byte[] bytes) throws Exception {
    return MessageDigest.getInstance("SHA-256").digest(bytes);
  }
}
