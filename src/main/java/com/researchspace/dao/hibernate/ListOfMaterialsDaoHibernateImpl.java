package com.researchspace.dao.hibernate;

import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.dao.ListOfMaterialsDao;
import com.researchspace.model.core.GlobalIdPrefix;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.elninventory.ListOfMaterials;
import java.util.List;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.stereotype.Repository;

@Repository
public class ListOfMaterialsDaoHibernateImpl extends GenericDaoHibernate<ListOfMaterials, Long>
    implements ListOfMaterialsDao {

  public ListOfMaterialsDaoHibernateImpl(Class<ListOfMaterials> persistentClass) {
    super(persistentClass);
  }

  public ListOfMaterialsDaoHibernateImpl() {
    super(ListOfMaterials.class);
  }

  @Override
  public List<ListOfMaterials> findLomsByElnFieldIds(Long... elnFieldIds) {
    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "from ListOfMaterials where elnField.id in (:elnFieldIds)", ListOfMaterials.class)
        .setParameterList("elnFieldIds", elnFieldIds)
        .list();
  }

  @Override
  public List<ListOfMaterials> findLomsByInvRecGlobalId(GlobalIdentifier invRecGlobalId) {

    GlobalIdPrefix prefix = invRecGlobalId.getPrefix();
    if (!ListOfMaterialsDao.supportsReverseLookup(prefix)) {
      if (GlobalIdPrefix.BE.equals(prefix) || GlobalIdPrefix.IT.equals(prefix)) {
        return List.of(); // return early, workbench and templates shouldn't ever be on LoM
      }
      throw new IllegalArgumentException("unsupported lom search global id type");
    }

    String invRecTypeColumnName =
        switch (prefix) {
          case SA -> "sample_id";
          case SS -> "subSample_id";
          case IC -> "container_id";
          default -> "instrumentEntity_id";
        };

    List<Long> lomIds =
        sessionFactory
            .getCurrentSession()
            .createNativeQuery(
                "select distinct parentLom_id from MaterialUsage "
                    + " where "
                    + invRecTypeColumnName
                    + " = :invRecId")
            .setParameter("invRecId", invRecGlobalId.getDbId())
            .addScalar("parentLom_id", StandardBasicTypes.LONG)
            .list();
    if (lomIds.isEmpty()) {
      return List.of();
    }

    return sessionFactory
        .getCurrentSession()
        .createQuery(
            "from ListOfMaterials lom "
                + "left join fetch lom.elnField elnField "
                + "left join fetch elnField.structuredDocument "
                + "where lom.id in :lomIds",
            ListOfMaterials.class)
        .setParameterList("lomIds", lomIds)
        .list();
  }
}
