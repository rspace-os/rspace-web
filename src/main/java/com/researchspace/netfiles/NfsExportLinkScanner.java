package com.researchspace.netfiles;

import com.researchspace.archive.model.IArchiveExportConfig;
import com.researchspace.model.User;
import com.researchspace.model.netfiles.NfsElement;
import com.researchspace.model.netfiles.NfsFileStore;
import com.researchspace.service.DiskSpaceChecker;
import com.researchspace.service.FilestoreAclChecker;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NfsManager;
import com.researchspace.service.archive.export.NfsExportContext;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Checks the links of an NFS export plan against the connected file systems.
 *
 * <p>Not a transactional service: the remote queries must not hold a database connection.
 */
@Slf4j
@Component
public class NfsExportLinkScanner {

  public static final String SUBFOLDER_NOT_INCLUDED_MSG_KEY =
      "netFileStores.export.subfolderNotIncluded";

  public static final String RESOURCE_NOT_ACCESSIBLE_MSG_KEY =
      "netFileStores.export.resourceNotAccessible";

  public static final String NOT_LOGGED_INTO_FILE_SYSTEM_MSG_KEY =
      "netFileStores.export.notLoggedIn";

  private final NfsManager nfsManager;
  private final FilestoreAclChecker aclChecker;
  private final MessageSourceUtils messages;
  private final DiskSpaceChecker diskSpaceChecker;

  public NfsExportLinkScanner(
      NfsManager nfsManager,
      FilestoreAclChecker aclChecker,
      MessageSourceUtils messages,
      DiskSpaceChecker diskSpaceChecker) {
    this.nfsManager = Objects.requireNonNull(nfsManager);
    this.aclChecker = Objects.requireNonNull(aclChecker);
    this.messages = Objects.requireNonNull(messages);
    this.diskSpaceChecker = Objects.requireNonNull(diskSpaceChecker);
  }

  /**
   * Reloads each file system of the plan and checks whether the exporter can read it now, so an
   * allow-list change or a disabled file system since the quick plan is taken into account. Call it
   * once per request, before the login refresh and the scan.
   */
  public NfsReadAccess loadCurrentReadAccess(NfsExportPlan plan, User exporter) {
    Objects.requireNonNull(exporter);
    Set<Long> readable = new HashSet<>();
    for (NfsFileSystemWithLinks fileSystemInfo : plan.getFoundFileSystems()) {
      Long fileSystemId = fileSystemInfo.getId();
      try {
        if (aclChecker.canRead(exporter, nfsManager.getFileSystem(fileSystemId))) {
          readable.add(fileSystemId);
        }
      } catch (IllegalStateException e) {
        log.warn("File system [{}] is not active: {}", fileSystemId, e.getMessage());
      }
    }
    return new NfsReadAccess(exporter, readable);
  }

  /**
   * Connects to file systems and retrieves details of every NFS link of the export plan, then
   * checks the archive export config filters (e.g. file size or type) and adds explanation messages
   * for resources that will be skipped.
   *
   * <p>Links on file systems the exporter cannot read are marked not accessible and not queried.
   *
   * <p>Updates plan.checkedNfsLinks and the archive size limit properties.
   */
  public void scanFileSystemsForFoundNfsLinks(
      NfsExportPlan plan,
      Map<Long, NfsClient> nfsClients,
      IArchiveExportConfig archiveExportConfig,
      NfsReadAccess readAccess) {
    Objects.requireNonNull(readAccess);
    plan.clearCheckedNfsLinks();
    checkFoundLinksOnConnectedFileSystems(plan, nfsClients, readAccess);
    addExportFilterMsgForCheckedLinksInPlan(plan, archiveExportConfig);
    setArchiveSizeLimitProperties(plan);
  }

  private void checkFoundLinksOnConnectedFileSystems(
      NfsExportPlan plan, Map<Long, NfsClient> nfsClients, NfsReadAccess readAccess) {
    for (NfsElement nfsElem : plan.getFoundNfsLinks().values()) {
      NfsFileStore fileStore = plan.getFoundFileStoresByIdMap().get(nfsElem.getFileStoreId());
      Long fileSystemId = fileStore.getFileSystem().getId();
      String absolutePath = fileStore.getAbsolutePath(nfsElem.getPath());
      NfsTarget nfsTarget = new NfsTarget(absolutePath, nfsElem.getNfsId());

      if (!plan.isFileAlreadyChecked(fileSystemId, absolutePath)) {
        NfsResourceDetails foundDetails = null;
        NfsClient nfsClient = nfsClients.get(fileSystemId);
        if (!readAccess.canRead(fileSystemId)) {
          plan.addCheckedNfsLinkMsg(
              fileSystemId, absolutePath, messages.getMessage(RESOURCE_NOT_ACCESSIBLE_MSG_KEY));
        } else if (nfsClient == null || !nfsClient.isUserLoggedIn()) {
          plan.addCheckedNfsLinkMsg(
              fileSystemId, absolutePath, messages.getMessage(NOT_LOGGED_INTO_FILE_SYSTEM_MSG_KEY));
        } else {
          if (nfsElem.isFolderLink()) {
            try {
              foundDetails = nfsClient.queryForNfsFolder(nfsTarget);
            } catch (IOException e) {
              // already logged
            }
          } else {
            foundDetails = nfsClient.queryForNfsFile(nfsTarget);
          }
          if (foundDetails == null) {
            plan.addCheckedNfsLinkMsg(
                fileSystemId, absolutePath, messages.getMessage(RESOURCE_NOT_ACCESSIBLE_MSG_KEY));
          } else {
            NfsExportContext.applyFileSystemIdToNfsResource(foundDetails, fileSystemId);
          }
        }
        plan.addCheckedNfsLink(fileSystemId, absolutePath, foundDetails);
      }
    }
  }

  private void addExportFilterMsgForCheckedLinksInPlan(
      NfsExportPlan plan, IArchiveExportConfig archiveExportConfig) {
    List<NfsFileDetails> nfsFilesToCheck = new ArrayList<>();
    for (Entry<String, NfsResourceDetails> checkedLink : plan.getCheckedNfsLinks().entrySet()) {
      NfsResourceDetails checkedResource = checkedLink.getValue();
      if (checkedResource != null) {
        if (checkedResource.isFile()) {
          nfsFilesToCheck.add((NfsFileDetails) checkedResource);
        } else {
          NfsFolderDetails checkedFolder = (NfsFolderDetails) checkedResource;
          for (NfsResourceDetails folderContentResource : checkedFolder.getContent()) {
            if (folderContentResource.isFile()) {
              nfsFilesToCheck.add((NfsFileDetails) folderContentResource);
            } else {
              plan.addCheckedNfsLinkMsg(
                  folderContentResource.getFileSystemId(),
                  folderContentResource.getFileSystemFullPath(),
                  messages.getMessage(SUBFOLDER_NOT_INCLUDED_MSG_KEY));
            }
          }
        }
      }
    }

    for (NfsFileDetails fileToCheck : nfsFilesToCheck) {
      String exportFiltersMsg =
          NfsExportContext.checkNfsExportFiltersMsgForFile(
              fileToCheck, archiveExportConfig, messages);
      if (exportFiltersMsg != null) {
        plan.addCheckedNfsLinkMsg(
            fileToCheck.getFileSystemId(), fileToCheck.getFileSystemFullPath(), exportFiltersMsg);
      }
    }
  }

  private void setArchiveSizeLimitProperties(NfsExportPlan plan) {
    plan.setMaxArchiveSizeMBProp(diskSpaceChecker.getMaxArchiveSizeMB());
    plan.setCurrentlyAllowedArchiveSizeMB(diskSpaceChecker.getCurrentlyAllowedArchiveSizeMB());
  }
}
