package com.researchspace.service.impl;

import static com.researchspace.model.comms.NotificationType.NOTIFICATION_DOCUMENT_SHARED;
import static com.researchspace.model.comms.NotificationType.NOTIFICATION_DOCUMENT_UNSHARED;
import static com.researchspace.service.CommunicationNotifyPolicy.ALWAYS_NOTIFY;
import static java.util.stream.Collectors.toSet;
import static org.apache.commons.text.StringEscapeUtils.escapeHtml4;

import com.ibm.icu.text.ListFormatter;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.ListFormatUtils;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.core.util.TransformerUtils;
import com.researchspace.dao.CommunicationDao;
import com.researchspace.dao.FolderDao;
import com.researchspace.dao.GroupDao;
import com.researchspace.dao.RecordDao;
import com.researchspace.dao.RecordGroupSharingDao;
import com.researchspace.dao.UserDao;
import com.researchspace.model.AbstractUserOrGroupImpl;
import com.researchspace.model.Community;
import com.researchspace.model.EcatMediaFile;
import com.researchspace.model.FieldAttachment;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.Role;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.audittrail.AuditAction;
import com.researchspace.model.audittrail.AuditTrailService;
import com.researchspace.model.audittrail.GenericEvent;
import com.researchspace.model.comms.CommunicationStatus;
import com.researchspace.model.comms.ShareRecordMessageOrRequest;
import com.researchspace.model.core.RecordType;
import com.researchspace.model.dtos.ShareConfigElement;
import com.researchspace.model.field.ErrorList;
import com.researchspace.model.field.Field;
import com.researchspace.model.permissions.ACLElement;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.DefaultPermissionFactory;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.IdConstraint;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionFactory;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.permissions.RecordSharingACL;
import com.researchspace.model.record.ACLPropagationPolicy;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecord.SharedStatus;
import com.researchspace.model.record.Folder;
import com.researchspace.model.record.IRecordFactory;
import com.researchspace.model.record.IllegalAddChildOperation;
import com.researchspace.model.record.Notebook;
import com.researchspace.model.record.ObjectToIdPropertyTransformer;
import com.researchspace.model.record.RSPath;
import com.researchspace.model.record.Record;
import com.researchspace.model.views.ServiceOperationResult;
import com.researchspace.properties.IPropertyHolder;
import com.researchspace.service.BaseRecordManager;
import com.researchspace.service.CommunicationManager;
import com.researchspace.service.CommunityServiceManager;
import com.researchspace.service.DocumentSharedStateCalculator;
import com.researchspace.service.FolderManager;
import com.researchspace.service.GroupManager;
import com.researchspace.service.IContentInitializer;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.NotificationConfig;
import com.researchspace.service.PropertyAudience;
import com.researchspace.service.RecordSharingManager;
import com.researchspace.service.ShareRecordMessageOrRequestDTO;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.UserFolderCreator;
import com.researchspace.service.UserManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("recordSharing")
@Transactional
public class RecordSharingManagerImpl implements RecordSharingManager {

  private static Logger log = LoggerFactory.getLogger(RecordSharingManagerImpl.class);

  private IContentInitializer contentInitializer;
  private IRecordFactory recFactory;
  @Autowired private CommunityServiceManager communityService;
  @Autowired private UserContentUpdater userContentUpdater;
  @Autowired private BaseRecordManager baseRecordManager;
  @Autowired @Lazy private GroupManager groupManager;

  @Autowired
  public void setRecFactory(IRecordFactory recFactory) {
    this.recFactory = recFactory;
  }

  private PermissionFactory perFactory = new DefaultPermissionFactory();

  @Autowired
  void setContentInitializer(IContentInitializer contentInitializer) {
    this.contentInitializer = contentInitializer;
  }

  private @Autowired RecordDao recordDao;

  private @Autowired RecordGroupSharingDao groupshareRecordDao;
  private @Autowired IPermissionUtils permissnUtils;
  private @Autowired UserDao userDao;
  private @Autowired GroupDao grpDao;
  private @Autowired CommunicationDao communicationDao;
  private @Autowired FolderDao folderDao;
  private @Autowired CommunicationManager commMgr;
  private @Autowired FolderManager folderMgr;
  private @Autowired UserManager userManager;
  private @Autowired DocumentSharedStateCalculator docSharedStatusCalculator;
  private @Autowired IPropertyHolder properties;
  private @Autowired MessageSourceUtils messages;
  private @Autowired SystemPropertyPermissionManager systemPropertyPermissionManager;
  private @Autowired AuditTrailService auditService;
  private PermissionFactory permFac = new DefaultPermissionFactory();

  @Override
  public RecordGroupSharing get(Long id) {
    RecordGroupSharing rgs = groupshareRecordDao.get(id);
    populateSharingPermissionType(Collections.singletonList(rgs));
    return rgs;
  }

  @Override
  public RecordGroupSharing getByPublicLink(String publicLink) {
    return groupshareRecordDao.getRecordWithPublicLink(publicLink);
  }

  @Override // note this groups by recordID - if a record has been shared AND published we will only
  // see ONE of the RGS records
  public List<RecordGroupSharing> getSharedRecordsForUser(User u) {
    return groupshareRecordDao.getSharedRecordsForUser(u);
  }

  @Override
  public ISearchResults<RecordGroupSharing> listSharedRecordsForUser(
      User u, PaginationCriteria<RecordGroupSharing> pcg) {
    ISearchResults<RecordGroupSharing> sharedForUser =
        groupshareRecordDao.listSharedRecordsForUser(u, pcg);
    populateSharingPermissionType(sharedForUser.getResults());
    return sharedForUser;
  }

  @Override
  public ISearchResults<RecordGroupSharing> listSharesForRecordsAndUser(
      List<Long> sharedItemIds, PaginationCriteria<RecordGroupSharing> pgCrit, User user) {

    List<Long> recordAndNotebookIds = new ArrayList<>();
    List<Folder> sharedFolders = new ArrayList<>();

    for (Long recordId : sharedItemIds) {
      BaseRecord br;
      try {
        br = baseRecordManager.get(recordId, user);
      } catch (AuthorizationException e) {
        // rethrow with more appropriate exception message
        throw new AuthorizationException(
            String.format(
                "Unauthorized attempt by [%s] to list shares of record [%d]",
                user.getUsername(), recordId));
      }

      if (br.isFolder() && !br.isNotebook()) {
        if (((Folder) br).isSharedFolder()) {
          sharedFolders.add((Folder) br);
        }
      } else {
        recordAndNotebookIds.add(recordId);
      }
    }

    List<RecordGroupSharing> resultSharings =
        groupshareRecordDao.getRecordGroupSharingsForRecordIds(recordAndNotebookIds);

    for (Folder folder : sharedFolders) {
      Group group = groupManager.getGroupFromAnyLevelOfSharedFolder(user, folder, null);
      if (group != null) {
        RecordGroupSharing folderPseudoRgs = new RecordGroupSharing();
        folderPseudoRgs.setShared(folder);
        folderPseudoRgs.setSharee(group);
        resultSharings.add(folderPseudoRgs);
      }
    }

    return Repaginator.paginateResults(pgCrit, resultSharings, resultSharings.size());
  }

  @Override
  public ISearchResults<RecordGroupSharing>
      listPublishedRecordsOwnedByUserOrGroupMembersPlusRecordsPublishedByUser(
          User u, PaginationCriteria<RecordGroupSharing> pcg) {
    Set<Group> usersGroups = u.getGroups();
    List<Group> groupsWhereUserIsPi = new ArrayList<>();
    List<Long> membersOfUsersGroups = new ArrayList<>();
    for (Group userGroup : usersGroups) {
      if (u.hasRoleInGroup(userGroup, RoleInGroup.PI)) {
        groupsWhereUserIsPi.add(userGroup);
      }
    }
    for (Group userGroup : groupsWhereUserIsPi) {
      for (User aUser : userGroup.getMembers()) {
        membersOfUsersGroups.add(aUser.getId());
      }
    }
    ISearchResults<RecordGroupSharing> sharedForUser =
        groupshareRecordDao.listPublishedRecordsOwnedByUserOrGroupMembersPlusRecordsPublishedByUser(
            u, pcg, membersOfUsersGroups);
    populateSharingPermissionType(sharedForUser.getResults());
    return sharedForUser;
  }

  @Override
  public ISearchResults<RecordGroupSharing> listUserRecordsPublished(
      User u, PaginationCriteria<RecordGroupSharing> pcg) {
    ISearchResults<RecordGroupSharing> sharedForUser =
        groupshareRecordDao.listUserRecordsPublished(u, pcg);
    populateSharingPermissionType(sharedForUser.getResults());
    return sharedForUser;
  }

  @Override
  public ISearchResults<RecordGroupSharing> listAllPublishedRecords(
      PaginationCriteria<RecordGroupSharing> pcg) {
    ISearchResults<RecordGroupSharing> rc = groupshareRecordDao.listAllPublishedRecords(pcg);
    populateSharingPermissionType(rc.getResults());
    return rc;
  }

  @Override
  public ISearchResults<RecordGroupSharing> listAllPublishedRecordsForInternet(
      PaginationCriteria<RecordGroupSharing> pagCrit) {
    PropertyAudience publishers =
        systemPropertyPermissionManager.getPropertyAudience(
            SystemPropertyName.PUBLIC_SHARING.getPropertyName());
    if (publishers.isNobody()) {
      return SearchResultsImpl.emptyResult(pagCrit);
    }
    return groupshareRecordDao.listAllPublishedRecordsForInternet(
        pagCrit,
        publishers.allowedByDefault() ? null : publishers.allowingCommunityIds(),
        publishers.denyingCommunityIds());
  }

  @Override
  public ISearchResults<RecordGroupSharing> listAllRecordsPublishedByMembersOfAdminsCommunities(
      PaginationCriteria<RecordGroupSharing> pcg, User commAdmin) {
    List<Community> communitiesManagedBy =
        communityService.listCommunitiesForAdmin(commAdmin.getId());
    ISearchResults<RecordGroupSharing> rc =
        groupshareRecordDao.listAllRecordsPublishedByCommunityMembers(pcg, communitiesManagedBy);
    populateSharingPermissionType(rc.getResults());
    return rc;
  }

  @Override
  public List<RecordGroupSharing> getSharedRecordsForUserAndGroup(User user, Group group) {
    List<RecordGroupSharing> shared =
        groupshareRecordDao.getRecordsSharedByUserToGroup(user, group);
    populateSharingPermissionType(shared);
    return shared;
  }

  @Override
  public List<BaseRecord> getTemplatesSharedWithUser(User u) {
    return groupshareRecordDao.getSharedTemplatesWithUser(u);
  }

  @Override
  public List<RecordGroupSharing> getRecordSharingInfo(Long recordId) {
    List<RecordGroupSharing> sharingList =
        groupshareRecordDao.getRecordGroupSharingsForRecord(recordId);
    populateSharingPermissionType(sharingList);
    return sharingList;
  }

  private void populateSharingPermissionType(List<RecordGroupSharing> sharingList) {
    for (RecordGroupSharing rgs : sharingList) {
      AbstractUserOrGroupImpl sharee = rgs.getSharee();
      BaseRecord record = rgs.getShared();
      ConstraintBasedPermission cbp =
          permissnUtils.findBy(
              sharee.getPermissions(),
              PermissionDomain.RECORD,
              new IdConstraint(record.getId()),
              TransformerUtils.toList(PermissionType.WRITE, PermissionType.READ));
      rgs.setPermType(cbp.getActions().iterator().next());
    }
  }

  @Override
  public ServiceOperationResult<List<RecordGroupSharing>> shareRecord(
      User subject, Long recordToShareId, ShareConfigElement[] sharingConfigs)
      throws IllegalAddChildOperation {

    BaseRecord recordOrNotebook = getRecordOrNotebook(recordToShareId);
    if (recordOrNotebook.isMediaRecord()) {
      throw new AuthorizationException(
          messages.getMessage(
              "sharing.errors.unsupportedRecordType",
              new Object[] {
                recordOrNotebook.getGlobalIdentifier(),
                ListFormatUtils.formatList(
                    List.of(
                        messages.getMessage("record.types.notebooks"),
                        messages.getMessage("record.types.documents"),
                        messages.getMessage("record.types.snippets")),
                    ListFormatter.Type.OR)
              }));
    }
    if (recordOrNotebook.isFolder() && !recordOrNotebook.isNotebook()) {
      throw new AuthorizationException(
          messages.getMessage(
              "sharing.errors.folderUnsupported", new Object[] {recordOrNotebook.getName()}));
    }
    boolean piSharingOnlyWithAnyonymous = false;
    // we dont mix sharing and publishing in the same 'share' action
    boolean publishing =
        sharingConfigs[0].getUserId() != null
            && userManager.get(sharingConfigs[0].getUserId()).hasRole(Role.ANONYMOUS_ROLE);

    if (sharingConfigs.length == 1) {
      piSharingOnlyWithAnyonymous = subject.hasRole(Role.PI_ROLE) && publishing;
    }
    if (!piSharingOnlyWithAnyonymous && !subject.isOwnerOfRecord(recordOrNotebook)) {
      throw new AuthorizationException(
          "Only document owner can share " + recordOrNotebook.getName());
    }

    List<RecordGroupSharing> shared =
        doRecordOrNotebookShare(subject, recordOrNotebook, sharingConfigs, true, rgs -> false);
    // don't notify if autoshare is set
    // we dont mix sharing and publishing in the same 'share' action
    if (!shared.isEmpty() && !isAutoshare(sharingConfigs) && !publishing) {
      NotificationConfig cfg =
          NotificationConfig.builder()
              .notificationType(NOTIFICATION_DOCUMENT_SHARED)
              .policyOverride(ALWAYS_NOTIFY)
              .recordAuthorisationRequired(true)
              .notificationTargetsOverride(getSharedToNotify(shared))
              .broadcast(true)
              .build();

      commMgr.notify(
          subject, recordOrNotebook, cfg, createSharingMessage(subject, recordOrNotebook));
    }
    return new ServiceOperationResult<>(shared, !shared.isEmpty());
  }

  private String createSharingMessage(User subject, BaseRecord recordOrNotebook) {
    return messages.getMessage(
        "sharing.notification.sharedByUser",
        new Object[] {escapeHtml4(recordOrNotebook.getName()), subject.getUsername()});
  }

  // looks at 1st config element to see if it is autoshare context.
  private boolean isAutoshare(ShareConfigElement[] sharingConfigs) {
    if (sharingConfigs.length == 0 || sharingConfigs[0] == null) {
      return false;
    }
    return sharingConfigs[0].isAutoshare();
  }

  @Override
  public void unshareRecord(
      User unsharing, Long recordToUnshareId, ShareConfigElement[] groupIdsToUnshareWith)
      throws IllegalAddChildOperation {
    unshareAndListRemoved(unsharing, recordToUnshareId, groupIdsToUnshareWith, rgs -> false);
  }

  private List<RecordGroupSharing> unshareAndListRemoved(
      User unsharing,
      Long recordToUnshareId,
      ShareConfigElement[] groupIdsToUnshareWith,
      Predicate<RecordGroupSharing> keepEntryShare) {
    BaseRecord recordOrNotebook = getRecordOrNotebook(recordToUnshareId);
    List<RecordGroupSharing> unshared =
        doRecordOrNotebookShare(
            unsharing, recordOrNotebook, groupIdsToUnshareWith, false, keepEntryShare);
    if (!unshared.isEmpty() && !isAutoshare(groupIdsToUnshareWith)) {
      NotificationConfig cfg =
          NotificationConfig.builder()
              .notificationType(NOTIFICATION_DOCUMENT_UNSHARED)
              .broadcast(true)
              .policyOverride(ALWAYS_NOTIFY)
              .notificationTargetsOverride(getUnsharedToNotify(unshared))
              .recordAuthorisationRequired(false)
              .build();
      commMgr.notify(
          unsharing, recordOrNotebook, cfg, createUnsharingMsg(unsharing, recordOrNotebook));
    }
    return unshared;
  }

  @Override
  public List<RecordGroupSharing> getIndividualSharesWithUser(User sharee) {
    return groupshareRecordDao.getIndividualSharesWithUser(sharee.getId());
  }

  @Override
  public boolean revokeIndividualShare(RecordGroupSharing share, boolean notifySharee) {
    return revokeIndividualShare(share, notifySharee, rgs -> false);
  }

  @Override
  public boolean revokeIndividualShare(
      RecordGroupSharing share,
      boolean notifySharee,
      Predicate<RecordGroupSharing> keepEntryShare) {
    AbstractUserOrGroupImpl sharee = share.getSharee();
    BaseRecord shared = share.getShared();
    if (!sharee.isUser()
        || sharee.asUser().hasRole(Role.ANONYMOUS_ROLE)
        || groupshareRecordDao
            .findByRecordAndUserOrGroup(sharee.getId(), shared.getId())
            .isEmpty()) {
      return false;
    }
    ConstraintBasedPermission perm =
        permissnUtils.findBy(
            sharee.getPermissions(), PermissionDomain.RECORD, new IdConstraint(shared.getId()));
    // without the sharee's record permission, the record's access list may still grant the share
    PermissionType operation =
        perm != null && !perm.getActions().isEmpty()
            ? perm.getActions().iterator().next()
            : share.getPermType();
    if (operation == null) {
      log.warn(
          "Share [{}] of record [{}] has no permission to revoke", share.getId(), shared.getId());
      return false;
    }
    User unsharer = resolveUnsharer(share);
    if (unsharer == null) {
      log.warn("Neither sharer nor owner may unshare record [{}]", shared.getId());
      return false;
    }
    ShareConfigElement config = new ShareConfigElement(share, operation.toString());
    config.setAutoshare(!notifySharee);
    List<RecordGroupSharing> removed =
        unshareAndListRemoved(
            unsharer, shared.getId(), new ShareConfigElement[] {config}, keepEntryShare);
    Object principal = SecurityUtils.getSubject().getPrincipal();
    User initiator = principal == null ? unsharer : userDao.getUserByUsername(principal.toString());
    removed.forEach(
        rgs -> auditService.notify(new GenericEvent(initiator, rgs, AuditAction.UNSHARE)));
    return !removed.isEmpty();
  }

  // the user who made the share while they may still unshare it, otherwise the owner
  User resolveUnsharer(RecordGroupSharing share) {
    BaseRecord shared = share.getShared();
    User sharedBy = share.getSharedBy();
    if (sharedBy != null && !sharedBy.equals(share.getSharee()) && mayUnshare(shared, sharedBy)) {
      return sharedBy;
    }
    return mayUnshare(shared, shared.getOwner()) ? shared.getOwner() : null;
  }

  // mirrors assertHasSharePermission for an unshare
  private boolean mayUnshare(BaseRecord docOrNotebook, User user) {
    if (!docOrNotebook.isStructuredDocument() && !docOrNotebook.isNotebook()) {
      return true;
    }
    return permissnUtils.isPermitted(docOrNotebook, PermissionType.SHARE, user)
        || permissnUtils.isPermitted(docOrNotebook, PermissionType.DELETE, user);
  }

  private String createUnsharingMsg(User unsharing, BaseRecord recordOrNotebook) {
    return String.format(
        "%s stopped sharing %s (%s)",
        unsharing.getUsername(),
        escapeHtml4(recordOrNotebook.getName()),
        recordOrNotebook.getGlobalIdentifier());
  }

  // gets those users affected by unshare who can no longer see the document
  private Set<User> getSharedToNotify(List<RecordGroupSharing> shared) {
    return doGetUsersToNotify(shared, g -> Collections.emptySet());
  }

  // gets those users affected by unshare who can no longer see the document
  private Set<User> getUnsharedToNotify(List<RecordGroupSharing> unshared) {
    Function<Group, Set<User>> modulator = Group::getMembersWithDefaultViewAllPermissions;
    return doGetUsersToNotify(unshared, modulator);
  }

  private Set<User> doGetUsersToNotify(
      List<RecordGroupSharing> shareDelta, Function<Group, Set<User>> userModulator) {
    Set<User> toNotify = new HashSet<>();
    Set<AbstractUserOrGroupImpl> inputToNotify =
        shareDelta.stream().map(RecordGroupSharing::getSharee).collect(toSet());
    for (AbstractUserOrGroupImpl aug : inputToNotify) {
      if (aug.isUser()) {
        toNotify.add((User) aug);
      } else {
        Group grp = (Group) aug;
        Set<User> allMembers = new HashSet<>(grp.getMembers());
        allMembers.removeAll(userModulator.apply(grp));
        toNotify.addAll(allMembers);
      }
    }
    return toNotify;
  }

  // As currently implemented, as well as correctly handling a change in
  // permissions, this method needs to deal with resolving defect
  // https://researchspace.atlassian.net/browse/RSDEV-863
  // We must ensure that permissions are correctly updated and removed
  // to ensure that users do not have both READ and WRITE permissions
  // for the same document simultaneously.
  @Override
  public ErrorList updatePermissionForRecord(Long recordGroupSharing, String action, String uname) {
    RecordGroupSharing rgs = get(recordGroupSharing);
    if (!permissnUtils.isPermitted(
        rgs.getShared(), PermissionType.SHARE, userDao.getUserByUsername(uname))) {
      throw new AuthorizationException(
          messages.getMessage(
              "errors.authorization.failure.changeSharePermission",
              new Object[] {uname, rgs.getShared().getId()}));
    }
    PermissionType type = permissnUtils.createFromString(action);

    AbstractUserOrGroupImpl userOrGroup = rgs.getSharee();
    Long sharedDocId = rgs.getShared().getId();

    // Find all the permissions that relate to the document that we
    // want to change the access permissions for.
    Set<ConstraintBasedPermission> permsToUpdate =
        userOrGroup.getPermissions().stream()
            .filter(
                p ->
                    null != ((ConstraintBasedPermission) p).getIdConstraint()
                        && ((ConstraintBasedPermission) p)
                            .getIdConstraint()
                            .getId()
                            .contains(sharedDocId))
            .map(ConstraintBasedPermission.class::cast)
            .collect(Collectors.toSet());

    if (!permsToUpdate.isEmpty()) {
      List<ACLElement> removedAcls = new ArrayList<>();
      // Remove each of the permissions that needs updating - i.e. when changing
      // the permission of a doc from read to write.  Due to
      // https://researchspace.atlassian.net/browse/RSDEV-863
      // and the way that permissions are handled by the permissionHandler on the
      // user we need to deal separately with each document listed in the permission.
      for (ConstraintBasedPermission p : permsToUpdate) {
        // First of all, simply remove that permission.
        Set<Long> originalIds = p.getIdConstraint().getId();
        userOrGroup.removePermission(p);
        removedAcls.add(toACLElement(userOrGroup, p));

        // If the permission applies to multiple documents, then we
        // must also remove a single-document version of that permission
        // for the document that we're currently interested in, in case
        // that exists on the user, and then restore the permission for the
        // other documents.
        if (originalIds.size() > 1) {
          IdConstraint newConstraint = new IdConstraint(sharedDocId);
          p.setIdConstraint(newConstraint);
          userOrGroup.removePermission(p);

          // Add the permissions one at a time, as this is how they
          // should be stored on the user
          for (Long originalId : originalIds) {
            if (!sharedDocId.equals(originalId)) {
              newConstraint = new IdConstraint(originalId);
              p.setIdConstraint(newConstraint);
              userOrGroup.addPermission(p);
            }
          }
        }
      }

      // Now add the new permission for the action being performed.
      ConstraintBasedPermission permToAdd =
          perFactory.createIdPermission(PermissionDomain.RECORD, type, sharedDocId);
      userOrGroup.addPermission(permToAdd);
      updateACL(rgs.getShared(), removedAcls, List.of(toACLElement(userOrGroup, permToAdd)));

      saveUserOrGroup(userOrGroup);
      // forces other group members to refresh cache
      log.info("Notifying {} to refresh permissions cache ", userOrGroup.getUniqueName());
      permissnUtils.notifyUserOrGroupToRefreshCache(userOrGroup);
      permissnUtils.refreshCacheIfNotified();
      return null;
    } else {
      ErrorList el = new ErrorList();
      el.addErrorMsg(messages.getMessage("groups.sharing.errors.updatePermission"));
      return el;
    }
  }

  @Override
  public void updateSharedStatusOfRecords(Collection<? extends BaseRecord> records, User subject) {

    List<Long> recordIds =
        records.stream().map(new ObjectToIdPropertyTransformer()).collect(Collectors.toList());
    List<Long> sharedIds = groupshareRecordDao.findSharedRecords(recordIds);

    for (BaseRecord record : records) {
      if (sharedIds.contains(record.getId())) {
        record.setSharedStatus(SharedStatus.SHARED);
      } else {
        record.setSharedStatus(SharedStatus.UNSHARED);
      }
    }
  }

  @Override
  public List<ShareRecordMessageOrRequestDTO> getSharedRecordRequestsByUserId(Long userId) {

    List<ShareRecordMessageOrRequest> requests =
        communicationDao.getShareRecordRequestsByUserId(userId);
    List<ShareRecordMessageOrRequestDTO> results = new ArrayList<>();
    for (ShareRecordMessageOrRequest request : requests) {
      if (request.getStatus().equals(CommunicationStatus.NEW)) {
        ShareRecordMessageOrRequestDTO dto =
            new ShareRecordMessageOrRequestDTO(
                request.getId(),
                request.getRecord(),
                request.getTarget().getEmail(),
                request.getPermission());
        results.add(dto);
      }
    }
    return results;
  }

  /**
   * Helper method with common code param share
   *
   * @param subject
   * @param recordOrNotebook
   * @param groupShareCfgs
   * @param share true= sharing, false = unsharing
   * @param keepEntryShare when unsharing a notebook, the separately shared entries to keep shared
   * @return a list of created/removed recordGroupSharings
   * @throws IllegalAddChildOperation
   */
  private List<RecordGroupSharing> doRecordOrNotebookShare(
      User subject,
      BaseRecord recordOrNotebook,
      ShareConfigElement[] groupShareCfgs,
      boolean share,
      Predicate<RecordGroupSharing> keepEntryShare)
      throws IllegalAddChildOperation {

    List<RecordGroupSharing> sharees = new ArrayList<>();

    // iterate over the groups/users we're going to share with:
    for (ShareConfigElement grpShareCfg : groupShareCfgs) {

      // user or group we are sharing with
      AbstractUserOrGroupImpl userOrGroup = getUserOrGroupToShareWith(grpShareCfg);

      // determine if already shared
      boolean isAlreadyShared = calculateIfAlreadyShared(userOrGroup, recordOrNotebook, subject);
      // skip if attempting to share an already-shared record, or unshare a record that is not
      // shared
      if (share && isAlreadyShared || !share && !isAlreadyShared) {
        log.warn(
            " Doc [{}] will not be shared with [{}] as is already shared",
            recordOrNotebook.getId(),
            userOrGroup.getDisplayName());
        continue;
      }

      doSharing(
              subject,
              grpShareCfg,
              share,
              recordOrNotebook,
              userOrGroup,
              isAlreadyShared,
              keepEntryShare)
          .stream()
          .forEach(sharees::add);
    }

    return sharees;
  }

  /**
   * @param grpShareCfg
   * @return
   */
  private AbstractUserOrGroupImpl getUserOrGroupToShareWith(ShareConfigElement grpShareCfg) {
    AbstractUserOrGroupImpl userOrGroup = null;
    if (grpShareCfg.getGroupid() != null) {
      userOrGroup = grpDao.get(grpShareCfg.getGroupid());
    } else if (grpShareCfg.getUserId() != null) {
      userOrGroup = userDao.get(grpShareCfg.getUserId());
    } else {
      throw new IllegalStateException();
    }
    return userOrGroup;
  }

  /**
   * @param subject
   * @param groupShareCfg
   * @param share
   * @param docOrNotebook
   * @param toShareWith
   * @param isAlreadyShared
   * @return list of created/removed RecordGroupSharing entries; when sharing, this will be just one
   *     entry, when unsharing could be more than one e.g. if unsharing a notebook with entries that
   *     were shared separately;
   * @throws IllegalAddChildOperation
   */
  private List<RecordGroupSharing> doSharing(
      User subject,
      ShareConfigElement groupShareCfg,
      boolean share,
      BaseRecord docOrNotebook,
      AbstractUserOrGroupImpl toShareWith,
      boolean isAlreadyShared,
      Predicate<RecordGroupSharing> keepEntryShare)
      throws IllegalAddChildOperation {

    String usernameInSession = SecurityUtils.getSubject().getPrincipal().toString();
    User userInSession = userDao.getUserByUsername(usernameInSession);
    boolean isGroupShare = toShareWith.isGroup();

    if (isGroupShare) {
      assertCanDoSharingWithGroup(subject, share, docOrNotebook, toShareWith, userInSession);
    } else {
      assertCanDoSharingWithUser(subject, share, docOrNotebook, toShareWith, userInSession);
    }

    /* unshare operation handled by a separate method */
    if (!share) {
      log.info("Unsharing doc [{}] with [{}]", docOrNotebook.getId(), toShareWith.getDisplayName());
      return doUnshare(subject, groupShareCfg, docOrNotebook, toShareWith, keepEntryShare);
    }

    log.info("Sharing doc [{}] with [{}]", docOrNotebook.getId(), toShareWith.getDisplayName());

    /* calculate target folder for this doSharing run; target folder may be specified by the user
     * when sharing with group, otherwise defaults to top-level of individual/group share folder */
    Folder selectedTargetFolder = null;
    boolean isShareWithAnonyomusUser = false;
    if (isGroupShare) {
      checkUserCanShareWithGroup(subject, toShareWith.asGroup());
      selectedTargetFolder =
          getGroupShareTargetFolder(subject, groupShareCfg, docOrNotebook, toShareWith);
    } else {
      User user = initUserAndCheckUserCanShareWithOtherUser(subject, toShareWith.getId());
      if (user.hasRole(Role.ANONYMOUS_ROLE)) {
        isShareWithAnonyomusUser = true;
      } else {
        selectedTargetFolder = getTopLevelSharingFolder(subject, toShareWith, user, docOrNotebook);
      }
    }

    /* actual share operation - saving RecordGroupSharing entity */
    RecordGroupSharing rgs = null;
    List<ACLElement> addedAcls = new ArrayList<>();
    if (!isAlreadyShared) {
      // sharing record and adding permissions for user or group
      rgs = new RecordGroupSharing(toShareWith, docOrNotebook);
      rgs.setPublicationSummary(groupShareCfg.getPublicationSummary());
      rgs.setDisplayContactDetails(groupShareCfg.isDisplayContactDetails());
      rgs.setPublishOnInternet(groupShareCfg.isPublishOnInternet());
      rgs.setSharedBy(userInSession);
      if (selectedTargetFolder != null && selectedTargetFolder.isNotebook()) {
        // when sharing into notebook, we only share once
        if (docOrNotebook.getParentNotebooks().contains(selectedTargetFolder)) {
          return Collections.emptyList();
        }
        rgs.setTargetFolder(selectedTargetFolder);
      }
      rgs = groupshareRecordDao.save(rgs);
      PermissionType permType = permissnUtils.createFromString(groupShareCfg.getOperation());
      rgs.setPermType(permType);
      toShareWith.addPermission(
          permFac.createIdPermission(PermissionDomain.RECORD, permType, docOrNotebook.getId()));
      saveUserOrGroup(toShareWith);
      permissnUtils.refreshCache();
      ConstraintBasedPermission perm =
          new ConstraintBasedPermission(PermissionDomain.RECORD, permType);
      addedAcls.add(new ACLElement(toShareWith.getUniqueName(), perm));
      if (docOrNotebook.isSnippet()) {
        addedAcls.add(
            new ACLElement(
                toShareWith.getUniqueName(),
                new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.COPY)));
      }
      updateOwnACL(docOrNotebook, List.of(), addedAcls);
      log.info("Added RGS for doc [{}] and [{}]", docOrNotebook.getId(), toShareWith);
    }
    if (docOrNotebook.isTemplate()) {
      setPermissionsOnAttachmentsInSharedTemplates(docOrNotebook, toShareWith, isAlreadyShared);
    }
    if (isShareWithAnonyomusUser) {
      saveRecordOrFolder(docOrNotebook);
    }

    /* adding shared item into shared folder */
    boolean contentGotNewAcl = false;
    if (selectedTargetFolder != null) {
      ACLPropagationPolicy aclPolicy = ACLPropagationPolicy.DEFAULT_POLICY;
      if (selectedTargetFolder.isNotebook()) {
        aclPolicy = ACLPropagationPolicy.SHARE_INTO_NOTEBOOK_POLICY;
      }
      boolean wasInTarget = docOrNotebook.getParentFolders().contains(selectedTargetFolder);
      folderMgr.addChild(selectedTargetFolder.getId(), docOrNotebook, subject, aclPolicy);
      // true when addChild's walk already gave the content the new ACL
      contentGotNewAcl =
          aclPolicy.propagatesToDescendants()
              && !wasInTarget
              && docOrNotebook.getParentFolders().contains(selectedTargetFolder);
      log.info(
          "Added RTF for doc [{}] and folder [{}]",
          docOrNotebook.getId(),
          selectedTargetFolder.getId());
    }
    if (!contentGotNewAcl) {
      updateACLOfContent(docOrNotebook, List.of(), addedAcls);
    }

    return List.of(rgs);
  }

  private Folder getGroupShareTargetFolder(
      User subject,
      ShareConfigElement groupShareCfg,
      BaseRecord docOrNotebook,
      AbstractUserOrGroupImpl targetGroup) {

    Long folderToShareIntoId = groupShareCfg.getGroupFolderId();
    Folder topLevelSharingFolder =
        getTopLevelSharingFolder(subject, targetGroup, null, docOrNotebook);

    /* if no target folder provided, share into top level */
    if (folderToShareIntoId == null) {
      return topLevelSharingFolder;
    }

    Folder targetFolder = folderDao.get(folderToShareIntoId);
    if (targetFolder.getShortestPathToParent(topLevelSharingFolder).isEmpty()) {
      log.warn(
          "Folder to share into ({}, id {}), is not the correct folder for this group "
              + "folder {}, using group folder",
          targetFolder.getName(),
          targetFolder.getId(),
          topLevelSharingFolder.getId());
      targetFolder = topLevelSharingFolder;
    }
    // can only share to notebooks that were shared with "write" permission
    if (targetFolder.isNotebook()) {
      assertUserHasWritePermission(subject, targetFolder);
      if (targetFolder.getOwner().equals(docOrNotebook.getOwner())) {
        throw new IllegalAddChildOperation(
            "can't share document with id " + docOrNotebook.getId() + " into own notebook");
      }
    }
    return targetFolder;
  }

  private void assertCanDoSharingWithUser(
      User subject,
      boolean share,
      BaseRecord docOrNotebook,
      AbstractUserOrGroupImpl toShareWith,
      User userInSession) {

    boolean sysAdminUnsharingAPublicLink = false;
    boolean communityAdminUnsharingACommunityMemberPublication = false;
    if (((User) toShareWith).hasRole(Role.ANONYMOUS_ROLE) && (userInSession.hasSysadminRole())) {
      sysAdminUnsharingAPublicLink = true;
    } else if (((User) toShareWith).hasRole(Role.ANONYMOUS_ROLE) && userInSession.hasAdminRole()) {
      List<Community> communitiesManagedByAdmin =
          communityService.listCommunitiesForAdmin(userInSession.getId());
      RecordGroupSharing publication =
          groupshareRecordDao.getRecordGroupSharingsForRecord(docOrNotebook.getId()).stream()
              .filter(f -> f.getPublicLink() != null)
              .findFirst()
              .get();
      List<Community> publisherCommunities =
          communityService.listCommunitiesForUser(publication.getSharedBy().getId());
      Set<Community> inCommon =
          communitiesManagedByAdmin.stream()
              .distinct()
              .filter(publisherCommunities::contains)
              .collect(Collectors.toSet());
      if (!inCommon.isEmpty()) {
        communityAdminUnsharingACommunityMemberPublication = true;
      }
    }

    // Checking if the user in session is the target, or if its admin unsharing
    // in these cases we don't need to check permissions.
    if (!userInSession.getUsername().equals(toShareWith.asUser().getUsername())
        && !sysAdminUnsharingAPublicLink
        && !communityAdminUnsharingACommunityMemberPublication) {
      assertHasSharePermission(subject, docOrNotebook, share);
    }
  }

  private void assertCanDoSharingWithGroup(
      User subject,
      boolean share,
      BaseRecord docOrNotebook,
      AbstractUserOrGroupImpl toShareWith,
      User userInSession) {

    boolean isLabAdminWithViewAll =
        toShareWith.asGroup().getLabAdminsWithViewAllPermission().contains(userInSession);
    boolean isCommAdmin = false;
    // community might be null for collaboration groups
    if (!toShareWith.asGroup().isCollaborationGroup()
        && toShareWith.asGroup().getCommunity() != null) {
      isCommAdmin = toShareWith.asGroup().getCommunity().getAdmins().contains(userInSession);
    }

    if (!isLabAdminWithViewAll && !isCommAdmin && !userInSession.hasSysadminRole()) {
      assertHasSharePermission(subject, docOrNotebook, share);
    }
  }

  private void assertUserHasWritePermission(User subject, Folder toShareInto) {
    boolean canWriteToSharedFolder =
        permissnUtils.isPermitted(toShareInto, PermissionType.WRITE, subject);
    if (!canWriteToSharedFolder) {
      throw new AuthorizationException(
          subject.getFullName() + " made unauthorised attempt to share a record");
    }
  }

  private void setPermissionsOnAttachmentsInSharedTemplates(
      BaseRecord documentOrNotebook, AbstractUserOrGroupImpl toShareWith, boolean isAlreadyShared) {
    for (Field field : documentOrNotebook.asStrucDoc().getFields()) {
      for (FieldAttachment attachment : field.getLinkedMediaFiles()) {
        EcatMediaFile emf = attachment.getMediaFile();
        ConstraintBasedPermission readPerm =
            new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.READ);
        boolean needToSave = false;
        /* if this group isn't already shared with this record */
        if (!isAlreadyShared) {
          boolean added =
              emf.getSharingACL()
                  .addACLElement(new ACLElement(toShareWith.getUniqueName(), readPerm));
          if (added && !needToSave) {
            needToSave = true;
          }
        }
        // just save if there is at least 1 new ACL to add.
        if (needToSave) {
          recordDao.save(emf);
        }
      }
    }
  }

  /**
   * @param subject
   * @param groupShareCfg
   * @param docOrNotebook
   * @param toUnshareWith
   * @return list of the deleted RecordGroupSharing entries; may be more than 1 for a single unshare
   *     action, e.g. when unsharing a notebook with separately shared entries;
   */
  private List<RecordGroupSharing> doUnshare(
      User subject,
      ShareConfigElement groupShareCfg,
      BaseRecord docOrNotebook,
      AbstractUserOrGroupImpl toUnshareWith,
      Predicate<RecordGroupSharing> keepEntryShare) {

    List<RecordGroupSharing> unshared = new ArrayList<>();
    List<BaseRecord> keptEntries = new ArrayList<>();
    List<BaseRecord> originalItemsToUnshare = TransformerUtils.toList(docOrNotebook);
    // there may be more items to unshare, e.g. shared entries of a shared notebook
    List<BaseRecord> otherItemsToUnshare = new ArrayList<>();
    if (toUnshareWith.isGroup()
        || (toUnshareWith.isUser() && !toUnshareWith.asUser().hasRole(Role.ANONYMOUS_ROLE))) {
      // populate entries of a notebook for unshare but not for unpublish
      otherItemsToUnshare = addOtherItemsToUnshare(docOrNotebook, toUnshareWith);
    }

    // probably best to put entries at front of list, so these are deleted first.
    otherItemsToUnshare.addAll(originalItemsToUnshare);
    // looked up before any ACL change: an entry keeps the access its notebooks still share
    List<RecordGroupSharing> keptNotebookShares = new ArrayList<>();
    if (toUnshareWith.isUser()
        && !toUnshareWith.asUser().hasRole(Role.ANONYMOUS_ROLE)
        && !docOrNotebook.isNotebook()) {
      for (Notebook notebook : docOrNotebook.getParentNotebooks()) {
        groupshareRecordDao
            .findByRecordAndUserOrGroup(toUnshareWith.getId(), notebook.getId())
            .ifPresent(keptNotebookShares::add);
      }
    }
    for (BaseRecord toUnshare : otherItemsToUnshare) {
      Optional<RecordGroupSharing> rgsToDelete =
          groupshareRecordDao.findByRecordAndUserOrGroup(toUnshareWith.getId(), toUnshare.getId());
      if (!toUnshare.equals(docOrNotebook)
          && rgsToDelete.isPresent()
          && keepEntryShare.test(rgsToDelete.get())) {
        keptEntries.add(toUnshare);
        continue;
      }
      if (rgsToDelete.isPresent()) {
        unshared.add(rgsToDelete.get());
        groupshareRecordDao.removeRecordFromGroupShare(toUnshareWith.getId(), toUnshare.getId());
      }
      PermissionType permType =
          toUnshare.equals(docOrNotebook)
              ? permissnUtils.createFromString(groupShareCfg.getOperation())
              : getEntryPermissionType(groupShareCfg, toUnshareWith, toUnshare);
      toUnshareWith.removePermission(
          permFac.createIdPermission(PermissionDomain.RECORD, permType, toUnshare.getId()));
      saveUserOrGroup(toUnshareWith);
      permissnUtils.refreshCache();
      // the sharee's cached Shiro authorisation still grants RECORD:READ on the
      // unshared record; notify them so their next permission-checked request
      // refreshes the cache (refreshCacheIfNotified) instead of serving the
      // stale grant until restart
      permissnUtils.notifyUserOrGroupToRefreshCache(toUnshareWith);

      // looked up before any ACL change: its queries flush, so changes would be written twice
      Folder sharedTopLevelFolder = null;
      if (toUnshareWith.isUser()) {
        User user = toUnshareWith.asUser();
        Folder userSharedFolder = folderDao.getUserSharedFolder(user);
        if (userSharedFolder != null) {
          sharedTopLevelFolder =
              findIndividualSharedFolder(toUnshare, user, rgsToDelete, subject, docOrNotebook);
        }
      } else {
        sharedTopLevelFolder =
            getTopLevelSharingFolder(subject, toUnshareWith, null, docOrNotebook);
      }

      RSPath path = toUnshare.getShortestPathToParent(sharedTopLevelFolder);
      Optional<Folder> sharedParent = path.getImmediateParentOf(toUnshare);

      List<ACLElement> removed = new ArrayList<>();
      if (toUnshareWith.isUser() && toUnshare.isNotebook()) {
        RecordSharingACL acl = toUnshare.getSharingACL();
        removed.addAll(acl.removeACLsforUserOrGroup(toUnshareWith));
      } else {
        ConstraintBasedPermission perm =
            new ConstraintBasedPermission(PermissionDomain.RECORD, permType);
        removed.add(new ACLElement(toUnshareWith.getUniqueName(), perm));
        if (toUnshare.isSnippet()) {
          ConstraintBasedPermission copyPerm =
              new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.COPY);
          removed.add(new ACLElement(toUnshareWith.getUniqueName(), copyPerm));
        }
      }

      // now we remove this shared item from its location in user's/group shared folder
      if (sharedParent.isPresent()) {
        // the folder's ACL leaves the content in the same walk as the sharee's
        removed.addAll(
            ACLPropagationPolicy.DEFAULT_POLICY.aclsRemovedFromDescendants(
                sharedParent.get(), toUnshare));
        folderMgr.removeBaseRecordFromFolder(
            toUnshare, sharedParent.get().getId(), ACLPropagationPolicy.NULL_POLICY);
        log.info(
            "Removed RTF for doc [{}] and folder [{}]",
            docOrNotebook.getId(),
            sharedParent.get().getId());
      }
      updateACL(toUnshare, removed, List.of());
    }
    // a kept entry share lost its access entry with the notebook's
    for (BaseRecord entry : keptEntries) {
      ConstraintBasedPermission own =
          permissnUtils.findBy(
              toUnshareWith.getPermissions(),
              PermissionDomain.RECORD,
              new IdConstraint(entry.getId()));
      if (own != null) {
        updateACL(entry, List.of(), List.of(toACLElement(toUnshareWith, own)));
      }
    }
    // the entry's access entry was also the one its still-shared notebook gave it; the share's
    // permission type is transient, so the sharee's stored notebook permission gives the grant
    List<ACLElement> fromNotebooks =
        keptNotebookShares.stream()
            .map(
                rgs ->
                    permissnUtils.findBy(
                        toUnshareWith.getPermissions(),
                        PermissionDomain.RECORD,
                        new IdConstraint(rgs.getShared().getId())))
            .filter(Objects::nonNull)
            .map(perm -> toACLElement(toUnshareWith, perm))
            .collect(Collectors.toList());
    if (!fromNotebooks.isEmpty()) {
      updateACL(docOrNotebook, List.of(), fromNotebooks);
    }
    return unshared;
  }

  // The item is linked in the folder of the user who shared it, who may not be the subject (for
  // example the sharee removing a share). Looks the folder up and never creates one.
  private Folder findIndividualSharedFolder(
      BaseRecord item,
      User sharee,
      Optional<RecordGroupSharing> share,
      User subject,
      BaseRecord docOrNotebook) {
    Set<User> sharers = new LinkedHashSet<>();
    share.map(RecordGroupSharing::getSharedBy).ifPresent(sharers::add);
    sharers.add(item.getOwner());
    sharers.add(subject);
    sharers.remove(sharee);
    for (User sharer : sharers) {
      Folder folder = folderDao.getIndividualSharedFolderForUsers(sharer, sharee, docOrNotebook);
      if (folder != null && item.getParentFolders().contains(folder)) {
        return folder;
      }
    }
    return null;
  }

  // a separately shared notebook entry may have been shared with another permission
  private PermissionType getEntryPermissionType(
      ShareConfigElement groupShareCfg, AbstractUserOrGroupImpl sharee, BaseRecord entry) {
    ConstraintBasedPermission own =
        permissnUtils.findBy(
            sharee.getPermissions(), PermissionDomain.RECORD, new IdConstraint(entry.getId()));
    if (own != null && !own.getActions().isEmpty()) {
      return own.getActions().iterator().next();
    }
    return permissnUtils.createFromString(groupShareCfg.getOperation());
  }

  /**
   * @param documentOrNotebook
   * @param toShareWith
   * @return
   */
  private List<BaseRecord> addOtherItemsToUnshare(
      BaseRecord documentOrNotebook, AbstractUserOrGroupImpl toShareWith) {
    List<BaseRecord> rc = new ArrayList<>();
    // if we're not a notebook, we just return an empty list
    if (!documentOrNotebook.isNotebook()) {
      return rc;
    }
    // now see if this notebook has entries shared with other people
    List<Long> entryIds = folderDao.getFolderChildrenIds((Folder) documentOrNotebook);
    if (entryIds.isEmpty()) {
      return rc;
    }

    List<BaseRecord> sharedEntries =
        groupshareRecordDao.findRecordsSharedWithUserOrGroup(toShareWith.getId(), entryIds);
    return sharedEntries;
  }

  /**
   * @param user
   * @param otherUserId
   * @return
   */
  private User initUserAndCheckUserCanShareWithOtherUser(User user, Long otherUserId) {
    User otherUser = userDao.get(otherUserId);
    if (otherUser.hasRole(Role.ANONYMOUS_ROLE)) {
      return otherUser;
    }
    Folder userRoot = otherUser.getRootFolder();
    // Need to reload user after initializing, to set RF id and shared folder
    if (userRoot == null) {
      userRoot = contentInitializer.init(otherUser.getId()).getUserRoot();
      userDao.save(otherUser);
    }
    userRoot.getName();

    // In this point, The user may not belong to any
    // group in a cloud environment. So we do not check share
    // permission within a group.
    if (!properties.isCloud()) {
      checkUserCanShareWithOtherUser(user, otherUser);
    }
    return otherUser;
  }

  /**
   * This method checks if the user can share their records with given group. That boils down to
   * group membership, i.e. users can share with groups they belong to.
   *
   * @param user
   * @param group
   * @throws AuthorizationException if user not a member of group they try to share with
   */
  private void checkUserCanShareWithGroup(User user, Group group) {
    boolean canShareWithGroup = user.getGroups().contains(group);
    if (!canShareWithGroup) {
      throw new AuthorizationException(
          "Unauthorized attempt by ["
              + user.getUsername()
              + "] to share with group ["
              + group.getUniqueName()
              + "]");
    }
  }

  /**
   * This method checks if the user can individually share their records with another. Outside of
   * RSpace Community that boils down to group membership, i.e. users can share with anyone in the
   * group they belong to.
   *
   * @param user
   * @param otherUser
   * @throws AuthorizationException if other user not a member of any group with user
   */
  private void checkUserCanShareWithOtherUser(User user, User otherUser)
      throws AuthorizationException {
    Set<Group> groups = user.getGroups();
    List<String> validUsernames =
        Group.getUniqueUsersInGroups(groups, null).stream()
            .map(User::getUsername)
            .collect(Collectors.toList());

    if (!validUsernames.contains(otherUser.getUsername())) {
      throw new AuthorizationException(
          "Unauthorized attempt by ["
              + user.getUsername()
              + "] to share with user ["
              + otherUser.getUsername()
              + "]");
    }
  }

  /**
   * Gets the correct sharing folder to insert the shared record into
   *
   * @param subject
   * @param sharee
   * @param user
   * @return
   * @throws IllegalAddChildOperation
   */
  private Folder getTopLevelSharingFolder(
      User subject, AbstractUserOrGroupImpl sharee, User user, BaseRecord docOrNotebook)
      throws IllegalAddChildOperation {

    Folder shared = null;
    if (sharee.isUser()) {
      shared = getOrCreateIndividualSharedFolderForUsers(subject, user, docOrNotebook);
    } else {
      if (docOrNotebook.isSnippet()) {
        shared = folderDao.getSharedSnippetFolderForGroup(sharee.asGroup());
      } else {
        shared = folderDao.getSharedFolderForGroup(sharee.asGroup());
      }
    }
    return shared;
  }

  private Folder getOrCreateIndividualSharedFolderForUsers(
      User sharer, User sharee, BaseRecord docOrNotebook) throws IllegalAddChildOperation {
    Folder individShrdFolder =
        folderDao.getIndividualSharedFolderForUsers(sharer, sharee, docOrNotebook);
    Folder parentfolder = null;
    Folder parentfolder1 = null;
    if (docOrNotebook != null && docOrNotebook.isSnippet()) {
      if (individShrdFolder == null) {
        individShrdFolder = recFactory.createIndividualSharedSnippetsFolder(sharer, sharee);
      }
      permFac.setUpACLForIndividSharedFolder(sharer, sharee, individShrdFolder);
      parentfolder =
          folderDao.getSystemFolderForUserByName(
              sharer,
              UserFolderCreator.SHARED_SNIPPETS_FOLDER_PREFIX
                  + Folder.INDIVIDUAL_SHARE_ITEMS_FLDER_NAME);
      parentfolder1 =
          folderDao.getSystemFolderForUserByName(
              sharee,
              UserFolderCreator.SHARED_SNIPPETS_FOLDER_PREFIX
                  + Folder.INDIVIDUAL_SHARE_ITEMS_FLDER_NAME);
      if (parentfolder1
          == null) { // sharee has not logged in to RSpace since shared snippets (RSPAC-2660) was
        // deployed
        userContentUpdater.doUserContentUpdates(sharee);
        parentfolder1 =
            folderDao.getSystemFolderForUserByName(
                sharee,
                UserFolderCreator.SHARED_SNIPPETS_FOLDER_PREFIX
                    + Folder.INDIVIDUAL_SHARE_ITEMS_FLDER_NAME);
      }
    } else {
      if (individShrdFolder == null) {
        individShrdFolder = recFactory.createIndividualSharedFolder(sharer, sharee);
      }
      permFac.setUpACLForIndividSharedFolder(sharer, sharee, individShrdFolder);
      parentfolder = folderDao.getIndividualSharedItemsFolderForUser(sharer);
      parentfolder1 = folderDao.getIndividualSharedItemsFolderForUser(sharee);
    }

    folderMgr.addChild(
        parentfolder.getId(), individShrdFolder, sharer, ACLPropagationPolicy.NULL_POLICY);
    folderMgr.addChild(
        parentfolder1.getId(), individShrdFolder, sharee, ACLPropagationPolicy.NULL_POLICY);
    return individShrdFolder;
  }

  /**
   * @param subject
   * @param docOrNbook
   * @param share
   */
  private void assertHasSharePermission(User subject, BaseRecord docOrNbook, boolean share) {

    if (docOrNbook.isStructuredDocument() || docOrNbook.isNotebook()) {

      boolean isPermitted = permissnUtils.isPermitted(docOrNbook, PermissionType.SHARE, subject);
      // if we're sharing, an don't have share permission, complain
      if (!isPermitted) {
        if (share) {
          throw new AuthorizationException(
              subject.getUsername() + " made unauthorised attempt to share a record");
        }
        // we're unsharing.
        // we might be a labdmin deleting a shared record - we have
        // delete, but not share permission, and unsharing can be
        // side-effect of deletion.
        if (!permissnUtils.isPermitted(docOrNbook, PermissionType.DELETE, subject)) {
          throw new AuthorizationException(
              subject.getUsername() + " made unauthorised attempt to unshare a record");
        }
      }
    }
  }

  /**
   * @param userOrGroup
   */
  protected void saveUserOrGroup(AbstractUserOrGroupImpl userOrGroup) {
    if (userOrGroup.isGroup()) {
      grpDao.save(userOrGroup.asGroup());
    } else if (userOrGroup.isUser()) {
      userDao.save(userOrGroup.asUser());
    }
  }

  private void updateACL(
      BaseRecord recordOrFolder, Collection<ACLElement> removed, Collection<ACLElement> added) {
    updateOwnACL(recordOrFolder, removed, added);
    updateACLOfContent(recordOrFolder, removed, added);
  }

  private void updateOwnACL(
      BaseRecord recordOrFolder, Collection<ACLElement> removed, Collection<ACLElement> added) {
    removed.forEach(recordOrFolder.getSharingACL()::removeACLElement);
    added.forEach(recordOrFolder.getSharingACL()::addACLElement);
    saveRecordOrFolder(recordOrFolder);
  }

  // Each item must be loaded and changed by one walk: a content query flushes the session, and a
  // document is dirty from loading (its delta is cleared), so a second walk would write it twice.
  private void updateACLOfContent(
      BaseRecord recordOrFolder, Collection<ACLElement> removed, Collection<ACLElement> added) {
    List<ACLElement> removedFromContent = withoutAnonymous(removed);
    List<ACLElement> addedToContent = withoutAnonymous(added);
    if (recordOrFolder.isFolder() && !(removedFromContent.isEmpty() && addedToContent.isEmpty())) {
      for (BaseRecord child : folderDao.getChildren((Folder) recordOrFolder)) {
        updateACL(child, removedFromContent, addedToContent);
      }
    }
  }

  private static List<ACLElement> withoutAnonymous(Collection<ACLElement> acls) {
    return acls.stream()
        .filter(el -> !el.getUserOrGrpUniqueName().equals(RecordGroupSharing.ANONYMOUS_USER))
        .collect(Collectors.toList());
  }

  /**
   * @param recordOrFolder
   */
  private void saveRecordOrFolder(BaseRecord recordOrFolder) {
    if (recordOrFolder.isFolder()) {
      folderDao.save((Folder) recordOrFolder);
    } else {
      recordDao.save((Record) recordOrFolder);
    }
  }

  /**
   * @param userOrGroup
   * @param record
   * @param subject
   * @return
   */
  private boolean calculateIfAlreadyShared(
      AbstractUserOrGroupImpl userOrGroup, BaseRecord record, User subject) {
    return !docSharedStatusCalculator.canShare(userOrGroup, record, subject);
  }

  /**
   * Convenience method of getting record or notebook
   *
   * @param id
   * @return
   */
  private BaseRecord getRecordOrNotebook(Long id) {
    Optional<Record> optional = recordDao.getSafeNull(id);
    if (optional.isPresent()) {
      return optional.get();
    } else {
      return folderDao.get(id);
    }
  }

  private static ACLElement toACLElement(
      AbstractUserOrGroupImpl userOrGroup, ConstraintBasedPermission perm) {
    // need to create new permission objects as ACL permissions don't have
    // any constraints beyond domain/type - we only want to compare at this level
    return new ACLElement(
        userOrGroup.getUniqueName(),
        new ConstraintBasedPermission(perm.getDomain(), perm.getActions()));
  }

  @Override
  public void unshareFromSharedFolder(User deleting, BaseRecord toDelete, RSPath path) {
    AbstractUserOrGroupImpl toUnshareFrom = findUserOrGroupFromPath(deleting, path);
    if (shareeIsDeletingNotebookFromIndividualFolder(deleting, toDelete, toUnshareFrom)) {
      toUnshareFrom = deleting;
    }
    ConstraintBasedPermission toUpdate =
        permissnUtils.findBy(
            toUnshareFrom.getPermissions(),
            PermissionDomain.RECORD,
            new IdConstraint(toDelete.getId()));
    String permittedAction = null;
    if (toUpdate != null) {
      permittedAction = toUpdate.getActions().iterator().next().toString();
    } else {
      permittedAction = "READ";
    }
    ShareConfigElement configEl = new ShareConfigElement(toUnshareFrom.getId(), permittedAction);
    if (shareeIsDeletingNotebookFromIndividualFolder(deleting, toDelete, toUnshareFrom)) {
      configEl.setUserId(deleting.getId());
      unshareRecord(toDelete.getOwner(), toDelete.getId(), new ShareConfigElement[] {configEl});
    } else {
      if (toUnshareFrom.isUser()) {
        configEl.setUserId(toUnshareFrom.getId());
      }
      unshareRecord(deleting, toDelete.getId(), new ShareConfigElement[] {configEl});
    }
  }

  private boolean shareeIsDeletingNotebookFromIndividualFolder(
      User deleting, BaseRecord toDelete, AbstractUserOrGroupImpl toUnshareFrom) {
    return toUnshareFrom.isUser() && !deleting.equals(toDelete.getOwner());
  }

  private AbstractUserOrGroupImpl findUserOrGroupFromPath(User u, RSPath path) {
    // It will be the group shared folder.
    BaseRecord gpSharedFolder = path.get(2).get();
    if (gpSharedFolder.hasType(RecordType.SHARED_GROUP_FOLDER_ROOT)) {
      Group toUnshareFrom = null;
      for (Group gp : u.getGroups()) {
        if (gp.getCommunalGroupFolderId().equals(gpSharedFolder.getId())) {
          toUnshareFrom = gp;
          break;
        }
      }
      if (toUnshareFrom == null) {
        throw new IllegalStateException(
            " could not identify the group this record belongs to [" + gpSharedFolder + "]");
      }
      return toUnshareFrom;
    } else if (path.get(2).get().hasType(RecordType.INDIVIDUAL_SHARED_FOLDER_ROOT)) {
      User toUnshareWith = identifyOtherUserFromIndividSharedItems(u, path.get(2).get().getName());
      return toUnshareWith;
    }
    return null;
  }

  private User identifyOtherUserFromIndividSharedItems(User deleting, String indFolderName) {
    String[] names = indFolderName.split("-");
    if (names.length != 2) {
      throw new IllegalArgumentException(
          "Individual shared folder names should contain 2 usernames!");
    }
    String otherName = null;
    if (names[0].equals(deleting.getUsername())) {
      otherName = names[1];
    } else if (names[1].equals(deleting.getUsername())) {
      otherName = names[0];
    } else {
      throw new IllegalStateException(
          "'" + indFolderName + "' does not contain the deleter's username");
    }
    return userDao.getUserByUsername(otherName);
  }
}
