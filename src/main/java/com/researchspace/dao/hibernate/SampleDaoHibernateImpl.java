package com.researchspace.dao.hibernate;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.SearchResultsImpl;
import com.researchspace.dao.SampleDao;
import com.researchspace.model.FileProperty;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.field.InventoryEntityField;
import jakarta.persistence.LockModeType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.hibernate.search.mapper.orm.Search;
import org.hibernate.search.mapper.orm.session.SearchSession;
import org.springframework.stereotype.Repository;

@Repository("sampleDao")
public class SampleDaoHibernateImpl extends InventoryDaoHibernate<Sample, Long>
    implements SampleDao {

  private static final String PARENT_TEMPLATE_ID = "parentTemplateId";
  private static final String FROM_SAMPLE_WHERE = "from Sample s where ";
  // property names are STemplate/STemplateLinkedVersion: JavaBeans keeps the leading
  // double-uppercase of the getter. "from Sample" already excludes templates; no template=false
  // needed
  private static final String OLDER_TEMPLATE_VERSION_FOR_OWNER =
      " owner=:owner and deleted=false "
          + " and STemplate.id=:parentTemplateId "
          + " and STemplateLinkedVersion < :parentTemplateMaxVersion";

  public SampleDaoHibernateImpl(Class<Sample> persistentClass) {
    super(persistentClass);
  }

  public SampleDaoHibernateImpl() {
    super(Sample.class);
  }

  @Override
  public List<Sample> findSamplesByName(String name, User user) {

    return sessionFactory
        .getCurrentSession()
        .createQuery("from Sample where editInfo.name=:name and owner=:owner", Sample.class)
        .setParameter("name", name)
        .setParameter("owner", user)
        .list();
  }

  @Override
  public ISearchResults<Sample> getSamplesForUser(
      PaginationCriteria<Sample> pgCrit,
      Long parentTemplateId,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      User user) {
    return getSamplesForUser(pgCrit, parentTemplateId, ownedBy, deletedItemsOption, null, user);
  }

  @Override
  public ISearchResults<Sample> getSamplesForUser(
      PaginationCriteria<Sample> pgCrit,
      Long parentTemplateId,
      String ownedBy,
      InventorySearchDeletedOption deletedItemsOption,
      Boolean requestable,
      User user) {

    List<String> userGroupMembers =
        invPermissionUtils.getUsernameOfUserAndAllMembersOfTheirGroups(user);
    List<String> userGroupsUniqueNames =
        user.getGroups().stream().map(Group::getUniqueName).collect(Collectors.toList());
    List<String> visibleOwners = invPermissionUtils.getOwnersVisibleWithUserRole(user);
    String ownedByAndPermittedItemsQueryFragment =
        getOwnedByAndPermittedItemsSqlQueryFragment(
            ownedBy, user, userGroupMembers, userGroupsUniqueNames, visibleOwners);
    String requestableQueryFragment = requestable == null ? "" : "and requestable=:requestable ";

    if (pgCrit == null) {
      pgCrit = PaginationCriteria.createDefaultForClass(Sample.class);
    }
    String orderByFragment = getOrderBySqlFragmentForInventoryRecord(pgCrit);
    String deletedFragment = getDeletedSqlFragmentForInventoryRecord(deletedItemsOption);
    int startPosition = pgCrit.getFirstResultIndex();
    int maxResult = pgCrit.getResultsPerPage();

    boolean limitByParentTemplate = parentTemplateId != null;
    // property name is STemplate: JavaBeans decapitalize keeps the leading double-uppercase of
    // getSTemplate()
    String parentTemplateQueryFragment =
        limitByParentTemplate ? "and STemplate.id=:parentTemplateId " : "";

    // type() discriminator anchor (matching the instrument DAOs): keeps the WHERE clause
    // non-empty when deletedOption=INCLUDE makes the deleted fragment blank; redundant with the
    // discriminator Hibernate adds for the concrete entity
    Query<Long> countQueryBase =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "select count(s) from Sample s where "
                    + connectSqlConditionsWithAnd(deletedFragment, " type(s) = Sample ")
                    + parentTemplateQueryFragment
                    + requestableQueryFragment
                    + ownedByAndPermittedItemsQueryFragment,
                Long.class);
    if (limitByParentTemplate) {
      countQueryBase.setParameter(PARENT_TEMPLATE_ID, parentTemplateId);
    }
    if (requestable != null) {
      countQueryBase.setParameter("requestable", requestable);
    }
    Query<Long> countQueryWithParams =
        addQueryParams(
            ownedBy, user, countQueryBase, visibleOwners, userGroupMembers, userGroupsUniqueNames);
    long allSamplesCount = countQueryWithParams.getSingleResult();
    if (allSamplesCount == 0) {
      return new SearchResultsImpl<>(new ArrayList<>(), pgCrit, 0);
    }

    Query<Sample> samplePageQueryBase =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                FROM_SAMPLE_WHERE
                    + connectSqlConditionsWithAnd(deletedFragment, " type(s) = Sample ")
                    + parentTemplateQueryFragment
                    + requestableQueryFragment
                    + ownedByAndPermittedItemsQueryFragment
                    + orderByFragment,
                Sample.class)
            .setFirstResult(startPosition)
            .setMaxResults(maxResult);
    if (limitByParentTemplate) {
      samplePageQueryBase.setParameter(PARENT_TEMPLATE_ID, parentTemplateId);
    }
    if (requestable != null) {
      samplePageQueryBase.setParameter("requestable", requestable);
    }
    Query<Sample> samplePageQueryWithParams =
        addQueryParams(
            ownedBy,
            user,
            samplePageQueryBase,
            visibleOwners,
            userGroupMembers,
            userGroupsUniqueNames);
    List<Sample> pageOfSamples = samplePageQueryWithParams.list();
    return new SearchResultsImpl<>(pageOfSamples, pgCrit, allSamplesCount);
  }

  @Override
  public ISearchResults<Sample> getRequestableSamples(
      PaginationCriteria<Sample> pgCrit, String ownedBy, String query) {
    if (pgCrit == null) {
      pgCrit = PaginationCriteria.createDefaultForClass(Sample.class);
    }
    // a trashed sample cannot be requested, so it is never listed
    StringBuilder where =
        new StringBuilder(
                connectSqlConditionsWithAnd(
                    getDeletedSqlFragmentForInventoryRecord(InventorySearchDeletedOption.EXCLUDE),
                    " type(s) = Sample "))
            .append("and requestable=true ");
    if (StringUtils.isNotEmpty(ownedBy)) {
      where.append("and owner.username=:ownedBy ");
    }
    if (StringUtils.isNotBlank(query)) {
      // '!' escapes % and _ in the user's text, see nameContainsPattern
      where.append("and lower(editInfo.name) like :nameQuery escape '!' ");
    }

    Query<Long> countQuery =
        sessionFactory
            .getCurrentSession()
            .createQuery("select count(s) from Sample s where " + where, Long.class);
    long allSamplesCount = bindRequestableSearch(countQuery, ownedBy, query).getSingleResult();
    if (allSamplesCount == 0) {
      return new SearchResultsImpl<>(new ArrayList<>(), pgCrit, 0);
    }
    Query<Sample> pageQuery =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                FROM_SAMPLE_WHERE + where + getOrderBySqlFragmentForInventoryRecord(pgCrit),
                Sample.class)
            .setFirstResult(pgCrit.getFirstResultIndex())
            .setMaxResults(pgCrit.getResultsPerPage());
    List<Sample> pageOfSamples = bindRequestableSearch(pageQuery, ownedBy, query).list();
    return new SearchResultsImpl<>(pageOfSamples, pgCrit, allSamplesCount);
  }

  private static <T> Query<T> bindRequestableSearch(Query<T> q, String ownedBy, String query) {
    if (StringUtils.isNotEmpty(ownedBy)) {
      q.setParameter("ownedBy", ownedBy);
    }
    if (StringUtils.isNotBlank(query)) {
      q.setParameter("nameQuery", nameContainsPattern(query));
    }
    return q;
  }

  /** A LIKE pattern matching names that contain the text, with % and _ taken literally. */
  private static String nameContainsPattern(String text) {
    String escaped =
        text.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
    return "%" + escaped + "%";
  }

  @Override
  public GlobalIdentifier getSampleGlobalIdFromFieldId(Long fieldId) {
    InventoryEntityField field =
        sessionFactory
            .getCurrentSession()
            .createQuery("from InventoryEntityField where id=:fieldId", InventoryEntityField.class)
            .setParameter("fieldId", fieldId)
            .getSingleResult();
    if (field == null) {
      return null;
    }
    return field.getSample().getOid();
  }

  @Override
  public List<Sample> getSamplesLinkingOlderTemplateVersionForUser(
      Long templateId, Long version, User user) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(FROM_SAMPLE_WHERE + OLDER_TEMPLATE_VERSION_FOR_OWNER, Sample.class)
        .setParameter("owner", user)
        .setParameter(PARENT_TEMPLATE_ID, templateId)
        .setParameter("parentTemplateMaxVersion", version)
        .list();
  }

  @Override
  public long countSamplesLinkingOlderTemplateVersionForUser(
      Long templateId, Long version, User user) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "select count(s) " + FROM_SAMPLE_WHERE + OLDER_TEMPLATE_VERSION_FOR_OWNER, Long.class)
        .setParameter("owner", user)
        .setParameter(PARENT_TEMPLATE_ID, templateId)
        .setParameter("parentTemplateMaxVersion", version)
        .getSingleResult();
  }

  @Override
  public Sample persistNewSample(Sample sample) {
    /*
     * we use 'persist' here rather than standard 'merge' to avoid
     * ConstraintViolationException thrown by Sample.subSamples @Size annotation.
     *
     * more details: https://stackoverflow.com/q/37595918/639863
     */
    getSession().persist(sample);
    return get(sample.getId());
  }

  @Override
  public int saveIconId(SampleEntity sample, Long iconId) {
    // DML targets SampleEntity (the mapped superclass) so it applies to both samples and
    // templates. Using "update Sample ..." would silently skip template rows.
    Query<?> q = getSession().createQuery("update SampleEntity set iconId=:iconId where id = :id");
    q.setParameter("iconId", iconId);
    q.setParameter("id", sample.getId());
    return q.executeUpdate();
  }

  @Override
  public Sample saveAndReindexSubSamples(Sample sample) {
    Session ssnx = sessionFactory.getCurrentSession();
    SearchSession searchSession = Search.session(ssnx);
    sample.getSubSamples().forEach(searchSession.indexingPlan()::addOrUpdate);
    return save(sample);
  }

  @Override
  public List<Sample> getAllUsingImage(FileProperty fileProperty) {
    // Intentionally restricted to Sample rows (template=false). The template DAO's
    // getAllTemplatesUsingImage handles the template side; callers that need both invoke both DAOs.
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "from Sample where imageFileProperty=:fileProperty OR"
                + " thumbnailFileProperty=:fileProperty",
            Sample.class)
        .setParameter("fileProperty", fileProperty)
        .list();
  }

  @Override
  public boolean entityNameExistsForUser(String name, User owner) {
    // Query SampleEntity to count across BOTH discriminator values (samples and templates),
    // preserving the legacy behaviour that treated them as a single name-uniqueness namespace.
    // The explicit editInfo.name path is required: unqualified embedded sub-properties (like
    // "name") resolve only on concrete-leaf persisters, not on the abstract hierarchy root.
    long count =
        sessionFactory
            .getCurrentSession()
            .createQuery(
                "select count(se) from SampleEntity se where se.editInfo.name=:name and"
                    + " se.owner=:owner and se.deleted=false",
                Long.class)
            .setParameter("name", name)
            .setParameter("owner", owner)
            .getSingleResult();
    return count > 0;
  }

  @Override
  public Sample getWithSharedLock(Long id) {
    return sessionFactory
        .getCurrentSession()
        .createQuery("from Sample where id = :id", Sample.class)
        .setParameter("id", id)
        .setLockMode(LockModeType.PESSIMISTIC_READ)
        .uniqueResult();
  }

  @Override
  public void refreshForUpdate(SampleEntity sample) {
    // refresh would drop unflushed changes, and fails for a sample not yet inserted
    sessionFactory.getCurrentSession().flush();
    sessionFactory.getCurrentSession().refresh(sample, LockModeType.PESSIMISTIC_WRITE);
  }
}
