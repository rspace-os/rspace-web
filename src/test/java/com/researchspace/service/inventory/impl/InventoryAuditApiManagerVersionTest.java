package com.researchspace.service.inventory.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.researchspace.api.v1.model.ApiContainer;
import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.api.v1.model.ApiInstrumentTemplate;
import com.researchspace.api.v1.model.ApiInventoryRecordRevisionList;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.model.User;
import com.researchspace.model.audit.AuditedEntity;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.model.inventory.InstrumentTemplate;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.service.AuditManager;
import com.researchspace.service.UserManager;
import com.researchspace.testutils.TestFactory;
import jakarta.ws.rs.NotFoundException;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Pure unit tests for {@link InventoryAuditApiManagerImpl} (user-version lookups and the revisions
 * list), with a mocked {@link AuditManager} and {@link UserManager}. Envers-backed behaviour is
 * covered by the IT.
 */
public class InventoryAuditApiManagerVersionTest {

  private final AuditManager auditManager = Mockito.mock(AuditManager.class);
  private final UserManager userManager = Mockito.mock(UserManager.class);
  private final InventoryAuditApiManagerImpl mgr = new InventoryAuditApiManagerImpl();
  private final User user = TestFactory.createAnyUser("versionLookupUser");

  @BeforeEach
  public void setUp() {
    mgr.auditManager = auditManager;
    mgr.userManager = userManager;
  }

  @Test
  public void revisionsListPopulatesModifiedByFullName() {
    // the version-history dialog shows a "By" column, so each revision must carry the
    // editor's full name; fromInventoryRecord() only knows the username
    Sample current = sampleWithVersion(42L, 2L);
    Sample v1 = sampleWithVersion(42L, 1L);
    v1.setModifiedBy("alice");
    when(auditManager.getRevisionsForEntity(Sample.class, 42L))
        .thenReturn(List.of(new AuditedEntity<>(v1, 100L)));
    when(userManager.getFullNameByUsername("alice")).thenReturn("Alice Smith");

    ApiInventoryRecordRevisionList result = mgr.getInventoryRecordRevisions(current);

    assertThat(result.getRevisions()).hasSize(1);
    assertEquals("Alice Smith", result.getRevisions().get(0).getRecord().getModifiedByFullName());
  }

  @Test
  public void revisionsListResolvesEachAuthorFullNameOnce() {
    Sample current = sampleWithVersion(42L, 3L);
    Sample v1 = sampleWithVersion(42L, 1L);
    v1.setModifiedBy("alice");
    Sample v2 = sampleWithVersion(42L, 2L);
    v2.setModifiedBy("alice");
    when(auditManager.getRevisionsForEntity(Sample.class, 42L))
        .thenReturn(List.of(new AuditedEntity<>(v1, 100L), new AuditedEntity<>(v2, 200L)));
    when(userManager.getFullNameByUsername("alice")).thenReturn("Alice Smith");

    ApiInventoryRecordRevisionList result = mgr.getInventoryRecordRevisions(current);

    assertThat(result.getRevisions()).hasSize(2);
    result
        .getRevisions()
        .forEach(rev -> assertEquals("Alice Smith", rev.getRecord().getModifiedByFullName()));
    // repeated authors are resolved once: this endpoint is hot on heavily edited items
    verify(userManager, times(1)).getFullNameByUsername("alice");
  }

  @Test
  public void sampleVersionLookupReturnsLiveRecordForCurrentVersion() {
    Sample sample = TestFactory.createBasicSampleOutsideContainer(user);
    sample.setId(42L);
    sample.increaseVersion(); // current version 2

    ApiSample result = mgr.getApiSampleVersion(sample, 2L);

    assertNotNull(result);
    assertFalse(result.isHistoricalVersion());
    assertEquals(2L, result.getVersion());
    // current version is served from the live entity, no audit lookup
    verifyNoInteractions(auditManager);
  }

  @Test
  public void sampleVersionLookupResolvesNewestRevisionForRequestedVersion() {
    Sample current = sampleWithVersion(42L, 3L);
    Sample v2 = sampleWithVersion(42L, 2L);
    // the audit layer resolves a user version to the newest revision carrying it
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 42L, 2L))
        .thenReturn(380L);
    // the revision read targets SampleEntity so either discriminator value resolves
    when(auditManager.getObjectForRevision(SampleEntity.class, 42L, 380L))
        .thenReturn(new AuditedEntity<>(v2, 380L));

    ApiSample result = mgr.getApiSampleVersion(current, 2L);

    assertNotNull(result);
    assertTrue(result.isHistoricalVersion());
    assertEquals(2L, result.getVersion());
    assertEquals(380L, result.getRevisionId());
    assertEquals("SA42v2", result.getGlobalId());
  }

  @Test
  public void sampleVersionLookupSurvivesNullCurrentVersion() {
    // legacy rows can hold a null version column; the lookup must not NPE on them
    Sample current = sampleWithVersion(42L, 1L);
    ReflectionTestUtils.setField(current, "version", null);
    Sample v1 = sampleWithVersion(42L, 1L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 42L, 1L))
        .thenReturn(100L);
    when(auditManager.getObjectForRevision(SampleEntity.class, 42L, 100L))
        .thenReturn(new AuditedEntity<>(v1, 100L));

    ApiSample result = mgr.getApiSampleVersion(current, 1L);

    assertNotNull(result);
    assertTrue(result.isHistoricalVersion());
  }

  @Test
  public void sampleVersionLookupReturnsNullForUnknownVersion() {
    Sample current = sampleWithVersion(42L, 3L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 42L, 99L))
        .thenReturn(null);

    assertNull(mgr.getApiSampleVersion(current, 99L));
  }

  @Test
  public void subSampleVersionLookupReturnsLiveRecordForCurrentVersion() {
    SubSample current = subSampleWithVersion(9L, 2L);

    ApiSubSample result = mgr.getApiSubSampleVersion(current, 2L);

    assertNotNull(result);
    assertFalse(result.isHistoricalVersion());
    assertEquals(2L, result.getVersion());
    verifyNoInteractions(auditManager);
  }

  @Test
  public void instrumentVersionLookupReturnsLiveRecordForCurrentVersion() {
    Instrument current = instrumentWithVersion(7L, 1L);

    ApiInstrument result = mgr.getApiInstrumentVersion(current, 1L);

    assertNotNull(result);
    assertFalse(result.isHistoricalVersion());
    verifyNoInteractions(auditManager);
  }

  @Test
  public void subSampleVersionLookupResolvesHistoricalSnapshot() {
    SubSample current = subSampleWithVersion(9L, 2L);
    SubSample v1 = subSampleWithVersion(9L, 1L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 9L, 1L))
        .thenReturn(100L);
    when(auditManager.getObjectForRevision(SubSample.class, 9L, 100L))
        .thenReturn(new AuditedEntity<>(v1, 100L));

    ApiSubSample result = mgr.getApiSubSampleVersion(current, 1L);

    assertNotNull(result);
    assertTrue(result.isHistoricalVersion());
    assertEquals(1L, result.getVersion());
    assertEquals(100L, result.getRevisionId());
    assertEquals("SS9v1", result.getGlobalId());
  }

  @Test
  public void containerRevisionExcludesLiveLocations() {
    Container v1 = containerWithVersion(10L, 1L);
    when(auditManager.getObjectForRevision(Container.class, 10L, 100L))
        .thenReturn(new AuditedEntity<>(v1, 100L));

    ApiContainer result = mgr.getApiContainerRevision(10L, 100L);

    assertNotNull(result);
    assertEquals(100L, result.getRevisionId());
    assertEquals("IC10v1", result.getGlobalId());
    // locations are @NotAudited: a snapshot must not serialize present-day contents
    assertNull(result.getLocations());
  }

  @Test
  public void containerVersionLookupResolvesHistoricalSnapshot() {
    Container current = containerWithVersion(10L, 3L);
    Container v2 = containerWithVersion(10L, 2L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 10L, 2L))
        .thenReturn(250L);
    when(auditManager.getObjectForRevision(Container.class, 10L, 250L))
        .thenReturn(new AuditedEntity<>(v2, 250L));

    ApiContainer result = mgr.getApiContainerVersion(current, 2L);

    assertNotNull(result);
    assertTrue(result.isHistoricalVersion());
    assertEquals(2L, result.getVersion());
    assertEquals(250L, result.getRevisionId());
    assertEquals("IC10v2", result.getGlobalId());
    assertNull(result.getLocations());
  }

  @Test
  public void containerVersionLookupReturnsLiveRecordForCurrentVersion() {
    Container current = containerWithVersion(10L, 1L);

    ApiContainer result = mgr.getApiContainerVersion(current, 1L);

    assertNotNull(result);
    assertFalse(result.isHistoricalVersion());
    verifyNoInteractions(auditManager);
  }

  @Test
  public void instrumentVersionLookupResolvesHistoricalSnapshot() {
    Instrument current = instrumentWithVersion(7L, 2L);
    Instrument v1 = instrumentWithVersion(7L, 1L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 7L, 1L))
        .thenReturn(100L);
    when(auditManager.getObjectForRevision(Instrument.class, 7L, 100L))
        .thenReturn(new AuditedEntity<>(v1, 100L));

    ApiInstrument result = mgr.getApiInstrumentVersion(current, 1L);

    assertNotNull(result);
    assertTrue(result.isHistoricalVersion());
    assertEquals(100L, result.getRevisionId());
    assertEquals("IN7v1", result.getGlobalId());
  }

  @Test
  public void instrumentTemplateVersionLookupResolvesOneRevision() {
    InstrumentTemplate current = instrumentTemplateWithVersion(7L, 3L);
    InstrumentTemplate v2 = instrumentTemplateWithVersion(7L, 2L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 7L, 2L))
        .thenReturn(380L);
    when(auditManager.getObjectForRevision(InstrumentTemplate.class, 7L, 380L))
        .thenReturn(new AuditedEntity<>(v2, 380L));

    ApiInstrumentTemplate result = mgr.getApiInstrumentTemplateVersion(current, 2L);

    assertNotNull(result);
    assertTrue(result.isHistoricalVersion());
    assertEquals(2L, result.getVersion());
    assertEquals(380L, result.getRevisionId());
    // the full revision history must not be built to find one version
    verify(auditManager, never()).getRevisionsForEntity(any(), any());
  }

  @Test
  public void instrumentTemplateUnknownVersionStillThrowsNotFound() {
    InstrumentTemplate current = instrumentTemplateWithVersion(7L, 3L);
    when(auditManager.getRevisionNumberForInventoryRecordVersion(current.getClass(), 7L, 99L))
        .thenReturn(null);

    NotFoundException ex =
        assertThrows(
            NotFoundException.class, () -> mgr.getApiInstrumentTemplateVersion(current, 99L));
    assertEquals("No Instrument Template with id=7 and version=99 has been found", ex.getMessage());
  }

  private Sample sampleWithVersion(Long id, Long version) {
    Sample sample = TestFactory.createBasicSampleOutsideContainer(user);
    sample.setId(id);
    bumpToVersion(sample, version);
    return sample;
  }

  private SubSample subSampleWithVersion(Long id, Long version) {
    SubSample subSample =
        TestFactory.createBasicSampleOutsideContainer(user).getSubSamples().get(0);
    subSample.setId(id);
    bumpToVersion(subSample, version);
    return subSample;
  }

  private Container containerWithVersion(Long id, Long version) {
    try {
      Container container = TestFactory.createListContainer(user);
      container.setId(id);
      bumpToVersion(container, version);
      return container;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private Instrument instrumentWithVersion(Long id, Long version) {
    Instrument instrument = new Instrument();
    instrument.setId(id);
    instrument.setName("test instrument");
    instrument.setOwner(user);
    bumpToVersion(instrument, version);
    return instrument;
  }

  private InstrumentTemplate instrumentTemplateWithVersion(Long id, Long version) {
    InstrumentTemplate template = new InstrumentTemplate();
    template.setId(id);
    template.setName("test instrument template");
    template.setOwner(user);
    bumpToVersion(template, version);
    return template;
  }

  private void bumpToVersion(InventoryRecord record, Long version) {
    for (long v = 1; v < version; v++) {
      record.increaseVersion();
    }
  }
}
