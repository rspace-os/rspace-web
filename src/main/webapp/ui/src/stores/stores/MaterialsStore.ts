import { action, computed, makeObservable, observable, runInAction } from "mobx";
import i18n from "@/modules/common/i18n";
import InvApiService from "../../common/InvApiService";
import { IsInvalid, IsValid, type ValidationResult } from "../../components/ValidatingSubmitButton";
import { getErrorMessage } from "../../util/error";
import RsSet, { unionWith } from "../../util/set";
import { mkAlert } from "../contexts/Alert";
import type { InventoryRecord } from "../definitions/InventoryRecord";
import {
  type ElnDocumentId,
  type ElnFieldId,
  ListOfMaterials,
  type ListOfMaterialsAttrs,
  type ListOfMaterialsId,
} from "../models/MaterialsModel";
import type { RootStore } from "./RootStore";

type FieldLists = Map<ElnFieldId, Array<ListOfMaterials>>;
type DocumentLists = Map<ElnDocumentId, Array<ListOfMaterials>>;
type ListsByField = Map<ElnFieldId, Array<ListOfMaterialsAttrs>>;

export default class MaterialsStore {
  rootStore: RootStore;
  loading: boolean = false;
  originalList: ListOfMaterials | undefined;
  currentList: ListOfMaterials | undefined;
  fieldLists: FieldLists;
  documentLists: DocumentLists;
  setupPromise: Promise<void> | null = null; // access only through this.setup

  /*
   * One forDocument request per document, shared by every field widget of the
   * page or notebook entry view. Cleared by resetDocumentListCache.
   */
  private documentFetches: Map<ElnDocumentId, Promise<ListsByField>> = new Map();
  /*
   * Fields refetched individually (after a create, edit or delete) since the
   * last reset; a late shared response must not overwrite their newer data.
   */
  private fieldsRefreshedSinceInit: Set<ElnFieldId> = new Set();
  /*
   * Incremented by resetDocumentListCache. A request started before a reset
   * belongs to a previous view and must not write to, evict from or alert on
   * the current one.
   */
  private listView: number = 0;

  /*
   * This is globally set for all LoM if it can be determined based on whether
   * the user can edit the entire page. Otherwise, it is null, and every LoM
   * that user wishes to see should be checked against the API.
   */
  canEdit: boolean | null = null;

  constructor(rootStore: RootStore) {
    makeObservable(this, {
      loading: observable,
      originalList: observable,
      currentList: observable,
      fieldLists: observable,
      documentLists: observable,
      canEdit: observable,
      setup: action,
      getDocumentMaterialsListings: action,
      getFieldMaterialsListings: action,
      getFieldMaterialsListingsViaDocument: action,
      resetDocumentListCache: action,
      getMaterialsListing: action,
      newListOfMaterials: action,
      replaceListInField: action,
      setCurrentList: action,
      setLoading: action,
      isListValid: computed,
      isListEditing: computed,
      isListNew: computed,
      isListExisting: computed,
      hasListChanged: computed,
      isCurrentListUnchanged: computed,
      hasListEnoughLeft: computed,
      cantSaveCurrentList: computed,
      allInvRecordsFromAllDocumentLists: computed,
    });
    this.rootStore = rootStore;
    this.fieldLists = new Map();
    this.documentLists = new Map();
  }

  /*
   * This is any and all setup that must be done by any, but only one,
   *  MaterialListing
   */
  setup(): Promise<void> {
    if (this.setupPromise) return this.setupPromise;
    this.setupPromise = this.rootStore.authStore
      .synchronizeWithSessionStorage()
      .then(async () => {
        await Promise.all([this.rootStore.peopleStore.fetchCurrentUser(), this.rootStore.unitStore.fetchUnits()]);
      })
      .catch((error: unknown) => {
        this.setupPromise = null;
        throw error;
      });
    return this.setupPromise;
  }

  setLoading(value: boolean): void {
    this.loading = value;
  }

  /*
   * All of the data associated with a particular ELN Structured Document
   */
  async getDocumentMaterialsListings(documentId: ElnDocumentId): Promise<void> {
    this.setLoading(true);

    try {
      const { data } = await InvApiService.get<Array<ListOfMaterialsAttrs>>(`listOfMaterials/forDocument`, documentId);
      runInAction(() => {
        this.documentLists.set(
          documentId,
          data.map((d) => new ListOfMaterials(d)),
        );
      });
    } catch (error) {
      this.rootStore.uiStore.addAlert(
        mkAlert({
          title: i18n.t("inventory:materialsListing.alerts.fetchFailed"),
          message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
          variant: "error",
        }),
      );
      console.error(`Error fetching Lists of Materials for document ${documentId}`, error);
      throw error;
    } finally {
      this.setLoading(false);
    }
  }

  resetDocumentListCache(): void {
    this.documentFetches.clear();
    this.fieldsRefreshedSinceInit.clear();
    this.listView++;
  }

  private fetchListsByField(documentId: ElnDocumentId): Promise<ListsByField> {
    const existing = this.documentFetches.get(documentId);
    if (existing) return existing;
    const view = this.listView;
    const request: Promise<ListsByField> = InvApiService.get<Array<ListOfMaterialsAttrs>>(
      `listOfMaterials/forDocument`,
      documentId,
    ).then(
      ({ data }) => {
        const listsByField: ListsByField = new Map();
        for (const attrs of data) {
          const lists = listsByField.get(attrs.elnFieldId);
          if (lists) lists.push(attrs);
          else listsByField.set(attrs.elnFieldId, [attrs]);
        }
        return listsByField;
      },
      (error: unknown) => {
        if (this.documentFetches.get(documentId) === request) this.documentFetches.delete(documentId);
        console.error(`Error fetching Lists of Materials for document ${documentId}`, error);
        if (view === this.listView) {
          this.rootStore.uiStore.addAlert(
            mkAlert({
              title: i18n.t("inventory:materialsListing.alerts.fetchFailed"),
              message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
              variant: "error",
            }),
          );
        }
        throw error;
      },
    );
    this.documentFetches.set(documentId, request);
    return request;
  }

  /*
   * The lists of one ELN Text Field, loaded with one request for the whole document
   */
  async getFieldMaterialsListingsViaDocument(documentId: ElnDocumentId, fieldId: ElnFieldId): Promise<void> {
    const request = this.fetchListsByField(documentId);
    const listsByField = await request;
    runInAction(() => {
      if (this.documentFetches.get(documentId) !== request) return;
      if (this.fieldsRefreshedSinceInit.has(fieldId)) return;
      this.fieldLists.set(
        fieldId,
        (listsByField.get(fieldId) ?? []).map((attrs) => new ListOfMaterials(attrs)),
      );
    });
  }

  /*
   * All of the data associated with a particular ELN Text Field
   */
  async getFieldMaterialsListings(fieldId: ElnFieldId): Promise<void> {
    this.setLoading(true);
    const view = this.listView;

    try {
      const { data } = await InvApiService.get<Array<ListOfMaterialsAttrs>>(`listOfMaterials/forField`, fieldId);
      runInAction(() => {
        if (view !== this.listView) return;
        this.fieldsRefreshedSinceInit.add(fieldId);
        this.fieldLists.set(
          fieldId,
          data.map((d) => new ListOfMaterials(d)),
        );
      });
    } catch (error) {
      if (view === this.listView) {
        this.rootStore.uiStore.addAlert(
          mkAlert({
            title: i18n.t("inventory:materialsListing.alerts.fetchFailed"),
            message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
            variant: "error",
          }),
        );
      }
      console.error(`Error fetching Lists of Materials for field ${fieldId}`, error);
      throw error;
    } finally {
      this.setLoading(false);
    }
  }

  async getMaterialsListing(id: ListOfMaterialsId): Promise<ListOfMaterials> {
    this.setLoading(true);

    if (!id) throw new Error("A list without id cannot be fetched.");
    try {
      const { data } = await InvApiService.get<ListOfMaterialsAttrs>(`listOfMaterials`, id);
      const newList = new ListOfMaterials(data);
      this.setCurrentList(newList);
      return newList;
    } catch (error) {
      this.rootStore.uiStore.addAlert(
        mkAlert({
          title: i18n.t("inventory:materialsListing.alerts.fetchFailed"),
          message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
          variant: "error",
        }),
      );
      console.error(`Error fetching Lists of Materials for field ${id}`, error);
      throw error;
    } finally {
      this.setLoading(false);
    }
  }

  newListOfMaterials(elnFieldId: ElnFieldId): void {
    const fieldLists = this.fieldLists.get(elnFieldId);
    const listCount = fieldLists?.length;
    const listNames = fieldLists?.map((list) => list.name);
    const newName = `List #${(listCount ?? 0) + 1}`;
    const makeNewName = () => (listNames?.includes(newName) ? "List" : newName);

    const newLoM = new ListOfMaterials({
      id: null,
      elnFieldId,
      name: makeNewName(),
      description: "",
      materials: [],
    });
    this.currentList = newLoM;
  }

  replaceListInField(list: ListOfMaterials, fieldId: ElnFieldId) {
    const fl = this.fieldLists.get(fieldId);
    if (!fl) return;
    const i = fl.findIndex((l) => l.id === list.id);
    fl.splice(i, 1, list);
    this.fieldLists.set(fieldId, fl);
  }

  setCurrentList(list: ListOfMaterials | undefined) {
    if (list) this.replaceListInField(list, list.elnFieldId);
    this.originalList = list?.clone();
    this.currentList = list;
  }

  get isListValid(): boolean {
    return Boolean(this.currentList?.isValid);
  }

  get isListEditing(): boolean {
    return Boolean(this.currentList?.editingMode);
  }

  get isListNew(): boolean {
    return !this.currentList?.id;
  }

  get isListExisting(): boolean {
    return this.currentList?.id !== null;
  }

  get hasListChanged(): boolean {
    if (!this.currentList || !this.originalList) throw new Error("Cannot check changes to null Lists");
    return (
      !this.currentList.isEqual(this.originalList) ||
      Boolean(this.currentList?.materials.some((m) => m.usedQuantityChanged))
    );
  }

  get hasListEnoughLeft(): boolean {
    return Boolean(this.currentList?.enoughLeft);
  }

  async fetchCanEdit(lomId: ListOfMaterialsId): Promise<boolean> {
    if (!lomId) return true;
    try {
      const { data } = await InvApiService.get<boolean>(`/listOfMaterials/${lomId}/canEdit`);
      return data;
    } catch (error) {
      this.rootStore.uiStore.addAlert(
        mkAlert({
          title: i18n.t("inventory:materialsListing.alerts.fetchEditPermissionFailed"),
          message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
          variant: "error",
        }),
      );
      console.error("canEdit call failed", error);
      return false;
    }
  }

  get isCurrentListUnchanged(): boolean {
    return this.isListExisting && (!this.currentList || !this.originalList || !this.hasListChanged);
  }

  get cantSaveCurrentList(): ValidationResult {
    if (!this.currentList?.canEdit) return IsInvalid("You do not have permission to save edits.");
    if (this.isCurrentListUnchanged) return IsInvalid("No changes to save.");
    if (!this.isListValid) return IsInvalid("List is invalid.");
    if (!this.currentList.validAdditionalAmount) return IsInvalid("Invalid used quantity changes.");
    if (!this.hasListEnoughLeft) return IsInvalid("One of the subsamples does not have sufficient quantity left.");
    return IsValid();
  }

  get allInvRecordsFromAllDocumentLists(): RsSet<InventoryRecord> {
    const lists = [...this.documentLists.values()].flat();
    return unionWith(
      ({ globalId }) => globalId,
      lists.map(({ materials }) => new RsSet(materials.map(({ invRec }) => invRec))),
    );
  }
}
