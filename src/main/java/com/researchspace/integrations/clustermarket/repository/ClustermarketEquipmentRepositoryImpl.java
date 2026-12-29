package com.researchspace.integrations.clustermarket.repository;

import com.researchspace.dao.GenericDaoHibernate;
import com.researchspace.integrations.clustermarket.model.ClustermarketEquipment;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository("clustermarketEquipmentRepository")
public class ClustermarketEquipmentRepositoryImpl
    extends GenericDaoHibernate<ClustermarketEquipment, Long>
    implements ClustermarketEquipmentRepository {
  public ClustermarketEquipmentRepositoryImpl() {
    super(ClustermarketEquipment.class);
  }

  @Override
  public List<ClustermarketEquipment> findByIds(List<Long> ids) {
    return sessionFactory
        .getCurrentSession()
        .createQuery("from ClustermarketEquipment where id in (:ids)", ClustermarketEquipment.class)
        .setParameterList("ids", ids)
        .list();
  }
}
