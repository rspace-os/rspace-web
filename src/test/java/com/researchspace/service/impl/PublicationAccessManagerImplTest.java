package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.researchspace.dao.RecordGroupSharingDao;
import com.researchspace.model.RecordGroupSharing;
import com.researchspace.model.User;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.testutils.TestFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PublicationAccessManagerImplTest {

  private static final Long RECORD_ID = 1L;

  @Mock RecordGroupSharingDao groupshareRecordDao;
  @Mock SystemPropertyPermissionManager systemPropertyPermissionManager;
  @InjectMocks PublicationAccessManagerImpl manager;

  private final User allowed = TestFactory.createAnyUser("allowed");
  private final User denied = TestFactory.createAnyUser("denied");

  @Test
  void publishedWhenAnyPublisherMayStillPublish() {
    setSharings(publication(denied), publication(allowed));
    setMayPublish(denied, false);
    setMayPublish(allowed, true);
    assertTrue(manager.isPublishedByAllowedPublisher(RECORD_ID));
  }

  @Test
  void notPublishedWhenEveryPublisherIsDenied() {
    setSharings(publication(denied));
    setMayPublish(denied, false);
    assertFalse(manager.isPublishedByAllowedPublisher(RECORD_ID));
  }

  @Test
  void sharingWithoutAPublicLinkDoesNotCount() {
    RecordGroupSharing groupShare = publication(allowed);
    groupShare.setPublicLink(null);
    setSharings(groupShare);
    assertFalse(manager.isPublishedByAllowedPublisher(RECORD_ID));
    verify(systemPropertyPermissionManager, never())
        .isPropertyAllowed(allowed, SystemPropertyName.PUBLIC_SHARING);
  }

  @Test
  void notPublishedWithNoSharings() {
    setSharings();
    assertFalse(manager.isPublishedByAllowedPublisher(RECORD_ID));
  }

  private RecordGroupSharing publication(User publisher) {
    RecordGroupSharing publication = new RecordGroupSharing();
    publication.setSharedBy(publisher);
    publication.setPublicLink("link-" + publisher.getUsername());
    return publication;
  }

  private void setSharings(RecordGroupSharing... sharings) {
    when(groupshareRecordDao.getRecordGroupSharingsForRecord(RECORD_ID))
        .thenReturn(List.of(sharings));
  }

  private void setMayPublish(User publisher, boolean mayPublish) {
    when(systemPropertyPermissionManager.isPropertyAllowed(
            publisher, SystemPropertyName.PUBLIC_SHARING))
        .thenReturn(mayPublish);
  }
}
