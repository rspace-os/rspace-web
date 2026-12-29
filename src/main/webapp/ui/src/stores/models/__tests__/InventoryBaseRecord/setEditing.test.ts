import { observe, runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import InvApiService from "../../../../common/InvApiService";
import AlwaysNewFactory from "../../Factory/AlwaysNewFactory";
import type InventoryBaseRecord from "../../InventoryBaseRecord";
import { makeMockSample } from "../SampleModel/mocking";

const searchStoreSetActiveResult = vi.fn(() => Promise.resolve());

vi.mock("../../../../common/InvApiService", () => ({
  default: {
    query: vi.fn(),
    post: vi.fn(),
    delete: vi.fn(),
  },
}));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    uiStore: {
      addAlert: () => {},
      setPageNavigationConfirmation: () => {},
      setDirty: () => {},
      unsetDirty: () => {},
    },
    trackingStore: { trackEvent: () => {} },
    unitStore: { getUnit: () => ({ label: "ml" }) },
    searchStore: { search: { setActiveResult: searchStoreSetActiveResult } },
    peopleStore: { currentUser: null },
  }),
}));

/*
 * Records every write to `loading`, including a true/false pair inside one
 * action, which a reaction would not see.
 */
function loadingWrites(record: InventoryBaseRecord): Array<boolean> {
  const writes: Array<boolean> = [];
  observe(record, "loading", ({ newValue }) => {
    writes.push(newValue as boolean);
  });
  return writes;
}

function apiCallCount(): number {
  const { query, post, delete: del } = InvApiService;
  return vi.mocked(query).mock.calls.length + vi.mocked(post).mock.calls.length + vi.mocked(del).mock.calls.length;
}

describe("setEditing(false)", () => {
  test("on a previewed record, makes no request and never writes loading", async () => {
    const sample = makeMockSample();
    expect(sample.state).toBe("preview");
    const writes = loadingWrites(sample);
    const requestsBefore = apiCallCount();

    expect(await sample.setEditing(false)).toBe("UNLOCKED_OK");

    expect(writes).toEqual([]);
    expect(apiCallCount()).toBe(requestsBefore);
    expect(sample.loading).toBe(false);
  });

  test("on a previewed record whose details are still loading, leaves loading true", async () => {
    const sample = makeMockSample();
    sample.setLoading(true);
    const writes = loadingWrites(sample);

    await sample.setEditing(false, false);

    expect(writes).toEqual([]);
    expect(sample.loading).toBe(true);
  });

  test("on a record being edited, releases the lock once and leaves edit mode", async () => {
    const sample = makeMockSample();
    runInAction(() => {
      sample.editing = true;
    });
    expect(sample.state).toBe("edit");
    const releaseLock = vi.spyOn(sample, "releaseLock").mockResolvedValue(true);
    const fetchAdditionalInfo = vi.spyOn(sample, "fetchAdditionalInfo").mockResolvedValue(undefined);

    expect(await sample.setEditing(false)).toBe("UNLOCKED_OK");

    expect(releaseLock).toHaveBeenCalledTimes(1);
    expect(fetchAdditionalInfo).toHaveBeenCalledTimes(1);
    expect(sample.editing).toBe(false);
    expect(sample.state).toBe("preview");
    expect(sample.loading).toBe(false);
  });

  test("on a record being created, leaves create mode without releasing a lock", async () => {
    const sample = makeMockSample({ id: null, globalId: null });
    expect(sample.state).toBe("create");
    const releaseLock = vi.spyOn(sample, "releaseLock");
    const fetchAdditionalInfo = vi.spyOn(sample, "fetchAdditionalInfo").mockResolvedValue(undefined);
    const unsetDirtyFlag = vi.spyOn(sample, "unsetDirtyFlag");

    expect(await sample.setEditing(false)).toBe("UNLOCKED_OK");

    expect(releaseLock).not.toHaveBeenCalled();
    expect(fetchAdditionalInfo).toHaveBeenCalledTimes(1);
    expect(unsetDirtyFlag).toHaveBeenCalledTimes(1);
    expect(sample.loading).toBe(false);
  });

  test("create() still takes the create path once the record is saved", async () => {
    const sample = makeMockSample({ id: null, globalId: null });
    const post = InvApiService.post;
    vi.mocked(post).mockResolvedValueOnce({ data: { globalId: "SA5", attachments: [] } } as never);
    vi.spyOn(AlwaysNewFactory.prototype, "newRecord").mockReturnValueOnce(makeMockSample({ id: 5, globalId: "SA5" }));
    vi.spyOn(sample, "saveAttachments").mockResolvedValue(undefined);
    const fetchAdditionalInfo = vi.spyOn(sample, "fetchAdditionalInfo").mockResolvedValue(undefined);
    const unsetDirtyFlag = vi.spyOn(sample, "unsetDirtyFlag");

    await sample.create();

    expect(sample.state).toBe("create");
    expect(fetchAdditionalInfo).toHaveBeenCalledTimes(1);
    expect(unsetDirtyFlag).toHaveBeenCalledTimes(1);
    expect(searchStoreSetActiveResult).toHaveBeenCalledTimes(1);
  });
});
