package com.researchspace.api.v1.controller;

import com.researchspace.CacheNames;
import com.researchspace.api.v1.model.ApiFile;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.permissions.SecurityLogger;
import com.researchspace.model.record.Record;
import com.researchspace.service.RecordManager;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

public class FilesAPIHandler {

  protected static final Logger SECURITY_LOG = LoggerFactory.getLogger(SecurityLogger.class);

  private final RecordManager recordManager;
  private final IPermissionUtils permissionUtils;
  private final CacheManager cacheManager;

  public FilesAPIHandler(
      RecordManager recordManager, IPermissionUtils permissionUtils, CacheManager cacheManager) {
    this.recordManager = recordManager;
    this.permissionUtils = permissionUtils;
    this.cacheManager = cacheManager;
  }

  /**
   * Gets an {@link ApiFile} or <code>null</code> if user not permitted or underlying {@link
   * EcatMediaFile} does not exist
   *
   * @param id the id of the {@link EcatMediaFile};
   * @param user the user requesting the file
   * @return a copy of the cached file metadata, or <code>null</code>
   */
  public ApiFile getFile(Long id, User user) {
    EcatMediaFile mediaFile = getMediaFileIfPermitted(id, user, true);
    if (mediaFile == null) {
      return null;
    }

    Cache cache = getApiFileCache();
    ApiFile cachedFile = cache.get(id, ApiFile.class);
    if (cachedFile == null) {
      cachedFile = new ApiFile(mediaFile);
      cache.put(id, cachedFile);
    }
    return new ApiFile(cachedFile);
  }

  private Cache getApiFileCache() {
    return Objects.requireNonNull(
        cacheManager.getCache(CacheNames.APIFILE), "Missing cache " + CacheNames.APIFILE);
  }

  public EcatMediaFile getMediaFileIfPermitted(Long id, User user, boolean logUnauthorizedRequest) {
    // apply a refresh queued by unsharing, so a revoked cached grant cannot pass the READ check
    permissionUtils.refreshCacheIfNotified();
    EcatMediaFile mediaFile = null;
    Optional<Record> optionalFile = recordManager.getSafeNull(id);
    if (optionalFile.isPresent()) {
      Record record = optionalFile.get();
      if (record instanceof EcatMediaFile) {
        boolean canRead =
            permissionUtils.isRecordAccessPermitted(user, record, PermissionType.READ);
        if (canRead) {
          mediaFile = (EcatMediaFile) record;
        } else if (logUnauthorizedRequest) {
          SECURITY_LOG.warn(
              "Unauthorised API call by user [{}] to access media file [{}]",
              user.getUsername(),
              record.getGlobalIdentifier());
        }
      }
    }

    return mediaFile;
  }
}
