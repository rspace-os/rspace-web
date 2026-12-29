package com.researchspace.service;

import com.researchspace.model.externalWorkflows.ExternalWorkFlow;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowData.ExternalService;
import com.researchspace.model.externalWorkflows.ExternalWorkFlowInvocation;
import java.util.List;
import java.util.Set;

public interface ExternalWorkFlowDataManager {
  void save(ExternalWorkFlowData data);

  Set<ExternalWorkFlowData> findWorkFlowDataByRSpaceContainerIdAndServiceType(
      long containerId, ExternalService type);

  void save(ExternalWorkFlowInvocation invocation);

  ExternalWorkFlowInvocation saveExternalWorkfFlowInvocation(
      String workflowId,
      String workflowName,
      String invocationId,
      List<ExternalWorkFlowData> allMatchingDataForThisInvocation,
      String state);

  ExternalWorkFlow findWorkFlowByExtIdAndName(String extId, String name);

  /**
   * Finds the workflow data of all the given fields for one service.
   *
   * @return one entry per row; rows of different fields can be equal by {@link
   *     ExternalWorkFlowData#equals}, so group by container id before putting them in a set
   */
  List<ExternalWorkFlowData> findAllExternalWorkFlowDataForFieldsAndServiceType(
      ExternalService externalService, List<Long> ids);
}
