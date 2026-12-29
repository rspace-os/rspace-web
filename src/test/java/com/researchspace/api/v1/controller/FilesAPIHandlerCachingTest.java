package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.researchspace.api.v1.model.ApiFile;
import com.researchspace.model.EcatImage;
import com.researchspace.model.User;
import com.researchspace.testutils.DatabaseCleanerLifecycle;
import com.researchspace.testutils.SpringTransactionalTest;
import java.io.IOException;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.transaction.TestTransaction;

public class FilesAPIHandlerCachingTest extends SpringTransactionalTest
    implements DatabaseCleanerLifecycle {

  private @Autowired FilesAPIHandler handler;
  private @Autowired DataSource dataSource;

  @Override
  public DataSource getDataSourceForCleanup() {
    return dataSource;
  }

  @BeforeEach
  public void setUp() throws Exception {
    super.setUp();
  }

  @Test
  public void fileRenameTriggersCacheEviction() throws IOException {
    User anyUser = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(anyUser);
    logoutAndLoginAs(anyUser); // simulate

    EcatImage galleryImage = addImageToGallery(anyUser);

    ApiFile file = handler.getFile(galleryImage.getId(), anyUser);
    ApiFile cached = handler.getFile(galleryImage.getId(), anyUser);
    assertNotSame(file, cached);
    assertEquals(file, cached);
    // force transaction commit so that transactional event listener is enabled
    TestTransaction.flagForCommit();
    recordMgr.renameRecord("newname", galleryImage.getId(), anyUser);
    TestTransaction.end();
    // no revert to normal rollback behaviour
    TestTransaction.start();
    TestTransaction.flagForRollback();
    ApiFile reloaded = handler.getFile(galleryImage.getId(), anyUser);
    assertEquals("newname", reloaded.getName());
  }

  @Test
  public void cachedFileDoesNotBypassPermissionCheck() throws IOException {
    User owner = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner);
    User otherUser = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(otherUser);
    logoutAndLoginAs(owner);

    EcatImage galleryImage = addImageToGallery(owner);

    assertNotNull(handler.getFile(galleryImage.getId(), owner));
    assertNull(handler.getFile(galleryImage.getId(), otherUser));
  }

  @Test
  public void unauthorisedMissIsNotCached() throws IOException {
    User owner = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner);
    User otherUser = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(otherUser);
    logoutAndLoginAs(owner);

    EcatImage galleryImage = addImageToGallery(owner);

    assertNull(handler.getFile(galleryImage.getId(), otherUser));
    assertNotNull(handler.getFile(galleryImage.getId(), owner));
  }

  @Test
  public void returnedFileCanBeLinkedWithoutMutatingCache() throws IOException {
    User owner = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner);
    logoutAndLoginAs(owner);

    EcatImage galleryImage = addImageToGallery(owner);

    ApiFile first = handler.getFile(galleryImage.getId(), owner);
    first.addSelfLink("https://example.com/files/" + galleryImage.getId());

    ApiFile second = handler.getFile(galleryImage.getId(), owner);
    assertNotSame(first, second);
    assertTrue(second.getLinks().isEmpty());
  }
}
