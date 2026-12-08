package com.researchspace.dao.hibernate;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.core.util.SortOrder;
import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.dao.GroupDao;
import com.researchspace.model.Community;
import com.researchspace.model.Group;
import com.researchspace.model.GroupType;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.RoleInGroup;
import com.researchspace.model.User;
import com.researchspace.model.dtos.GroupSearchCriteria;
import com.researchspace.model.sort.GroupSort;
import com.researchspace.model.views.GroupListResult;
import com.researchspace.model.views.UserView;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.springframework.stereotype.Repository;

@Repository("groupDao")
public class GroupDaoHibernateImpl extends GenericDaoHibernate<Group, Long> implements GroupDao {

  @Override
  public List<Long> getStorageAlertSentGroupIds() {
    return getSession()
        .createQuery("select id from Group where storageAlertSent = true", Long.class)
        .list();
  }

  @Override
  public void setStorageAlertSent(Collection<Long> groupIds, boolean sent) {
    getSession()
        .createMutationQuery("update Group set storageAlertSent = :sent where id in (:ids)")
        .setParameter("sent", sent)
        .setParameterList("ids", groupIds)
        .executeUpdate();
  }

  public GroupDaoHibernateImpl() {
    super(Group.class);
  }

  @Override
  public List<UserView> getCandidateMembersOfCollabGroup(Long id) {
    Query<UserView> q =
        getSession()
            .createQuery(
                // get users from lab groups of PIs
                "select distinct new com.researchspace.model.views.UserView (ug2.user.id,"
                    + " ug2.user.username, ug2.user.email, concat(ug2.user.lastName, ', ',"
                    + " ug2.user.firstName)) from UserGroup ug2  where ug2.group.id in ("
                    // get all labgroups where pi is already in collab group
                    + "select group.id  from UserGroup ug where ug.user.id in ("
                    // get existing PIs in Collab group
                    + " select user.id from  UserGroup ug where ug.group.id=:id "
                    + "and ug.group.groupType=:groupType and ug.roleInGroup=:roleInGroup"
                    + ") and ug.group.groupType=:gt2"
                    + ")"
                    // that aren't already in the collaboration group.
                    + " and ug2.user.id not in ("
                    + " select user.id from UserGroup cg where cg.group.id=:groupId"
                    + ")",
                UserView.class);

    q.setParameter("id", id);
    q.setParameter("groupId", id);
    q.setParameter("groupType", GroupType.COLLABORATION_GROUP);
    q.setParameter("roleInGroup", RoleInGroup.PI);
    q.setParameter("gt2", GroupType.LAB_GROUP);
    return q.list();
  }

  @Override
  public Group getGroupWithCommunities(Long groupId) {
    return (Group)
        sessionFactory
            .getCurrentSession()
            // must be left join to get collab groups as well if need be
            // which don't join to communities
            .createQuery("from Group g left join fetch g.communities where g.id=:id")
            .setParameter("id", groupId)
            .uniqueResult();
  }

  @Override
  public ISearchResults<Group> list(PaginationCriteria<Group> pgCrit) {
    Session session = sessionFactory.getCurrentSession();
    CriteriaBuilder builder = session.getCriteriaBuilder();
    if (hasUnparseableSearchTerms(pgCrit)) {
      return createEmptyResultSet(pgCrit);
    }

    CriteriaQuery<Long> countQuery = builder.createQuery(Long.class);
    Root<Group> countRoot = countQuery.from(Group.class);
    List<Predicate> countPredicates = buildGroupPredicates(pgCrit, builder, countRoot);
    countQuery.select(builder.countDistinct(countRoot.get("id")));
    if (!countPredicates.isEmpty()) {
      countQuery.where(countPredicates.toArray(new Predicate[0]));
    }

    Long count = session.createQuery(countQuery).getSingleResult();
    if (count == 0) {
      return createEmptyResultSet(pgCrit);
    }

    CriteriaQuery<Long> idQuery = builder.createQuery(Long.class);
    Root<Group> idRoot = idQuery.from(Group.class);
    List<Predicate> idPredicates = buildGroupPredicates(pgCrit, builder, idRoot);
    idQuery.select(idRoot.get("id")).distinct(true);
    if (!idPredicates.isEmpty()) {
      idQuery.where(idPredicates.toArray(new Predicate[0]));
    }
    applyGroupOrder(pgCrit, builder, idRoot, idQuery);
    Query<Long> idQueryExec =
        session
            .createQuery(idQuery)
            .setFirstResult(pgCrit.getFirstResultIndex())
            .setMaxResults(pgCrit.getResultsPerPage());
    List<Long> ids = idQueryExec.list();

    if (ids.isEmpty()) {
      return createEmptyResultSet(pgCrit);
    }

    CriteriaQuery<Group> fetchQuery = builder.createQuery(Group.class);
    Root<Group> fetchRoot = fetchQuery.from(Group.class);
    fetchQuery.select(fetchRoot).distinct(true);
    fetchQuery.where(fetchRoot.get("id").in(ids));
    fetchRoot.join("owner", JoinType.LEFT);
    if (pgCrit.getSearchCriteria() != null) {
      GroupSearchCriteria filter = (GroupSearchCriteria) pgCrit.getSearchCriteria();
      if (filter != null && filter.isLoadCommunity()) {
        fetchRoot.fetch("communities", JoinType.LEFT);
      }
    }
    applyGroupOrder(pgCrit, builder, fetchRoot, fetchQuery);

    return new SearchResultsImpl<>(session.createQuery(fetchQuery).list(), pgCrit, count);
  }

  /**
   * If the search terms cannot be parsed, listings return no results, matching the pre-migration
   * behaviour: an unparseable filter must not fall through to an unfiltered "list all" query.
   */
  private boolean hasUnparseableSearchTerms(PaginationCriteria<Group> pgCrit) {
    if (pgCrit.getSearchCriteria() == null) {
      return false;
    }
    try {
      pgCrit.getSearchCriteria().getSearchTermField2Values();
      return false;
    } catch (Exception e) {
      log.error("problem with converting search criteria to search terms", e);
      return true;
    }
  }

  @Override
  public List<GroupListResult> listIdsAndDisplayNames(
      PaginationCriteria<Group> pgCrit, Long communityAdminId) {
    GroupSort sort = GroupSort.fromRequest(pgCrit.getOrderBy());
    if (sort != GroupSort.DISPLAY_NAME && sort != GroupSort.USAGE && sort != GroupSort.ID) {
      throw new IllegalArgumentException("Only display name and id sorts are supported: " + sort);
    }
    if (hasUnparseableSearchTerms(pgCrit)) {
      return Collections.emptyList();
    }
    CriteriaBuilder builder = getSession().getCriteriaBuilder();
    CriteriaQuery<GroupListResult> query = builder.createQuery(GroupListResult.class);
    Root<Group> root = query.from(Group.class);
    query.select(builder.construct(GroupListResult.class, root.get("id"), root.get("displayName")));
    List<Predicate> predicates = buildGroupPredicates(pgCrit, builder, root);
    if (communityAdminId != null) {
      Subquery<Long> adminCommunity = query.subquery(Long.class);
      Root<Community> community = adminCommunity.from(Community.class);
      adminCommunity
          .select(builder.min(community.<Long>get("id")))
          .where(builder.equal(community.join("admins").get("id"), communityAdminId));
      predicates.add(builder.equal(root.join("communities").get("id"), adminCommunity));
      query.distinct(true);
    }
    query.where(predicates.toArray(new Predicate[0]));
    applyGroupOrder(pgCrit, builder, root, query);
    return getSession().createQuery(query).list();
  }

  @Override
  public Group getByUniqueName(String uniqueName) {
    return getSession()
        .createQuery("from Group where uniqueName=:uniqueName", Group.class)
        .setParameter("uniqueName", uniqueName)
        .uniqueResult();
  }

  @Override
  public Group getByCommunalGroupFolderId(Long folderId) {
    return getSession()
        .createQuery("from Group where communalGroupFolderId=:folderId", Group.class)
        .setParameter("folderId", folderId)
        .uniqueResult();
  }

  @Override
  public List<Group> getForOwner(User owner) {
    return getSession()
        .createQuery("from Group where owner=:owner", Group.class)
        .setParameter("owner", owner)
        .getResultList();
  }

  @Override
  public List<Group> searchGroups(String term) {
    return getSession()
        .createQuery(
            "select distinct g from Group g where lower(g.displayName) like :term "
                + "order by g.displayName asc",
            Group.class)
        .setParameter("term", "%" + term.toLowerCase() + "%")
        .list();
  }

  private List<Predicate> buildGroupPredicates(
      PaginationCriteria<Group> pgCrit, CriteriaBuilder builder, Root<Group> root) {
    List<Predicate> predicates = new java.util.ArrayList<>();
    if (pgCrit.getSearchCriteria() != null) {
      GroupSearchCriteria filter = (GroupSearchCriteria) pgCrit.getSearchCriteria();
      Map<String, Object> searchTerms;
      try {
        searchTerms = filter.getSearchTermField2Values();
      } catch (Exception e) {
        log.error("problem with converting search criteria to search terms", e);
        return predicates;
      }

      for (Entry<String, Object> entry : searchTerms.entrySet()) {
        String term = entry.getValue().toString().toLowerCase();
        if ("displayName".equals(entry.getKey())) {
          predicates.add(builder.like(builder.lower(root.get("displayName")), "%" + term + "%"));
        }
        if ("uniqueName".equals(entry.getKey())) {
          predicates.add(builder.like(builder.lower(root.get("uniqueName")), "%" + term + "%"));
        }
        if ("groupType".equals(entry.getKey())) {
          predicates.add(builder.equal(root.get("groupType"), entry.getValue()));
        }
      }

      if (filter.getCommunityId() != null) {
        Join<Group, ?> communityJoin = root.join("communities", JoinType.INNER);
        predicates.add(builder.equal(communityJoin.get("id"), filter.getCommunityId()));
      }

      if (filter.isOnlyPublicProfiles()) {
        predicates.add(builder.notEqual(root.get("privateProfile"), true));
      }
    }
    return predicates;
  }

  private void applyGroupOrder(
      PaginationCriteria<Group> pgCrit,
      CriteriaBuilder builder,
      Root<Group> root,
      CriteriaQuery<?> query) {
    GroupSort sort = GroupSort.fromRequest(pgCrit.getOrderBy());
    Path<?> path;
    switch (sort) {
      case OWNER:
        path = root.join("owner", JoinType.LEFT).get("lastName");
        break;
      case MEMBER_COUNT:
        path = root.get("memberCount");
        break;
      case UNIQUE_NAME:
        path = root.get("uniqueName");
        break;
      case CREATION_DATE:
        path = root.get("creationDate");
        break;
      case GROUP_TYPE:
        path = root.get("groupType");
        break;
      case ID:
        path = root.get("id");
        break;
      case DISPLAY_NAME:
      case USAGE: // usage is an aggregate handled by the sysadmin group manager, not a column
      default:
        path = root.get("displayName");
        break;
    }
    // display names and other sort columns are not unique, so ties are broken by id
    Path<?> idPath = root.get("id");
    if (SortOrder.ASC.equals(pgCrit.getSortOrder())) {
      query.orderBy(
          sort == GroupSort.ID
              ? List.of(builder.asc(path))
              : List.of(builder.asc(path), builder.asc(idPath)));
    } else {
      query.orderBy(
          sort == GroupSort.ID
              ? List.of(builder.desc(path))
              : List.of(builder.desc(path), builder.desc(idPath)));
    }
  }

  @Override
  public List<Group> getGroups(Collection<Long> groupIds) {
    if (groupIds.isEmpty()) {
      return Collections.emptyList();
    }
    Session session = getSessionFactory().getCurrentSession();
    return session
        .createQuery(
            "from Group g left join fetch g.communities where g.id in :groupIds", Group.class)
        .setParameterList("groupIds", groupIds)
        .list();
  }
}
