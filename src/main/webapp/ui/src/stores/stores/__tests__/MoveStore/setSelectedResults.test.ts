import "@/stores/stores/RootStore";
import { describe, expect, test, vi } from "vitest";
import { makeMockContainer } from "@/stores/models/__tests__/ContainerModel/mocking";
import { makeMockSample } from "@/stores/models/__tests__/SampleModel/mocking";
import { makeMockSubSample } from "@/stores/models/__tests__/SubSampleModel/mocking";
import MoveStore from "@/stores/stores/MoveStore";
import type { RootStore } from "@/stores/stores/RootStore";

vi.mock("@/common/InvApiService", () => ({
  default: {
    query: vi.fn(() => Promise.resolve({ data: { containers: [], totalHits: 0 } })),
  },
})); // break import cycle

/** A sample whose subsamples load only when the returned `finish` is called. */
function sampleWithPendingSubSamples(subSampleCount: number) {
  const sample = makeMockSample();
  sample.subSamplesLoaded = false;
  let finish: (outcome: "loaded" | "failed") => Promise<void> = () => Promise.resolve();
  vi.spyOn(sample, "fetchWithSubSamples").mockReturnValue(
    new Promise<void>((resolve, reject) => {
      finish = async (outcome) => {
        if (outcome === "failed") {
          reject(new Error("Subsamples unavailable"));
          return;
        }
        sample.subSamples = Array.from({ length: subSampleCount }, (_, i) =>
          makeMockSubSample({ id: 100 + i, globalId: `SS${100 + i}` }),
        );
        sample.subSamplesLoaded = true;
        resolve();
      };
    }),
  );
  return { sample, finish: (outcome: "loaded" | "failed") => finish(outcome) };
}

async function startMoving() {
  const destination = makeMockContainer({ cType: "GRID" });
  vi.spyOn(destination, "fetchAdditionalInfo").mockResolvedValue();
  const moveStore = new MoveStore({
    peopleStore: { currentUser: { bench: destination } },
    uiStore: { setDialogVisiblePanel: () => {} },
  } as unknown as RootStore);
  await moveStore.setIsMoving(true);
  return { moveStore, destination };
}

describe("action: setSelectedResults", () => {
  test("a GRID destination chosen while a sample's subsamples load can take each subsample", async () => {
    const { moveStore, destination } = await startMoving();
    const { sample, finish } = sampleWithPendingSubSamples(2);

    const load = moveStore.setSelectedResults([sample]);
    expect(destination.contentSearch.uiConfig.selectionLimit).toBe(0);
    await finish("loaded");
    await load;

    expect(moveStore.selectedResults).toHaveLength(2);
    expect(destination.contentSearch.uiConfig.selectionLimit).toBe(2);
  });

  test.each(["loaded", "failed"] as const)(
    "a load %s after its move was cancelled and another started leaves the new move alone",
    async (outcome) => {
      const { moveStore } = await startMoving();
      const { sample, finish } = sampleWithPendingSubSamples(2);
      const staleLoad = moveStore.setSelectedResults([sample]);

      await moveStore.setIsMoving(false);
      await moveStore.setIsMoving(true);
      const container = makeMockContainer({ id: 7, globalId: "IC7" });
      await moveStore.setSelectedResults([container]);
      await finish(outcome);

      // resolving rather than rejecting keeps MoveAction from closing the new move's dialog
      await expect(staleLoad).resolves.toBeUndefined();
      expect(moveStore.selectedResults.map((record) => record.globalId)).toEqual(["IC7"]);
      expect(moveStore.loading).toBe(false);
    },
  );
});
