package com.researchspace.service.inventory.impl;

import static com.researchspace.api.v1.model.ApiInventoryRecordInfo.tagDifferenceExists;

import com.axiope.search.SearchUtils;
import com.researchspace.api.v1.auth.ApiRuntimeException;
import com.researchspace.api.v1.model.ApiBarcode;
import com.researchspace.api.v1.model.ApiGroupBasicInfo;
import com.researchspace.api.v1.model.ApiInventoryEditLock;
import com.researchspace.api.v1.model.ApiInventoryEditLock.ApiInventoryEditLockStatus;
import com.researchspace.api.v1.model.ApiInventoryEntityField;
import com.researchspace.api.v1.model.ApiInventoryLink;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo;
import com.researchspace.api.v1.model.ApiInventoryRecordInfo.ApiGroupInfoWithSharedFlag;
import com.researchspace.api.v1.model.ApiInventorySearchResult;
import com.researchspace.core.util.CryptoUtils;
import com.researchspace.core.util.imageutils.ImageUtils;
import com.researchspace.dao.ContainerDao;
import com.researchspace.dao.GroupDao;
import com.researchspace.model.FileProperty;
import com.researchspace.model.Group;
import com.researchspace.model.PaginationCriteria;
import com.researchspace.model.User;
import com.researchspace.model.core.GlobalIdentifier;
import com.researchspace.model.inventory.Barcode;
import com.researchspace.model.inventory.Container;
import com.researchspace.model.inventory.InventoryFile;
import com.researchspace.model.inventory.InventoryRecord;
import com.researchspace.model.inventory.MovableInventoryRecord;
import com.researchspace.model.inventory.SubSample;
import com.researchspace.model.inventory.field.InventoryEntityField;
import com.researchspace.model.inventory.field.InventoryLink;
import com.researchspace.model.inventory.field.InventoryLinkField;
import com.researchspace.model.permissions.ACLElement;
import com.researchspace.model.permissions.ConstraintBasedPermission;
import com.researchspace.model.permissions.PermissionDomain;
import com.researchspace.model.permissions.PermissionType;
import com.researchspace.model.permissions.RecordSharingACL;
import com.researchspace.model.record.IRecordFactory;
import com.researchspace.service.DocumentTagManager;
import com.researchspace.service.FileStoreMetaManager;
import com.researchspace.service.UserManager;
import com.researchspace.service.impl.DocumentTagManagerImpl;
import com.researchspace.service.inventory.ApiBarcodesHelper;
import com.researchspace.service.inventory.ApiExtraFieldsHelper;
import com.researchspace.service.inventory.ApiIdentifiersHelper;
import com.researchspace.service.inventory.DataCiteRelationType;
import com.researchspace.service.inventory.InventoryApiManager;
import com.researchspace.service.inventory.InventoryEditLockHeldException;
import com.researchspace.service.inventory.InventoryFileApiManager;
import com.researchspace.service.inventory.InventoryLinkManager;
import com.researchspace.service.inventory.InventoryLinkValidator;
import com.researchspace.service.inventory.InventoryPermissionUtils;
import com.researchspace.service.inventory.WorkbenchAppendContext;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;

@Slf4j
public abstract class InventoryApiManagerImpl<T extends InventoryRecord>
    implements InventoryApiManager<T> {

  static final int THUMBNAIL_MAX_SIZE_IN_PX = 150;
  final Long DEFAULT_ICON_ID = -1L;
  protected @Autowired IRecordFactory recordFactory;
  protected @Autowired ApiExtraFieldsHelper extraFieldHelper;
  protected @Autowired ApiBarcodesHelper barcodesHelper;
  protected @Autowired ApiIdentifiersHelper identifiersHelper;
  protected @Autowired ApplicationEventPublisher publisher;
  protected @Autowired UserManager userManager;
  protected @Autowired ContainerDao containerDao;
  protected @Autowired WorkbenchAppendContext workbenchAppendContext;
  protected @Autowired InventoryPermissionUtils invPermissions;
  private @Autowired InventoryLinkManager inventoryLinkManager;
  private @Autowired InventoryEditLockTracker tracker;
  private @Autowired GroupDao groupDao;
  private @Autowired InventoryFileApiManager inventoryFileApiManager;
  @Autowired @Lazy private DocumentTagManager documentTagManager;
  private @Autowired FileStoreMetaManager fileMetaManagerImpl;

  /**
   * Copies each template link field's allowed-relation-types whitelist onto the matching record
   * link field. The model's per-field template sync ({@code
   * InventoryEntityField#updateToLatestTemplateDefinition}) copies name/columnIndex/mandatory/
   * deletion but not the link whitelist, so without this an existing record (sample or instrument)
   * keeps the whitelist captured when it was created and never picks up a later template edit
   * (RSDEV-1200). New records are unaffected: they clone the template field via {@code
   * shallowCopy()}, which copies the whitelist. A record link field with no connected template link
   * field is left untouched.
   *
   * @return true if any record field's whitelist was changed
   */
  static boolean syncLinkFieldWhitelistsFromTemplate(List<InventoryEntityField> recordFields) {
    boolean changed = false;
    for (InventoryEntityField field : recordFields) {
      if (field instanceof InventoryLinkField
          && field.getTemplateField() instanceof InventoryLinkField) {
        InventoryLinkField recordLink = (InventoryLinkField) field;
        String templateWhitelist =
            ((InventoryLinkField) field.getTemplateField()).getAllowedRelationTypes();
        if (!Objects.equals(recordLink.getAllowedRelationTypes(), templateWhitelist)) {
          recordLink.setAllowedRelationTypes(templateWhitelist);
          changed = true;
        }
      }
    }
    return changed;
  }

  /**
   * Whether a link field's allowed-relation-types whitelist permits the given relation type. An
   * empty (or absent) whitelist permits all of them.
   */
  static boolean isRelationPermitted(InventoryLinkField field, String relationType) {
    String allowed = field.getAllowedRelationTypes();
    if (StringUtils.isBlank(allowed)) {
      return true;
    }
    return Arrays.asList(allowed.split("\\|")).contains(relationType);
  }

  /**
   * Rejects a template edit that narrows a link field's whitelist past its own default link
   * (RSDEV-1246). An unchanged default is a no-op on the per-link path, so a whitelist-only edit
   * would otherwise slip through. Failing the edit beats silently dropping the default.
   */
  static void assertDefaultLinksMatchWhitelists(List<InventoryEntityField> templateFields) {
    for (InventoryEntityField field : templateFields) {
      if (field instanceof InventoryLinkField linkField) {
        InventoryLink link = linkField.getLink();
        if (link != null && !isRelationPermitted(linkField, link.getRelationType())) {
          throw new ApiRuntimeException(
              "errors.inventory.field.link.defaultRelationTypeNotPermitted",
              link.getRelationType(),
              linkField.getName() == null ? "" : linkField.getName());
        }
      }
    }
  }

  /**
   * Soft-deletes the {@link InventoryLink} behind a soft-deleted link field, keeping the row and
   * its Envers trail in step with the field (RSDEV-1270). Needed because the field's flag is
   * flipped in the model layer, out of reach of {@link InventoryLinkManager}, and because a
   * soft-delete is an UPDATE, so {@code orphanRemoval} never fires.
   */
  void softDeleteLinkOfDeletedLinkField(InventoryEntityField field, User user) {
    if (field instanceof InventoryLinkField linkField && field.isDeleted()) {
      InventoryLink link = linkField.getLink();
      if (link != null && !link.isDeleted()) {
        inventoryLinkManager.deleteLink(link, user);
      }
    }
  }

  /** Item semantics: an omitted link clears. */
  boolean applyLinkFieldValue(
      InventoryLinkField field, ApiInventoryEntityField apiField, User user) {
    return applyLinkFieldValue(field, apiField, user, false);
  }

  /**
   * Applies a record's chosen link value to its link field through {@link InventoryLinkManager}, so
   * the target is validated and the Envers revision captured. An unchanged payload is a no-op; a
   * changed one updates the row in place; clearing dereferences it, which {@code orphanRemoval}
   * hard-deletes at flush. This differs from the extra-field delete path, where the FIELD is
   * soft-deleted and its row survives soft-deleted alongside it.
   *
   * @param omittedLinkPreservesExisting how to read a payload carrying no {@code link} key. True
   *     for a <b>template</b>, whose PUT accepts a partial field list, so a whitelist-only edit
   *     must not destroy the default. False for an <b>item</b>, whose field list always arrives
   *     complete, so absent means cleared (RSDEV-1131). An explicit {@code "link": null} clears in
   *     both cases.
   */
  boolean applyLinkFieldValue(
      InventoryLinkField field,
      ApiInventoryEntityField apiField,
      User user,
      boolean omittedLinkPreservesExisting) {
    ApiInventoryLink apiLink = apiField.getLink();
    InventoryLink existing = field.getLink();
    if (apiLink == null || !apiLink.hasTarget()) {
      if (existing == null) {
        return false;
      }
      if (omittedLinkPreservesExisting && !apiField.isLinkProvided()) {
        return false;
      }
      field.setLink(null); // orphanRemoval hard-deletes the dereferenced row at flush
      return true;
    }
    if (existing != null
        && isSameTarget(apiLink, existing)
        && Objects.equals(apiLink.getRelationType(), existing.getRelationType())) {
      return false;
    }
    assertRelationAllowed(field, apiLink.getRelationType());
    if (existing != null && apiLink.hasFilestoreTarget() && isSameTarget(apiLink, existing)) {
      // only the owner passes the target check, so a colleague, or the owner once the filestore is
      // removed, could not change the relation of a link they did not repoint (ADR 0016)
      existing.setRelationType(apiLink.getRelationType());
      return true;
    }
    if (existing != null) {
      field.setLink(inventoryLinkManager.updateLink(existing, apiLink, user));
    } else {
      field.setLink(inventoryLinkManager.createLink(apiLink, user));
    }
    return true;
  }

  private boolean isSameTarget(ApiInventoryLink apiLink, InventoryLink existing) {
    if (apiLink.hasFilestoreTarget()) {
      return InventoryLinkValidator.isSameFilestoreTarget(apiLink, existing);
    }
    Long effectivePin =
        apiLink.derivedVersionPin() != null ? apiLink.derivedVersionPin() : apiLink.getVersionPin();
    // compare on the parsed base id: the row holds the unsuffixed id (the pin lives in versionPin),
    // so a suffixed "SA2v4" would never compare equal and every save would fire a spurious update
    GlobalIdentifier incoming = parseTargetOrNull(apiLink.getTargetGlobalId());
    return incoming != null
        && incoming.getPrefix() == existing.getTargetPrefix()
        && Objects.equals(incoming.getDbId(), existing.getTargetDbId())
        && Objects.equals(effectivePin, existing.getVersionPin());
  }

  /**
   * Create-from-template: {@code InventoryLinkField#shallowCopy()} has already stamped the
   * template's default onto the new field, so a payload that says nothing about the link must leave
   * it alone rather than wipe it before it is ever persisted (ADR-0006). An explicit {@code "link":
   * null} still clears, which is how a caller declines the default.
   */
  boolean applyLinkFieldValueOnCreate(
      InventoryLinkField field, ApiInventoryEntityField apiField, User user) {
    return applyLinkFieldValue(field, apiField, user, true);
  }

  /**
   * Applies link values to an existing record's link fields. The DTO apply loop skips them because
   * it cannot reach {@link InventoryLinkManager}; this matches each by id and applies it here.
   * Templates use the same path, carrying a default link of their own (RSDEV-1246). Callers pass
   * the pieces because {@code isTemplate()} lives on the entities, not on {@link InventoryRecord}.
   */
  boolean applyLinkFieldValuesOnUpdate(
      List<ApiInventoryEntityField> apiFields,
      List<InventoryEntityField> dbActiveFields,
      InventoryRecord dbRecord,
      boolean isTemplate,
      User user) {
    if (apiFields == null) {
      return false;
    }
    boolean changed = false;
    for (ApiInventoryEntityField apiField : apiFields) {
      if (apiField.isNewFieldRequest()
          || apiField.isDeleteFieldRequest()
          || apiField.getId() == null) {
        continue;
      }
      Optional<InventoryEntityField> dbFieldOpt =
          dbActiveFields.stream()
              .filter(
                  f ->
                      f instanceof InventoryLinkField
                          && Objects.equals(f.getId(), apiField.getId()))
              .findFirst();
      if (dbFieldOpt.isPresent()) {
        if (isTemplate) {
          rejectFilestoreTargetOnTemplate(apiField.getLink());
        }
        rejectSelfLink(apiField.getLink(), dbRecord);
        changed |=
            applyLinkFieldValue((InventoryLinkField) dbFieldOpt.get(), apiField, user, isTemplate);
      }
    }
    return changed;
  }

  /**
   * Creates a new template link field's optional default link (RSDEV-1246). {@code
   * ApiFieldToModelFieldFactory} sets only the whitelist, so the default is written here through
   * the same {@link InventoryLinkManager} path an item's link uses. Items are then stamped with a
   * copy by {@code InventoryLinkField#shallowCopy()}. No-op for any other field type.
   */
  void applyDefaultLinkOfNewTemplateField(
      InventoryEntityField toAdd,
      ApiInventoryEntityField apiField,
      InventoryRecord dbTemplate,
      User user) {
    if (toAdd instanceof InventoryLinkField linkField) {
      rejectFilestoreTargetOnTemplate(apiField.getLink());
      rejectSelfLink(apiField.getLink(), dbTemplate);
      applyLinkFieldValue(linkField, apiField, user, true);
    }
  }

  /** ADR 0016: a default link would stamp one user's personal filestore onto everyone's items. */
  private void rejectFilestoreTargetOnTemplate(ApiInventoryLink apiLink) {
    if (apiLink != null && apiLink.hasFilestoreTarget()) {
      throw new ApiRuntimeException("errors.inventory.field.linkFilestoreTargetOnTemplate");
    }
  }

  private void assertRelationAllowed(InventoryLinkField field, String relationType) {
    // ApiRuntimeException maps to a resolved 422; a raw IllegalArgumentException would be a 500
    if (!DataCiteRelationType.isValid(relationType)) {
      throw new ApiRuntimeException("errors.inventory.field.linkRelationTypeInvalid", relationType);
    }
    if (!isRelationPermitted(field, relationType)) {
      throw new ApiRuntimeException(
          "errors.inventory.field.linkRelationTypeNotPermitted", relationType, field.getName());
    }
  }

  /**
   * Rejects a record that links to itself, checked after the record has been persisted and so has
   * an id. {@link #rejectSelfLink} cannot cover creation: link fields are applied before the row
   * exists, so the source has no Global ID to compare against. That used to be closed indirectly,
   * because a target that did not exist yet was rejected as not-found; CSV import no longer makes
   * that check (RSDEV-1354), so a crafted file can name the id the new record is about to be given.
   * This is the backstop for that case.
   */
  protected void assertNoSelfLinkAfterSave(
      InventoryRecord savedRecord, List<InventoryEntityField> activeFields) {
    if (savedRecord == null || savedRecord.getId() == null || savedRecord.getOid() == null) {
      return;
    }
    String ownGlobalId = savedRecord.getOid().toString();
    for (InventoryEntityField field : activeFields) {
      if (!(field instanceof InventoryLinkField linkField) || linkField.getLink() == null) {
        continue;
      }
      GlobalIdentifier target = parseTargetOrNull(linkField.getLink().getTargetGlobalId());
      if (target != null && InventoryLinkValidator.isSelfLink(target, ownGlobalId)) {
        throw new ApiRuntimeException(
            "errors.inventory.field.link.selfLinkForbidden",
            linkField.getLink().getTargetGlobalId());
      }
    }
  }

  private void rejectSelfLink(ApiInventoryLink apiLink, InventoryRecord dbRecord) {
    // getId() first: getOid() throws on an unsaved record, and this is reached while creating a
    // template. Creation is covered by assertNoSelfLinkAfterSave instead: the target-exists check
    // used to make a future self Global ID impossible, but CSV import no longer runs it.
    if (apiLink == null || dbRecord.getId() == null || dbRecord.getOid() == null) {
      return;
    }
    GlobalIdentifier target = parseTargetOrNull(apiLink.getTargetGlobalId());
    if (target == null) {
      return; // malformed/blank targets are handled by the manager / clear path
    }
    if (InventoryLinkValidator.isSelfLink(target, dbRecord.getOid().toString())) {
      throw new ApiRuntimeException(
          "errors.inventory.field.link.selfLinkForbidden", apiLink.getTargetGlobalId());
    }
  }

  private GlobalIdentifier parseTargetOrNull(String targetGlobalId) {
    try {
      return new GlobalIdentifier(targetGlobalId);
    } catch (IllegalArgumentException | NullPointerException ex) {
      // deliberately swallowed: a blank or malformed target is not an error here. Callers either
      // treat it as "no target" or hand it to InventoryLinkManager, which returns a resolved 422.
      return null;
    }
  }

  protected void updateOntologyOnUpdate(
      ApiInventoryRecordInfo original, ApiInventoryRecordInfo updated, User user) {
    if (tagDifferenceExists(original, updated)) {
      documentTagManager.updateUserOntologyDocument(user);
    }
  }

  protected void updateOntologyOnRecordChanges(ApiInventoryRecordInfo affected, User user) {
    if (!affected.getTags().isEmpty()) {
      documentTagManager.updateUserOntologyDocument(user);
    }
  }

  protected void setBasicFieldsFromNewIncomingApiInventoryRecord(
      InventoryRecord invRec, ApiInventoryRecordInfo apiInvRec, User user) {
    invRec.setDescription(apiInvRec.getDescription());
    invRec.setIconId(apiInvRec.getIconId() == null ? DEFAULT_ICON_ID : apiInvRec.getIconId());
    invRec.setTagMetaData(apiInvRec.getDBStringFromTags());
    invRec.setTags(
        String.join(
            ",",
            DocumentTagManagerImpl.getAllTagValuesFromAllTagsPlusMeta(
                apiInvRec.getDBStringFromTags())));
    updateOntologyOnRecordChanges(apiInvRec, user);
    if (apiInvRec.getSharingMode() != null) {
      invRec.setSharingMode(
          InventoryRecord.InventorySharingMode.valueOf(apiInvRec.getSharingMode().toString()));
    }
    saveSharingACLForIncomingApiInvRec(invRec, apiInvRec);

    // create extra-fields (Link fields included) through the link-aware helper so a record
    // created together with a link persists that link; a plain create loop here built the
    // ExtraLinkField but dropped its InventoryLink (RSDEV-1131).
    extraFieldHelper.addExtraFieldsForNewInventoryRecord(apiInvRec.getExtraFields(), invRec, user);

    for (ApiBarcode apiBarcode : apiInvRec.getBarcodes()) {
      Barcode barcode = new Barcode(apiBarcode.getData(), user.getUsername());
      barcode.setFormat(apiBarcode.getFormat());
      barcode.setDescription(apiBarcode.getDescription());
      invRec.addBarcode(barcode);
    }
  }

  protected boolean saveSharingACLForIncomingApiInvRec(
      InventoryRecord invRec, ApiInventoryRecordInfo apiInvRec) {
    boolean changed = false;
    if (apiInvRec.getSharedWith() != null) {
      List<String> newSharedWith = getIncomingSharedWithUniqueNames(apiInvRec);
      List<String> currentlySharedWith = invRec.getSharedWithUniqueNames();
      if (!CollectionUtils.isEqualCollection(currentlySharedWith, newSharedWith)) {
        RecordSharingACL newACL = new RecordSharingACL();
        for (String uniqueName : newSharedWith) {
          newACL.addACLElement(
              new ACLElement(
                  uniqueName,
                  new ConstraintBasedPermission(PermissionDomain.RECORD, PermissionType.WRITE)));
        }
        invRec.setSharingACL(newACL);
        changed = true;
      }
    }
    return changed;
  }

  private List<String> getIncomingSharedWithUniqueNames(ApiInventoryRecordInfo apiInvRec) {
    List<String> uniqueNames = new ArrayList<>();
    for (ApiGroupInfoWithSharedFlag groupShared : apiInvRec.getSharedWith()) {
      if (groupShared.isShared()) {
        Group group = groupDao.get(groupShared.getGroupInfo().getId());
        uniqueNames.add(group.getUniqueName());
      }
    }
    return uniqueNames;
  }

  /**
   * Access permissions (sharing mode, explicit access list) may only be changed by ownership
   * control (RSDEV-1520). An update that echoes the stored values passes, so editing other fields
   * stays open to everyone who may edit the record.
   */
  protected void assertAccessPermissionsChangeAllowed(
      InventoryRecord dbRec, ApiInventoryRecordInfo apiRec, User user) {
    boolean modeChanges =
        apiRec.getSharingMode() != null
            && !apiRec.getSharingMode().toString().equals(dbRec.getSharingMode().toString());
    // deleting a group leaves it in the stored list, but the UI never receives it, so an unchanged
    // echo omits it; this filter can go once RSDEV-1605 removes deleted groups from the lists
    boolean listChanges =
        apiRec.getSharedWith() != null
            && !CollectionUtils.isEqualCollection(
                dbRec.getSharedWithUniqueNames().stream()
                    .filter(uniqueName -> groupDao.getByUniqueName(uniqueName) != null)
                    .toList(),
                getIncomingSharedWithUniqueNames(apiRec));
    if (modeChanges || listChanges) {
      invPermissions.assertUserCanChangeAccessPermissions(dbRec, user);
    }
  }

  @Override
  public void setOtherFieldsForOutgoingApiInventoryRecord(
      ApiInventoryRecordInfo recordInfo, InventoryRecord invRec, User user) {
    invPermissions.setPermissionsInApiInventoryRecord(recordInfo, invRec, user);
    if (recordInfo.isLimitedReadItem()) {
      recordInfo.clearPropertiesForLimitedView();
    } else if (recordInfo.isPublicReadItem()) {
      recordInfo.clearPropertiesForPublicView();
    }
    if (recordInfo.getModifiedBy() != null) {
      String modifiedByFullName = userManager.getFullNameByUsername(recordInfo.getModifiedBy());
      recordInfo.setModifiedByFullName(modifiedByFullName);
    }
  }

  protected void populateSharingPermissions(
      List<ApiGroupInfoWithSharedFlag> sharingPermissions, InventoryRecord dbRec) {
    if (sharingPermissions == null) {
      return;
    }
    sharingPermissions.clear();
    List<String> sharedWithUniqueNames = dbRec.getSharedWithUniqueNames();

    // add each of user's groups, while setting share permission dependent on acl
    for (Group group : dbRec.getOwner().getGroups()) {
      boolean isShared =
          sharedWithUniqueNames != null && sharedWithUniqueNames.remove(group.getUniqueName());
      sharingPermissions.add(
          new ApiGroupInfoWithSharedFlag(new ApiGroupBasicInfo(group), isShared, true));
    }

    // add remaining groups mentioned in acl
    if (sharedWithUniqueNames != null) {
      for (String aclGroupName : sharedWithUniqueNames) {
        Group aclGroup = groupDao.getByUniqueName(aclGroupName);
        if (aclGroup != null) { // RSINV-761 - the group could be deleted since sharing
          sharingPermissions.add(
              new ApiGroupInfoWithSharedFlag(new ApiGroupBasicInfo(aclGroup), true, false));
        }
      }
    }
  }

  /**
   * Sorts, repaginates and converts db records to search result object.
   *
   * @param pgCrit
   * @param dbRecords
   * @return
   */
  @Override
  public ApiInventorySearchResult sortRepaginateConvertToApiInventorySearchResult(
      PaginationCriteria<InventoryRecord> pgCrit,
      List<? extends InventoryRecord> dbRecords,
      User user) {

    SearchUtils.sortInventoryList(dbRecords, pgCrit);
    List<? extends InventoryRecord> contentPage =
        SearchUtils.repaginateResults(
            dbRecords, pgCrit.getResultsPerPage(), pgCrit.getPageNumber().intValue());

    return convertToApiInventorySearchResult(
        (long) dbRecords.size(), pgCrit.getPageNumber().intValue(), contentPage, user);
  }

  /**
   * The page's containers and every container the outgoing records show as a current or former
   * parent. Container DTOs show their own current and former parents too, so the links are followed
   * to the end.
   */
  private static Collection<Container> containersShownOnPage(
      List<? extends InventoryRecord> records) {
    Deque<Container> toVisit = new ArrayDeque<>();
    for (InventoryRecord record : records) {
      if (record instanceof Container) {
        toVisit.add((Container) record);
      } else if (record instanceof MovableInventoryRecord) {
        addShownParents((MovableInventoryRecord) record, toVisit);
      }
    }
    Map<Long, Container> shownById = new LinkedHashMap<>();
    while (!toVisit.isEmpty()) {
      Container container = toVisit.poll();
      if (shownById.putIfAbsent(container.getId(), container) == null) {
        addShownParents(container, toVisit);
      }
    }
    return shownById.values();
  }

  private static void addShownParents(MovableInventoryRecord record, Deque<Container> toVisit) {
    if (record.getParentContainer() != null) {
      toVisit.add(record.getParentContainer());
    }
    if (record.getLastNonWorkbenchParent() != null) {
      toVisit.add(record.getLastNonWorkbenchParent());
    }
  }

  @Override
  public ApiInventorySearchResult convertToApiInventorySearchResult(
      Long totalHits, Integer pageNumber, List<? extends InventoryRecord> dbRecords, User user) {

    containerDao.loadBarcodes(containersShownOnPage(dbRecords));
    List<ApiInventoryRecordInfo> contentInfos = new ArrayList<>();
    for (InventoryRecord invRec : dbRecords) {
      ApiInventoryRecordInfo apiInvRec = ApiInventoryRecordInfo.fromInventoryRecord(invRec);
      setOtherFieldsForOutgoingApiInventoryRecord(apiInvRec, invRec, user);
      contentInfos.add(apiInvRec);
    }

    ApiInventorySearchResult apiSearchResult = new ApiInventorySearchResult();
    apiSearchResult.setTotalHits(totalHits);
    apiSearchResult.setPageNumber(pageNumber);
    apiSearchResult.setItems(contentInfos);

    return apiSearchResult;
  }

  FileProperty saveImageFile(User user, String base64Image) throws IOException {
    String imageExtension = ImageUtils.getExtensionFromBase64DataImage(base64Image);
    byte[] imageBytes = ImageUtils.getImageBytesFromBase64DataImage(base64Image);
    InputStream imageIS = new ByteArrayInputStream(imageBytes);
    String contentsHash = CryptoUtils.hashWithSha256inHex(base64Image);
    String filename = String.format("%s.%s", contentsHash, imageExtension);

    return saveOrRetrieveImage(user, filename, imageIS, contentsHash);
  }

  FileProperty saveThumbnailImageFile(User user, String base64Image) throws IOException {
    String imageExtension = ImageUtils.getExtensionFromBase64DataImage(base64Image);
    byte[] imageBytes = ImageUtils.getImageBytesFromBase64DataImage(base64Image);

    InputStream thumbnailForHash = new ByteArrayInputStream(imageBytes);
    String contentsHash =
        CryptoUtils.hashWithSha256inHex(Arrays.toString(thumbnailForHash.readAllBytes()));
    String filename = String.format("%s.%s", contentsHash, imageExtension);

    try (InputStream imageIS = createThumbnailFromImageBytes(imageBytes, imageExtension)) {
      return saveOrRetrieveImage(user, filename, imageIS, contentsHash);
    }
  }

  /*
  The same FileProperty (and therefore the same file on disk) can belong to many InventoryRecords.
  Checks if a FileProperty already exists for the given user and hash of the contents of the image
  and returns that if so. Otherwise, generates a new FileProperty.
   */
  private FileProperty saveOrRetrieveImage(
      User user, String fileName, InputStream imageIs, String contentsHash) throws IOException {
    Optional<FileProperty> existingFile =
        getExistingFilePropertyForImage(contentsHash, user.getUsername());
    if (existingFile.isPresent()) {
      return existingFile.get();
    } else {
      return inventoryFileApiManager.saveFileAndCreateFileProperty(
          user, fileName, contentsHash, imageIs);
    }
  }

  InputStream createThumbnailFromImageBytes(byte[] imageBytes, String outputFormat)
      throws IOException {

    InputStream imageIS = new ByteArrayInputStream(imageBytes);
    Optional<BufferedImage> image = ImageUtils.getBufferedImageFromInputImageStream(imageIS);
    if (image.isPresent()) {
      int width = Math.min(image.get().getWidth(), THUMBNAIL_MAX_SIZE_IN_PX);
      int height = Math.min(image.get().getHeight(), THUMBNAIL_MAX_SIZE_IN_PX);

      ByteArrayOutputStream baos = new ByteArrayOutputStream();
      ImageUtils.createThumbnail(image.get(), width, height, baos, outputFormat);
      return new ByteArrayInputStream(baos.toByteArray());
    }
    return new ByteArrayInputStream(new byte[0]);
  }

  @Override
  public void createImagesForRecord(InventoryRecord invRec, String base64Image, User user)
      throws IOException {
    FileProperty mainImage = saveImageFile(user, base64Image);
    invRec.setImageFileProperty(mainImage);

    FileProperty thumbnail = saveThumbnailImageFile(user, base64Image);
    invRec.setThumbnailFileProperty(thumbnail);
  }

  private Optional<FileProperty> getExistingFilePropertyForImage(
      String contentsHash, String userName) {
    Map<String, String> properties =
        Map.ofEntries(
            Map.entry("fileGroup", userName),
            Map.entry("fileOwner", userName),
            Map.entry("contentsHash", contentsHash));
    return fileMetaManagerImpl.findProperties(properties).stream().findFirst();
  }

  /**
   * Save incoming main image.
   *
   * @return true if any images were saved
   */
  <T extends InventoryRecord> boolean saveIncomingImage(
      InventoryRecord dbRecord,
      ApiInventoryRecordInfo incomingApiRecord,
      User user,
      Class<T> type,
      UnaryOperator<T> dao) {

    boolean result = false;
    String recordImage = incomingApiRecord.getNewBase64Image();
    if (recordImage != null) {
      try {
        doSaveImage(dbRecord, recordImage, user, type, dao);
        result = true;
      } catch (IOException e) {
        log.error("Failed saving incoming image for record [{}]", dbRecord.getGlobalIdentifier());
      }
    }
    return result;
  }

  <T extends InventoryRecord> T doSaveImage(
      InventoryRecord record, String base64Image, User user, Class<T> type, UnaryOperator<T> dao)
      throws IOException {
    createImagesForRecord(record, base64Image, user);
    return dao.apply(type.cast(record));
  }

  @Override
  public InventoryFile saveAttachment(
      GlobalIdentifier parentOid, String originalFileName, InputStream inputStream, User user)
      throws IOException {
    return inventoryFileApiManager.attachNewInventoryFileToInventoryRecord(
        parentOid, originalFileName, inputStream, user);
  }

  /**
   * Places a new record without a parent on the workbench. When this transaction holds the
   * workbench's append holder and has not loaded its locations, the record is appended without
   * loading them (see {@link WorkbenchAppendContext}); otherwise every location is loaded.
   */
  protected void setWorkbenchAsParentForNewInventoryRecord(
      Container workbench, MovableInventoryRecord invRec) {
    if (invRec.getParentContainer() == null) {
      Optional<WorkbenchAppendContext.Holder> holder =
          workbenchAppendContext.current(workbench.getId());
      if (holder.isPresent() && !Hibernate.isInitialized(workbench.getLocations())) {
        WorkbenchAppendContext.Holder appendHolder = holder.get();
        int coordX =
            appendHolder.getNextCoordX() != null
                ? appendHolder.getNextCoordX()
                : containerDao.getMaxLocationCoordX(workbench.getId()) + 1;
        workbench.appendToListLocations(invRec, coordX);
        appendHolder.setNextCoordX(coordX + 1);
      } else {
        invRec.moveToNewParent(workbench);
        // the loaded locations now decide placement for the rest of this transaction
        holder.ifPresent(h -> h.setNextCoordX(null));
      }
      invRec.setLastMoveDate(null); // for records created in workspace don't start move timer
    }
  }

  protected void setNewCreatorForCopiedInventoryRecord(InventoryRecord copy, User user) {
    copy.setCreatedBy(user.getUsername());
    copy.setModifiedBy(user.getUsername());
  }

  /**
   * Bumps the record's user-facing version, at most once per record per transaction, because Envers
   * writes one revision per entity per transaction (RSDEV-1319). The why and the lifecycle rules
   * live on {@link TransactionScopedVersionBumpGuard}.
   */
  protected void increaseVersionOncePerTransaction(InventoryRecord dbRecord) {
    TransactionScopedVersionBumpGuard.increaseVersionOncePerTransaction(dbRecord);
  }

  /**
   * If the item is located in workbench of originalOwner, move it to workbench of targetOwner.
   *
   * @param movableInvRec
   * @param originalOwner
   * @param targetOwner
   */
  protected void moveItemBetweenWorkbenches(
      MovableInventoryRecord movableInvRec, User originalOwner, User targetOwner) {
    boolean isOnOriginalOwnerWorkbench =
        movableInvRec.getParentContainer() != null
            && movableInvRec.getParentContainer().isWorkbench()
            && movableInvRec.getParentContainer().getOwner().equals(originalOwner);

    if (isOnOriginalOwnerWorkbench) {
      Container targetOwnerWorkbench = containerDao.getWorkbenchForUser(targetOwner);
      movableInvRec.moveToNewParent(targetOwnerWorkbench);
    }
  }

  /**
   * Locks the item for edit (if it wasn't locked before), or extend the pre-existing lock.
   *
   * <p>Throws exception if item cannot be locked by the user.
   *
   * <p>Subsequent code should consider re-fetching the Inventory Record entity, as only when locked
   * it's guaranteed not to change.
   *
   * @return true if new lock was created, false if record was already locked
   */
  protected boolean lockItemForEdit(InventoryRecord invRec, User user) {
    ApiInventoryEditLock apiLock = tracker.attemptToLockForEdit(invRec.getGlobalIdentifier(), user);
    if (ApiInventoryEditLockStatus.CANNOT_LOCK.equals(apiLock.getStatus())) {
      throw new InventoryEditLockHeldException(invRec.getGlobalIdentifier(), apiLock.getOwner());
    }

    return ApiInventoryEditLockStatus.LOCKED_OK.equals(apiLock.getStatus());
  }

  /** Unlocks the locked item so other users can edit again. */
  protected void unlockItemAfterEdit(InventoryRecord invRec, User user) {
    tracker.attemptToUnlock(invRec.getGlobalIdentifier(), user);
  }

  protected void populateSubSampleParentContainerChain(SubSample subSample) {
    populateParentContainerChain(subSample.getParentContainer());
  }

  private void populateParentContainerChain(Container container) {
    if (container != null) {
      container.getActiveBarcodes();
      populateParentContainerChain(container.getParentContainer());
    }
  }

  /*
   * ================
   *  for testing
   * ================
   */

  @Override
  public void setPublisher(ApplicationEventPublisher publisher) {
    this.publisher = publisher;
  }
}
