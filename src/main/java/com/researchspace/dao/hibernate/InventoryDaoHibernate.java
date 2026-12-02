package com.researchspace.dao.hibernate;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.sort.InventorySort;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import jakarta.persistence.LockModeType;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.query.Query;
import org.springframework.beans.factory.annotation.Autowired;

public class InventoryDaoHibernate<T extends InventoryRecord, PK extends Serializable>
    extends GenericDaoHibernate<T, PK> {

  @Autowired protected InventoryPermissionUtils invPermissionUtils;

  public InventoryDaoHibernate(Class<T> persistentClass) {
    super(persistentClass);
  }

  /**
   * Reloads the record's current state with a locking read, keeping the instance the session
   * already holds. The record's row, and the rows its eager associations join, stay locked until
   * the transaction ends, so a concurrent change committed after the record was first read is seen
   * and none can overtake this transaction. Refresh cascades into associations already loaded in
   * the session, such as a container's locations, so call it before loading those.
   */
  public void refreshForUpdate(T record) {
    // refresh would drop unflushed changes, and fails for a record not yet inserted
    getSession().flush();
    getSession().refresh(record, LockModeType.PESSIMISTIC_WRITE);
  }

  /**
   * Locks the rows of these records, in id order, until the transaction ends. It reads only ids, so
   * no row of an eager association is locked with them. Ids with no record of this type lock
   * nothing.
   */
  public void lockRowsInIdOrder(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return;
    }
    getSession()
        .createQuery(
            "select record.id from "
                + persistentClass.getSimpleName()
                + " record where record.id in :ids order by record.id",
            Long.class)
        .setParameterList("ids", ids)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .getResultList();
  }

  protected String getOwnedByAndPermittedItemsSqlQueryFragment(
      String ownedBy,
      User user,
      List<String> userGroupMembers,
      List<String> userGroupsUniqueNames,
      List<String> visibleOwners) {
    return getOwnedByAndPermittedItemsSqlQueryFragment(
        ownedBy, user, userGroupMembers, userGroupsUniqueNames, visibleOwners, "");
  }

  protected String getOwnedByAndPermittedItemsSqlQueryFragment(
      String ownedBy,
      User user,
      List<String> userGroupMembers,
      List<String> userGroupsUniqueNames,
      List<String> visibleOwners,
      String relatedItemPrefix) {

    String ownedAndPermittedItemsFragment =
        StringUtils.isEmpty(ownedBy) ? "" : "and " + relatedItemPrefix + "owner.username=:ownedBy ";
    if (user.hasSysadminRole()) {
      ownedAndPermittedItemsFragment += ""; // for sysadmin there is no permission-limiting query
    } else {
      ownedAndPermittedItemsFragment +=
          "and (" + relatedItemPrefix + "owner.username=:currentUser ";
      if (CollectionUtils.isNotEmpty(visibleOwners)) {
        ownedAndPermittedItemsFragment +=
            " or (" + relatedItemPrefix + "owner.username in (:visibleOwners)) ";
      }
      if (CollectionUtils.isNotEmpty(userGroupMembers)) {
        ownedAndPermittedItemsFragment +=
            " or ("
                + relatedItemPrefix
                + "sharingMode=com.researchspace.model.inventory.InventoryRecord$InventorySharingMode.OWNER_GROUPS"
                + " and "
                + relatedItemPrefix
                + "owner.username in (:userGroupMembers)) ";
      }
      for (int i = 0; i < userGroupsUniqueNames.size(); i++) {
        ownedAndPermittedItemsFragment +=
            "or ("
                + relatedItemPrefix
                + "sharingMode=com.researchspace.model.inventory.InventoryRecord$InventorySharingMode.WHITELIST"
                + " and "
                + relatedItemPrefix
                + "sharingACL.acl LIKE :userGroupUniqueName"
                + i
                + ") ";
      }
      ownedAndPermittedItemsFragment += ") ";
    }
    return ownedAndPermittedItemsFragment;
  }

  protected String getOrderBySqlFragmentForInventoryRecord(
      PaginationCriteria<? extends InventoryRecord> pgCrit) {
    String orderByColumn;
    switch (InventorySort.fromRequest(pgCrit.getOrderBy())) {
      case GLOBAL_ID:
        /* querying a single type table here, so 'global id' ordering is same as 'id' ordering */
        orderByColumn = "id";
        break;
      case CREATION_DATE:
        orderByColumn = "editInfo.creationDateMillis";
        break;
      case MODIFICATION_DATE:
        orderByColumn = "editInfo.modificationDateMillis";
        break;
      case NAME:
      case TYPE: // a single-type table has nothing to order by type
      default:
        orderByColumn = "editInfo.name";
        break;
    }
    return " order by " + orderByColumn + " " + pgCrit.getSortOrder();
  }

  protected String getDeletedSqlFragmentForInventoryRecord(
      InventorySearchDeletedOption deletedItemsOption) {
    if (deletedItemsOption == null
        || InventorySearchDeletedOption.EXCLUDE.equals(deletedItemsOption)) {
      return "deleted=false ";
    }
    if (InventorySearchDeletedOption.DELETED_ONLY.equals(deletedItemsOption)) {
      return "deleted=true ";
    }
    return ""; // INCLUDE option == no result filtering
  }

  protected String connectSqlConditionsWithAnd(String... condition) {
    return Stream.of(condition)
        .filter(s -> !StringUtils.isBlank(s))
        .collect(Collectors.joining(" and "));
  }

  protected static <T> Query<T> addQueryParams(
      String ownedBy,
      User user,
      Query<T> baseQuery,
      List<String> visibleOwners,
      List<String> userGroupMembers,
      List<String> userGroupsUniqueNames) {
    if (StringUtils.isNotEmpty(ownedBy)) {
      baseQuery.setParameter("ownedBy", ownedBy);
    }
    if (!user.hasSysadminRole()) {
      baseQuery.setParameter("currentUser", user.getUsername());
      if (CollectionUtils.isNotEmpty(visibleOwners)) {
        baseQuery.setParameterList("visibleOwners", visibleOwners);
      }
      if (CollectionUtils.isNotEmpty(userGroupMembers)) {
        baseQuery.setParameterList("userGroupMembers", userGroupMembers);
      }
      for (int i = 0; i < userGroupsUniqueNames.size(); i++) {
        baseQuery.setParameter("userGroupUniqueName" + i, "%" + userGroupsUniqueNames.get(i) + "%");
      }
    }
    return baseQuery;
  }
}
