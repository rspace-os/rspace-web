package com.researchspace.service.impl;

import com.researchspace.dao.RecordGroupSharingDao;
import com.researchspace.service.PublicationAccessManager;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class PublicationAccessManagerImpl implements PublicationAccessManager {

  private @Autowired RecordGroupSharingDao groupshareRecordDao;
  private @Autowired SystemPropertyPermissionManager systemPropertyPermissionManager;

  @Override
  public boolean isPublishedByAllowedPublisher(Long recordId) {
    return groupshareRecordDao.getRecordGroupSharingsForRecord(recordId).stream()
        .anyMatch(
            rgs ->
                rgs.getPublicLink() != null
                    && systemPropertyPermissionManager.isPropertyAllowed(
                        rgs.getSharedBy(), SystemPropertyName.PUBLIC_SHARING));
  }
}
