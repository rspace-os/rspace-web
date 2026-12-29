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
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventoryRecord.InventoryRecordType;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.record.IRecordFactory;
import jakarta.persistence.PersistenceUnitUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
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
  public List<ContainerOccupant> getOccupants(Long containerId) {
    return getSession()
        .createQuery(
            """
            select coalesce(c.id, s.id, i.id),
              case when c.id is not null then 'CONTAINER'
                   when s.id is not null then 'SUBSAMPLE' else 'INSTRUMENT' end,
              coalesce(c.editInfo.name, s.editInfo.name, i.editInfo.name),
              coalesce(c.editInfo.creationDate, s.editInfo.creationDate, i.editInfo.creationDate),
              coalesce(c.editInfo.modificationDate, s.editInfo.modificationDate, i.editInfo.modificationDate),
              case when c.id is not null then c.editInfo.modificationDateMillis
                   when s.id is not null then s.editInfo.modificationDateMillis
                   else i.editInfo.modificationDateMillis end,
              location.coordY, location.coordX, location.id,
              coalesce(containerOwner.username, sampleOwner.username, instrumentOwner.username)
            from ContainerLocation location
            left join location.storedContainer c
            left join c.owner containerOwner
            left join location.storedSubSample s
            left join s.sample sp
            left join sp.owner sampleOwner
            left join location.storedInstrument i
            left join i.owner instrumentOwner
            where location.container.id = :containerId
              and coalesce(c.id, s.id, i.id) is not null
            order by location.coordY, location.coordX, location.id
            """,
            ContainerOccupant.class)
        .setParameter("containerId", containerId)
        .list();
  }

  @Override
  public List<InventoryRecord> loadOccupantRecords(List<ContainerOccupant> occupants) {
    Map<InventoryRecordType, List<Long>> idsByType =
        occupants.stream()
            .collect(
                Collectors.groupingBy(
                    ContainerOccupant::getType,
                    Collectors.mapping(ContainerOccupant::getId, Collectors.toList())));
    Map<InventoryRecordType, Map<Long, InventoryRecord>> recordsByType =
        new EnumMap<>(InventoryRecordType.class);
    idsByType.forEach(
        (type, ids) ->
            recordsByType.put(
                type,
                getSession().byMultipleIds(occupantClass(type)).multiLoad(ids).stream()
                    .collect(Collectors.toMap(InventoryRecord::getId, Function.identity()))));
    return occupants.stream()
        .map(occupant -> recordsByType.get(occupant.getType()).get(occupant.getId()))
        .collect(Collectors.toList());
  }

  private static Class<? extends InventoryRecord> occupantClass(InventoryRecordType type) {
    return switch (type) {
      case CONTAINER -> Container.class;
      case SUBSAMPLE -> SubSample.class;
      case INSTRUMENT -> Instrument.class;
      default -> throw new IllegalArgumentException("Not a container occupant: " + type);
    };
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
}
