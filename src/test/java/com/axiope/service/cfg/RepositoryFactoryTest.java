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

  @ParameterizedTest
  @ValueSource(strings = {"zenodoRepository", "digitalCommonsDataRepository"})
  public void eachLookupGetsItsOwnAdapter(String beanName) {
    assertNotSame(repoFactory.getRepository(beanName), repoFactory.getRepository(beanName));
  }

  @Test
  public void oneAdapterSendsTheTokenOfEachCall(@TempDir Path tempDir) throws Exception {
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
      RepositoryConfig userBCfg = new RepositoryConfig(zenodoUrl, "tokenB", null, "zenodo");
      IRepository zenodoAdapter = repoFactory.getRepository("zenodoRepository");

      zenodoAdapter.testConnection(userACfg);
      // user B starts an export with the same adapter while user A's archive is still being built
      zenodoAdapter.testConnection(userBCfg);
      File archive = Files.createFile(tempDir.resolve("export.zip")).toFile();
      zenodoAdapter.submitDeposit(null, archive, new SubmissionMetadata(), userACfg);

      assertEquals(List.of("Bearer tokenA", "Bearer tokenB", "Bearer tokenA"), authHeaders);
    } finally {
      zenodo.stop(0);
    }
  }
}
