package com.researchspace.service.impl;

import com.google.common.util.concurrent.Striped;
import com.researchspace.model.User;
import com.researchspace.model.record.Folder;
import com.researchspace.service.FolderManager;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Serialises, per user, the API entry points (documents, files and Word imports) that may create
 * the user's API inbox through {@link FolderManager#getApiUploadTargetFolder}.
 *
 * <p>That lookup is check-then-create: two concurrent first uploads from one user would both create
 * an "Api Inbox", and the inbox lookup ({@code FolderDao#getApiFolderForContentType}) then fails
 * with a non-unique result on every later upload. The same applies to the time-rotated Gallery
 * subfolder. Inbox folders are owned by and looked up for the subject, so only calls for the same
 * user need to wait for each other. Users are mapped onto a fixed set of locks, so two users that
 * share a lock also wait for each other, but only for this short lookup.
 *
 * <p>The lock covers the lookup's own transaction, which commits before the lock is released. That
 * holds only when this class is called outside a transaction: inside one, a created inbox commits
 * after unlock and a concurrent call cannot see it. A warning is logged once if that happens.
 *
 * <p>Locks live in this JVM, which is enough for a single-node deployment. Not covered: the archive
 * importer, which calls {@link FolderManager#getApiUploadTargetFolder} inside its own transaction.
 *
 * <p>Deliberately not a {@code *Manager} and not transactional, so no transaction wraps the lock.
 */
@Slf4j
@Component
public class ApiUploadTargetFolderLocator {

  static final int LOCK_STRIPES = 64;

  private final Striped<Lock> locks = Striped.lock(LOCK_STRIPES);
  private final AtomicBoolean transactionWarningLogged = new AtomicBoolean();

  private @Autowired FolderManager folderManager;

  /**
   * Calls {@link FolderManager#getApiUploadTargetFolder} while holding the subject's lock.
   *
   * @param contentType the Gallery content type, or an empty string for the Workspace inbox
   * @param subject the persisted current user
   * @param folderId optional target folder id; when {@code null} the API inbox is returned, and
   *     created if missing
   * @return the target folder
   */
  public Folder getApiUploadTargetFolder(String contentType, User subject, Long folderId) {
    Long userId = Objects.requireNonNull(subject.getId(), "subject must be persisted");
    if (TransactionSynchronizationManager.isActualTransactionActive()
        && transactionWarningLogged.compareAndSet(false, true)) {
      log.warn(
          "API inbox lookup called inside a transaction: a created inbox commits after the per-user"
              + " lock is released, so concurrent calls can create a duplicate");
    }
    Lock lock = locks.get(userId);
    lock.lock();
    try {
      return folderManager.getApiUploadTargetFolder(contentType, subject, folderId);
    } finally {
      lock.unlock();
    }
  }
}
