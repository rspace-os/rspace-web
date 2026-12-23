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
import com.researchspace.model.inventory.ContainerContentRow;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventoryRecord.InventoryRecordType;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.record.IRecordFactory;
import jakarta.persistence.PersistenceUnitUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.query.Query;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

@Repository
public class ContainerDaoHibernateImpl extends InventoryDaoHibernate<Container, Long>
    implements ContainerDao {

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
    Container workbench =
        (Container)
            sessionFactory
                .getCurrentSession()
                .createQuery("from Container where containerType = 'WORKBENCH' and owner=:owner")
                .setParameter("owner", user)
                .uniqueResult();

    if (workbench == null) {
      Container newWorkbench = recordFactory.createWorkbench(user);
      save(newWorkbench);
      workbench = getWorkbenchForUser(user);
    }
    return workbench;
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

  /**
   * HQL selecting a stored type's rows, from the alias {@code r} joined to its location {@code l}.
   */
  private static final Map<InventoryRecordType, String> CONTENT_ROW_QUERIES =
      Map.of(
          InventoryRecordType.SUBSAMPLE,
          "from SubSample r join r.parentLocation l left join r.sample s left join s.owner o",
          InventoryRecordType.CONTAINER,
          "from Container r join r.parentLocation l join r.owner o",
          InventoryRecordType.INSTRUMENT,
          "from Instrument r join r.parentLocation l join r.owner o");

  private static final Map<InventoryRecordType, Class<? extends InventoryRecord>> STORED_TYPES =
      Map.of(
          InventoryRecordType.SUBSAMPLE, SubSample.class,
          InventoryRecordType.CONTAINER, Container.class,
          InventoryRecordType.INSTRUMENT, Instrument.class);

  @Override
  public List<ContainerContentRow> getContentRows(
      Long containerId, InventoryRecordType typeOrNull) {
    List<ContainerContentRow> rows = new ArrayList<>();
    for (InventoryRecordType type :
        List.of(
            InventoryRecordType.SUBSAMPLE,
            InventoryRecordType.CONTAINER,
            InventoryRecordType.INSTRUMENT)) {
      if (typeOrNull != null && typeOrNull != type) {
        continue;
      }
      List<Object[]> tuples =
          sessionFactory
              .getCurrentSession()
              .createQuery(
                  "select r.id, r.editInfo.name, o.username, r.editInfo.creationDate,"
                      + " r.editInfo.modificationDate, l.coordY, l.coordX, l.id,"
                      + " r.editInfo.modificationDateMillis "
                      + CONTENT_ROW_QUERIES.get(type)
                      + " where l.container.id = :containerId",
                  Object[].class)
              .setParameter("containerId", containerId)
              .list();
      for (Object[] t : tuples) {
        // the modificationDate column has no milliseconds; a loaded EditInfo takes them from
        // modificationDateMillis, so sort by that when it is set
        Date modificationDate = t[8] == null ? (Date) t[4] : new Date((Long) t[8]);
        rows.add(
            new ContainerContentRow(
                type,
                (Long) t[0],
                (String) t[1],
                (String) t[2],
                (Date) t[3],
                modificationDate,
                (Integer) t[5],
                (Integer) t[6],
                (Long) t[7]));
      }
    }
    return rows;
  }

  @Override
  public List<InventoryRecord> getStoredRecordsByIds(
      Map<InventoryRecordType, List<Long>> idsByType) {
    List<InventoryRecord> records = new ArrayList<>();
    idsByType.forEach(
        (type, ids) -> {
          Class<? extends InventoryRecord> entity = STORED_TYPES.get(type);
          if (entity == null) {
            throw new IllegalArgumentException("not a stored item type: " + type);
          }
          if (!ids.isEmpty()) {
            records.addAll(
                sessionFactory
                    .getCurrentSession()
                    .createQuery("from " + entity.getSimpleName() + " where id in (:ids)", entity)
                    .setParameterList("ids", ids)
                    .list());
          }
        });
    return records;
  }
}
