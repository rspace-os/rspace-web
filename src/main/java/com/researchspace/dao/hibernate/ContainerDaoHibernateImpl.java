package com.researchspace.dao.hibernate;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.dao.ContainerDao;
import com.researchspace.model.FileProperty;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Container.ContainerType;
import com.researchspace.model.record.IRecordFactory;
import jakarta.persistence.PersistenceUnitUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import org.hibernate.FlushMode;
import org.hibernate.query.Query;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

@Repository
public class ContainerDaoHibernateImpl extends InventoryDaoHibernate<Container, Long>
    implements ContainerDao {

  /** Public so tests can read this query's execution count from Hibernate statistics. */
  public static final String MAX_LOCATION_COORD_X_HQL =
      "select coalesce(max(l.coordX), 0) from ContainerLocation l where l.container.id = :id";

  @Autowired protected IRecordFactory recordFactory;

  public ContainerDaoHibernateImpl(Class<Container> persistentClass) {
    super(persistentClass);
  }

  public ContainerDaoHibernateImpl() {
    super(Container.class);
  }

  @Override
  public ISearchResults<Container> getTopContainersForUser(
      PaginationCriteria<Container> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      ContainerType type,
      User user) {

    return getContainerSearchResults(pgCrit, ownedBy, deletedItemsOption, type, true, user);
  }

  @Override
  public ISearchResults<Container> getAllContainersForUser(
      PaginationCriteria<Container> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      User user) {

    return getContainerSearchResults(pgCrit, ownedBy, deletedItemsOption, null, false, user);
  }

  private SearchResultsImpl<Container> getContainerSearchResults(
      PaginationCriteria<Container> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      ContainerType type,
      boolean onlyTopContainers,
      User user) {

    // prepare permission limiting query fragment
    List<String> userGroupMembers =
        invPermissionUtils.getUsernameOfUserAndAllMembersOfTheirGroups(user);
    List<String> userGroupsUniqueNames =
        user.getGroups().stream().map(Group::getUniqueName).collect(Collectors.toList());
    List<String> visibleOwners = invPermissionUtils.getOwnersVisibleWithUserRole(user);
    String ownedByAndPermittedItemsQueryFragment =
        getOwnedByAndPermittedItemsSqlQueryFragment(
            ownedBy, user, userGroupMembers, userGroupsUniqueNames, visibleOwners);

    // prepare type limiting fragment query
    String typeQueryFragment =
        (type == null) ? "and containerType!='WORKBENCH' " : "and containerType='" + type + "' ";

    // get the page of results
    if (pgCrit == null) {
      pgCrit = PaginationCriteria.createDefaultForClass(Container.class);
    }
    String orderByFragment = getOrderBySqlFragmentForInventoryRecord(pgCrit);
    String deletedFragment = getDeletedSqlFragmentForInventoryRecord(deletedItemsOption);
    String onlyTopContainersFragment = onlyTopContainers ? "parentLocation is null " : " ";
    int startPosition = pgCrit.getFirstResultIndex();
    int maxResult = pgCrit.getResultsPerPage();

    // find the total count
    Query<Long> countQueryBase =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "select count(s) from Container s where "
                    + connectSqlConditionsWithAnd(deletedFragment, onlyTopContainersFragment)
                    + ownedByAndPermittedItemsQueryFragment
                    + typeQueryFragment,
                Long.class);
    Query<Long> countQueryWithParams =
        addQueryParams(
            ownedBy, user, countQueryBase, visibleOwners, userGroupMembers, userGroupsUniqueNames);
    long allContainersCount = countQueryWithParams.getSingleResult();
    if (allContainersCount == 0) {
      return new SearchResultsImpl<>(new ArrayList<>(), pgCrit, 0);
    }

    Query<Container> containerQueryBase =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "from Container where "
                    + connectSqlConditionsWithAnd(deletedFragment, onlyTopContainersFragment)
                    + ownedByAndPermittedItemsQueryFragment
                    + typeQueryFragment
                    + orderByFragment)
            .setFirstResult(startPosition)
            .setMaxResults(maxResult);

    Query<Container> containerPageQueryWithParams =
        addQueryParams(
            ownedBy,
            user,
            containerQueryBase,
            visibleOwners,
            userGroupMembers,
            userGroupsUniqueNames);
    List<Container> pageOfContainers = containerPageQueryWithParams.list();
    return new SearchResultsImpl<>(pageOfContainers, pgCrit, allContainersCount);
  }

  @Override
  public Container getContainerByLocationId(Long id) {
    return (Container)
        sessionFactory
            .getCurrentSession()
            .createQuery("select c from Container c left join c.locations cl where cl.id=:id")
            .setParameter("id", id)
            .uniqueResult();
  }

  @Override
  public Container getWorkbenchForUser(User user) {
    // Called once per created item in bulk operations. Skip the auto-flush: once a workbench row
    // exists, pending changes cannot alter the result, as a workbench is never deleted and never
    // changes owner or type. Revisit if workbenches can ever be transferred.
    Container workbench =
        workbenchQuery(user).setHibernateFlushMode(FlushMode.COMMIT).uniqueResult();
    if (workbench == null) {
      // a workbench saved earlier in this transaction is only visible after a flush, so keep the
      // session's flush mode here
      workbench = workbenchQuery(user).uniqueResult();
    }
    if (workbench == null) {
      workbench = save(recordFactory.createWorkbench(user));
    }
    return workbench;
  }

  private Query<Container> workbenchQuery(User user) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "from Container where containerType = 'WORKBENCH' and owner=:owner", Container.class)
        .setParameter("owner", user);
  }

  @Override
  public Long getWorkbenchIdForUser(User user) {
    Long workbenchId =
        (Long)
            sessionFactory
                .getCurrentSession()
                .createNativeQuery(
                    "select id as containerId from Container where containerType = 'WORKBENCH' and"
                        + " owner_id=:userId")
                .addScalar("containerId", StandardBasicTypes.LONG)
                .setParameter("userId", user.getId())
                .uniqueResult();

    if (workbenchId == null) {
      workbenchId = getWorkbenchForUser(user).getId();
    }
    return workbenchId;
  }

  @Override
  public Long lockWorkbenchForUser(User user) {
    // native and scalar so no entity, and none of its eager associations, is read before the lock
    return (Long)
        sessionFactory
            .getCurrentSession()
            .createNativeQuery(
                "select id as containerId from Container where owner_id=:userId"
                    + " and containerType = 'WORKBENCH' for update")
            .addScalar("containerId", StandardBasicTypes.LONG)
            .setParameter("userId", user.getId())
            .uniqueResult();
  }

  @Override
  public int getMaxLocationCoordX(Long containerId) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(MAX_LOCATION_COORD_X_HQL, Integer.class)
        .setParameter("id", containerId)
        .uniqueResult();
  }

  @Override
  public List<Container> getAllUsingImage(FileProperty fileProperty) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "from Container where imageFileProperty=:fileProperty OR"
                + " thumbnailFileProperty=:fileProperty OR"
                + " locationsImageFileProperty=:fileProperty",
            Container.class)
        .setParameter("fileProperty", fileProperty)
        .list();
  }

  @Override
  public void loadBarcodes(Collection<Container> containers) {
    PersistenceUnitUtil persistenceUtil = sessionFactory.getPersistenceUnitUtil();
    List<Long> unloadedIds =
        containers.stream()
            .filter(container -> !persistenceUtil.isLoaded(container, "barcodes"))
            .map(Container::getId)
            .distinct()
            .collect(Collectors.toList());
    if (unloadedIds.isEmpty()) {
      return;
    }
    sessionFactory
        .getCurrentSession()
        .createQuery(
            "select c from Container c left join fetch c.barcodes where c.id in (:ids)",
            Container.class)
        .setParameterList("ids", unloadedIds)
        .list();
  }
}
