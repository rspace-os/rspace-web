import { action, computed, makeObservable, observable, runInAction } from "mobx";
import i18n from "@/modules/common/i18n";
import ApiService, { type BulkEndpointRecordSerialisation } from "../../common/InvApiService";
import { handleDetailedErrors, handleDetailedSuccesses } from "../../util/alerts";
import { getErrorMessage } from "../../util/error";
import { Optional } from "../../util/optional";
import type { Panel } from "../../util/types";
import { mkAlert } from "../contexts/Alert";
import { type GlobalId, getSavedGlobalId } from "../definitions/BaseRecord";
import type { Container, Location } from "../definitions/Container";
import type { HasLocation } from "../definitions/HasLocation";
import { type InventoryRecord, recordTypeToApiRecordType } from "../definitions/InventoryRecord";
import ContainerModel from "../models/ContainerModel";
import MemoisedFactory from "../models/Factory/MemoisedFactory";
import InstrumentModel from "../models/InstrumentModel";
import type InventoryBaseRecord from "../models/InventoryBaseRecord";
import SampleModel from "../models/SampleModel";
import Search from "../models/Search";
import SubSampleModel from "../models/SubSampleModel";
import type { RootStore } from "./RootStore";

type SerialisedRecord =
  | (BulkEndpointRecordSerialisation & {
      globalId: GlobalId | null;
      removeFromParentContainerRequest: true;
    })
  | (BulkEndpointRecordSerialisation & {
      globalId: GlobalId | null;
      parentContainers: ReadonlyArray<object>;
      parentLocation?: object;
    });

export default class MoveStore {
  rootStore: RootStore;
  loading: boolean = false;
  isMoving: boolean = false;
  submitting: "NO" | "MAKE-TOP" | "TO-OTHER" = "NO";
  selectedResults: Array<InventoryRecord & HasLocation> = [];
  search: Search | null = null;
  /*
   * Counts selection loads, so that one that a cancel or a newer move has
   * superseded leaves the current move's state alone.
   */
  private selectionLoad = 0;

  constructor(rootStore: RootStore) {
    makeObservable(this, {
      loading: observable,
      isMoving: observable,
      submitting: observable,
      selectedResults: observable,
      search: observable,
      setIsMoving: action,
      setTargetContainer: action,
      setSelectedResults: action,
      moveSelected: action,
      moveRecords: action,
      resetGrid: action,
      setActivePane: action,
      results: computed,
      activeResult: computed,
      targetLocations: computed,
      selectedResultsIncludesContainers: computed,
      selectedResultsIncludesSubSamples: computed,
      selectedResultsIncludesInstruments: computed,
      globalIdsOfSelectedResults: computed,
      sourceIsAlsoDestination: computed,
    });
    this.rootStore = rootStore;
  }

  get results(): Array<InventoryRecord> | undefined {
    return this.search?.filteredResults;
  }

  get activeResult(): Container | null | undefined {
    return (this.search?.activeResult as Container) ?? this.rootStore.peopleStore.currentUser?.bench;
  }

  get targetLocations(): Array<Location> | null {
    return this.activeResult?.selectedLocations ?? null;
  }

  get selectedResultsIncludesContainers(): boolean {
    return this.selectedResults.some((r) => r.recordType === "container");
  }

  get selectedResultsIncludesSubSamples(): boolean {
    return this.selectedResults.some((r) => r.recordType === "subSample");
  }

  get selectedResultsIncludesInstruments(): boolean {
    return this.selectedResults.some((r) => r.recordType === "instrument");
  }

  async setIsMoving(val: boolean) {
    this.isMoving = val;
    this.setActivePane("left");
    if (!this.isMoving) {
      this.selectionLoad++;
      this.loading = false;
    }

    if (this.isMoving) {
      const search = new Search({
        fetcherParams: {
          resultType: "CONTAINER",
        },
        treeArgs: {
          filteredTypes: ["container"],
        },
        uiConfig: {
          allowedTypeFilters: new Set(["CONTAINER"]),
          selectionMode: "SINGLE",
          /*
           * Note that this is the search on the left side of the move dialog,
           * not the right panel
           */
          selectionLimit: Infinity,
          onlyAllowSelectingEmptyLocations: false,
        },
        callbacks: {
          setActiveResult: (r) => {
            if (r && r instanceof ContainerModel) {
              r.refreshAssociatedSearch();
              this.clearLocationsWithContentBeingMovedOut(r);
              r.contentSearch.uiConfig.selectionMode =
                !r.canStoreRecords || r.cType === "LIST" || r.cType === "WORKBENCH" ? "NONE" : "MULTIPLE";
              /*
               * This is the search in the right panel of the move dialog, so
               * it is here that we apply the restrictions on selection
               */
              r.contentSearch.uiConfig.onlyAllowSelectingEmptyLocations = true;
              r.contentSearch.uiConfig.dragAndDropDisabled = true;
              r.contentSearch.uiConfig.selectionLimit = this.selectedResults.length;
            }
          },
        },
        factory: new MemoisedFactory(),
      });
      this.search = search;

      void search.setSearchView("TREE");
      await this.setTargetContainer(null);
    }
  }

  async setTargetContainer(c: Container | null) {
    const container = c ?? this.rootStore.peopleStore.currentUser?.bench;
    if (this.search) {
      try {
        await this.search.setActiveResult(container);
      } catch (e) {
        console.error("Could not set target container", e);
      }
    }
  }

  clearLocationsWithContentBeingMovedOut(container: Container): void {
    if (!container.locations) return;
    const locations = container.locations;
    if (this.search) {
      for (const loc of locations) {
        if (
          this.selectedResults.map((sr) => sr.globalId).includes(loc.content === null ? null : loc.content.globalId)
        ) {
          loc.content = null;
        }
      }
    }
  }

  /**
   * Resolves without changing anything, and without rejecting, if a cancel or
   * a newer move supersedes this load before it finishes.
   */
  async setSelectedResults(records: Array<InventoryRecord>): Promise<void> {
    const thisLoad = ++this.selectionLoad;
    const superseded = () => thisLoad !== this.selectionLoad;
    this.selectedResults = [];
    const unloadedSamples = records.filter(
      (record): record is SampleModel => record instanceof SampleModel && !record.subSamplesLoaded,
    );
    this.loading = unloadedSamples.length > 0;
    if (unloadedSamples.length) {
      try {
        await Promise.all(unloadedSamples.map((sample) => sample.fetchWithSubSamples()));
      } catch (error) {
        if (superseded()) return;
        throw error;
      } finally {
        runInAction(() => {
          if (!superseded()) this.loading = false;
        });
      }
    }
    if (superseded()) return;
    runInAction(() => {
      this.selectedResults = records.flatMap((record): Array<InventoryRecord & HasLocation> => {
        if (record instanceof SampleModel) return record.subSamples;
        if (record instanceof SubSampleModel || record instanceof ContainerModel || record instanceof InstrumentModel)
          return [record];
        throw new Error("Unknown type.");
      });
      // a destination chosen while the selection loaded was limited to the empty selection
      const destination = this.search?.activeResult;
      if (destination instanceof ContainerModel) {
        this.clearLocationsWithContentBeingMovedOut(destination);
        destination.contentSearch.uiConfig.selectionLimit = this.selectedResults.length;
      }
    });
  }

  async moveSelected(removeParentContainers: boolean = false): Promise<void> {
    this.submitting = removeParentContainers ? "MAKE-TOP" : "TO-OTHER";

    let serialisedRecords: Array<SerialisedRecord>;
    if (removeParentContainers) {
      serialisedRecords = this.selectedResults.map((r) => ({
        id: r.id,
        type: recordTypeToApiRecordType(r.recordType),
        globalId: r.globalId,
        removeFromParentContainerRequest: true,
      }));
    } else {
      if (!(this.activeResult instanceof ContainerModel)) throw new Error("Active result not set.");
      const cType = this.activeResult.cType;
      const infiniteContainer = cType === "LIST" || cType === "WORKBENCH";
      const parentContainers = [this.activeResult.paramsForBackend];

      if (infiniteContainer) {
        serialisedRecords = this.selectedResults.map((r) => ({
          id: r.id,
          type: recordTypeToApiRecordType(r.recordType),
          globalId: r.globalId,
          parentContainers,
        }));
      } else {
        if (!this.targetLocations) throw new Error("Could not get target locations.");
        if (this.targetLocations.length === 0) throw new Error("Nothing is selected.");

        serialisedRecords = this.targetLocations.map((loc) => {
          if (!loc.content) throw new Error("An empty location has been selected.");
          const content = loc.content;
          return {
            id: content.id,
            type: recordTypeToApiRecordType(content.recordType),
            globalId: content.globalId,
            parentContainers,
            parentLocation: loc.paramsForBackend,
          };
        });
      }
    }

    await this.moveRecords(serialisedRecords);
    await this.refreshAfterMove();
  }

  async moveRecords(records: ReadonlyArray<SerialisedRecord>): Promise<void> {
    try {
      const { data } = await ApiService.bulk<{
        successCount: number;
        results: Array<{
          error: { errors: Array<string> };
          record: Record<string, unknown> & { globalId: GlobalId };
        }>;
        errorCount: number;
      }>(records, "MOVE", true);
      const factory = new MemoisedFactory();
      const results = data.results
        .filter((r) => Boolean(r.record))
        .map((r) => {
          const newRecord = factory.newRecord(r.record);
          newRecord.populateFromJson(factory, r.record, null);
          return newRecord;
        });

      if (
        handleDetailedErrors(
          data.errorCount,
          data.results.map((r) => ({ response: r })),
          "move",
        )
      ) {
        return;
      }
      handleDetailedSuccesses(results, "moved");

      if (data.successCount) {
        this.rootStore.trackingStore.trackEvent("InventoryItemMoved", {
          movedItemsCount: data.successCount,
          targetCType:
            // eslint-disable-next-line -- this is hacky, buts its just analytics
            results.map((r) => r.paramsForBackend)[0].parentContainers?.[0]?.cType,
        });
      }
      void this.setIsMoving(false);
    } catch (error) {
      this.rootStore.uiStore.addAlert(
        mkAlert({
          title: i18n.t("inventory:moveToTarget.errors.moveFailed"),
          message: getErrorMessage(error, i18n.t("inventory:errors.unknownReason")),
          variant: "error",
        }),
      );
      console.error("Could not move records", error);
      throw error;
    } finally {
      runInAction(() => {
        this.submitting = "NO";
      });
    }
  }

  resetGrid() {
    this.selectedResults = [];
    void this.setTargetContainer(null);
  }

  get globalIdsOfSelectedResults(): Set<GlobalId> {
    return new Set(this.selectedResults.map(getSavedGlobalId));
  }

  isRecordMoving(record: InventoryBaseRecord): boolean {
    if (!record.globalId) return false;
    return this.globalIdsOfSelectedResults.has(record.globalId);
  }

  async refreshAfterMove() {
    const { searchStore, peopleStore } = this.rootStore;
    void searchStore.search.fetcher.performInitialSearch(null);
    const activeResult = searchStore.activeResult;
    if (activeResult) {
      if (activeResult.state === "preview") {
        await activeResult.fetchAdditionalInfo();
      }
      activeResult.refreshAssociatedSearch();
    }
    if (peopleStore.currentUser) void peopleStore.currentUser.getBench();
  }

  setActivePane(panel: Panel) {
    this.rootStore.uiStore.setDialogVisiblePanel(panel);
  }

  get sourceIsAlsoDestination(): boolean {
    return Optional.fromNullable(this.search?.activeResult?.globalId)
      .map((destGlobalId) => {
        const sources = this.selectedResults.map((r) => r.immediateParentContainer);
        return sources.every((s) => s?.globalId === destGlobalId);
      })
      .orElse(false);
  }
}
