package com.axiope.service.cfg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.repository.spi.IRepository;
import com.researchspace.repository.spi.RepositoryConfig;
import com.researchspace.repository.spi.SubmissionMetadata;
import com.researchspace.service.RepositoryFactory;
import com.researchspace.testutils.SpringTransactionalTest;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

public class RepositoryFactoryTest extends SpringTransactionalTest {

  @Autowired private RepositoryFactory repoFactory;

  @Test
  public void testIsPrototype() {
    assertTrue(repoFactory.getRepository() != null);
    assertFalse(repoFactory.getRepository() == repoFactory.getRepository());
  }

  /** Adapters keep the configured user's client in a field, so they must never be shared. */
  @ParameterizedTest
  @ValueSource(strings = {"zenodoRepository", "digitalCommonsDataRepository"})
  public void eachLookupGetsItsOwnAdapter(String beanName) {
    assertNotSame(repoFactory.getRepository(beanName), repoFactory.getRepository(beanName));
  }

  @Test
  public void depositUsesTheTokenOfTheUserWhoStartedIt(@TempDir Path tempDir) throws Exception {
    List<String> authHeaders = new CopyOnWriteArrayList<>();
    HttpServer zenodo = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    zenodo.createContext(
        "/",
        exchange -> {
          authHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
          exchange.sendResponseHeaders(500, -1);
          exchange.close();
        });
    zenodo.start();
    try {
      URL zenodoUrl = new URL("http://localhost:" + zenodo.getAddress().getPort());
      RepositoryConfig userACfg = new RepositoryConfig(zenodoUrl, "tokenA", null, "zenodo");
      IRepository userADeposit = repoFactory.getRepository("zenodoRepository");
      userADeposit.configure(userACfg);

      // user B opens the export dialog while user A's archive is still being built
      repoFactory
          .getRepository("zenodoRepository")
          .configure(new RepositoryConfig(zenodoUrl, "tokenB", null, "zenodo"));

      File archive = Files.createFile(tempDir.resolve("export.zip")).toFile();
      userADeposit.submitDeposit(null, archive, new SubmissionMetadata(), userACfg);

      assertEquals(List.of("Bearer tokenA"), authHeaders);
    } finally {
      zenodo.stop(0);
    }
  }
}
