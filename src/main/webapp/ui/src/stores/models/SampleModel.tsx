import { action, computed, makeObservable, observable, override, runInAction } from "mobx";
import type React from "react";
import i18n from "@/modules/common/i18n";
import { getErrorMessage } from "@/util/error";
import SampleIllustration from "../../assets/graphics/RecordTypeGraphics/HeaderIllustrations/Sample";
import ApiService from "../../common/InvApiService";
import { allAreValid, IsInvalid, IsValid, type ValidationResult } from "../../components/ValidatingSubmitButton";
import { firstValue } from "../../util/ArrayUtils";
import { blobToBase64 } from "../../util/files";
import * as Parsers from "../../util/parsers";
import Result from "../../util/result";
import RsSet from "../../util/set";
import type { _LINK } from "../../util/types";
import { match } from "../../util/Util";
import { mkAlert } from "../contexts/Alert";
import type { Attachment } from "../definitions/Attachment";
import type { BarcodeAttrs } from "../definitions/Barcode";
import { type GlobalId, getSavedGlobalId, type Id, inventoryRecordTypeLabels } from "../definitions/BaseRecord";
import type { HasEditableFields, HasUneditableFields } from "../definitions/Editable";
import type { ExtraFieldAttrs } from "../definitions/ExtraField";
import type { Factory } from "../definitions/Factory";
import type { Field } from "../definitions/Field";
import type { SharedWithGroup } from "../definitions/Group";
import type { HasQuantityEditableFields, HasQuantityUneditableFields, Quantity } from "../definitions/HasQuantity";
import type { IdentifierAttrs } from "../definitions/Identifier";
import type { Action, CreateOption, InventoryRecord, RecordType, SharingMode } from "../definitions/InventoryRecord";
import type { PersonAttrs } from "../definitions/Person";
import type { RecordDetails } from "../definitions/Record";
import type { Alias, Sample, SampleSource } from "../definitions/Sample";
import type { CoreFetcherArgs } from "../definitions/Search";
import type { AdjustableTableRowOptions } from "../definitions/Tables";
import type { Template } from "../definitions/Template";
import { CELSIUS, type Temperature, temperatureProblem } from "../definitions/Units";
import { HasQuantityMixin } from "../models/HasQuantity";
import getRootStore from "../stores/getRootStore";
import type { AttachmentJson } from "./AttachmentModel";
import FieldModel, { type FieldModelAttrs } from "./FieldModel";
import InventoryBaseRecord, {
  defaultEditableResultFields,
  defaultVisibleResultFields,
  type InventoryBaseRecordEditableFields,
  type InventoryBaseRecordUneditableFields,
  RESULT_FIELDS,
} from "./InventoryBaseRecord";
import InventoryBaseRecordCollection, {
  type InventoryBaseRecordCollectionEditableFields,
} from "./InventoryBaseRecordCollection";
import Search from "./Search";
import type SubSampleModel from "./SubSampleModel";
import type { SubSampleAttrs } from "./SubSampleModel";

type SampleEditableFields = HasQuantityEditableFields &
  InventoryBaseRecordEditableFields & {
    expiryDate: string | null;
    sampleSource: SampleSource;
    storageTempMin: Temperature | null;
    storageTempMax: Temperature | null;
    subSampleAlias: Alias;
    requestable: boolean;
  };

type SampleUneditableFields = HasQuantityUneditableFields & InventoryBaseRecordUneditableFields;

export type SubSampleTargetLocation = {
  containerId: Id;
  location: { id: Id };
};

export type SampleInContainerParams = {
  newSampleSubSampleTargetLocations: Array<SubSampleTargetLocation>;
};

export type SampleAttrs = {
  id: Id;
  type: string;
  globalId: GlobalId | null;
  name: string;
  permittedActions: Array<Action>;
  templateId: Id;
  templateVersion: number | null;
  subSampleAlias: Alias;
  subSamplesCount: number | "";
  subSamples: Array<SubSampleAttrs>;
  quantity: Quantity;
  storageTempMin: Temperature | null;
  storageTempMax: Temperature | null;
  fields: Array<FieldModelAttrs>;
  extraFields: Array<ExtraFieldAttrs>;
  description: string;
  tags: string | null;
  sampleSource: SampleSource;
  expiryDate: string | null;
  requestable: boolean;
  iconId: number | null;
  owner: PersonAttrs | null;
  created: string | null;
  lastModified: string | null;
  modifiedByFullName: string | null;
  deleted: boolean;
  attachments: Array<AttachmentJson>;
  barcodes: Array<BarcodeAttrs>;
  identifiers: Array<IdentifierAttrs>;
  sharingMode: SharingMode;
  sharedWith: Array<SharedWithGroup>;
  _links: Array<_LINK>;
  version?: number | null;
  historicalVersion?: boolean;
};

const DEFAULT_SAMPLE: SampleAttrs = {
  id: null,
  type: "SAMPLE",
  globalId: null,
  name: "",
  permittedActions: ["READ", "UPDATE", "CHANGE_OWNER"],
  templateId: null,
  templateVersion: null,
  subSampleAlias: { alias: "subsample", plural: "subsamples" },
  subSamplesCount: 0,
  subSamples: [],
  quantity: { numericValue: 1, unitId: 3 },
  storageTempMin: { numericValue: 15, unitId: CELSIUS },
  storageTempMax: { numericValue: 30, unitId: CELSIUS },
  fields: [],
  extraFields: [],
  description: "",
  tags: "",
  sampleSource: "LAB_CREATED",
  expiryDate: null,
  requestable: false,
  iconId: null,
  owner: null,
  created: null,
  deleted: false,
  lastModified: null,
  modifiedByFullName: null,
  attachments: [],
  barcodes: [],
  identifiers: [],
  sharingMode: "OWNER_GROUPS",
  sharedWith: [],
  _links: [],
};

const FIELDS: Set<string> = new Set([
  ...RESULT_FIELDS,
  "template",
  "fields",
  "quantity",
  "subSampleQuantity",
  "storageTempMin",
  "storageTempMax",
  "subSamplesCount",
  "subsamples",
  "expiryDate",
  "sampleSource",
  "subSampleAlias",
  "requestable",
]);

export { FIELDS as SAMPLE_FIELDS };

const defaultVisibleFields: Set<string> = new Set([...FIELDS, ...defaultVisibleResultFields]);

export { defaultVisibleFields as defaultVisibleSampleFields };

const defaultEditableFields: Set<string> = new Set([...defaultEditableResultFields]);

export { defaultEditableFields as defaultEditableSampleFields };

const validateStorageTemperature = (bound: "min" | "max", temp: Temperature | null): ValidationResult => {
  const problem = temp ? temperatureProblem(temp) : null;
  if (problem === "belowAbsoluteZero")
    return IsInvalid(i18n.t("inventory:sample.fields.storageTemperature.errors.belowAbsoluteZero", { bound }));
  if (problem === "tooManyDecimals")
    return IsInvalid(i18n.t("inventory:sample.fields.storageTemperature.errors.tooManyDecimals", { bound }));
  if (problem === "invalid")
    return IsInvalid(i18n.t("inventory:sample.fields.storageTemperature.errors.invalid", { bound }));
  return IsValid();
};

export default class SampleModel
  extends HasQuantityMixin(InventoryBaseRecord)
  implements Sample, HasEditableFields<SampleEditableFields>, HasUneditableFields<SampleUneditableFields>
{
  // Tracks a full (base info + template) fetchAdditionalInfo() call in progress, distinct from
  // the base class's own fetchingAdditionalInfo (which only covers the base fetch itself) so a
  // concurrent caller here waits for the template fetch too, not just the base fetch.
  fetchingFullAdditionalInfo: Promise<void> | null = null;
  subSamplesCount: number = 0;
  subSamples: Array<SubSampleModel> = [];
  newSampleSubSamplesCount: number | null = 1;
  newSampleSubSampleTargetLocations: Array<SubSampleTargetLocation> | null = null;
  // @ts-expect-error storageTempMin is initialised by populateFromJson
  storageTempMin: Temperature | null;
  // @ts-expect-error storageTempMax is initialised by populateFromJson
  storageTempMax: Temperature | null;
  fields: Array<Field> = [];
  // @ts-expect-error expiryDate is initialised by populateFromJson
  expiryDate: SampleEditableFields["expiryDate"];
  // @ts-expect-error template is initialised by populateFromJson
  template: Template | null;
  // @ts-expect-error sampleSource is initialised by populateFromJson
  sampleSource: SampleEditableFields["sampleSource"];
  // @ts-expect-error requestable is initialised by populateFromJson
  requestable: SampleEditableFields["requestable"];
  search: Search;
  // @ts-expect-error subSampleAlias is initialised by populateFromJson
  subSampleAlias: Alias;
  // @ts-expect-error templateId is initialised by populateFromJson
  templateId: Id;
  // @ts-expect-error templateVersion is initialised by populateFromJson
  templateVersion: number | null;
  // @ts-expect-error createOptionsParametersState is initialised by populateFromJson
  createOptionsParametersState: {
    split: { key: "split"; copies: number };
    newSubsamplesCount: { key: "newSubsamplesCount"; count: number };
    newSubsamplesQuantity: {
      key: "newSubsamplesQuantity";
      quantity: number | "";
      quantityLabel: string;
    };
    name: { key: "name"; value: string };
    fields: {
      key: "fields";
      copyFieldContent: ReadonlyArray<{
        id: Id;
        name: string;
        content: string;
        hasContent: boolean;
        selected: boolean;
      }>;
    };
  };

  constructor(factory: Factory, params: SampleAttrs = { ...DEFAULT_SAMPLE }) {
    super(factory, params);
    makeObservable(this, {
      subSamplesCount: observable,
      subSamples: observable,
      newSampleSubSamplesCount: observable,
      newSampleSubSampleTargetLocations: observable,
      storageTempMin: observable,
      storageTempMax: observable,
      fields: observable,
      expiryDate: observable,
      template: observable,
      sampleSource: observable,
      requestable: observable,
      search: observable,
      subSampleAlias: observable,
      templateId: observable,
      createOptionsParametersState: observable,
      overrideFields: action,
      saveFieldAttachments: action,
      overrideTemp: action,
      overrideName: action,
      overrideSource: action,
      setTemplate: action,
      updateToLatestTemplate: action,
      paramsForBackend: override,
      updateFieldsState: override,
      recordTypeLabel: override,
      cardTypeLabel: override,
      hasSubSamples: override,
      iconName: override,
      recordType: override,
      showNewlyCreatedRecordSearchParams: override,
      fetchAdditionalInfo: override,
      children: override,
      recordDetails: override,
      supportsBatchEditing: override,
      fieldNamesInUse: override,
      minTempValue: computed,
      maxTempValue: computed,
      tempUnitId: computed,
      hasSelectedSubsample: computed,
      enforceMandatoryFields: computed,
      canSetRequestable: computed,
    });

    if (this.recordType === "sample") {
      this.populateFromJson(factory, params, DEFAULT_SAMPLE);
    }

    // searching with parentGlobalId of an item you have no permission to (public view) will just return an empty array for results
    this.search = new Search({
      fetcherParams: {
        parentGlobalId: this.globalId,
        resultType: "SUBSAMPLE",
      },
      uiConfig: {
        allowedSearchModules: new Set(["TYPE", "STATUS", "TAG"]),
        allowedTypeFilters: new Set(["SUBSAMPLE"]),
        hideContentsOfChip: true,
      },
      factory: this.factory.newFactory(),
    });
  }

  populateFromJson(factory: Factory, passedParams: object, defaultParams: object = {}) {
    super.populateFromJson(factory, passedParams, defaultParams);
    const params = {
      ...defaultParams,
      ...passedParams,
    } as SampleAttrs & { template: Template | null | false };
    if (typeof params.subSamplesCount === "number") this.subSamplesCount = params.subSamplesCount;
    this.subSamples = (params.subSamples ?? []).map((s) => {
      const newRecord = factory.newRecord({
        ...s,
        sample: this,
      }) as SubSampleModel;
      newRecord.populateFromJson(factory, { ...s, sample: this });
      return newRecord;
    });
    this.storageTempMin = params.storageTempMin;
    this.storageTempMax = params.storageTempMax;
    this.overrideFields(params.fields ?? []);
    this.expiryDate = params.expiryDate;
    this.template = params.template || null;
    this.sampleSource = params.sampleSource;
    this.requestable = params.requestable ?? false;
    this.subSampleAlias = params.subSampleAlias;
    this.templateId = params.templateId;
    this.templateVersion = params.templateVersion ?? 1;
    this.createOptionsParametersState = {
      split: { key: "split", copies: 2 },
      name: { key: "name", value: "" },
      fields: {
        key: "fields",
        copyFieldContent: [
          ...this.fields.map((f) => ({
            id: f.id,
            name: f.name,
            content: f.renderContentAsString,
            hasContent: f.hasContent,
            selected: false,
          })),
          ...this.extraFields.map((e) => ({
            id: e.id,
            name: e.name,
            content: e.content,
            hasContent: e.hasContent,
            selected: false,
          })),
        ],
      },
      newSubsamplesCount: { key: "newSubsamplesCount", count: 1 },
      newSubsamplesQuantity: {
        key: "newSubsamplesQuantity",
        quantity: 1,
        quantityLabel: this.quantityUnitLabel,
      },
    };
  }

  get recordType(): RecordType {
    return "sample";
  }

  async fetchAdditionalInfo(silent: boolean = false): Promise<void> {
    // This used to build its own wrapper Promise around super.fetchAdditionalInfo(), assign it to
    // this.fetchingAdditionalInfo (the *base class's* field, also used internally by
    // super.fetchAdditionalInfo() itself), then `return` without ever awaiting it (RSDEV-1309).
    // Since an async function's returned promise resolves as soon as it hits that bare `return`,
    // every caller's `await sample.fetchAdditionalInfo()` resolved almost immediately - long
    // before the real fetch (and the template fetch below) had actually completed - racing ahead
    // of code that correctly expected the data to be loaded by the time the await returned (e.g.
    // setEditing(true), which flips `editing` to true right after this resolves).
    if (this.fetchingFullAdditionalInfo) {
      await this.fetchingFullAdditionalInfo;
      return;
    }
    this.fetchingFullAdditionalInfo = (async () => {
      await super.fetchAdditionalInfo(silent);
      if (this.templateId) {
        const template = await getRootStore().searchStore.getTemplate(
          this.templateId,
          this.templateVersion,
          this.factory.newFactory(),
        );
        runInAction(() => {
          this.template = template;
        });
      }
    })();
    try {
      await this.fetchingFullAdditionalInfo;
    } finally {
      this.fetchingFullAdditionalInfo = null;
    }
  }

  // Server-computed (InventoryPermissionUtils.canUserChangeRequestable: the owner, or a PI/Lab
  // Admin of the owner's group, who can both edit and transfer the sample) - deliberately not the
  // generic canEdit/canTransfer getters further up the hierarchy: canEdit also covers any other
  // group member with mere edit access, and canTransfer also covers a sysadmin's admin-override
  // ability, both broader than who may actually toggle requestable.
  get canSetRequestable(): boolean {
    return this.permittedActions.has("CHANGE_REQUESTABLE");
  }

  get minTempValue(): number | null {
    return this.storageTempMin ? this.storageTempMin.numericValue : null;
  }

  get maxTempValue(): number | null {
    return this.storageTempMax ? this.storageTempMax.numericValue : null;
  }

  get tempUnitId(): number | null {
    return this.storageTempMax ? this.storageTempMax.unitId : null;
  }

  /*
   * A plain object that can be encoded to JSON for submission to the backend
   * when API calls are made. It is vital that there are no cyclical memory
   * references in the object returned by this computed properties. See
   * ./__tests__/SampleModel/paramsForBackend.test.js for the tests that assert
   * that this object can be serialised; any changes should be reflected there.
   */
  get paramsForBackend(): Record<string, unknown> {
    const fields = this.fields.map((field) => field.paramsForBackend);

    // Calculate total quantity when creating new
    let quantity = this.quantity;
    if (this.id === null && this.newSampleSubSamplesCount) {
      quantity = {
        numericValue: this.quantityValue * this.newSampleSubSamplesCount,
        unitId: this.quantityUnitId,
      };
    }

    const params = { ...super.paramsForBackend };
    if (this.currentlyEditableFields.has("subSamplesCount"))
      params.newSampleSubSamplesCount = this.newSampleSubSamplesCount;
    if (this.currentlyEditableFields.has("subsamples"))
      params.subSamples = this.subSamples.map((s) => ({
        ...s.paramsForBackend,
      }));
    if (this.currentlyEditableFields.has("subSampleQuantity")) params.quantity = quantity;
    if (this.currentlyEditableFields.has("storageTempMin")) params.storageTempMin = this.storageTempMin;
    if (this.currentlyEditableFields.has("storageTempMax")) params.storageTempMax = this.storageTempMax;
    if (this.currentlyEditableFields.has("fields")) params.fields = fields;
    if (this.currentlyEditableFields.has("expiryDate")) params.expiryDate = this.expiryDate;
    if (this.currentlyEditableFields.has("sampleSource")) params.sampleSource = this.sampleSource;
    if (this.currentlyEditableFields.has("requestable")) params.requestable = this.requestable;
    if (this.currentlyEditableFields.has("quantity")) params.quantity = quantity;
    if (this.currentlyEditableFields.has("template") && this.template) params.templateId = this.template.id;
    return params;
  }

  overrideFields(fields: Array<Field> | Array<FieldModelAttrs>) {
    this.setAttributes({
      fields: fields.map((f) => {
        if (f instanceof FieldModel) {
          f.owner = this;
          return f;
        }
        return new FieldModel({ ...f } as FieldModelAttrs, this);
      }),
    });
  }

  async saveAttachments(newRecord?: InventoryRecord): Promise<void> {
    if (newRecord) {
      if (!(newRecord instanceof SampleModel)) throw new TypeError("Expecting SampleModel");
      const sample: Sample = newRecord;
      if (!sample.globalId) throw new TypeError("Global ID is required");
      const globalId = sample.globalId;
      await Promise.all([super.saveAttachments(), this.saveFieldAttachments(globalId, sample.fields)]);
    } else {
      await Promise.all([super.saveAttachments(), this.saveFieldAttachments()]);
    }
  }

  /*
   * Whenever a sample's modifications are saved, any modified attachments must
   * be submitted to the API individually.
   */
  async saveFieldAttachments(newResultGlobalId?: GlobalId, newFields?: Array<Field>): Promise<void> {
    const findGlobalIdOfField = (attachment: Attachment): GlobalId | null | undefined => {
      const field = this.fields.find((f) => f.attachment === attachment);
      if (!field) throw new Error("Could not find field");
      if (!newResultGlobalId) return field.globalId;
      return newFields?.find((f) => f.name === field.name)?.globalId;
    };

    const fieldAttachments: Array<Attachment> = this.fields
      .filter((f) => Boolean(f.attachment))
      // handle removal of correct field attachment
      .map((f) => (f.attachment?.removed ? f.originalAttachment : f.attachment))
      .filter((attachment): attachment is Attachment => attachment !== null && typeof attachment !== "undefined");

    await Promise.all(
      fieldAttachments.map((attachment) => {
        const g = findGlobalIdOfField(attachment);
        if (!g) return Promise.reject(new Error("Could not find Global Id for a field"));
        return attachment.save(g);
      }),
    );
  }

  updateFieldsState() {
    this.currentlyVisibleFields = defaultVisibleFields;
    this.currentlyEditableFields = defaultEditableFields;

    switch (this.state) {
      case "edit":
        this.setEditable(FIELDS, true);
        this.setEditable(new Set(["template", "quantity", "subSamplesCount"]), false);
        this.setVisible(new Set(["quantity", "template", "subsamples"]), false);
        this.setEditableExtraFields(this.extraFields, true);
        break;
      case "preview":
        this.setEditable(FIELDS, false);
        this.setVisible(FIELDS, true);
        break;
      case "create":
        this.setEditable(FIELDS, true);
        this.setEditable(new Set(["quantity"]), false);
        this.setVisible(new Set(["subsamples"]), false);
    }
  }

  /*
   * When batch editing, we want all fields to begin in a disabled state, with
   * the user choosing to enable the fields that they wish to edit. By default,
   * when a record is in edit mode, most of the fields are enabled, however.
   * Therefore, this method provides a simple way to set all of the fields back
   * to not being editable after batch editing has been enabled.
   */
  setFieldsStateForBatchEditing() {
    this.setEditable(FIELDS, false);
  }

  /**
   * Takes both bounds as given, null included, so a template without a range
   * clears the range of the template chosen before it.
   */
  overrideTemp(
    min: { numericValue: number; unitId: number } | null,
    max: { numericValue: number; unitId: number } | null,
  ) {
    this.setAttributes({
      storageTempMin: min,
      storageTempMax: max,
    });
  }

  overrideName(tempName: string) {
    // only override if not set by the user
    if (tempName && (!this.name || !getRootStore().uiStore.dirty)) {
      this.setAttributes({
        name: tempName,
      });
    }
  }

  overrideSource(tempSource: string) {
    if (tempSource) {
      this.setAttributes({
        sampleSource: tempSource,
      });
    }
  }

  async setTemplate(template: Template | null): Promise<void> {
    if (template) await template.fetchAdditionalInfo();

    this.setAttributes({
      template,
      templateId: template?.id,
      templateVersion: template?.version,
    });

    if (!template) {
      this.overrideName(DEFAULT_SAMPLE.name);
      this.overrideTemp(DEFAULT_SAMPLE.storageTempMin, DEFAULT_SAMPLE.storageTempMax);
      this.overrideFields([]);
      this.overrideSource(DEFAULT_SAMPLE.sampleSource);
      this.setAttributes({
        quantity: DEFAULT_SAMPLE.quantity,
        subSampleAlias: DEFAULT_SAMPLE.subSampleAlias,
        expiryDate: DEFAULT_SAMPLE.expiryDate,
        description: DEFAULT_SAMPLE.description,
        tags: [],
      });
      return;
    }

    if (!this.id) {
      // Make sure we don't trigger dirty: true with the following overrides

      // override these only if the user has not set them
      this.overrideName(template.name);

      // override these regardless of if the user has set them
      this.overrideTemp(template.storageTempMin, template.storageTempMax);
      this.overrideFields(template.fields);
      this.overrideSource(template.sampleSource);
      this.setAttributes({
        quantity: {
          numericValue: this.quantity?.numericValue,
          unitId: template.defaultUnitId,
        },
        subSampleAlias: template.subSampleAlias,
        expiryDate: template.expiryDate,
        description: template.description,
        tags: template.tags,
      });
    }
  }

  // biome-ignore lint/complexity/noBannedTypes: initial biome migration
  async sampleCreationParams(includeContentForFields: Set<Id>): Promise<{}> {
    const newBase64Image = this.image
      ? await fetch(this.image)
          .then((x) => x.blob())
          .then(blobToBase64)
      : null;
    /*
     * Note that not all data is copied over. This is intentional.
     * Tags in particular are not copied over because a highly specific tag on
     * a sample is unlikely to be useful on a template as in all probability it
     * would not be shared amongst all of the samples that would then be
     * created from such a template. The reverse, however, is not true and tags
     * on templates are copied over to the samples that are created from them,
     * maintaining the ability to create samples with pre-populated tags in the
     * uncommon case where that is useful.
     */
    return {
      id: this.id,
      globalId: this.globalId,
      storageTempMin: this.storageTempMin,
      storageTempMax: this.storageTempMax,
      newBase64Image,
      fields: [
        // a template's default link cannot target a filestore item
        ...this.fields.map((f) =>
          f.link?.filestoreTarget ? { ...f.paramsForBackend, link: null } : f.paramsForBackend,
        ),
        ...this.extraFields.map(({ name, type, content, id }) => ({
          name,
          type,
          content: includeContentForFields.has(id) ? content : "",
          definition: null,
        })),
      ],
    };
  }

  validateQuantity(): ValidationResult {
    return Parsers.isNotBottom(this.quantity)
      .flatMap(({ numericValue }) => Parsers.isNumber(numericValue))
      .mapError(() => new Error("Quantity is invalid."))
      .flatMap((value) => (value < 0 ? IsInvalid("Quantity must be a positive value.") : IsValid()));
  }

  validate(): ValidationResult {
    const validateNewSubSamplesCount = () => {
      const newSampleSubSamplesCount = this.newSampleSubSamplesCount;
      if (newSampleSubSamplesCount === null || typeof newSampleSubSamplesCount === "undefined")
        return IsInvalid("Number of subsamples is invalid.");
      if (newSampleSubSamplesCount <= 0) return IsInvalid("Number of subsamples must be a positive value.");
      if (newSampleSubSamplesCount > 100) return IsInvalid("Number of subsamples cannot exceed 100.");
      return IsValid();
    };

    const validateFields = () => {
      return allAreValid(this.fields.map((f) => f.validate()));
    };

    const validateExpiryDate = () => {
      return Result.first(
        !this.expiryDate ? Result.Ok(null) : Result.Error<null>([]),
        Parsers.isNotBottom(this.expiryDate)
          .flatMap(Parsers.parseDate)
          .mapError(() => new Error("Invalid expiry date."))
          .map(() => null),
      );
    };

    return allAreValid([
      super.validate(),
      validateNewSubSamplesCount(),
      validateFields(),
      this.validateQuantity(),
      validateStorageTemperature("min", this.storageTempMin),
      validateStorageTemperature("max", this.storageTempMax),
      validateExpiryDate(),
    ]);
  }

  get recordTypeLabel(): string {
    return inventoryRecordTypeLabels.sample;
  }

  get cardTypeLabel(): string {
    return this.recordTypeLabel;
  }

  async updateToLatestTemplate(): Promise<void> {
    if (!this.id) throw new Error("Does not have an id.");
    try {
      await ApiService.post<void>(`samples/${this.id}/actions/updateToLatestTemplateVersion`, {});
      getRootStore().uiStore.addAlert(
        mkAlert({
          message: i18n.t("inventory:sample.alerts.updateToLatestSuccess"),
          variant: "success",
        }),
      );
      await this.fetchAdditionalInfo();
    } catch (error) {
      getRootStore().uiStore.addAlert(
        mkAlert({
          title: i18n.t("inventory:sample.alerts.updateToLatestFailed"),
          message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
          variant: "error",
        }),
      );
      console.error("Could not update template to latest", error);
    }
  }

  get hasSelectedSubsample(): boolean {
    return Boolean(this.search.selectedResults[0]);
  }

  get fieldNamesInUse(): Array<string> {
    return [
      ...super.fieldNamesInUse,
      ...this.fields.filter((f) => f.name).map((f) => f.name),
      ...["Sample Template", "Expiry Date", "Source", "Storage Temperature", "Total Quantity", "Subsamples"],
    ];
  }

  adjustableTableOptions(): AdjustableTableRowOptions<string> {
    const options = super.adjustableTableOptions();
    if (this.readAccessLevel !== "public") {
      options.set("expiryDate", () => ({
        renderOption: "node",
        data: this.expiryDate ?? "NONE",
      }));
      options.set("subsamplesCount", () => ({
        renderOption: "node",
        data: this.subSamplesCount,
      }));
    } else {
      options.set("expiryDate", () => ({ renderOption: "node", data: null }));
      options.set("subsamplesCount", () => ({
        renderOption: "node",
        data: null,
      }));
    }
    return options;
  }

  get hasSubSamples(): boolean {
    return true;
  }

  get iconName(): string {
    return "sample";
  }

  get showNewlyCreatedRecordSearchParams(): CoreFetcherArgs {
    return {
      resultType: "SAMPLE",
    };
  }

  get children(): Array<InventoryRecord> {
    return this.subSamples;
  }

  loadChildren(): void {
    void this.fetchAdditionalInfo();
  }

  get illustration(): React.ReactNode {
    return <SampleIllustration />;
  }

  get recordDetails(): RecordDetails {
    return Object.assign(
      { ...super.recordDetails },
      {
        quantity: this.quantityLabel,
      },
    );
  }

  get fieldValues(): SampleEditableFields & SampleUneditableFields {
    return {
      ...super.fieldValues,
      expiryDate: this.expiryDate,
      sampleSource: this.sampleSource,
      storageTempMin: this.storageTempMin,
      storageTempMax: this.storageTempMax,
      subSampleAlias: this.subSampleAlias,
      requestable: this.requestable,
    };
  }

  get supportsBatchEditing(): boolean {
    return true;
  }

  get noValueLabel(): { [key in keyof SampleEditableFields]: string | null } & {
    [key in keyof SampleUneditableFields]: string | null;
  } {
    return {
      ...super.noValueLabel,
      sampleSource: null,
      expiryDate: null,
      storageTempMin: i18n.t("inventory:sample.fields.storageTemperature.unspecified"),
      storageTempMax: i18n.t("inventory:sample.fields.storageTemperature.unspecified"),
      subSampleAlias: null,
      requestable: null,
    };
  }

  refreshAssociatedSearch() {
    if (this.id !== null) {
      void this.search.fetcher.performInitialSearch(null);
    }
  }

  /*
   * When some subsamples have been deleted, sample should be refetched as its
   * quantity will have changed.
   */
  updateBecauseRecordsChanged(recordIds: Set<GlobalId>) {
    if (this.subSamples.some((ss) => recordIds.has(getSavedGlobalId(ss)))) {
      void this.fetchAdditionalInfo();
    }
  }

  /*
   * For the sample to be valid, all fields that are mandatory must
   * have content
   */
  get enforceMandatoryFields(): boolean {
    return true;
  }

  get usableInLoM(): boolean {
    return true;
  }

  get beingCreatedInContainer(): boolean {
    return Array.isArray(this.newSampleSubSampleTargetLocations);
  }

  get inContainerParams(): SampleInContainerParams {
    if (!this.newSampleSubSamplesCount) throw new Error("Subsamples count must be known.");
    if (!(this.newSampleSubSampleTargetLocations && this.newSampleSubSampleTargetLocations.length > 0))
      throw new Error("Target locations must be known.");
    const firstLocation = this.newSampleSubSampleTargetLocations[0];
    return {
      newSampleSubSampleTargetLocations:
        this.newSampleSubSamplesCount > 1
          ? Array(this.newSampleSubSamplesCount).fill(firstLocation)
          : this.newSampleSubSampleTargetLocations,
    };
  }

  get createOptions(): ReadonlyArray<CreateOption> {
    let splitExplanation: string = i18n.t("inventory:sample.createOptions.split.explanation");
    if (this.subSamples.length > 1) splitExplanation = i18n.t("inventory:sample.createOptions.split.tooManySubsamples");
    if (!this.canEdit) splitExplanation = i18n.t("inventory:sample.createOptions.noEditPermission");

    return [
      {
        label: i18n.t("inventory:sample.createOptions.newSubsamples.label"),
        explanation: this.canEdit
          ? i18n.t("inventory:sample.createOptions.newSubsamples.explanation")
          : i18n.t("inventory:sample.createOptions.noEditPermission"),
        parameters: [
          {
            label: i18n.t("inventory:sample.createOptions.newSubsamples.countLabel"),
            explanation: i18n.t("inventory:sample.createOptions.newSubsamples.countExplanation"),
            state: this.createOptionsParametersState.newSubsamplesCount,
            validState: () =>
              this.createOptionsParametersState.split.copies >= 2 &&
              this.createOptionsParametersState.split.copies <= 100,
          },
          {
            label: i18n.t("inventory:sample.createOptions.newSubsamples.quantityLabel"),
            explanation: i18n.t("inventory:sample.createOptions.newSubsamples.quantityExplanation"),
            state: this.createOptionsParametersState.newSubsamplesQuantity,
            validState: () => this.createOptionsParametersState.newSubsamplesQuantity.quantity !== "",
          },
        ],
        disabled: !this.canEdit,
        onReset: () => {
          this.createOptionsParametersState.newSubsamplesCount.count = 1;
          this.createOptionsParametersState.newSubsamplesQuantity.quantity = 1;
        },
        onSubmit: () => {
          if (!this.quantity) throw new Error("Don't know what the sample's current quantity is");
          const unitId = this.quantity.unitId;
          return getRootStore().searchStore.search.createNewSubsamples({
            sample: this,
            numberOfNewSubsamples: this.createOptionsParametersState.newSubsamplesCount.count,
            quantityPerSubsample: {
              numericValue: this.createOptionsParametersState.newSubsamplesQuantity.quantity,
              unitId,
            },
          });
        },
      },
      {
        label: i18n.t("inventory:sample.createOptions.split.label"),
        explanation: splitExplanation,
        disabled: this.subSamples.length > 1 || !this.canEdit,
        parameters: [
          {
            label: i18n.t("inventory:sample.createOptions.split.countLabel"),
            explanation: i18n.t("inventory:sample.createOptions.split.countExplanation"),
            state: this.createOptionsParametersState.split,
            validState: () =>
              this.createOptionsParametersState.split.copies >= 2 &&
              this.createOptionsParametersState.split.copies <= 100,
          },
        ],
        onReset: () => {
          this.createOptionsParametersState.split.copies = 2;
        },
        onSubmit: () => {
          if (this.subSamples.length !== 1) throw new Error("Can only split samples when there is one subsample");
          return getRootStore().searchStore.search.splitRecord(
            this.createOptionsParametersState.split.copies,
            this.subSamples[0],
          );
        },
      },
      {
        label: i18n.t("inventory:sample.createOptions.template.label"),
        explanation: i18n.t("inventory:sample.createOptions.template.explanation"),
        parameters: [
          {
            label: i18n.t("inventory:createOptions.common.name"),
            explanation: i18n.t("inventory:createOptions.common.templateNameExplanation"),
            state: this.createOptionsParametersState.name,
            validState: () => this.createOptionsParametersState.name.value.length >= 2,
          },
          {
            label: i18n.t("inventory:createOptions.common.fieldDefaultValues"),
            explanation: i18n.t("inventory:sample.createOptions.template.fieldDefaultsExplanation"),
            state: this.createOptionsParametersState.fields,
            validState: () => true,
          },
        ],
        onReset: () => {
          this.createOptionsParametersState.name.value = "";
          this.createOptionsParametersState.fields.copyFieldContent = [
            ...this.fields.map((f) => ({
              id: f.id,
              name: f.name,
              content: f.renderContentAsString,
              hasContent: f.hasContent,
              selected: false,
            })),
            ...this.extraFields.map((e) => ({
              id: e.id,
              name: e.name,
              content: e.content,
              hasContent: e.hasContent,
              selected: false,
            })),
          ];
        },
        onSubmit: () => {
          return getRootStore().searchStore.search.createTemplateFromSample(
            this.createOptionsParametersState.name.value,
            this,
            new RsSet(
              this.createOptionsParametersState.fields.copyFieldContent
                .filter(({ selected }) => selected)
                .map(({ id }) => id),
            ),
          );
        },
      },
    ];
  }
}

type BatchSampleEditableFields = InventoryBaseRecordCollectionEditableFields &
  Omit<SampleEditableFields, "name" | "identifiers">;

/*
 * This is a wrapper class around a set of Samples, making it easier to perform
 * batch operations e.g. editing.
 */
export class SampleCollection
  extends InventoryBaseRecordCollection<SampleModel>
  implements HasEditableFields<BatchSampleEditableFields>
{
  constructor(samples: RsSet<SampleModel>) {
    super(samples);
    makeObservable(this, {
      setFieldsDirty: override,
      fieldValues: override,
    });
  }

  // Server-computed per record (SampleModel.canSetRequestable); the batch field is only ever
  // shown when every selected sample is one the signed-in user may toggle, mirroring
  // RequestableSwitch's own single-sample guard.
  get canSetRequestable(): boolean {
    return this.records.every((s) => s.canSetRequestable);
  }

  get allSameTemperatures(): boolean {
    const allTemperaturesUnspecified =
      this.records.every((s) => !s.storageTempMin) && this.records.every((s) => !s.storageTempMax);
    return (
      !allTemperaturesUnspecified &&
      new Set(Array.from(this.records, (s) => s.storageTempMin?.numericValue)).size === 1 &&
      new Set(Array.from(this.records, (s) => s.storageTempMin?.unitId)).size === 1 &&
      new Set(Array.from(this.records, (s) => s.storageTempMax?.numericValue)).size === 1 &&
      new Set(Array.from(this.records, (s) => s.storageTempMax?.unitId)).size === 1
    );
  }

  get fieldValues(): BatchSampleEditableFields {
    const currentSources = new Set(Array.from(this.records, (r) => r.sampleSource));
    const currentExpiryDates = new Set(Array.from(this.records, (r) => r.expiryDate));
    const currentRequestableValues = new Set(Array.from(this.records, (r) => r.requestable));
    const allSameTemperatures = this.allSameTemperatures;

    /*
     * Note that these two sets may contain multiple objects modelling the same
     * temperature range as sets define quality using `===`.
     */
    const currentStorageTemperatureMin = new Set(Array.from(this.records, (r) => r.storageTempMin));
    const currentStorageTemperatureMax = new Set(Array.from(this.records, (r) => r.storageTempMax));

    return {
      ...super.fieldValues,
      sampleSource: firstValue(currentSources) ?? DEFAULT_SAMPLE.sampleSource,
      expiryDate: firstValue(currentExpiryDates) ?? null,
      requestable: firstValue(currentRequestableValues) ?? DEFAULT_SAMPLE.requestable,
      storageTempMin: allSameTemperatures ? (firstValue(currentStorageTemperatureMin) ?? null) : null,
      storageTempMax: allSameTemperatures ? (firstValue(currentStorageTemperatureMax) ?? null) : null,

      // Not supported when batch editing
      quantity: null,
      subSampleAlias: this.records.first.subSampleAlias,
    };
  }

  get noValueLabel(): {
    [key in keyof BatchSampleEditableFields]: string | null;
  } {
    const currentSources = new Set(Array.from(this.records, (r) => r.sampleSource));
    const currentExpiryDates = new Set(Array.from(this.records, (r) => r.expiryDate));
    const currentRequestableValues = new Set(Array.from(this.records, (r) => r.requestable));
    const allTemperaturesUnspecified =
      this.records.every((s) => !s.storageTempMin) && this.records.every((s) => !s.storageTempMax);
    const allSameTemperatures = this.allSameTemperatures;

    const temperatureLabel = match<void, string | null>([
      [() => !allSameTemperatures, "Varies"],
      [() => allTemperaturesUnspecified, "Unspecified"],
      [() => true, null],
    ])();
    return {
      ...super.noValueLabel,
      sampleSource: currentSources.size === 1 ? null : "Varies",
      expiryDate: currentExpiryDates.size === 1 ? null : "Varies",
      requestable: currentRequestableValues.size === 1 ? null : "Varies",
      quantity: null,
      storageTempMin: temperatureLabel,
      storageTempMax: temperatureLabel,
      subSampleAlias: null,
    };
  }

  setFieldsDirty(newFieldValues: Record<string, unknown>): void {
    super.setFieldsDirty(newFieldValues);
  }

  setFieldEditable(fieldName: string, value: boolean): void {
    // Unlike storageTempMin/Max's "Varies" placeholder, the switch always shows a concrete
    // value, so a disagreeing selection must be normalised to it on opt-in, or saving without
    // touching the switch would apply nothing.
    const requestableDisagrees = fieldName === "requestable" && value && this.noValueLabel.requestable !== null;
    const requestableValueShown = requestableDisagrees ? this.fieldValues.requestable : null;

    for (const sample of this.records) {
      sample.setFieldEditable(fieldName, value);

      /*
       * If the temperatures are different or some are unspecified then when
       * the user starts editing, set all to ambient.
       */
      if (fieldName === "storageTempMin" && !this.fieldValues.storageTempMin) {
        sample.setFieldsDirty({
          storageTempMin: { numericValue: 15, unitId: CELSIUS },
        });
      }
      if (fieldName === "storageTempMax" && !this.fieldValues.storageTempMax) {
        sample.setFieldsDirty({
          storageTempMax: { numericValue: 30, unitId: CELSIUS },
        });
      }
      if (requestableDisagrees) {
        sample.setFieldsDirty({ requestable: requestableValueShown });
      }
    }
  }
}
