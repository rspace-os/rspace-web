package com.researchspace.webapp.controller;

import static com.researchspace.model.core.RecordType.INDIVIDUAL_SHARED_FOLDER_ROOT;
import static com.researchspace.model.core.RecordType.SHARED_FOLDER;
import static com.researchspace.model.core.RecordType.SHARED_GROUP_FOLDER_ROOT;
import static com.researchspace.model.core.RecordType.TEMPLATE;

import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.Breadcrumb;
import com.researchspace.model.record.Folder;
import com.researchspace.service.FolderManager;
import com.researchspace.service.RecordManager;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.log4j.Log4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;

/*
 * Helper class for workspace controller to create a DTO object to pass to the UI with permissions info.
 */
@Log4j
@Service
public class WorkspacePermissionsDTOBuilder {

  private FolderManager fMger;
  private RecordManager recMgr;

  @Getter @Setter private @Autowired IPermissionUtils permissionUtils;

  @Autowired
  public void setRecMgr(RecordManager recMgr) {
    this.recMgr = recMgr;
  }

  @Autowired
  public void setFolderMger(FolderManager fMger) {
    this.fMger = fMger;
  }

  public ActionPermissionsDTO addCreateAndOptionsMenuPermissions(
      Folder parentFolder,
      User usr,
      Model model,
      Collection<? extends BaseRecord> records,
      Long previousFolderId,
      boolean isSearch) {

    boolean createRecord =
        (parentFolder.isSharedFolder() && !parentFolder.hasType(INDIVIDUAL_SHARED_FOLDER_ROOT))
            || parentFolder.getSharingACL().isPermitted(usr, PermissionType.CREATE);
    boolean createFolder =
        parentFolder.getSharingACL().isPermitted(usr, PermissionType.CREATE_FOLDER);

    boolean isParentFolderInSharedTree = false;
    if (parentFolder.isNotebook()) {
      if (model.getAttribute("bcrumb") != null
          && ((Breadcrumb) model.getAttribute("bcrumb")).getElements().size() > 1) {
        Long grandParentId =
            ((Breadcrumb) model.getAttribute("bcrumb"))
                .getElements()
                .get(((Breadcrumb) model.getAttribute("bcrumb")).getElements().size() - 2)
                .getId();
        isParentFolderInSharedTree = fMger.isFolderInSharedTree(parentFolder, grandParentId, usr);
      } else {
        log.warn(
            "it was not possible to get Breadcumbs from the model for notebookID="
                + parentFolder.getId());
      }
    }

    ActionPermissionsDTO dto = new ActionPermissionsDTO();
    if (records != null) {
      // one manager transaction for the whole page, as the check may need to query the db
      Map<Long, Boolean> movableByRecordId = canMoveRecords(records, parentFolder, usr);
      // allowed options per record in page.
      for (BaseRecord br : records) {
        boolean rename = calculateRenameEnabled(usr, br);
        boolean delete = calculateDeleteEnabled(usr, br);
        if (isSearch) {
          delete = delete && usr.isOwnerOfRecord(br);
        }
        // can't copy into shared folder, since doesn't then belong in owner's home folder
        boolean copy = calculateCopyEnabled(usr, isParentFolderInSharedTree, br, parentFolder);
        boolean export = calculateExportEnabled(br);
        boolean move = movableByRecordId.getOrDefault(br.getId(), false);
        if (isSearch) {
          move = move && usr.isOwnerOfRecord(br);
        }
        dto.setPermissionForRecord(br.getId(), PermissionType.DELETE.name(), delete);
        dto.setPermissionForRecord(br.getId(), PermissionType.RENAME.name(), rename);
        dto.setPermissionForRecord(br.getId(), PermissionType.COPY.name(), copy);
        dto.setPermissionForRecord(br.getId(), PermissionType.EXPORT.name(), export);

        // currently these use perms inherited from parent folder.
        dto.setPermissionForRecord(br.getId(), PermissionType.SEND.name(), move);

        if (br.isNotebookEntry()
            && parentFolder.isNotebook()
            && !br.getOwner().equals(parentFolder.getOwner())) {
          // can't move a notebook entry from notebook
          dto.setPermissionForRecord(br.getId(), PermissionType.SEND.name(), false);
        }
      }
    }
    // global permissions for the page.
    dto.setCreateRecord(createRecord);
    dto.setCreateFolder(createFolder);

    // override if it is notebook
    if (parentFolder.isNotebook()) {
      createRecord =
          createRecord
              || (isParentFolderInSharedTree
                  && permissionUtils.isPermitted(parentFolder, PermissionType.WRITE, usr));
      dto.setCreateRecord(createRecord);
      dto.setCreateFolder(false);
    }

    String movetargetRoot = "/"; // home folder by default
    if (parentFolder.hasType(SHARED_GROUP_FOLDER_ROOT)) {
      movetargetRoot = parentFolder.getId() + "";
    } else if (parentFolder.hasType(SHARED_FOLDER) && !parentFolder.isNotebook()) {
      movetargetRoot =
          fMger
              .getGroupOrIndividualShrdFolderRootFromSharedSubfolder(
                  parentFolder.getId(), null, usr)
              .map(folder -> folder.getId() + "")
              .orElse("INVALID");
    } else if (parentFolder.hasType(SHARED_FOLDER)
        && parentFolder.isNotebook()
        && previousFolderId != null) {
      // this seems redundant, we only use the ID, which we already have.
      Folder previousFolder = fMger.getFolder(previousFolderId, usr);
      // this will be a shared folder above the notebook
      movetargetRoot =
          fMger
              .getGroupOrIndividualShrdFolderRootFromSharedSubfolder(
                  previousFolder.getId(), null, usr)
              .map(folder -> folder.getId() + "")
              .orElse("INVALID");
    } else if (parentFolder.hasAncestorOfType(TEMPLATE, true)) {
      movetargetRoot = fMger.getTemplateFolderForUser(usr).getId() + "";
    }

    model.addAttribute("movetargetRoot", movetargetRoot);
    model.addAttribute("isNotebook", parentFolder.isNotebook());
    boolean canCreateEntry =
        parentFolder.isNotebook()
            && permissionUtils.isPermitted(parentFolder, PermissionType.CREATE, usr);
    model.addAttribute("allowCreateNewEntryInNotebook", canCreateEntry);
    model.addAttribute("createPermission", dto);
    model.addAttribute("allowCreateForm", !parentFolder.isSharedFolder());

    return dto;
  }

  /** Media records and snippets are never movable, so are not sent to the batch check. */
  private Map<Long, Boolean> canMoveRecords(
      Collection<? extends BaseRecord> records, Folder parentFolder, User usr) {
    List<BaseRecord> moveCandidates =
        records.stream()
            .filter(br -> !br.isMediaRecord() && !br.isSnippet())
            .collect(Collectors.toList());
    if (moveCandidates.isEmpty()) {
      return Collections.emptyMap();
    }
    return recMgr.canMove(moveCandidates, parentFolder, usr);
  }

  private boolean calculateRenameEnabled(User usr, BaseRecord br) {
    // signing keeps the WRITE grant, but RecordManager#renameRecord refuses signed records
    return !br.isSigned()
        && (br.getSharingACL().isPermitted(usr, PermissionType.RENAME)
            || permissionUtils.isRenamePermittedByEditAccess(br, usr))
        && !br.hasType(SHARED_GROUP_FOLDER_ROOT); // rspac-1636
  }

  private boolean calculateDeleteEnabled(User usr, BaseRecord br) {
    return br.getSharingACL().isPermitted(usr, PermissionType.DELETE)
        && !br.hasType(SHARED_GROUP_FOLDER_ROOT); // rspac-1636
  }

  private boolean calculateCopyEnabled(
      User usr, boolean isParentFolderInSharedTree, BaseRecord br, Folder parentFolder) {
    if (br.isMediaRecord()
        || br.isSnippet()
        || !br.getSharingACL().isPermitted(usr, PermissionType.COPY)) {
      return false;
    }
    // rspac-940
    if (parentFolder.isNotebook() && isParentFolderInSharedTree) {
      return usr.equals(br.getOwner());
    } else if (isParentFolderInSharedTree) {
      return false;
    }
    return true;
  }

  private boolean calculateExportEnabled(BaseRecord br) {
    if (br.isSnippet()) { // || br.isMediaRecord()
      return false; // RSPAC-999
    }
    if (br.isFolder() && ((Folder) br).isTopLevelSharedFolder()) {
      return false; // RSPAC-1309
    }
    return true;
  }
}
