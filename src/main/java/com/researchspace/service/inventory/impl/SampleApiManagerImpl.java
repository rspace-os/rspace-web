package com.researchspace.service.inventory.impl;

import com.axiope.search.InventorySearchConfig.InventorySearchDeletedOption;
import com.researchspace.api.v1.auth.ApiRuntimeException;
import com.researchspace.api.v1.model.ApiExtraField;
import com.researchspace.api.v1.model.ApiExtraField.ExtraFieldTypeEnum;
import com.researchspace.api.v1.model.ApiFieldToModelFieldFactory;
import com.researchspace.api.v1.model.ApiInventoryEntityField;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.api.v1.model.ApiSample;
import com.researchspace.api.v1.model.ApiSampleInfo;
import com.researchspace.api.v1.model.ApiSampleSearchResult;
import com.researchspace.api.v1.model.ApiSampleTemplate;
import com.researchspace.api.v1.model.ApiSampleTemplateInfo;
import com.researchspace.api.v1.model.ApiSampleTemplatePost;
import com.researchspace.api.v1.model.ApiSampleTemplateSearchResult;
import com.researchspace.api.v1.model.ApiSampleWithFullSubSamples;
import com.researchspace.api.v1.model.ApiSampleWithoutSubSamples;
import com.researchspace.api.v1.model.ApiSubSample;
import com.researchspace.api.v1.model.ApiSubSampleInfo;
import com.researchspace.api.v1.model.ApiSubSampleNote;
import com.researchspace.core.util.ISearchResults;
import com.researchspace.core.util.jsonserialisers.LocalDateDeserialiser;
import com.researchspace.dao.SampleDao;
import com.researchspace.dao.SampleTemplateDao;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.events.InventoryAccessEvent;
import com.researchspace.model.events.InventoryCreationEvent;
import com.researchspace.model.events.InventoryDeleteEvent;
import com.researchspace.model.events.InventoryEditingEvent;
import com.researchspace.model.events.InventoryMoveEvent;
import com.researchspace.model.events.InventoryRestoreEvent;
import com.researchspace.model.events.InventoryTransferEvent;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.Container.ContainerType;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.InventorySeriesNamingHelper;
import com.researchspace.model.inventory.MovableInventoryRecord;
import com.researchspace.model.inventory.Sample;
import com.researchspace.model.inventory.SampleEntity;
import com.researchspace.model.inventory.SampleTemplate;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.inventory.field.InventoryEntityField;
import com.researchspace.model.inventory.field.InventoryLinkField;
import com.researchspace.model.record.IActiveUserStrategy;
import com.researchspace.model.units.QuantityInfo;
import com.researchspace.model.units.QuantityUtils;
import com.researchspace.service.MessageSourceUtils;
import com.researchspace.service.SystemPropertyName;
import com.researchspace.service.SystemPropertyPermissionManager;
import com.researchspace.service.exceptions.RequestFieldValidationException;
import com.researchspace.service.inventory.InventoryAuditApiManager;
import com.researchspace.service.inventory.InventoryFieldNameUniquenessValidator;
import com.researchspace.service.inventory.InventoryMoveHelper;
import com.researchspace.service.inventory.SampleApiManager;
import com.researchspace.service.inventory.SampleRequestApiManager;
import com.researchspace.service.inventory.SubSampleApiManager;
import com.researchspace.service.inventory.operations.OperationFieldNames;
import jakarta.ws.rs.NotFoundException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.helper.Validate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.validation.BindException;

@Service("sampleApiManager")
public class SampleApiManagerImpl extends InventoryApiManagerImpl<SampleEntity>
    implements SampleApiManager {

  public static final String SAMPLE_DEFAULT_NAME = "Generic Sample";

  private @Autowired SubSampleApiManager subSampleMgr;
  private @Autowired SampleDao sampleDao;
  private @Autowired SampleTemplateDao sampleTemplateDao;
  private @Autowired InventoryMoveHelper inventoryMoveHelper;
  private @Autowired InventoryAuditApiManager inventoryAuditMgr;
  private @Autowired ApiFieldToModelFieldFactory apiFieldToModelFieldFactory;
  private @Autowired MessageSourceUtils messages;

  // Lazy: SampleRequestApiManagerImpl injects this manager back
  @Autowired @Lazy private SampleRequestApiManager sampleRequestApiManager;
  private @Autowired SystemPropertyPermissionManager systemPropertyPermissions;
  private final QuantityUtils quantityUtils = new QuantityUtils();

  @Override
  public ApiSampleSearchResult getSamplesForUser(
      PaginationCriteria<Sample> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedOption,
      User user) {
    return getSamplesForUser(pgCrit, ownedBy, deletedOption, null, null, user);
  }

  @Override
  public ApiSampleSearchResult getSamplesForUser(
      PaginationCriteria<Sample> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedOption,
      Boolean requestable,
      String query,
      User user) {

    if (Boolean.TRUE.equals(requestable) && !sampleRequestsAvailable(user)) {
      ApiSampleSearchResult none = new ApiSampleSearchResult();
      none.setTotalHits(0L);
      none.setPageNumber(0);
      none.setItems(new ArrayList<>());
      return none;
    }
    ISearchResults<Sample> dbSamples =
        Boolean.TRUE.equals(requestable)
            ? sampleDao.getRequestableSamples(pgCrit, ownedBy, query)
            : sampleDao.getSamplesForUser(pgCrit, null, ownedBy, deletedOption, requestable, user);
    List<ApiSampleInfo> sampleInfos = new ArrayList<>();
    for (Sample sample : dbSamples.getResults()) {
      ApiSampleInfo apiSample = new ApiSampleInfo(sample);
      setOtherFieldsForOutgoingApiInventoryRecord(apiSample, sample, user);
      sampleInfos.add(apiSample);
    }

    ApiSampleSearchResult apiSearchResult = new ApiSampleSearchResult();
    apiSearchResult.setTotalHits(dbSamples.getTotalHits());
    apiSearchResult.setPageNumber(dbSamples.getPageNumber());
    apiSearchResult.setItems(sampleInfos);

    return apiSearchResult;
  }

  @Override
  public ApiSampleTemplateSearchResult getTemplatesForUser(
      PaginationCriteria<SampleTemplate> pgCrit,
      String ownedBy,
      InventorySearchDeletedOption deletedOption,
      User user) {

    ISearchResults<SampleTemplate> dbTemplates =
        sampleTemplateDao.getTemplatesForUser(pgCrit, ownedBy, deletedOption, user);
    List<ApiSampleTemplateInfo> templateInfos = new ArrayList<>();
    for (SampleTemplate st : dbTemplates.getResults()) {
      ApiSampleTemplateInfo apiInvRec = new ApiSampleTemplateInfo(st);
      setOtherFieldsForOutgoingApiInventoryRecord(apiInvRec, st, user);
      templateInfos.add(apiInvRec);
    }

    ApiSampleTemplateSearchResult apiSearchResult = new ApiSampleTemplateSearchResult();
    apiSearchResult.setTotalHits(dbTemplates.getTotalHits());
    apiSearchResult.setPageNumber(dbTemplates.getPageNumber());
    apiSearchResult.setItems(templateInfos);

    return apiSearchResult;
  }

  @Override
  public boolean exists(long id) {
    return sampleDao.exists(id) || sampleTemplateDao.exists(id);
  }

  @Override
  public Sample assertUserCanReadSample(Long id, User user) {
    Sample sample = getSampleOrThrowNotFound(id);
    invPermissions.assertUserCanReadOrLimitedReadInventoryRecord(sample, user);
    return sample;
  }

  @Override
  public Sample assertUserCanEditSample(Long id, User user) {
    Sample sample = getSampleOrThrowNotFound(id);
    invPermissions.assertUserCanEditInventoryRecord(sample, user);
    return sample;
  }

  @Override
  public Sample assertUserCanDeleteSample(Long id, User user) {
    Sample sample = getSampleOrThrowNotFound(id);
    invPermissions.assertUserCanDeleteInventoryRecord(sample, user);
    return sample;
  }

  @Override
  public Sample assertUserCanTransferSample(Long id, User user) {
    Sample sample = getSampleOrThrowNotFound(id);
    invPermissions.assertUserCanTransferInventoryRecord(sample, user);
    return sample;
  }

  @Override
  public SampleTemplate assertUserCanReadSampleTemplate(Long id, User user) {
    SampleTemplate template = getSampleTemplateOrThrowNotFound(id);
    invPermissions.assertUserCanReadOrLimitedReadInventoryRecord(template, user);
    return template;
  }

  @Override
  public SampleTemplate assertUserCanEditSampleTemplate(Long id, User user) {
    SampleTemplate template = getSampleTemplateOrThrowNotFound(id);
    invPermissions.assertUserCanEditInventoryRecord(template, user);
    return template;
  }

  @Override
  public SampleTemplate assertUserCanDeleteSampleTemplate(Long id, User user) {
    SampleTemplate template = getSampleTemplateOrThrowNotFound(id);
    invPermissions.assertUserCanDeleteInventoryRecord(template, user);
    return template;
  }

  @Override
  public SampleTemplate assertUserCanTransferSampleTemplate(Long id, User user) {
    SampleTemplate template = getSampleTemplateOrThrowNotFound(id);
    invPermissions.assertUserCanTransferInventoryRecord(template, user);
    return template;
  }

  /**
   * Returns the {@link Sample} (not a template) with the given id, or throws {@link
   * NotFoundException} if no sample exists with that id. A {@link SampleTemplate} that shares the
   * id space is treated as absent: {@code sampleDao} is anchored on {@code DTYPE='Sample'}.
   */
  private Sample getSampleOrThrowNotFound(Long id) {
    if (!sampleDao.exists(id)) {
      throw new NotFoundException("No sample with id: " + id);
    }
    Sample sample = sampleDao.get(id);
    for (SubSample ss : sample.getSubSamples()) {
      populateSubSampleParentContainerChain(ss);
    }
    return sample;
  }

  /**
   * Returns the {@link SampleTemplate} with the given id, or throws {@link NotFoundException} if no
   * template exists with that id. A plain {@link Sample} that shares the id space is treated as
   * absent: {@code sampleTemplateDao} is anchored on {@code DTYPE='SampleTemplate'}.
   */
  private SampleTemplate getSampleTemplateOrThrowNotFound(Long id) {
    if (!sampleTemplateDao.exists(id)) {
      throw new NotFoundException("No sample template with id: " + id);
    }
    return sampleTemplateDao.get(id);
  }

  @Override
  public boolean nameExistsForUser(String sampleName, User user) {
    return sampleDao.entityNameExistsForUser(sampleName, user);
  }

  @Override
  public ApiSampleWithFullSubSamples createNewApiSample(
      ApiSampleWithFullSubSamples apiSample, User user) {

    SampleTemplate template = getSampleTemplateIfExists(apiSample, user);

    String sampleName = getNameForIncomingApiSample(apiSample);
    return createSample(sampleName, apiSample, template, user);
  }

  private SampleTemplate getSampleTemplateIfExists(
      ApiSampleWithFullSubSamples apiSample, User user) {
    Long templateId = apiSample.getTemplateId();
    // templateId is null when creating a sample with no template; when provided, the caller must
    // have full read of it, because the new sample copies the template's whole content
    if (templateId == null) {
      return null;
    }
    SampleTemplate template = getSampleTemplateOrThrowNotFound(templateId);
    invPermissions.assertUserCanFullReadInventoryRecord(template, user);
    // Soft deletion means a trashed template is still readable, so the checks above do not reject
    // it. Checked here rather than in getSampleTemplateOrThrowNotFound, whose other callers (the
    // template's own GET, its image and thumbnail, export) must keep reading trashed templates.
    if (template.isDeleted()) {
      throw new IllegalArgumentException(
          messages.getMessage("errors.inventory.template.deleted", new Object[] {templateId}));
    }
    return template;
  }

  private String getNameForIncomingApiSample(ApiSampleInfo prototypeSample) {
    return StringUtils.isNotBlank(prototypeSample.getName())
        ? prototypeSample.getName()
        : SAMPLE_DEFAULT_NAME;
  }

  private ApiSampleWithFullSubSamples createSample(
      String sampleName,
      ApiSampleWithFullSubSamples apiSample,
      SampleTemplate sampleTemplate,
      User user) {
    // Look the workbench up before any subsample joins a managed container: the query
    // auto-flushes, and ORM 7 rejects a cascaded subsample whose sample is still transient.
    Container workbench = containerDao.getWorkbenchForUser(user);
    Sample sample =
        sampleTemplate != null
            ? recordFactory.createSample(sampleName, user, sampleTemplate)
            : recordFactory.createSample(sampleName, user);

    if (sampleTemplate != null) {
      mergeOperationFieldsIntoInheritedTemplateFields(apiSample, sample.getActiveFields());
    }
    setBasicFieldsFromNewIncomingApiInventoryRecord(sample, apiSample, user);
    if (sampleTemplate != null) {
      // might be null from incoming API request, but here we want to reference template icon id
      sample.setIconId(sampleTemplate.getIconId());
    }
    setSampleCoreProperties(apiSample, sample);
    List<ApiSubSample> apiSubSamples = apiSample.getSubSamples();
    if (apiSample.getQuantity() != null) {
      if (apiSubSamples.isEmpty()) {
        sample.getOnlySubSample().get().setQuantity(apiSample.getQuantity().toQuantityInfo());
      }
      if (apiSubSamples.size() == 1 && apiSubSamples.get(0).getQuantity() == null) {
        apiSubSamples.get(0).setQuantity(apiSample.getQuantity());
      }
    }
    if (!apiSample.getFields().isEmpty()) {
      saveNewApiFieldsIntoSampleFields(apiSample.getFields(), sample.getActiveFields(), user);
    } else {
      assertDefaultFieldsValid(sample.getActiveFields());
    }

    if (apiSubSamples.isEmpty()) {
      // keep default subsample, but rename it with common method for consistency
      sample
          .getSubSamples()
          .get(0)
          .setName(InventorySeriesNamingHelper.getSerialNameForSubSample(sample.getName(), 1, 1));
    } else {
      List<SubSample> newSubSamples = new ArrayList<>();
      int subSampleCount = 1;
      int subSampleTotal = apiSubSamples.size();
      for (ApiSubSample apiSubSample : apiSubSamples) {
        String subSampleName = apiSubSample.getName();
        if (StringUtils.isBlank(subSampleName)) {
          subSampleName =
              InventorySeriesNamingHelper.getSerialNameForSubSample(
                  sample.getName(), subSampleCount++, subSampleTotal);
        }
        SubSample subSample =
            createSubSampleFromIncomingApiSample(subSampleName, apiSubSample, sample, user);
        newSubSamples.add(subSample);
      }
      sample.setSubSamples(newSubSamples);
    }
    setWorkbenchAsParentForNewSubSamples(sample, workbench);
    sample.recalculateTotalQuantity();

    InventoryFieldNameUniquenessValidator.assertNoDuplicateFieldNames(sample);
    Sample savedSample = sampleDao.persistNewSample(sample);
    assertNoSelfLinkAfterSave(savedSample, savedSample.getActiveFields());
    saveIncomingSampleImage(savedSample, apiSample, user);
    publishAuditEventsForCreatedSample(user, savedSample);

    ApiSampleWithFullSubSamples apiResultSample = new ApiSampleWithFullSubSamples(savedSample);
    if (sampleTemplate != null) {
      apiResultSample.setTemplateId(sampleTemplate.getId());
    }
    populateOutgoingApiSampleWithFullSubSamples(apiResultSample, savedSample, user);

    return apiResultSample;
  }

  private void assertDefaultFieldsValid(List<InventoryEntityField> activeFields) {
    for (InventoryEntityField field : activeFields) {
      if (field instanceof InventoryLinkField) {
        // Link fields hold their value in the InventoryLink object, not fieldData (which is always
        // empty for them), and a mandatory link is legitimately unfilled when a sample is first
        // created from a template (the same state "update all samples" leaves pre-existing samples
        // in); it is filled by a later link update. assertFieldDataValid would reject the empty
        // content as a missing mandatory value, so skip the fieldData check for link fields - this
        // mirrors the LINK special-casing in ApiFieldsHelper.validateMandatoryFieldsForEntityPost.
        continue;
      }
      field.assertFieldDataValid(field.getFieldData());
    }
  }

  private void setWorkbenchAsParentForNewSubSamples(Sample sample, Container workbench) {
    for (SubSample ss : sample.getSubSamples()) {
      setWorkbenchAsParentForNewInventoryRecord(workbench, ss);
    }
  }

  private void setSampleCoreProperties(ApiSampleInfo apiSample, SampleEntity sample) {
    assertStorageTempRangeValidAfterRequest(apiSample, sample);

    if (apiSample.getStorageTempMin() != null) {
      sample.setStorageTempMin(apiSample.getStorageTempMin().toQuantityInfo());
    }
    if (apiSample.getStorageTempMax() != null) {
      sample.setStorageTempMax(apiSample.getStorageTempMax().toQuantityInfo());
    }
    if (apiSample.getSampleSource() != null) {
      sample.setSampleSource(apiSample.getSampleSource());
    }
    if (apiSample.getExpiryDate() != null) {
      LocalDate newExpiryDate = apiSample.getExpiryDate();
      if (newExpiryDate.equals(LocalDateDeserialiser.NULL_DATE)) {
        newExpiryDate = null;
      }
      sample.setExpiryDate(newExpiryDate);
    }
  }

  /**
   * The request validators compare min and max only when both are sent, so a single bound is
   * checked here against the other bound the sample already has (stored, or copied from its
   * template). Requests that send neither bound are not checked, so ranges stored inverted before
   * this check stay editable.
   */
  private void assertStorageTempRangeValidAfterRequest(ApiSampleInfo request, SampleEntity sample) {
    if (request.getStorageTempMin() == null && request.getStorageTempMax() == null) {
      return;
    }
    QuantityInfo min =
        request.getStorageTempMin() != null
            ? request.getStorageTempMin().toQuantityInfo()
            : sample.getStorageTempMin();
    QuantityInfo max =
        request.getStorageTempMax() != null
            ? request.getStorageTempMax().toQuantityInfo()
            : sample.getStorageTempMax();
    if (min != null && max != null && quantityUtils.getComparatorFor(min).compare(min, max) > 0) {
      // same field and code as SampleApiValidator's check when both bounds are sent
      BindException errors = new BindException(request, "sample");
      errors.rejectValue("storageTempMin", "errors.inventory.temperature.minGreaterThanMax");
      throw new RequestFieldValidationException(errors);
    }
  }

  private SubSample createSubSampleFromIncomingApiSample(
      String subSampleName, ApiSubSample apiSubSample, Sample sample, User user) {
    SubSample subSample = recordFactory.createSubSample(subSampleName, user, sample);
    setBasicFieldsFromNewIncomingApiInventoryRecord(subSample, apiSubSample, user);
    inventoryMoveHelper.moveRecordToTargetParentAndLocation(
        subSample, apiSubSample.getParentContainer(), apiSubSample.getParentLocation(), user);

    if (apiSubSample.getQuantity() != null) {
      subSample.setQuantity(apiSubSample.getQuantity().toQuantityInfo());
    }
    if (apiSubSample.getNotes() != null) {
      for (ApiSubSampleNote apiNote : apiSubSample.getNotes()) {
        subSample.addNote(apiNote.getContent(), user);
      }
    }
    return subSample;
  }

  /**
   * Merges an operation-generated field into the identically named field the sample inherits from
   * its template, instead of adding a second field with that name and failing {@link
   * InventoryFieldNameUniquenessValidator#assertNoDuplicateFieldNames}.
   *
   * <p>Only fields carrying an {@code operationFieldKey} are merged; a user's own extra field on
   * POST /samples has none and keeps the normal duplicate-name rejection. Link fields are never
   * merged, since a link holds a structured {@code InventoryLink} rather than text.
   */
  static void mergeOperationFieldsIntoInheritedTemplateFields(
      ApiSampleWithFullSubSamples apiSample, List<InventoryEntityField> inheritedFields) {
    if (apiSample == null
        || apiSample.getExtraFields() == null
        || apiSample.getExtraFields().isEmpty()
        || inheritedFields == null
        || inheritedFields.isEmpty()) {
      return;
    }
    Map<String, InventoryEntityField> mergeTargets = new HashMap<>();
    for (InventoryEntityField inherited : inheritedFields) {
      if (inherited instanceof InventoryLinkField || inherited.isOptionsStoringField()) {
        continue;
      }
      String name = inherited.getName();
      if (StringUtils.isNotBlank(name)) {
        mergeTargets.putIfAbsent(name.trim().toLowerCase(Locale.ROOT), inherited);
      }
    }
    // getExtraFields() is caller-owned and may be immutable (List.of on the creation paths), so
    // filter a copy and set it back rather than removing in place.
    List<ApiExtraField> retained = new ArrayList<>(apiSample.getExtraFields());
    retained.removeIf(
        field -> {
          if (field == null
              || StringUtils.isBlank(field.getOperationFieldKey())
              || ExtraFieldTypeEnum.LINK.equals(field.getType())
              || StringUtils.isBlank(field.getName())) {
            return false;
          }
          InventoryEntityField target =
              mergeTargets.get(field.getName().trim().toLowerCase(Locale.ROOT));
          // A name match doesn't guarantee the inherited field's type matches (e.g. a NUMBER
          // template field vs. a generated text value). setFieldData throws on a mismatch, so
          // validate first and leave an incompatible field in extraFields to fall back to the
          // ordinary duplicate-name rejection instead of failing the request unpredictably.
          if (target == null || target.validate(field.getContent()).hasErrorMessages()) {
            return false;
          }
          target.setFieldData(field.getContent());
          return true;
        });
    if (retained.size() != apiSample.getExtraFields().size()) {
      apiSample.setExtraFields(retained);
    }
    renameGeneratedLinksCollidingWithInheritedFields(apiSample, inheritedFields);
  }

  /**
   * Renames a generated link field whose name matches one the sample inherits from its template.
   * Such a link cannot be merged away by {@link #mergeOperationFieldsIntoInheritedTemplateFields},
   * so without this both stay active and fail {@link
   * InventoryFieldNameUniquenessValidator#assertNoDuplicateFieldNames}, with nothing the user could
   * change to complete an otherwise valid request. All inherited names count here, link fields
   * included, because the duplicate check does not care about type.
   */
  private static void renameGeneratedLinksCollidingWithInheritedFields(
      ApiSampleWithFullSubSamples apiSample, List<InventoryEntityField> inheritedFields) {
    Set<String> inheritedNames = new HashSet<>();
    for (InventoryEntityField inherited : inheritedFields) {
      inheritedNames.add(OperationFieldNames.comparable(inherited.getName()));
    }
    Set<String> taken = new HashSet<>(inheritedNames);
    for (ApiExtraField field : apiSample.getExtraFields()) {
      if (field != null && StringUtils.isNotBlank(field.getName())) {
        taken.add(OperationFieldNames.comparable(field.getName()));
      }
    }
    for (ApiExtraField field : apiSample.getExtraFields()) {
      if (field == null
          || StringUtils.isBlank(field.getOperationFieldKey())
          || !ExtraFieldTypeEnum.LINK.equals(field.getType())
          || StringUtils.isBlank(field.getName())
          // The suffix that makes the name unique is the link target, so a link without one has
          // nothing to be renamed with and keeps the ordinary duplicate-name rejection.
          || field.getLink() == null
          || StringUtils.isBlank(field.getLink().getTargetGlobalId())) {
        continue;
      }
      if (inheritedNames.contains(OperationFieldNames.comparable(field.getName()))) {
        String free = OperationFieldNames.freeLinkName(field, taken);
        taken.add(OperationFieldNames.comparable(free));
        field.setName(free);
      }
    }
  }

  private void saveNewApiFieldsIntoSampleFields(
      List<? extends ApiInventoryEntityField> apiFieldList,
      List<InventoryEntityField> inventoryEntityFieldList,
      User user) {

    if (apiFieldList.size() != inventoryEntityFieldList.size()) {
      throw new IllegalArgumentException(
          String.format(
              "Number of incoming sample fields [%d]"
                  + " doesn't match number of template fields [%d]",
              apiFieldList.size(), inventoryEntityFieldList.size()));
    }

    for (int i = 0; i < apiFieldList.size(); i++) {
      ApiInventoryEntityField apiField = apiFieldList.get(i);
      String newFieldContent = apiField.getContent();
      InventoryEntityField inventoryEntityField = inventoryEntityFieldList.get(i);

      if (inventoryEntityField instanceof InventoryLinkField) {
        applyLinkFieldValueOnCreate((InventoryLinkField) inventoryEntityField, apiField, user);
      } else if (inventoryEntityField.isOptionsStoringField()) {
        inventoryEntityField.setSelectedOptions(apiField.getSelectedOptions());
      } else {
        inventoryEntityField.setFieldData(newFieldContent);
      }
    }
  }

  /**
   * Applies link values to an existing sample's (or sample template's) structured link fields. The
   * shared implementation cannot read {@code isTemplate()} off {@link InventoryRecord}, so this
   * passes it in.
   */
  boolean applyLinkFieldValuesOnUpdate(
      ApiSampleWithoutSubSamples apiSample, SampleEntity dbSample, User user) {
    return applyLinkFieldValuesOnUpdate(
        apiSample.getFields(), dbSample.getActiveFields(), dbSample, dbSample.isTemplate(), user);
  }

  private void publishAuditEventsForCreatedSample(User user, Sample savedSample) {
    publisher.publishEvent(new InventoryCreationEvent(savedSample, user));
    for (SubSample subSample : savedSample.getSubSamples()) {
      publisher.publishEvent(new InventoryCreationEvent(subSample, user));
      Container subSampleParent = subSample.getParentContainer();
      if (subSampleParent != null
          && !ContainerType.WORKBENCH.equals(subSampleParent.getContainerType())) {
        publisher.publishEvent(new InventoryMoveEvent(subSample, null, subSampleParent, user));
      }
    }
  }

  @Override
  public ApiSample getApiSampleById(Long id, User user) {
    return doGetSample(id, user, false);
  }

  private ApiSample doGetSample(Long id, User user, boolean asTemplate) {
    SampleEntity sample = getIfExists(id);
    if (asTemplate != sample.isSampleTemplate()) {
      throw new IllegalArgumentException(
          String.format("Sample template flag doesn't match the request (id %d)", id));
    }
    publisher.publishEvent(new InventoryAccessEvent(sample, user));
    return getOutgoingApiSample(sample, user);
  }

  private ApiSample getOutgoingApiSample(SampleEntity sample, User user) {
    ApiSample result =
        sample.isSampleTemplate()
            ? new ApiSampleTemplate((SampleTemplate) sample)
            : new ApiSample((Sample) sample);
    populateOutgoingApiSample(result, sample, user);
    return result;
  }

  private void populateOutgoingApiSample(ApiSample apiSample, SampleEntity sample, User user) {
    if (apiSample == null) {
      return;
    }
    setOtherFieldsForOutgoingApiInventoryRecord(apiSample, sample, user);
    populateSharingPermissions(apiSample.getSharedWith(), sample);
    if (!apiSample.isTemplate()) {
      List<ApiSubSampleInfo> apiSubSamples = apiSample.getSubSamples();
      if (apiSubSamples != null) {
        for (int i = 0; i < apiSubSamples.size(); i++) {
          setOtherFieldsForOutgoingApiInventoryRecord(
              apiSubSamples.get(i), sample.getSubSamples().get(i), user);
        }
      }
    } else if (apiSample instanceof ApiSampleTemplate) {
      setSamplesToUpdateCount((ApiSampleTemplate) apiSample, (SampleTemplate) sample, user);
    }
  }

  /**
   * Records, on the outgoing template DTO, how many of {@code user}'s samples were created from an
   * older version of this template and could therefore be updated to its latest version. This is
   * the same "behind" set the bulk update endpoint acts on, so the count is 0 exactly when there is
   * nothing to update - notably for a template that is merely the target of a link from some sample
   * (that sample is not created from the template, so it is not counted).
   */
  void setSamplesToUpdateCount(ApiSampleTemplate apiTemplate, SampleTemplate template, User user) {
    apiTemplate.setSamplesToUpdateCount(
        sampleDao
            .getSamplesLinkingOlderTemplateVersionForUser(
                template.getId(), template.getVersion(), user)
            .size());
  }

  private void populateOutgoingApiSampleWithFullSubSamples(
      ApiSampleWithFullSubSamples apiSample, Sample sample, User user) {
    setOtherFieldsForOutgoingApiInventoryRecord(apiSample, sample, user);
    populateSharingPermissions(apiSample.getSharedWith(), sample);
    List<ApiSubSample> apiResultSubSamples = apiSample.getSubSamples();
    for (int i = 0; i < apiResultSubSamples.size(); i++) {
      setOtherFieldsForOutgoingApiInventoryRecord(
          apiResultSubSamples.get(i), sample.getSubSamples().get(i), user);
    }
  }

  @Override
  public ApiInventorySearchResult searchSubSamplesBySampleId(
      Long sampleId,
      String ownedBy,
      InventorySearchDeletedOption deletedOption,
      PaginationCriteria<InventoryRecord> pgCrit,
      User user) {

    SampleEntity sample = getIfExists(sampleId);
    boolean canRead = invPermissions.canUserReadInventoryRecord(sample, user);

    if (!canRead
        || StringUtils.isNotBlank(ownedBy) && !ownedBy.equals(sample.getOwner().getUsername())) {
      // sample's owner owns all subsamples, so if not matching, then return empty result
      return ApiInventorySearchResult.emptyResult();
    }

    List<SubSample> subSamples;
    switch (deletedOption) {
      case DELETED_ONLY:
        subSamples = sample.getDeletedSubSamples();
        break;
      case INCLUDE:
        subSamples = sample.getSubSamples();
        break;
      case EXCLUDE:
      default:
        subSamples = sample.getActiveSubSamples();
    }
    return sortRepaginateConvertToApiInventorySearchResult(pgCrit, subSamples, user);
  }

  @Override
  public ApiInventorySearchResult getSamplesCreatedFromTemplate(
      Long templateId,
      String ownedBy,
      InventorySearchDeletedOption deletedOption,
      PaginationCriteria<Sample> pgCrit,
      User user) {

    SampleEntity template = getIfExists(templateId);
    boolean canRead = invPermissions.canUserReadInventoryRecord(template, user);
    if (!canRead) {
      return ApiInventorySearchResult.emptyResult();
    }

    ISearchResults<Sample> dbSamples =
        sampleDao.getSamplesForUser(pgCrit, templateId, ownedBy, deletedOption, user);

    return convertToApiInventorySearchResult(
        dbSamples.getTotalHits(),
        (pgCrit != null ? pgCrit.getPageNumber().intValue() : 0),
        dbSamples.getResults(),
        user);
  }

  @Override
  public List<ApiInventoryRecordInfo> getSamplesLinkingOldTemplateVersion(
      Long templateId, User user) {
    SampleEntity template = getIfExists(templateId, true);
    List<Sample> samples =
        sampleDao.getSamplesLinkingOlderTemplateVersionForUser(
            templateId, template.getVersion(), user);

    return samples.stream()
        .map(ApiInventoryRecordInfo::fromInventoryRecord)
        .collect(Collectors.toList());
  }

  @Override
  public SampleEntity getIfExists(Long id) {
    return getIfExists(id, false);
  }

  private SampleEntity getIfExists(Long id, boolean onlyIfTemplate) {
    SampleEntity s;
    if (sampleDao.exists(id)) {
      s = sampleDao.get(id);
    } else if (sampleTemplateDao.exists(id)) {
      s = sampleTemplateDao.get(id);
    } else {
      throw new NotFoundException(
          "No sample " + (onlyIfTemplate ? "template " : "") + "with id: " + id);
    }
    if (onlyIfTemplate && !s.isTemplate()) {
      throw new NotFoundException("No sample template with id: " + id);
    }
    for (SubSample ss : s.getSubSamples()) {
      populateSubSampleParentContainerChain(ss);
    }
    return s;
  }

  @Override
  public ApiSample updateApiSample(ApiSampleWithoutSubSamples apiSample, User user) {
    // assertUserCanEditSample returns a Sample (a template id 404s), so ApiSample is safe
    SampleEntity dbSample = assertUserCanEditSample(apiSample.getId(), user);
    ApiSample original = new ApiSample(dbSample);
    assertRequestableChangeAllowed(apiSample, original, dbSample, user);

    boolean temporaryLock = lockItemForEdit(dbSample, user);
    try {
      dbSample = getIfExists(dbSample.getId());
      assertStorageTempRangeValidAfterRequest(apiSample, dbSample);
      updateDbSample(apiSample, dbSample, false, user);
    } finally {
      if (temporaryLock) {
        unlockItemAfterEdit(dbSample, user);
      }
    }

    ApiSample sample = getOutgoingApiSample(dbSample, user);
    updateOntologyOnUpdate(original, sample, user);
    return sample;
  }

  /**
   * Resending the current value is not a change, and only turning it on needs sample requests to be
   * enabled, so existing requestable samples stay editable.
   */
  private void assertRequestableChangeAllowed(
      ApiSampleWithoutSubSamples update, ApiSample current, SampleEntity dbSample, User user) {
    Boolean wanted = update.getRequestable();
    if (wanted == null || wanted.equals(current.getRequestable())) {
      return;
    }
    if (!invPermissions.canUserChangeRequestable(dbSample, user)) {
      throw new ApiRuntimeException("errors.inventory.sampleRequest.requestableNotPermitted");
    }
    if (wanted && !sampleRequestsAvailable(user)) {
      throw new ApiRuntimeException("errors.inventory.sampleRequest.notEnabled");
    }
  }

  private boolean sampleRequestsAvailable(User user) {
    return systemPropertyPermissions.isPropertyAllowed(
        user, SystemPropertyName.SAMPLE_REQUESTS_AVAILABLE);
  }

  @Override
  public ApiSample changeApiSampleOwner(ApiSampleInfo apiSample, User user) {
    Validate.notNull(apiSample.getOwner(), "'owner' field not present");
    Validate.notNull(apiSample.getOwner().getUsername(), "'owner.username' field not present");

    SampleEntity dbSample = getIfExists(apiSample.getId());
    // checked again under the lock; this one keeps a caller who may not transfer from locking
    invPermissions.assertUserCanTransferInventoryRecord(dbSample, user);
    boolean temporaryLock = lockItemForEdit(dbSample, user);

    try {
      // a transfer committed since the sample was read must be seen, and none may overtake this one
      sampleDao.refreshForUpdate(dbSample);
      invPermissions.assertUserCanTransferInventoryRecord(dbSample, user);
      dbSample = getIfExists(dbSample.getId());
      User originalOwner = dbSample.getOwner();
      String newOwnerUsername = apiSample.getOwner().getUsername();

      if (!originalOwner.getUsername().equals(newOwnerUsername)) {
        Validate.isTrue(
            userManager.userExists(newOwnerUsername),
            "Target user [" + newOwnerUsername + "] not found");
        User newOwner = userManager.getUserByUsername(newOwnerUsername);
        dbSample.setOwner(newOwner);
        dbSample
            .getActiveSubSamples()
            .forEach(ss -> moveItemBetweenWorkbenches(ss, originalOwner, newOwner));
        if (dbSample.isSampleTemplate()) {
          dbSample = sampleTemplateDao.saveAndReindexSubSamples((SampleTemplate) dbSample);
        } else {
          dbSample = sampleDao.saveAndReindexSubSamples((Sample) dbSample);
        }
        publisher.publishEvent(new InventoryTransferEvent(dbSample, user, originalOwner, newOwner));
        if (!dbSample.isSampleTemplate()) {
          sampleRequestApiManager.closeActiveRequestsForTransferredSample(
              dbSample.getId(), user, newOwner);
        }
      }
    } finally {
      if (temporaryLock) {
        unlockItemAfterEdit(dbSample, user);
      }
    }

    ApiSample changedOwnerSample = getOutgoingApiSample(dbSample, user);
    updateOntologyOnRecordChanges(changedOwnerSample, user);
    return changedOwnerSample;
  }

  private void updateDbSample(
      ApiSampleWithoutSubSamples apiSample,
      SampleEntity dbSample,
      boolean alreadyChanged,
      User user) {
    assertAccessPermissionsChangeAllowed(dbSample, apiSample, user);
    boolean contentChanged = alreadyChanged;
    contentChanged |=
        extraFieldHelper.createDeleteRequestedExtraFieldsInDatabaseSample(
            apiSample, dbSample, user);
    contentChanged |=
        barcodesHelper.createDeleteRequestedBarcodes(apiSample.getBarcodes(), dbSample, user);
    contentChanged |=
        identifiersHelper.createDeleteRequestedIdentifiers(
            apiSample.getIdentifiers(), dbSample, user);
    contentChanged |=
        identifiersHelper.createAssignRequestedIdentifiers(
            apiSample.getIdentifiers(), dbSample, user);
    contentChanged |= apiSample.applyChangesToDatabaseSample(dbSample, user);
    contentChanged |= applyLinkFieldValuesOnUpdate(apiSample, dbSample, user);
    if (dbSample.isTemplate()) {
      assertDefaultLinksMatchWhitelists(dbSample.getActiveFields());
    }
    contentChanged |= saveSharingACLForIncomingApiInvRec(dbSample, apiSample);
    contentChanged |= saveIncomingSampleImage(dbSample, apiSample, user);
    dbSample.refreshActiveFieldsAndColumnIndex();
    InventoryFieldNameUniquenessValidator.assertNoDuplicateFieldNames(dbSample);
    if (contentChanged) {
      saveDbSampleUpdate(dbSample, user);
    }
  }

  @Override
  public void saveDbSampleUpdate(SampleEntity dbSample, User user) {
    dbSample.setModificationDate(new Date());
    dbSample.setModifiedBy(user.getUsername(), IActiveUserStrategy.CHECK_OPERATE_AS);
    increaseVersionOncePerTransaction(dbSample);
    dbSample = saveSampleEntity(dbSample);
    publisher.publishEvent(new InventoryEditingEvent(dbSample, user));
  }

  private SampleEntity saveSampleEntity(SampleEntity dbSample) {
    if (dbSample.isSampleTemplate()) {
      return sampleTemplateDao.save((SampleTemplate) dbSample);
    }
    return sampleDao.save((Sample) dbSample);
  }

  @Override
  public ApiSample markSampleAsDeleted(Long sampleId, boolean forceDelete, User user) {
    SampleEntity dbSample = getIfExists(sampleId);
    invPermissions.assertUserCanDeleteInventoryRecord(dbSample, user);
    boolean temporaryLock = lockItemForEdit(dbSample, user);

    try {
      dbSample = getIfExists(dbSample.getId());
      if (!dbSample.isDeleted()) {
        long ssInContainersCount =
            dbSample.getActiveSubSamples().stream()
                .filter(MovableInventoryRecord::isStoredInContainer)
                .count();
        if (forceDelete || ssInContainersCount == 0) {
          dbSample
              .getActiveSubSamples()
              .forEach(ss -> subSampleMgr.markSubSampleAsDeleted(ss.getId(), user, true));
          dbSample.refreshActiveSubSamples();
          dbSample.recalculateTotalQuantity();

          dbSample.setRecordDeleted(true);
          // Recompute the active-subsample cache now the deleted flag is set: a deleted sample
          // lists its deletedOnSampleDeletion subsamples as active, but the refresh above ran
          // pre-deletion (leaving it empty). Hibernate 5 refreshed this transient cache as a
          // side effect of a setter call during merge/flush; Hibernate 6 no longer does.
          dbSample.refreshActiveSubSamples();
          dbSample = saveSampleEntity(dbSample);
          publisher.publishEvent(new InventoryDeleteEvent(dbSample, user));
        }
      }
    } finally {
      if (temporaryLock) {
        unlockItemAfterEdit(dbSample, user);
      }
    }
    ApiSample apiSampleResult = getOutgoingApiSample(dbSample, user);
    updateOntologyOnRecordChanges(apiSampleResult, user);
    return apiSampleResult;
  }

  @Override
  public ApiSample restoreDeletedSample(
      Long sampleId, User user, boolean includeSubSamplesDeletedOnSampleDeletion) {
    SampleEntity dbSample = getIfExists(sampleId);
    invPermissions.assertUserCanDeleteInventoryRecord(dbSample, user);
    boolean temporaryLock = lockItemForEdit(dbSample, user);
    try {
      dbSample = getIfExists(dbSample.getId());
      if (dbSample.isDeleted()) {
        for (SubSample ss : dbSample.getActiveSubSamples()) {
          if (includeSubSamplesDeletedOnSampleDeletion) {
            subSampleMgr.restoreDeletedSubSample(ss.getId(), user, true);
          } else {
            ss.setDeletedOnSampleDeletion(false);
          }
        }
        dbSample.setRecordDeleted(false);
        dbSample.refreshActiveSubSamples();
        dbSample.recalculateTotalQuantity();
        dbSample = saveSampleEntity(dbSample);
        publisher.publishEvent(new InventoryRestoreEvent(dbSample, user));
      }
    } finally {
      if (temporaryLock) {
        unlockItemAfterEdit(dbSample, user);
      }
    }

    ApiSample restored = getOutgoingApiSample(dbSample, user);
    updateOntologyOnRecordChanges(restored, user);
    return restored;
  }

  private boolean saveIncomingSampleImage(
      SampleEntity dbSample, ApiSampleInfo apiSample, User user) {
    if (dbSample.isTemplate()) {
      return saveIncomingImage(
          dbSample,
          apiSample,
          user,
          SampleTemplate.class,
          template -> sampleTemplateDao.save(template));
    }
    return saveIncomingImage(
        dbSample, apiSample, user, Sample.class, sample -> sampleDao.save(sample));
  }

  @Override
  public SampleEntity getSampleById(Long id, User user) {
    return getIfExists(id);
  }

  @Override
  public ApiSampleWithFullSubSamples duplicate(Long sampleId, User user) {
    Sample copy = (Sample) copyDbSample(getSampleOrThrowNotFound(sampleId), user);
    return new ApiSampleWithFullSubSamples(copy);
  }

  @Override
  public ApiSampleTemplate duplicateTemplate(Long templateId, User user) {
    SampleTemplate copy = (SampleTemplate) copyDbSample(getIfExists(templateId, true), user);
    return new ApiSampleTemplate(copy);
  }

  private SampleEntity copyDbSample(SampleEntity dbSample, User user) {
    invPermissions.assertUserCanFullReadInventoryRecord(dbSample, user);
    SampleEntity copy;
    if (dbSample.isSample()) {
      Sample sampleCopy = ((Sample) dbSample).copy(user);
      setWorkbenchAsParentForNewSubSamples(sampleCopy, containerDao.getWorkbenchForUser(user));
      copy = sampleDao.persistNewSample(sampleCopy);
    } else {
      SampleTemplate templateCopy = ((SampleTemplate) dbSample).copy(user);
      /* persistSampleTemplate's choice/radio-definition pre-save is a no-op here: the copied
       * fields share the original template's already-persistent definitions. */
      copy = sampleTemplateDao.persistSampleTemplate(templateCopy);
    }
    publisher.publishEvent(new InventoryCreationEvent(copy, user));
    return copy;
  }

  @Override
  public List<SampleTemplate> getAllTemplates(User user) {
    PaginationCriteria<SampleTemplate> pg =
        PaginationCriteria.createDefaultForClass(SampleTemplate.class);
    pg.setGetAllResults();
    return sampleTemplateDao.getTemplatesForUser(pg, null, null, user).getResults();
  }

  @Override
  public ApiSampleTemplate getApiSampleTemplateById(Long id, User user) {
    return (ApiSampleTemplate) doGetSample(id, user, true);
  }

  @Override
  public SampleTemplate getSampleTemplateByIdWithPopulatedFields(Long id, User user) {
    // enforce read/limited-read permission (not just existence) before returning the template
    SampleTemplate template = assertUserCanReadSampleTemplate(id, user);
    template.getActiveFields().size(); // initialize lazy-loaded collection
    return template;
  }

  @Override
  public ApiSampleTemplate getApiSampleTemplateVersion(Long templateId, Long version, User user) {
    SampleEntity currentVersion = getIfExists(templateId);
    if (!currentVersion.isSampleTemplate()) {
      throw new IllegalArgumentException(
          String.format("Requested id (%d) points to the sample, not template", templateId));
    }
    if (version.equals(currentVersion.getVersion())) {
      return getApiSampleTemplateById(templateId, user);
    }

    ApiSampleTemplate apiTemplateVersion =
        inventoryAuditMgr.getApiTemplateVersion((SampleTemplate) currentVersion, version);
    populateOutgoingApiSample(apiTemplateVersion, currentVersion, user);
    return apiTemplateVersion;
  }

  @Override
  public ApiSample getApiSampleVersion(Long sampleId, Long version, User user) {
    // Intentionally no explicit read-permission assert: like the live getApiSampleById read,
    // access control is enforced downstream by setOtherFieldsForOutgoingApiInventoryRecord, which
    // reduces the response to a public-view whitelist for a user without read permission. Do not
    // drop that reduction in a refactor or this would leak full historical data. (The sibling
    // /revisions endpoint asserts at the controller instead and hard-errors; the same data is
    // exposed either way, only the HTTP status differs.)
    SampleEntity currentSample = getIfExists(sampleId);
    if (version.equals(currentSample.getVersion())) {
      return getApiSampleById(sampleId, user);
    }
    // joins this transaction (REQUIRED propagation), so currentSample stays session-attached;
    // historical reads intentionally publish no InventoryAccessEvent, matching the
    // template-version precedent
    ApiSample apiSampleVersion = inventoryAuditMgr.getApiSampleVersion(currentSample, version);
    populateOutgoingHistoricalApiSample(apiSampleVersion, currentSample, user);
    return apiSampleVersion;
  }

  /**
   * As populateOutgoingApiSample, but for a historical snapshot: permissions are evaluated against
   * the live sample, and the snapshot's subsample listing (which may differ from the live one)
   * inherits the sample's permissions.
   */
  private void populateOutgoingHistoricalApiSample(
      ApiSample apiSample, SampleEntity currentSample, User user) {
    if (apiSample == null) {
      return;
    }
    setOtherFieldsForOutgoingApiInventoryRecord(apiSample, currentSample, user);
    populateSharingPermissions(apiSample.getSharedWith(), currentSample);
    if (apiSample.getSubSamples() != null) {
      for (ApiSubSampleInfo apiSubSample : apiSample.getSubSamples()) {
        setOtherFieldsForOutgoingApiInventoryRecord(apiSubSample, currentSample, user);
      }
    }
  }

  @Override
  public ApiSampleTemplate createSampleTemplate(ApiSampleTemplatePost apiSample, User user) {
    SampleTemplate sampleTemplate = recordFactory.createSampleTemplate(apiSample.getName(), user);
    sampleTemplate.setIconId(DEFAULT_ICON_ID);
    sampleTemplate.setSubSampleAliases(
        apiSample.getSubSampleAlias().getAlias(), apiSample.getSubSampleAlias().getPlural());
    sampleTemplate.setDefaultUnitId(apiSample.getDefaultUnitId());
    setBasicFieldsFromNewIncomingApiInventoryRecord(sampleTemplate, apiSample, user);
    setSampleCoreProperties(apiSample, sampleTemplate);
    createFields(apiSample, sampleTemplate, user);

    InventoryFieldNameUniquenessValidator.assertNoDuplicateFieldNames(sampleTemplate);
    SampleTemplate savedSampleTemplate = sampleTemplateDao.persistSampleTemplate(sampleTemplate);
    saveIncomingSampleImage(savedSampleTemplate, apiSample, user);
    publisher.publishEvent(new InventoryCreationEvent(savedSampleTemplate, user));
    ApiSampleTemplate rc = new ApiSampleTemplate(savedSampleTemplate);
    setOtherFieldsForOutgoingApiInventoryRecord(rc, savedSampleTemplate, user);
    populateSharingPermissions(rc.getSharedWith(), savedSampleTemplate);
    return rc;
  }

  void createFields(ApiSampleTemplatePost apiSample, SampleTemplate sample, User user) {
    InventoryFieldNameUniquenessValidator.assertNoDuplicateFieldNamesInRequest(
        apiSample.getFields(), null);
    for (ApiInventoryEntityField field : apiSample.getFields()) {
      InventoryEntityField toAdd = apiFieldToModelFieldFactory.apiInventoryFieldToModelField(field);
      applyDefaultLinkOfNewTemplateField(toAdd, field, sample, user);
      sample.addSampleField(toAdd);
    }
  }

  @Override
  public ApiSampleTemplate updateApiSampleTemplate(ApiSampleTemplate apiSample, User user) {
    SampleTemplate dbTemplate = assertUserCanEditSampleTemplate(apiSample.getId(), user);

    boolean temporaryLock = lockItemForEdit(dbTemplate, user);
    try {
      dbTemplate = getSampleTemplateOrThrowNotFound(dbTemplate.getId());
      assertStorageTempRangeValidAfterRequest(apiSample, dbTemplate);
      boolean contentChanged =
          createDeleteRequestedFieldsInDbSampleTemplate(apiSample, dbTemplate, user);
      contentChanged |= apiSample.applyChangesToDatabaseTemplate(dbTemplate, user);
      updateDbSample(apiSample, dbTemplate, contentChanged, user);
    } finally {
      if (temporaryLock) {
        unlockItemAfterEdit(dbTemplate, user);
      }
    }

    return (ApiSampleTemplate) getOutgoingApiSample(dbTemplate, user);
  }

  boolean createDeleteRequestedFieldsInDbSampleTemplate(
      ApiSampleWithoutSubSamples apiSample, SampleTemplate dbTemplate, User user) {
    InventoryFieldNameUniquenessValidator.assertNoDuplicateFieldNamesInRequest(
        apiSample.getFields(), null);
    boolean changed = false;
    for (ApiInventoryEntityField apiField : apiSample.getFields()) {
      if (apiField.isNewFieldRequest()) {
        InventoryEntityField toAdd =
            apiFieldToModelFieldFactory.apiInventoryFieldToModelField(apiField);
        applyDefaultLinkOfNewTemplateField(toAdd, apiField, dbTemplate, user);
        dbTemplate.addSampleField(toAdd);
        changed = true;
      }
      if (apiField.isDeleteFieldRequest()) {
        if (apiField.getId() == null) {
          throw new ApiRuntimeException("errors.inventory.field.deleteRequestIdMissing");
        }
        Optional<InventoryEntityField> dbFieldOpt =
            dbTemplate.getActiveFields().stream()
                .filter(sf -> apiField.getId().equals(sf.getId()))
                .findFirst();
        if (dbFieldOpt.isEmpty()) {
          throw new ApiRuntimeException(
              "errors.inventory.field.deleteRequestIdUnknown", apiField.getId());
        }
        dbTemplate.deleteSampleField(dbFieldOpt.get(), apiField.isDeleteFieldOnSampleUpdate());
        softDeleteLinkOfDeletedLinkField(dbFieldOpt.get(), user);
        changed = true;
      }
    }
    return changed;
  }

  @Override
  public ApiSample updateSampleToLatestTemplateVersion(Long sampleId, User user) {
    SampleEntity dbSample = assertUserCanEditSample(sampleId, user);
    // assertUserCanEditSample resolves a Sample (a template id 404s), so the cast is safe
    Long parentTemplateId = ((Sample) dbSample).getParentTemplateId();
    if (parentTemplateId == null) {
      throw new IllegalArgumentException("Sample is not based on any template");
    }
    SampleTemplate dbTemplate = assertUserCanReadSampleTemplate(parentTemplateId, user);

    boolean temporaryLock = lockItemForEdit(dbSample, user);
    try {
      dbSample = getIfExists(dbSample.getId());
      if (!dbTemplate.getVersion().equals(((Sample) dbSample).getSTemplateLinkedVersion())) {
        // Snapshot the link fields before the sync: propagating a deleted template link-field
        // marks the matching sample field deleted in the model layer, which cannot soft-delete the
        // field's InventoryLink. Reconcile those orphaned links here once the sync has run.
        List<InventoryLinkField> linkFieldsBeforeUpdate =
            dbSample.getActiveFields().stream()
                .filter(InventoryLinkField.class::isInstance)
                .map(InventoryLinkField.class::cast)
                .collect(Collectors.toList());
        ((Sample) dbSample).updateToLatestTemplateVersion();
        syncLinkFieldWhitelistsFromTemplate(dbSample.getActiveFields());
        linkFieldsBeforeUpdate.forEach(field -> softDeleteLinkOfDeletedLinkField(field, user));
        saveDbSampleUpdate(dbSample, user);
      }
    } finally {
      if (temporaryLock) {
        unlockItemAfterEdit(dbSample, user);
      }
    }

    return getApiSampleById(sampleId, user);
  }

  @Override
  public SampleEntity saveIconId(SampleEntity sample, Long iconId) {
    // either DAO works here: saveIconId's DML targets SampleEntity, covering both kinds
    sampleDao.saveIconId(sample, iconId);
    return sample;
  }
}
