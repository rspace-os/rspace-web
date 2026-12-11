package com.researchspace.service.impl;

import com.researchspace.dao.EcatImageAnnotationDao;
import com.researchspace.model.EcatImageAnnotation;
import com.researchspace.model.Thumbnail.SourceType;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.BaseRecord;
import com.researchspace.model.record.BaseRecordAdaptable;
import com.researchspace.service.EcatImageAnnotationManager;
import java.util.Optional;
import org.apache.shiro.authz.AuthorizationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service("ecatImageAnnotationManager")
public class EcatImageAnnotationManagerImpl implements EcatImageAnnotationManager {

  Logger logger = LoggerFactory.getLogger(EcatImageAnnotationManager.class);
  @Autowired private EcatImageAnnotationDao ecatImageAnnotationDao;

  @Autowired private BaseRecordAdaptable recordAdapter;

  @Autowired private ApplicationEventPublisher publisher;

  @Autowired private IPermissionUtils permUtils;

  @Override
  public EcatImageAnnotation get(long id, User user) {
    EcatImageAnnotation annot = ecatImageAnnotationDao.get(id);
    return annot; // init for hibernate
  }

  @Override
  public EcatImageAnnotation save(EcatImageAnnotation ecatImageAnnotation, User user) {

    EcatImageAnnotation annotation = ecatImageAnnotationDao.save(ecatImageAnnotation);

    // Whether creating a new annotation or editing an existing one,
    // we want to clear all thumbnails for our image id and parent id.
    publisher.publishEvent(
        new ThumbnailSourceUpdateEvent(
            this, SourceType.IMAGE, annotation.getImageId(), annotation.getParentId()));

    return annotation;
  }

  @Override
  public void delete(long id, User user) throws Exception {
    EcatImageAnnotation annotation = ecatImageAnnotationDao.get(id);

    Long sourceId = null;
    Long parentId = null;
    if (annotation != null) {
      sourceId = annotation.getImageId();
      parentId = annotation.getParentId();
    }

    ecatImageAnnotationDao.remove(id);

    if (sourceId != null) {
      publisher.publishEvent(
          new ThumbnailSourceUpdateEvent(this, SourceType.IMAGE, sourceId, parentId));
    }
  }

  @Override
  public EcatImageAnnotation getByParentIdAndImageId(long parentId, long imageId, User user) {
    if (user == null) {
      logger.warn("user is null, it should be non-null for permissions.");
    }
    EcatImageAnnotation ann = ecatImageAnnotationDao.getFromParentIdAndImageId(parentId, imageId);
    if (ann != null) {
      Optional<BaseRecord> br = recordAdapter.getAsBaseRecord(ann);
      if (!br.isPresent()
          || (user != null && !permUtils.isPermitted(br.get(), PermissionType.READ, user))) {
        throw new AuthorizationException(
            "Unauthorised attempt to access annotation "
                + ann.getId()
                + " by "
                + user.getUsername());
      }
    }
    return ann;
  }
}
