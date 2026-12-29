import { observe, runInAction } from "mobx";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { UserCancelledAction } from "../../../../util/error";
import RsSet from "../../../../util/set";
import { mockFactory } from "../../../definitions/__tests__/Factory/mocking";
import LocationModel from "../../LocationModel";
import Search from "../../Search";
import { makeMockContainer } from "../ContainerModel/mocking";
import { makeMockSample } from "../SampleModel/mocking";

const confirmDiscardAnyChanges = vi.fn<() => Promise<boolean>>();

vi.mock("../../../../common/InvApiService", () => ({ default: {} })); // break import cycle
vi.mock("../../../stores/getRootStore", () => ({
  default: () => ({
    uiStore: {
      confirmDiscardAnyChanges,
      addAlert: () => {},
      setPageNavigationConfirmation: () => {},
      setDirty: () => {},
      unsetDirty: () => {},
    },
    trackingStore: { trackEvent: () => {} },
    unitStore: { getUnit: () => ({ label: "ml" }) },
  }),
}));

beforeEach(() => {
  confirmDiscardAnyChanges.mockReset();
});

function editableSearch(): Search {
  const search = new Search({ factory: mockFactory() });
  runInAction(() => {
    search.canEditActiveResult = true;
  });
  return search;
}

function stubFetch(...records: ReadonlyArray<ReturnType<typeof makeMockSample>>) {
  for (const r of records) {
    vi.spyOn(r, "fetchAdditionalInfo").mockResolvedValue(undefined);
  }
}

describe("setActiveResult", () => {
  describe("callback", () => {
    test("should only be called after fetchAdditionalInfo has completed.", async () => {
      const callback = vi.fn().mockImplementation((c) => {
        expect(c.locations.length).toBe(1);
      });
      const search = new Search({
        callbacks: {
          setActiveResult: callback,
        },
        factory: mockFactory(),
      });
      const container = makeMockContainer();
      // Mock the fetchAdditionalInfo method
      const mockFetch = vi.spyOn(container, "fetchAdditionalInfo");
      mockFetch.mockImplementation(() => {
        container.locations = [
          new LocationModel({
            id: null,
            coordX: 1,
            coordY: 1,
            content: makeMockContainer({
              id: 2,
              globalId: "IC2",
            }),
            parentContainer: container,
          }),
        ];
        return Promise.resolve();
      });

      await search.setActiveResult(container);
      // Verify the callback was called

      expect(callback).toHaveBeenCalled();
      // Verify the mock implementation was called

      expect(mockFetch).toHaveBeenCalled();
      // Use non-null assertion since we know we set the locations in the mock
      expect(container.locations?.length).toBe(1);
    });
  });

  describe("switching away from the active record", () => {
    test("never writes loading on a record that was only previewed", async () => {
      const search = editableSearch();
      const a = makeMockSample({ id: 1, globalId: "SA1" });
      const b = makeMockSample({ id: 2, globalId: "SA2" });
      stubFetch(a, b);
      runInAction(() => {
        a.infoLoaded = true;
      });
      confirmDiscardAnyChanges.mockResolvedValue(true);
      await search.setActiveResult(a);
      expect(a.loading).toBe(false);
      const writes: Array<boolean> = [];
      observe(a, "loading", ({ newValue }) => {
        writes.push(newValue as boolean);
      });

      await search.setActiveResult(b);

      expect(writes).toEqual([]);
      expect(search.activeResult).toBe(b);
    });

    test("keeps an edited record, its edits and its lock when the user declines to discard", async () => {
      const search = editableSearch();
      const a = makeMockSample({ id: 1, globalId: "SA1" });
      const b = makeMockSample({ id: 2, globalId: "SA2" });
      stubFetch(a);
      const fetchB = vi.spyOn(b, "fetchAdditionalInfo");
      confirmDiscardAnyChanges.mockResolvedValue(true);
      await search.setActiveResult(a);
      runInAction(() => {
        a.editing = true;
        a.description = "edited";
      });
      const releaseLock = vi.spyOn(a, "releaseLock");
      confirmDiscardAnyChanges.mockResolvedValue(false);

      await expect(search.setActiveResult(b)).rejects.toThrow(UserCancelledAction);

      expect(search.activeResult).toBe(a);
      expect(a.state).toBe("edit");
      expect(a.description).toBe("edited");
      expect(releaseLock).not.toHaveBeenCalled();
      expect(fetchB).not.toHaveBeenCalled();
      expect(b.loading).toBe(false);
    });

    test("releases an edited record's lock once and selects the next record when the user discards", async () => {
      const search = editableSearch();
      const a = makeMockSample({ id: 1, globalId: "SA1" });
      const b = makeMockSample({ id: 2, globalId: "SA2" });
      stubFetch(a, b);
      confirmDiscardAnyChanges.mockResolvedValue(true);
      await search.setActiveResult(a);
      runInAction(() => {
        a.editing = true;
      });
      const releaseLock = vi.spyOn(a, "releaseLock").mockResolvedValue(true);

      await search.setActiveResult(b);

      expect(releaseLock).toHaveBeenCalledTimes(1);
      expect(a.state).toBe("preview");
      expect(search.activeResult).toBe(b);
    });

    test("cancels a draft that was being created", async () => {
      const search = editableSearch();
      const draft = makeMockSample({ id: null, globalId: null });
      const b = makeMockSample({ id: 2, globalId: "SA2" });
      stubFetch(b);
      confirmDiscardAnyChanges.mockResolvedValue(true);
      runInAction(() => {
        search.activeResult = draft;
      });
      const releaseLock = vi.spyOn(draft, "releaseLock");
      const fetchDraft = vi.spyOn(draft, "fetchAdditionalInfo");
      const unsetDirtyFlag = vi.spyOn(draft, "unsetDirtyFlag");

      await search.setActiveResult(b);

      expect(releaseLock).not.toHaveBeenCalled();
      expect(fetchDraft).not.toHaveBeenCalled();
      expect(unsetDirtyFlag).toHaveBeenCalledTimes(1);
      expect(search.activeResult).toBe(b);
    });

    test("releases the locks of batch-edited records and refreshes them", async () => {
      const search = editableSearch();
      const a = makeMockSample({ id: 1, globalId: "SA1" });
      const c = makeMockSample({ id: 3, globalId: "SA3" });
      const b = makeMockSample({ id: 2, globalId: "SA2" });
      stubFetch(a, c, b);
      confirmDiscardAnyChanges.mockResolvedValue(true);
      runInAction(() => {
        a.editing = true;
        c.editing = true;
        search.batchEditingRecords = new RsSet([a, c]);
      });
      const releaseA = vi.spyOn(a, "releaseLock").mockResolvedValue(true);
      const releaseC = vi.spyOn(c, "releaseLock").mockResolvedValue(true);

      await search.setActiveResult(b);

      expect(releaseA).toHaveBeenCalledTimes(1);
      expect(releaseC).toHaveBeenCalledTimes(1);
      expect(a.fetchAdditionalInfo).toHaveBeenCalledTimes(1);
      expect(c.fetchAdditionalInfo).toHaveBeenCalledTimes(1);
      expect(search.batchEditingRecords).toBeNull();
      expect(search.activeResult).toBe(b);
    });

    test("a forced selection neither asks nor releases the lock", async () => {
      const search = editableSearch();
      const a = makeMockSample({ id: 1, globalId: "SA1" });
      const b = makeMockSample({ id: 2, globalId: "SA2" });
      stubFetch(a, b);
      runInAction(() => {
        search.activeResult = a;
        a.editing = true;
      });
      const releaseLock = vi.spyOn(a, "releaseLock");

      await search.setActiveResult(b, { force: true });

      expect(confirmDiscardAnyChanges).not.toHaveBeenCalled();
      expect(releaseLock).not.toHaveBeenCalled();
      expect(search.activeResult).toBe(b);
    });
  });
});
