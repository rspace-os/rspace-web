package com.researchspace.api.v1.controller;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import com.researchspace.model.EcatImage;
import com.researchspace.model.User;
import com.researchspace.model.permissions.IPermissionUtils;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.record.Record;
import com.researchspace.service.RecordManager;
import com.researchspace.testutils.TestFactory;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.CacheManager;

@ExtendWith(MockitoExtension.class)
class FilesAPIHandlerTest {

  private @Mock RecordManager recordManager;
  private @Mock IPermissionUtils permissionUtils;
  private @Mock CacheManager cacheManager;

  @Test
  void appliesAQueuedPermissionRefreshBeforeTheReadCheck() {
    User user = TestFactory.createAnyUser("any");
    EcatImage image = TestFactory.createEcatImage(1L);
    when(recordManager.getSafeNull(1L)).thenReturn(Optional.<Record>of(image));
    when(permissionUtils.isRecordAccessPermitted(user, image, PermissionType.READ))
        .thenReturn(true);
    FilesAPIHandler handler = new FilesAPIHandler(recordManager, permissionUtils, cacheManager);

    assertSame(image, handler.getMediaFileIfPermitted(1L, user, true));

    InOrder order = inOrder(permissionUtils);
    order.verify(permissionUtils).refreshCacheIfNotified();
    order.verify(permissionUtils).isRecordAccessPermitted(user, image, PermissionType.READ);
  }
}
