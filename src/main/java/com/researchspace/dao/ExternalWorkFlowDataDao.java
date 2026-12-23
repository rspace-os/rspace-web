package com.researchspace.dao;

import com.researchspace.model.externalWorkflows.ExternalWorkFlowData;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData.ExternalService;
import java.util.List;
import java.util.Set;

public interface ExternalWorkFlowDataDao extends GenericDao<ExternalWorkFlowData, Long> {

  Set<ExternalWorkFlowData> findWorkFlowDataByRSpaceContainerIdAndServiceType(
      long rspaceContainerId, ExternalService type);

  /**
   * Returns one entry per row, not a set: rows of different fields can be equal by {@link
   * ExternalWorkFlowData#equals}, so callers must group by container id before deduplicating.
   */
  List<ExternalWorkFlowData> findAllExternalWorkFlowDataForFieldsAndServiceType(
      ExternalService externalService, List<Long> ids);
}
