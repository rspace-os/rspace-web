package com.researchspace.dao;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.views.GroupListResult;
import com.researchspace.model.views.UserView;
import java.util.Collection;
import java.util.List;

public interface GroupDao extends GenericDao<Group, Long> {

  /** Ids of the groups whose storage alert has been sent and not yet cleared. */
  List<Long> getStorageAlertSentGroupIds();

  /** Updates only the storage-alert flag of the given groups. */
  void setStorageAlertSent(Collection<Long> groupIds, boolean sent);

  ISearchResults<Group> list(PaginationCriteria<Group> pagCrit);

  /**
   * Gets the id and display name of every group in one query, without loading any entities. Ignores
   * paging. Orders by display name or by id, as <code>pgCrit</code> asks (descending by default),
   * then by id in the same direction.
   *
   * @param pgCrit the requested sort, which must be by display name or by id; its search criteria,
   *     if any, filter as in {@link #list(PaginationCriteria)}, and the result is empty if their
   *     search terms cannot be parsed
   * @param communityAdminId if non-null, restricts the result to the groups of the community with
   *     the lowest id that this user administers; the result is empty if they administer none
   * @return a possibly empty list of group ids and display names
   * @throws IllegalArgumentException if <code>pgCrit</code> asks for another sort
   */
  List<GroupListResult> listIdsAndDisplayNames(
      PaginationCriteria<Group> pgCrit, Long communityAdminId);

  /**
   * Gets potential members of a collaboration group, which are users who belong to LabGroups where
   * the PI is already a member of the collaboration group. This method does not include existing
   * collaboration group members.
   *
   * @param id A CollaborationGroup id
   * @return
   */
  List<UserView> getCandidateMembersOfCollabGroup(Long id);

  /**
   * Gets group by ID with preloaded community
   *
   * @param groupId
   * @return
   */
  Group getGroupWithCommunities(Long groupId);

  /**
   * Gets group by unique name, or <code>null</code> if not found.
   *
   * @param uniqueName
   * @return
   */
  Group getByUniqueName(String uniqueName);

  Group getByCommunalGroupFolderId(Long folderId);

  List<Group> getForOwner(User owner);

  /**
   * @param term
   * @return
   */
  List<Group> searchGroups(String term);

  /**
   * Gets groups, possibly not in the same order as specified IDs
   *
   * @param groupIds
   * @return a
   */
  List<Group> getGroups(Collection<Long> groupIds);
}
