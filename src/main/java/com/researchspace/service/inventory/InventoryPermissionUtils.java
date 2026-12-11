package com.researchspace.service.inventory;

import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiInventoryRecordPermittedAction;
import com.researchspace.dao.InstrumentTemplateDao;
import com.researchspace.dao.ListOfMaterialsDao;
import com.researchspace.dao.SampleDao;
import com.researchspace.dao.SampleTemplateDao;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.UserGroup;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.elninventory.ListOfMaterials;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InstrumentTemplate;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventoryRecord.InventorySharingMode;
import com.researchspace.model.inventory.MovableInventoryRecord;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.UserManager;
import jakarta.ws.rs.NotFoundException;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component("inventoryPermissionUtils")
public class InventoryPermissionUtils {

  private @Autowired SampleDao sampleDao;
  private @Autowired SampleTemplateDao sampleTemplateDao;
  private @Autowired InstrumentTemplateDao instrumentTemplateDao;
  private @Autowired ListOfMaterialsDao lomDao;

  private @Autowired UserManager userMgr;
  private @Autowired IPermissionUtils elnPermissionUtils;

  private @Autowired MessageSourceUtils messages;
  private @Autowired InventoryRecordRetriever invRecRetriever;

  /**
   * @return distinct list that contains username of the current user, plus usernames of all users
   *     belonging to one of current user's group
   */
  public List<String> getUsernameOfUserAndAllMembersOfTheirGroups(User user) {
    return Stream.concat(
            Stream.of(user.getUsername()),
            user.getGroups().stream().flatMap(g -> g.getMembers().stream()).map(User::getUsername))
        .distinct()
        .collect(Collectors.toList());
  }

  private List<String> getUsernamesOfGroupMembersWhereUserIsPIorLA(User user) {
    return user.getUserGroups().stream()
        .filter(ug -> ug.isPIRole() || (ug.isAdminRole() && ug.isAdminViewDocsEnabled()))
        .map(UserGroup::getGroup)
        .flatMap(g -> g.getMembers().stream())
        .map(User::getUsername)
        .distinct()
        .collect(Collectors.toList());
  }

  public boolean isInventoryOwnerReadableByUser(String owner, User user) {
    if (user.hasSysadminRole()) {
      return true;
    }
    if (user.hasRole(Role.ADMIN_ROLE)) {
      return isItemOwnerWithinAdminCommunity(owner, user);
    }
    // FIXME another case is PI who can access group members' items, and that's it - for regular
    // users access needs to be decided by sharingMode, not by being group member with owner
    return getUsernameOfUserAndAllMembersOfTheirGroups(user).contains(owner);
  }

  public List<String> getOwnersVisibleWithUserRole(User user) {
    if (user.hasRole(Role.ADMIN_ROLE)) {
      return getCommunityMemberUnamesForCommunityAdmin(user);
    }
    return getUsernamesOfGroupMembersWhereUserIsPIorLA(user);
  }

  public boolean canUserReadInventoryRecord(GlobalIdentifier invRecOid, User user) {
    InventoryRecord invRec = getInvRecByGlobalIdOrThrowNotFoundException(invRecOid);
    return canUserReadInventoryRecord(invRec, user);
  }

  public InventoryRecord getInvRecByGlobalIdOrThrowNotFoundException(GlobalIdentifier invRecOid) {
    InventoryRecord invRec = invRecRetriever.getInvRecordByGlobalId(invRecOid);
    if (invRec == null) {
      throwNotFoundException(invRecOid.getDbId());
    }
    return invRec;
  }

  public boolean canUserReadInventoryRecord(InventoryRecord record, User user) {
    if (isUserAnItemOwner(record, user)) {
      return true; // owner has full access
    }
    return canAccessDirectlyWithSharingPermission(record, user)
        || canViewWithUserRole(record, user)
        || isContainerRelatedReadAccessAllowed(record, user)
        || isDefaultSampleTemplate(record)
        || isDefaultInstrumentTemplate(record)
        || canAccessAsSystemOrCommunityAdmin(record.getOwner().getUsername(), user);
  }

  private boolean canAccessDirectlyWithSharingPermission(InventoryRecord record, User user) {
    InventoryRecord recordForPermissionCheck = record;
    if (record.isSubSample()) {
      // subsamples don't have own permissions yet, delegate to sample's permissions
      recordForPermissionCheck = ((SubSample) record).getSample();
    }
    if (InventorySharingMode.OWNER_ONLY.equals(recordForPermissionCheck.getSharingMode())) {
      return isUserAnItemOwner(record, user);
    }

    boolean result = false;
    if (InventorySharingMode.OWNER_GROUPS.equals(recordForPermissionCheck.getSharingMode())) {
      result =
          getUsernameOfUserAndAllMembersOfTheirGroups(user)
              .contains(recordForPermissionCheck.getOwner().getUsername());
    } else {
      result = isUserInWhitelistedGroupForRecord(recordForPermissionCheck, user);
    }
    return result;
  }

  private boolean canViewWithUserRole(InventoryRecord record, User user) {
    return getOwnersVisibleWithUserRole(user).contains(record.getOwner().getUsername());
  }

  private boolean canAccessAsSystemOrCommunityAdmin(String userToAccess, User currentUser) {
    if (currentUser.hasSysadminRole()) {
      return true;
    }
    if (currentUser.hasAdminRole()) {
      return isItemOwnerWithinAdminCommunity(userToAccess, currentUser);
    }
    return false;
  }

  private boolean isItemOwnerWithinAdminCommunity(String ownerUsername, User commAdmin) {
    List<String> communityMemberUnames = getCommunityMemberUnamesForCommunityAdmin(commAdmin);
    return communityMemberUnames.contains(ownerUsername);
  }

  private List<String> getCommunityMemberUnamesForCommunityAdmin(User commAdmin) {
    return Stream.concat(
            Stream.of(commAdmin.getUsername()),
            userMgr.getAllUsersInAdminsCommunity(commAdmin.getUsername()).stream()
                .map(User::getUsername))
        .distinct()
        .collect(Collectors.toList());
  }

  private boolean isContainerRelatedReadAccessAllowed(InventoryRecord record, User user) {
    // if the item is a container, and user has access to item in that container, they can read the
    // container
    if (record.isContainer()) {
      Container container = (Container) record;
      for (SubSample ss : container.getStoredSubSamples()) {
        if (canAccessDirectlyWithSharingPermission(ss, user)) {
          return true;
        }
      }
      for (Container cont : container.getStoredContainers()) {
        if (canAccessDirectlyWithSharingPermission(cont, user)) {
          return true;
        }
      }
      for (Instrument instr : container.getStoredInstruments()) {
        if (canAccessDirectlyWithSharingPermission(instr, user)) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean isDefaultSampleTemplate(InventoryRecord record) {
    if (record.isSampleTemplate()) {
      return record.getOwner().getUsername().equals(sampleTemplateDao.getDefaultTemplatesOwner());
    }
    return false;
  }

  private boolean isDefaultInstrumentTemplate(InventoryRecord record) {
    if (record.isInstrumentTemplate()) {
      // null-safe: getDefaultTemplatesOwner() returns null before a default template is seeded
      return record
          .getOwner()
          .getUsername()
          .equals(instrumentTemplateDao.getDefaultTemplatesOwner());
    }
    return false;
  }

  public void assertUserCanReadOrLimitedReadInventoryRecord(InventoryRecord invRec, User user) {
    boolean canRead = canUserReadOrLimitedReadInventoryRecord(invRec, user);
    if (!canRead) {
      throwNotFoundException(invRec.getId());
    }
  }

  public InventoryRecord assertUserCanReadOrLimitedReadInventoryRecord(
      GlobalIdentifier invRecGlobalId, User user) {
    InventoryRecord invRec = getInvRecByGlobalIdOrThrowNotFoundException(invRecGlobalId);
    assertUserCanReadOrLimitedReadInventoryRecord(invRec, user);
    return invRec;
  }

  private void throwNotFoundException(Long recId) {
    String msg = messages.getResourceNotFoundMessage("Inventory record", recId);
    throw new NotFoundException(msg);
  }

  public boolean canUserEditInventoryRecord(InventoryRecord record, User user) {
    if (isLockedInstrumentTemplate(record)) {
      // a locked (default/system) instrument template is read-only for everyone, including its
      // owning sysadmin; this central check also drives the permittedActions in API responses
      return false;
    }
    if (isUserAnItemOwner(record, user)) {
      return true; // owner has full access
    }
    return canAccessDirectlyWithSharingPermission(record, user);
  }

  /** A default/system instrument template whose {@code isEditable} flag has been set to false. */
  private boolean isLockedInstrumentTemplate(InventoryRecord invRec) {
    return invRec instanceof InstrumentTemplate && !((InstrumentTemplate) invRec).isEditable();
  }

  private boolean isUserAnItemOwner(InventoryRecord item, User user) {
    return item.getOwner().getUsername().equals(user.getUsername());
  }

  private boolean isUserInWhitelistedGroupForRecord(InventoryRecord record, User user) {
    List<String> sharedWith = record.getSharedWithUniqueNames();
    return user.getGroups().stream().map(Group::getUniqueName).anyMatch(sharedWith::contains);
  }

  public void assertUserCanEditInventoryRecord(InventoryRecord record, User user) {
    boolean canEdit = canUserEditInventoryRecord(record, user);
    if (!canEdit) {
      if (canUserReadInventoryRecord(record, user)) {
        // can read, just can't edit. we can show more useful message
        throw new IllegalArgumentException(
            record.getType()
                + " with id ["
                + record.getId()
                + "] cannot be edited by current User");
      }
      throwNotFoundException(record.getId());
    }
    if (record.isDeleted()) {
      throw new IllegalArgumentException(
          record.getType() + " with id [" + record.getId() + "] is deleted and cannot be edited");
    }
  }

  public InventoryRecord assertUserCanEditInventoryRecord(
      GlobalIdentifier invRecGlobalId, User user) {
    InventoryRecord invRec = getInvRecByGlobalIdOrThrowNotFoundException(invRecGlobalId);
    assertUserCanEditInventoryRecord(invRec, user);
    return invRec;
  }

  public void assertUserCanDeleteInventoryRecord(InventoryRecord record, User user) {
    boolean canEdit = canUserEditInventoryRecord(record, user);
    if (!canEdit) {
      if (canUserReadInventoryRecord(record, user)) {
        // can read, just can't edit. we can show more useful message
        throw new IllegalArgumentException(
            record.getType()
                + " with id ["
                + record.getId()
                + "] cannot be deleted by current User");
      }
      throwNotFoundException(record.getId());
    }
  }

  public void assertUserCanFullReadInventoryRecord(InventoryRecord record, User user) {
    if (!canUserReadInventoryRecord(record, user)) {
      throwNotFoundException(record.getId());
    }
  }

  public void assertUserCanTransferInventoryRecord(InventoryRecord record, User user) {
    assertUserCanTransferInventoryRecord(
        record, user, isPiOrAdminOfRecordOwnerGroup(user, record.getOwner().getUsername()));
  }

  /**
   * Whether {@code user} passes the unlocked transfer check: they own the record or are a PI or
   * admin of the owner's group, and the record is not deleted, a workbench or a locked instrument
   * template. Transfers must still recheck under their row lock.
   */
  public boolean canUserTransferInventoryRecord(InventoryRecord record, User user) {
    String ownerUsername = record.getOwner().getUsername();
    boolean hasTransferAuthority =
        user.getUsername().equals(ownerUsername)
            || isPiOrAdminOfRecordOwnerGroup(user, ownerUsername);
    boolean isWorkbench = record instanceof Container container && container.isWorkbench();
    return hasTransferAuthority
        && !isWorkbench
        && !isLockedInstrumentTemplate(record)
        && !record.isDeleted();
  }

  /** Checks transfer permission using group authority read under database locks. */
  public void assertUserCanTransferInventoryRecord(
      InventoryRecord record, User user, boolean hasCurrentGroupAuthority) {
    boolean ownsRecord = user.getUsername().equals(record.getOwner().getUsername());
    boolean hasTransferAuthority = ownsRecord || hasCurrentGroupAuthority;
    boolean canRead = hasTransferAuthority || canUserReadInventoryRecord(record, user);
    if (!canRead) {
      throwNotFoundException(record.getId());
    }
    // can read, just can't transfer. we can show more useful message. A locked (default/system)
    // instrument template cannot be transferred by anyone (transfer does not consult
    // canUserEditInventoryRecord, so the lock is enforced explicitly here too).
    if (isLockedInstrumentTemplate(record) || !hasTransferAuthority) {
      throw new IllegalArgumentException(
          record.getType()
              + " with id ["
              + record.getId()
              + "] cannot be transferred by current User");
    }
    if (record.isDeleted()) {
      throw new IllegalArgumentException(
          record.getType() + " with id [" + record.getId() + "] is deleted and cannot be edited");
    }
  }

  /**
   * Whether the user may change a sample's requestable flag: they must be able to both edit it and
   * change its access permissions, so a PI cannot change it on a member's private sample.
   */
  public boolean canUserChangeRequestable(InventoryRecord record, User user) {
    return record.isSample()
        && canUserEditInventoryRecord(record, user)
        && canUserChangeAccessPermissions(record, user);
  }

  /**
   * Ownership control (CONTEXT.md): the owner, or a PI / Lab Admin of a group the owner belongs to.
   */
  public boolean canUserChangeAccessPermissions(InventoryRecord record, User user) {
    String owner = record.getOwner().getUsername();
    return user.getUsername().equals(owner) || isPiOrAdminOfRecordOwnerGroup(user, owner);
  }

  public void assertUserCanChangeAccessPermissions(InventoryRecord record, User user) {
    if (!canUserChangeAccessPermissions(record, user)) {
      throw new IllegalArgumentException(
          record.getType()
              + " with id ["
              + record.getId()
              + "] access permissions cannot be changed by current User");
    }
  }

  // user is a PI(or Lab admin) of the group
  private boolean isPiOrAdminOfRecordOwnerGroup(User user, String invRecOwner) {
    for (Group group : user.getGroups()) {
      if (user.isPiOrLabAdminOfGroup(group)
          && group.getMembers().stream()
              .map(User::getUsername)
              .collect(Collectors.toSet())
              .contains(invRecOwner)) {
        return true;
      }
    }
    return false;
  }

  public void setPermissionsInApiInventoryRecord(
      ApiInventoryRecordInfo apiInvRec, InventoryRecord invRec, User user) {
    if (canUserEditInventoryRecord(invRec, user)) {
      apiInvRec.addPermittedAction(ApiInventoryRecordPermittedAction.READ);
      apiInvRec.addPermittedAction(ApiInventoryRecordPermittedAction.UPDATE);
    } else if (canUserReadInventoryRecord(invRec, user)) {
      apiInvRec.addPermittedAction(ApiInventoryRecordPermittedAction.READ);
    } else if (canUserLimitedReadInventoryRecord(invRec, user)) {
      apiInvRec.addPermittedAction(ApiInventoryRecordPermittedAction.LIMITED_READ);
    }
    if (!isLockedInstrumentTemplate(invRec) && canUserChangeAccessPermissions(invRec, user)) {
      apiInvRec.addPermittedAction(ApiInventoryRecordPermittedAction.CHANGE_OWNER);
    }
    if (canUserChangeRequestable(invRec, user)) {
      apiInvRec.addPermittedAction(ApiInventoryRecordPermittedAction.CHANGE_REQUESTABLE);
    }
  }

  public boolean canUserLimitedReadInventoryRecord(GlobalIdentifier invRecOid, User user) {
    InventoryRecord invRec = getInvRecByGlobalIdOrThrowNotFoundException(invRecOid);
    return canUserLimitedReadInventoryRecord(invRec, user);
  }

  public boolean canUserLimitedReadInventoryRecord(InventoryRecord invRec, User user) {
    return isContainerRelatedLimitedReadAllowed(invRec, user)
        || isSampleLimitedReadAllowedThroughSubsampleLimitedRead(invRec, user)
        || isLimitedReadAllowedThroughLom(invRec, user)
        || isTemplateLimitedReadAllowedThroughSample(invRec, user);
  }

  private boolean isContainerRelatedLimitedReadAllowed(InventoryRecord record, User user) {
    // user can limited-read content of the container they can read
    if (record instanceof MovableInventoryRecord) {
      MovableInventoryRecord movableRecord = (MovableInventoryRecord) record;
      if (movableRecord.getParentContainer() != null
          && canUserReadInventoryRecord(movableRecord.getParentContainer(), user)) {
        return true;
      }
    }
    return false;
  }

  private boolean isSampleLimitedReadAllowedThroughSubsampleLimitedRead(
      InventoryRecord invRec, User user) {
    // templates included: with getType() now SAMPLE_TEMPLATE for templates, a bare isSample()
    // would drop them from this limited-read path, which covered them before the type split
    if (invRec.isSample() || invRec.isSampleTemplate()) {
      SampleEntity sample = (SampleEntity) invRec;
      for (SubSample ss : sample.getSubSamples()) {
        if (canUserLimitedReadInventoryRecord(ss, user)) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean isLimitedReadAllowedThroughLom(InventoryRecord invRec, User user) {
    List<ListOfMaterials> lomsWithInvRec = lomDao.findLomsByInvRecGlobalId(invRec.getOid());
    for (ListOfMaterials lom : lomsWithInvRec) {
      boolean docReadPermitted =
          elnPermissionUtils.isPermitted(
              lom.getElnField().getStructuredDocument(), PermissionType.READ, user);
      if (docReadPermitted) {
        return true;
      }
    }
    return false;
  }

  private boolean isTemplateLimitedReadAllowedThroughSample(InventoryRecord invRec, User user) {
    if (invRec.isSampleTemplate()) {
      PaginationCriteria<Sample> allSamplesPgCrit =
          PaginationCriteria.createDefaultForClass(Sample.class);
      allSamplesPgCrit.setResultsPerPage(Integer.MAX_VALUE);
      List<Sample> dbSamplesFromTemplate =
          sampleDao
              .getSamplesForUser(allSamplesPgCrit, invRec.getId(), null, null, user)
              .getResults();
      for (Sample sa : dbSamplesFromTemplate) {
        if (canUserReadInventoryRecord(sa, user)) {
          return true;
        }
      }
    }
    return false;
  }

  public boolean canUserReadOrLimitedReadInventoryRecord(InventoryRecord invRec, User user) {
    return canUserReadInventoryRecord(invRec, user)
        || canUserLimitedReadInventoryRecord(invRec, user);
  }

  public boolean canUserReadOrLimitedReadInventoryRecord(GlobalIdentifier invRecOid, User user) {
    InventoryRecord invRec = getInvRecByGlobalIdOrThrowNotFoundException(invRecOid);
    return canUserReadOrLimitedReadInventoryRecord(invRec, user);
  }
}
