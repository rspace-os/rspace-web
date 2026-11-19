package com.researchspace.dao.hibernate;

import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.core.util.SortOrder;
import com.researchspace.dao.AbstractFormDaoImpl;
import com.researchspace.dao.FormDao;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.Role;
import com.researchspace.model.User;
import com.researchspace.model.field.FieldForm;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.GroupConstraint;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.permissions.PropertyConstraint;
import com.researchspace.model.record.EditInfo;
import com.researchspace.model.record.FormState;
import com.researchspace.model.record.FormType;
import com.researchspace.model.record.RSForm;
import com.researchspace.model.record.RecordFactory;
import com.researchspace.model.sort.FormSort;
import com.researchspace.model.views.FormSearchCriteria;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.beanutils.BeanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.Permission;
import org.hibernate.JDBCException;
import org.hibernate.Session;
import org.hibernate.query.NativeQuery;
import org.hibernate.query.Query;
import org.jetbrains.annotations.Nullable;
import org.springframework.orm.ObjectRetrievalFailureException;
import org.springframework.stereotype.Repository;

@Repository("formDao")
public class FormDaoHibernate extends AbstractFormDaoImpl<RSForm> implements FormDao {

  private static final EditInfo INFO = new EditInfo();
  private static final Collection<PermissionType> RW =
      Arrays.asList(PermissionType.READ, PermissionType.WRITE);

  public FormDaoHibernate() {
    super(RSForm.class);
  }

  public List<RSForm> getAllVisibleNormalForms() {
    return getAllVisibleFormOfType(FormType.NORMAL);
  }

  public boolean hasUserPublishedFormsUsedInOtherRecords(User user) {
    Session session = getSession();
    Object result =
        session
            .createQuery(
                "select count (sd.id) from StructuredDocument sd where sd.form.id in "
                    + "(select id from RSForm form where form.owner=:owner) and sd.owner!=:owner")
            .setParameter("owner", user)
            .uniqueResult();
    Long count = (Long) result;
    return count > 0;
  }

  private List<RSForm> getAllVisibleFormOfType(FormType formType) {
    Query<RSForm> q =
        getSession()
            .createQuery(
                "from RSForm where publishingState =:state and current=:curr and formType=:type ",
                RSForm.class);
    q.setParameter("state", FormState.PUBLISHED);
    q.setParameter("curr", true);
    q.setParameter("type", formType);
    return q.list();
  }

  @Override
  public ISearchResults<RSForm> getAllFormsByPermission(
      User user, FormSearchCriteria sc, PaginationCriteria<RSForm> pg) {
    return getForms(user, sc.getRequestedAction(), sc, pg);
  }

  /** Handles permissions at database level. */
  private ISearchResults<RSForm> getForms(
      User user,
      PermissionType requestedAction,
      FormSearchCriteria searchCriteria,
      PaginationCriteria<RSForm> pagCriteria) {

    long start = System.currentTimeMillis();
    FormSort sort =
        pagCriteria == null ? FormSort.ID : FormSort.fromRequest(pagCriteria.getOrderBy());

    Set<Permission> usersPermissions = user.getAllPermissions(false, true);
    for (Role r : user.getRoles()) {
      usersPermissions.addAll(r.getPermissions());
    }

    String searchTerm = null;
    if (searchCriteria != null && StringUtils.isNotEmpty(searchCriteria.getSearchTerm())) {
      searchTerm = '%' + searchCriteria.getSearchTerm() + '%';
    }

    boolean actionMatch = false;
    List<String> clausesToOr = new ArrayList<>();
    Map<String, Object> boundValues = new LinkedHashMap<>();
    for (Permission permission : usersPermissions) {
      ConstraintBasedPermission constraintBasedPermission = (ConstraintBasedPermission) permission;
      if (!constraintBasedPermission.isEnabled()) {
        continue;
      }
      // a permission for another action or domain adds no clause, so skip it before any is
      // built: a value bound for a clause that is then thrown away is still set on the query
      if (!constraintBasedPermission.getActions().contains(requestedAction)
          || !constraintBasedPermission.getDomain().equals(PermissionDomain.FORM)) {
        continue;
      }
      actionMatch = true;

      List<String> andClauses = new ArrayList<>();
      andClauses.add(" form.current=true ");

      if (searchCriteria != null) {
        if (searchCriteria.isPublishedOnly()) {
          andClauses.add(" form.publishingState = 'PUBLISHED' ");
        }
        if (searchCriteria.isInUserMenu()) {
          andClauses.add(" menu.user_id=" + user.getId());
        }
        if (searchCriteria.isUserFormsOnly()) {
          andClauses.add(" owner.username = :" + bind(boundValues, user.getUsername()));
        }

        if (searchCriteria.getFormType() != null) {
          andClauses.add(" form.formType='" + searchCriteria.getFormType() + "' ");
        }
      }

      andClauses.add(createSearchClause(searchCriteria, searchTerm));

      if (searchCriteria != null) {
        // exclude system forms from results if need be, otherwise ignore
        if (!searchCriteria.isIncludeSystemForm()) {
          andClauses.add(" form.systemForm=false ");
        }
      }

      if (constraintBasedPermission.getIdConstraint() != null) {
        String idConstraints = join(constraintBasedPermission.getIdConstraint().getId(), false);
        String sqlIdSub = " form.id in (" + idConstraints + ")";
        andClauses.add(sqlIdSub);
      }
      for (String propName : constraintBasedPermission.getPropertyConstraints().keySet()) {
        PropertyConstraint pc = constraintBasedPermission.getPropertyConstraints().get(propName);
        if (pc.getName().equals("global")) {
          if (requestedAction.equals(PermissionType.READ)) {
            String access1 = " form.worldPermissionType in (" + join(RW, true) + ")";
            andClauses.add(access1);
          } else if (requestedAction.equals(PermissionType.WRITE)) {
            String access1 =
                " form.worldPermissionType = :" + bind(boundValues, requestedAction.name());
            andClauses.add(access1);
          }
        } else if (pc.getName().equals("group")) {
          if (requestedAction.equals(PermissionType.READ)) {
            String access1 = " form.groupPermissionType in (" + join(RW, true) + ")";
            andClauses.add(access1);
          } else if (requestedAction.equals(PermissionType.WRITE)) {
            String access1 =
                " form.groupPermissionType = :" + bind(boundValues, requestedAction.name());
            andClauses.add(access1);
          }
        } else if (pc.getName().equals("owner")) {
          if (requestedAction.equals(PermissionType.READ)) {
            String access1 = " form.ownerPermissionType in (" + join(RW, true) + ")";
            andClauses.add(access1);
          } else if (requestedAction.equals(PermissionType.WRITE)) {
            String access1 =
                " form.ownerPermissionType = :" + bind(boundValues, requestedAction.name());
            andClauses.add(access1);
          }

          String ownerRestriction = null;
          if (pc.getValue().equals("${self}")) {
            ownerRestriction = user.getUsername();
          } else if (!(pc.getValue().equals("*"))) {
            ownerRestriction = pc.getValue();
          }
          if (ownerRestriction != null) {
            andClauses.add(" owner.username= :" + bind(boundValues, ownerRestriction));
          }
        } else if (isEditInfoProperty(pc.getName())) {
          andClauses.add(" form." + pc.getName() + "= :" + bind(boundValues, pc.getValue()));
        }
      }
      if (constraintBasedPermission.getGroupConstraint() != null) {
        GroupConstraint gc = constraintBasedPermission.getGroupConstraint();
        String grpName = gc.getGroupName();
        andClauses.add("grp.uniqueName= :" + bind(boundValues, grpName));
      }

      StringBuilder baseQuery = new StringBuilder(" select distinct form.id");
      // the sort column must be selected for the union's order by to see it
      baseQuery.append(sortSelectColumn(sort));
      baseQuery.append(
          " from RSForm form left join User owner on form.owner_id=owner.id"
              + " left join UserGroup up on up.user_id=owner.id"
              + " left join rsGroup grp on grp.id=up.group_id");
      if (searchCriteria != null && searchCriteria.isInUserMenu()) {
        baseQuery.append(" inner join FormUserMenu menu on form.stableId=menu.formStableId");
      }
      if (!andClauses.isEmpty()) {
        baseQuery.append(" where ");
      }

      Iterator<String> it = andClauses.iterator();
      while (it.hasNext()) {
        String next = it.next();
        if (StringUtils.isBlank(next)) {
          continue;
        }
        baseQuery.append(next);
        if (it.hasNext()) {
          baseQuery.append(" and ");
        }
      }
      // remove any trailing 'and'
      if (baseQuery.lastIndexOf(" and ") == baseQuery.length() - 5) {
        baseQuery.replace(baseQuery.length() - 5, baseQuery.length(), "");
      }
      clausesToOr.add(baseQuery.toString());
    } // end permission loop

    if (!actionMatch) {
      return new SearchResultsImpl<>(Collections.emptyList(), 0, 0L);
    }

    Session session = sessionFactory.getCurrentSession();
    String allQuery;

    StringBuilder sb = new StringBuilder();
    Iterator<String> unions = clausesToOr.iterator();
    while (unions.hasNext()) {
      sb.append(unions.next());
      if (unions.hasNext()) {
        sb.append(" union ");
      }
    }
    sb.append(makeOrderBy(sort, pagCriteria == null ? null : pagCriteria.getSortOrder()));
    allQuery = sb.toString();
    log.debug(" all clause is [{}]", allQuery);

    String sqlCount = "select count(x.id) from (" + allQuery + ") as x";
    NativeQuery<?> countQuery = session.createNativeQuery(sqlCount);
    if (searchTerm != null) {
      countQuery.setParameter("searchTerm", searchTerm);
    }
    boundValues.forEach(countQuery::setParameter);
    // Hibernate 6: native SQL count(*) returns Long, not BigInteger
    Number count = (Number) countQuery.uniqueResult();

    NativeQuery query = session.createNativeQuery(allQuery);
    if (searchTerm != null) {
      query.setParameter("searchTerm", searchTerm);
    }
    boundValues.forEach(query::setParameter);
    if (pagCriteria != null) {
      query.setFirstResult(pagCriteria.getFirstResultIndex());
      query.setMaxResults(pagCriteria.getResultsPerPage());
    }

    long end = System.currentTimeMillis();
    log.info("time taken for form permission queries is: {}", (end - start));

    List<RSForm> forms = new ArrayList<>();
    if (sort == FormSort.ID) {
      // there is only a single result column
      List<Number> ids = query.list(); // preserve order
      for (Number id : ids) { // for debug purpose
        RSForm fmx = get(id.longValue());
        forms.add(fmx);
      }
    } else {
      // there are two result columns
      List<Object> results = query.list();
      for (Object row : results) {
        Object[] rowData = (Object[]) row;
        RSForm fmx = get(((Number) rowData[0]).longValue());
        forms.add(fmx);
      }
    }

    return new SearchResultsImpl<>(forms, pagCriteria, count.longValue());
  }

  private static final String NAME_TAG_WC_SEARCH =
      " form.name like :searchTerm or form.tmpTag like :searchTerm";

  // RSPAC-1749
  private String createSearchClause(FormSearchCriteria searchCriteria, String searchTerm) {
    StringBuilder sb = new StringBuilder();
    if (searchTerm != null) {
      sb.append("(").append(NAME_TAG_WC_SEARCH);
      if (!searchCriteria.isUserFormsOnly()) {
        // case 3
        sb.append(" or owner.username like :searchTerm");
      }
      // else case 1
      sb.append(")");
    }

    return sb.toString();
  }

  /** The column a sort key orders the native form listing by. */
  static String sortColumn(FormSort sort) {
    switch (sort) {
      case OWNER:
        return "owner.username";
      case PUBLISHING_STATE:
        return "publishingState";
      case MODIFICATION_DATE:
        return "modificationDate";
      case CREATION_DATE:
        return "creationDate";
      case CREATION_DATE_MILLIS:
        return "creationDateMillis";
      case MODIFICATION_DATE_MILLIS:
        return "modificationDateMillis";
      case NAME:
        return "name";
      case ID:
      default:
        return "id";
    }
  }

  /**
   * Extra select-list entry so the sort column is visible to the ORDER BY applied after the union.
   * Sorting by id needs nothing extra.
   */
  static String sortSelectColumn(FormSort sort) {
    if (sort == FormSort.ID) {
      return "";
    }
    String column = sortColumn(sort);
    return ", " + (sort == FormSort.OWNER ? column : "form." + column) + " ";
  }

  static String makeOrderBy(FormSort sort, SortOrder sortOrder) {
    return " order by " + sortColumn(sort) + " " + (sortOrder == null ? "" : sortOrder);
  }

  private String join(Collection<?> ids, boolean quote) {
    Collection<?> collectionToJoin;
    if (quote) {
      Set<String> quoted = new LinkedHashSet<>();
      for (Object id : ids) {
        quoted.add("'" + id + "'");
      }
      collectionToJoin = quoted;
    } else {
      collectionToJoin = ids;
    }
    return StringUtils.join(collectionToJoin, ",");
  }

  private boolean isEditInfoProperty(String name) {
    try {
      BeanUtils.getProperty(INFO, name);
    } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
      return false;
    }
    return true;
  }

  public List<RSForm> getAllCurrentNormalForms() {
    return getAllCurrentFormsByType(FormType.NORMAL);
  }

  public List<RSForm> getAllCurrentFormsByType(FormType type) {
    Session session = getSessionFactory().getCurrentSession();
    return session
        .createQuery("from RSForm where current =:curr and formType=:type ", RSForm.class)
        .setParameter("curr", true)
        .setParameter("type", type)
        .list();
  }

  @Override
  public RSForm getOriginalFromTemporaryForm(Long tempFormId) {
    Query<RSForm> q =
        getSession()
            .createQuery("from RSForm where tempForm.id =:id ", RSForm.class)
            .setParameter("id", tempFormId);
    List<RSForm> rc = q.list();
    return rc.isEmpty() ? null : rc.get(0);
  }

  public RSForm getMostRecentVersionForForm(String stableId) {
    Query<RSForm> q =
        getSession()
            .createQuery(
                "from RSForm form where form.stableID=:id "
                    + "and form.publishingState='PUBLISHED' order by form.version desc",
                RSForm.class)
            .setParameter("id", stableId)
            .setMaxResults(1);
    return getFirstResultOrNull(q);
  }

  @Override
  public RSForm get(Long id) {
    return get(id, false);
  }

  @Override
  public RSForm get(Long id, boolean includeDeletedFields) {
    if (!includeDeletedFields) {
      getSession().enableFilter("notdeleted");
    }
    return super.get(id);
  }

  @Override
  public RSForm getBasicDocumentForm() {
    Optional<RSForm> rc = getCurrentSystemFormByName(RecordFactory.BASIC_DOCUMENT_FORM_NAME);
    return rc.orElse(null);
  }

  @Override
  public Optional<RSForm> getCurrentSystemFormByName(String formName) {
    Query<RSForm> q =
        getSession()
            .createQuery(
                "from RSForm r where r.editInfo.name=:name"
                    + " and r.systemForm=:systemForm and current = true",
                RSForm.class)
            .setParameter("name", formName)
            .setParameter("systemForm", true);
    RSForm rc = getFirstResultOrNull(q);
    return Optional.ofNullable(rc);
  }

  /** Gets the first, current form which is an exact match to the supplied name. */
  @Override
  public RSForm findOldestFormByName(String name) {
    Query<RSForm> q =
        getSession()
            .createQuery(
                "from RSForm r where r.editInfo.name=:name"
                    + " and r.current = true order by r.editInfo.creationDateMillis asc",
                RSForm.class);
    q.setParameter("name", name).setMaxResults(1);
    return getOldestRsForm(q, name);
  }

  /** Gets the first, current form which is an exact match to the supplied name. */
  @Override
  public RSForm findOldestFormByNameForCreator(String name, String username) {
    Query<RSForm> q =
        getSession()
            .createQuery(
                "from RSForm r where r.editInfo.name=:name and r.current = true and"
                    + " r.editInfo.createdBy=:username order by r.editInfo.creationDateMillis asc",
                RSForm.class);
    q.setParameter("name", name).setParameter("username", username).setMaxResults(1);
    return getOldestRsForm(q, name);
  }

  @Nullable
  private RSForm getOldestRsForm(Query<RSForm> q, String name) {
    List<RSForm> rc = q.list();
    if (rc.isEmpty()) {
      log.info("No matching current form of name {}", name);
      return null;
    }
    RSForm oldest = rc.get(0);
    log.info("Oldest form with name {} is {}", name, oldest.getId());
    return getMostRecentVersionForForm(oldest.getStableID());
  }

  @Override
  public boolean removeFieldsFromForm(Long formId) {
    // Not a bulk delete: that bypasses the session, leaving loaded field forms managed and still
    // pointing at the form, which the flush then rejects once the form itself is removed.
    Session session = getSession();
    session
        .createQuery("from FieldForm where form.id=:formId", FieldForm.class)
        .setParameter("formId", formId)
        .list()
        .forEach(session::remove);
    return true;
  }

  @Override
  public Long countDocsCreatedFromForm(RSForm form) {
    List<Long> formIds =
        getSession()
            .createQuery(" select id from RSForm where stableID=:stableId", Long.class)
            .setParameter("stableId", form.getStableID())
            .list();
    if (formIds.isEmpty()) {
      return 0L;
    } else {
      return getSession()
          .createQuery(
              "select count(*) from StructuredDocument where form.id in :formIds", Long.class)
          .setParameterList("formIds", formIds)
          .uniqueResult();
    }
  }

  @Override
  public void transferOwnershipOfForms(User originalOwner, User newOwner, List<Long> ids) {
    Query<?> query =
        getSession()
            .createQuery(
                "UPDATE RSForm SET owner=:newOwner, editInfo.createdBy=:createdByWithDeleted WHERE"
                    + " id IN :ids")
            .setParameter("newOwner", newOwner)
            .setParameter("ids", ids)
            .setParameter("createdByWithDeleted", originalOwner.getUsername() + "(Deleted)");
    query.executeUpdate();
  }

  /***
   * Gets the forms used by other users.
   * Where there are multiple versions of the same form, each of those forms in the chain is included so
   * that all previous and later versions are also transferred to the sysadmin to maintain traceability.
   */
  @Override
  public List<RSForm> getFormsUsedByOtherUsers(User formOwner) {
    Session session = getSession();

    // Get all form IDs created by formOwner that are used by other users
    List<RSForm> formsUsedByOthers =
        session
            .createQuery(
                "select distinct sd.form from StructuredDocument sd where sd.form.id in "
                    + "(select id from RSForm form where form.owner=:owner) and sd.owner!=:owner",
                RSForm.class)
            .setParameter("owner", formOwner)
            .list();

    if (formsUsedByOthers.isEmpty()) {
      return Collections.emptyList();
    }

    Set<Long> allFormsIDs = traversePreviousVersions(formsUsedByOthers);
    Set<Long> newerVersionIds = traverseNewerVersions(formsUsedByOthers);

    allFormsIDs.addAll(newerVersionIds);

    return session
        .createQuery("from RSForm where id in :ids", RSForm.class)
        .setParameterList("ids", allFormsIDs)
        .list();
  }

  private Set<Long> traversePreviousVersions(List<RSForm> directlyUsedForms) {
    String sql =
        "select previousVersion.id from RSForm where id in :currentIds and previousVersion is not"
            + " null";
    return traverseFormVersions(directlyUsedForms, sql);
  }

  private Set<Long> traverseNewerVersions(List<RSForm> directlyUsedForms) {
    String sql = "select id from RSForm where previousVersion.id in :currentIds";
    return traverseFormVersions(directlyUsedForms, sql);
  }

  private Set<Long> traverseFormVersions(List<RSForm> directlyUsedForms, String sql) {
    Set<Long> allFormIds = new LinkedHashSet<>();
    Set<Long> currentFormIds = new LinkedHashSet<>();

    for (RSForm directlyUsed : directlyUsedForms) {
      currentFormIds.add(directlyUsed.getId());
      allFormIds.add(directlyUsed.getId());
    }

    while (!currentFormIds.isEmpty()) {
      List<Long> newerVersions =
          getSession()
              .createQuery(sql, Long.class)
              .setParameterList("currentIds", currentFormIds)
              .list();

      currentFormIds.clear();

      for (Long newerVersionId : newerVersions) {
        if (!allFormIds.contains(newerVersionId)) {
          allFormIds.add(newerVersionId);
          currentFormIds.add(newerVersionId);
        }
      }
    }

    return allFormIds;
  }

  /** Registers a value to bind and returns the unique parameter name to use in the SQL. */
  private static String bind(Map<String, Object> boundValues, Object value) {
    String name = "p" + boundValues.size();
    boundValues.put(name, value);
    return name;
  }

  /** MariaDB's ER_CHECKREAD: a locking write to a row changed after the transaction's snapshot. */
  private static final int RECORD_CHANGED_SINCE_LAST_READ = 1020;

  /**
   * The query space of the unmapped {@code RSForm.fieldsRevision} column. No entity uses it, so
   * changing the column neither flushes pending entity changes nor evicts cached forms.
   */
  private static final String FIELDS_REVISION_SPACE = "RSForm.fieldsRevision";

  @Override
  public long getFieldsRevision(Long formId) {
    Long revision =
        getSession()
            .createNativeQuery("select fieldsRevision from RSForm where id = :id", Long.class)
            .setParameter("id", formId)
            .addSynchronizedQuerySpace(FIELDS_REVISION_SPACE)
            .uniqueResult();
    if (revision == null) {
      throw new ObjectRetrievalFailureException(RSForm.class, formId);
    }
    return revision;
  }

  @Override
  public boolean advanceFieldsRevision(Long formId, long expectedRevision) {
    try {
      return updateFieldsRevision(
              "update RSForm set fieldsRevision = fieldsRevision + 1"
                  + " where id = :id and fieldsRevision = :expected",
              formId,
              expectedRevision)
          == 1;
    } catch (JDBCException e) {
      if (e.getErrorCode() != RECORD_CHANGED_SINCE_LAST_READ) {
        throw e;
      }
      log.warn("The fields of form {} changed after this save first read the database", formId);
      return false;
    }
  }

  @Override
  public boolean lockFieldsRevision(Long formId, long expectedRevision) {
    try {
      Long revision =
          getSession()
              .createNativeQuery(
                  "select fieldsRevision from RSForm where id = :id for update", Long.class)
              .setParameter("id", formId)
              .addSynchronizedQuerySpace(FIELDS_REVISION_SPACE)
              .uniqueResult();
      return revision != null && revision == expectedRevision;
    } catch (JDBCException e) {
      if (e.getErrorCode() != RECORD_CHANGED_SINCE_LAST_READ) {
        throw e;
      }
      log.warn("The fields of form {} changed after this action first read the database", formId);
      return false;
    }
  }

  @Override
  public void advanceFieldsRevision(Long formId) {
    getSession()
        .createNativeQuery("update RSForm set fieldsRevision = fieldsRevision + 1 where id = :id")
        .setParameter("id", formId)
        .addSynchronizedQuerySpace(FIELDS_REVISION_SPACE)
        .executeUpdate();
  }

  @Override
  public void restoreFieldsRevision(Long formId, long revision) {
    updateFieldsRevision(
        "update RSForm set fieldsRevision = :expected where id = :id", formId, revision);
  }

  private int updateFieldsRevision(String update, Long formId, long revision) {
    return getSession()
        .createNativeQuery(update)
        .setParameter("id", formId)
        .setParameter("expected", revision)
        .addSynchronizedQuerySpace(FIELDS_REVISION_SPACE)
        .executeUpdate();
  }
}
