package com.researchspace.service;

import static com.researchspace.testutils.NetFilesTestFactory.createAnyNfsFileSystem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.dao.NfsDao;
import com.researchspace.model.netfiles.NfsFileSystem;
import com.researchspace.testutils.RealTransactionSpringTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Disabling a file system must not overwrite settings another transaction committed. */
class NfsFileSystemDisableIT extends RealTransactionSpringTestBase {

  @Autowired private NfsManager nfsMgr;
  @Autowired private NfsDao nfsDao;

  private JdbcTemplate jdbc;
  private String name;
  private Long id;

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
    jdbc = new JdbcTemplate(dataSource);
    name = getRandomAlphabeticString("disableIT");
    NfsFileSystem fileSystem = createAnyNfsFileSystem();
    fileSystem.setName(name);
    fileSystem.setReadAllowlist("user1a");
    nfsMgr.saveNfsFileSystem(fileSystem);
    id = jdbc.queryForObject("select id from NfsFileSystem where name=?", Long.class, name);
  }

  @AfterEach
  public void tearDown() throws Exception {
    jdbc.update("delete from NfsFileSystem where id=?", id);
    super.tearDown();
  }

  @Test
  void disableKeepsAllowlistCommittedAfterTheRowWasRead() {
    new TransactionTemplate(getTxMger())
        .executeWithoutResult(
            first -> {
              assertNotNull(nfsDao.getNfsFileSystem(id));

              TransactionTemplate second = new TransactionTemplate(getTxMger());
              second.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
              second.executeWithoutResult(
                  s -> {
                    NfsFileSystem otherAdminEdit = createAnyNfsFileSystem();
                    otherAdminEdit.setId(id);
                    otherAdminEdit.setName(name);
                    otherAdminEdit.setReadAllowlist("user2b");
                    nfsMgr.saveNfsFileSystem(otherAdminEdit);
                  });

              nfsMgr.disableNfsFileSystem(id);
            });

    assertTrue(
        jdbc.queryForObject("select disabled from NfsFileSystem where id=?", Boolean.class, id));
    assertEquals(
        "user2b",
        jdbc.queryForObject(
            "select readAllowlist from NfsFileSystem where id=?", String.class, id));
  }

  @Test
  void disablingTwiceSucceeds() {
    nfsMgr.disableNfsFileSystem(id);
    nfsMgr.disableNfsFileSystem(id);

    assertTrue(
        jdbc.queryForObject("select disabled from NfsFileSystem where id=?", Boolean.class, id));
  }
}
