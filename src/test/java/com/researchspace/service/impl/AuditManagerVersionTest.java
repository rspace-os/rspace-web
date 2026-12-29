package com.researchspace.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.researchspace.dao.AuditDao;
import com.researchspace.model.inventory.Sample;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Pure unit tests for the user-version-to-revision lookup on {@link AuditManagerImpl}, whose null
 * result drives the 404 contract of every inventory version endpoint (RSDEV-1141).
 */
public class AuditManagerVersionTest {

  private final AuditDao auditDao = mock(AuditDao.class);
  private final AuditManagerImpl auditManager = new AuditManagerImpl();

  @BeforeEach
  public void setUp() {
    ReflectionTestUtils.setField(auditManager, "auditDao", auditDao);
  }

  @Test
  public void unknownVersionResolvesToNull() {
    assertNull(auditManager.getRevisionNumberForInventoryRecordVersion(Sample.class, 42L, 99L));
  }

  @Test
  public void newestRevisionFromTheDaoIsReturned() {
    when(auditDao.getNewestRevisionNumberForInventoryRecordVersion(Sample.class, 42L, 2L))
        .thenReturn(380);

    assertEquals(
        380L,
        auditManager.getRevisionNumberForInventoryRecordVersion(Sample.class, 42L, 2L).longValue());
  }
}
