import { runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import type { RootStore } from "../../../stores/RootStore";
import UiStore from "../../../stores/UiStore";
import { makeMockSubSample } from "../SubSampleModel/mocking";

const rootStore = vi.hoisted(() => ({
  uiStore: null as unknown as UiStore,
  searchStore: { search: { batchEditingRecords: false } },
  unitStore: { getUnit: () => ({ label: "ml" }) },
}));

vi.mock("../../../../common/InvApiService", () => ({
  default: {
    query: vi.fn(() => ({})),
  },
}));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => rootStore,
}));

describe("expiryCheck", () => {
  test("when the lock expires while the expiring prompt is open, the record stays in edit mode behind the expiry notice", async () => {
    rootStore.uiStore = new UiStore({} as RootStore);
    const subsample = makeMockSubSample();
    const setEditing = vi.spyOn(subsample, "setEditing").mockResolvedValue("UNLOCKED_OK");

    runInAction(() => {
      subsample.lockExpiry = new Date(Date.now() + 30_000);
    });
    const expiringCheck = subsample.expiryCheck();
    const expiringPrompt = rootStore.uiStore.confirmationDialogProps;

    runInAction(() => {
      subsample.lockExpiry = new Date(Date.now() - 1);
    });
    const expiredCheck = subsample.expiryCheck();
    await expiringCheck;

    expect(setEditing).not.toHaveBeenCalled();
    expect(subsample.lockExpired).toBe(true);
    const expiryNotice = rootStore.uiStore.confirmationDialogProps;
    expect(expiryNotice).not.toBeNull();
    expect(expiryNotice).not.toBe(expiringPrompt);

    expiryNotice?.yes();
    await expiredCheck;
    expect(rootStore.uiStore.confirmationDialogProps).toBeNull();
  });
});
