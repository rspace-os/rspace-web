import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { mockFactory } from "@/stores/definitions/__tests__/Factory/mocking";
import type { InventoryRecord } from "@/stores/definitions/InventoryRecord";
import CoreFetcher from "../../CoreFetcher";

const { mockAddAlert } = vi.hoisted(() => ({ mockAddAlert: vi.fn() }));

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({ authStore: { isSynchronizing: false }, uiStore: { addAlert: mockAddAlert } }),
}));

/*
 * The "old" search is answered only once the "new" search has finished, so
 * its response always arrives last.
 */
function serveOldSearchLast(oldResponse: () => Response) {
  const { promise: newSearchDone, resolve: releaseOldSearch } = Promise.withResolvers<void>();
  server.use(
    http.get("*/api/inventory/v1/search", async ({ request }) => {
      if (new URL(request.url).searchParams.get("query") === "old") {
        await newSearchDone;
        return oldResponse();
      }
      return HttpResponse.json({ records: [{ globalId: "SA9" }], totalHits: 1 });
    }),
  );
  return releaseOldSearch;
}

const newFetcher = () =>
  new CoreFetcher(
    mockFactory({
      newRecord: ({ globalId }) => ({ globalId, populateFromJson: vi.fn() }) as unknown as InventoryRecord,
    }),
    null,
  );

describe("a search superseded by a newer one", () => {
  beforeEach(() => {
    mockAddAlert.mockClear();
  });

  test("does not replace the newer search's results when its response arrives last", async () => {
    const releaseOldSearch = serveOldSearchLast(() =>
      HttpResponse.json({ records: [{ globalId: "SA1" }, { globalId: "SA2" }], totalHits: 2 }),
    );
    const fetcher = newFetcher();

    const oldSearch = fetcher.performInitialSearch({ query: "old" });
    await fetcher.performInitialSearch({ query: "new" });
    releaseOldSearch();
    await oldSearch;

    expect(fetcher.results.map((r) => r.globalId)).toEqual(["SA9"]);
    expect(fetcher.count).toBe(1);
    expect(fetcher.loading).toBe(false);
  });

  test("does not clear the newer search's results or show an error when it fails last", async () => {
    const releaseOldSearch = serveOldSearchLast(() => HttpResponse.json({}, { status: 500 }));
    const fetcher = newFetcher();

    const oldSearch = fetcher.performInitialSearch({ query: "old" });
    await fetcher.performInitialSearch({ query: "new" });
    releaseOldSearch();
    await oldSearch;

    expect(fetcher.results.map((r) => r.globalId)).toEqual(["SA9"]);
    expect(mockAddAlert).not.toHaveBeenCalled();
  });
});
