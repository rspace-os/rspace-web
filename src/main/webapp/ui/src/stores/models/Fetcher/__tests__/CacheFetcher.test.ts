import { HttpResponse, http } from "msw";
import { expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { mockFactory } from "@/stores/definitions/__tests__/Factory/mocking";
import type { InventoryRecord } from "@/stores/definitions/InventoryRecord";
import CacheFetcher from "../CacheFetcher";

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({ authStore: { isSynchronizing: false } }),
}));

test.each([10, 25])("filtering an empty container keeps the positive page size %i", async (pageSize) => {
  const requests: URLSearchParams[] = [];
  server.use(
    http.get("*/api/inventory/v1/search", ({ request }) => {
      requests.push(new URL(request.url).searchParams);
      return HttpResponse.json({ records: [], totalHits: 0 });
    }),
  );
  const fetcher = new CacheFetcher(mockFactory(), { pageSize, parentGlobalId: "IC1" });

  await fetcher.performInitialSearch({ query: "no-matching-child*", parentGlobalId: "IC1" });

  expect(requests).toHaveLength(1);
  expect(requests[0].get("pageSize")).toBe(String(pageSize));
  expect(requests[0].get("parentGlobalId")).toBe("IC1");
  expect(fetcher.results).toEqual([]);
  expect(fetcher.error).toBe("");
});

test("successive filters keep requesting the unfiltered page size", async () => {
  const requests: URLSearchParams[] = [];
  server.use(
    http.get("*/api/inventory/v1/search", ({ request }) => {
      const searchParams = new URL(request.url).searchParams;
      requests.push(searchParams);
      const hits = searchParams.get("query") === "first" ? 1 : 3;
      return HttpResponse.json({
        records: Array.from({ length: hits }, (_, i) => ({ globalId: `SA${i + 1}` })),
        totalHits: hits,
      });
    }),
  );
  const mockRecord = () => ({ toggleSelected: vi.fn(), populateFromJson: vi.fn() }) as unknown as InventoryRecord;
  const fetcher = new CacheFetcher(mockFactory({ newRecord: mockRecord }), { pageSize: 6, parentGlobalId: "IC1" });
  fetcher.setResults(Array.from({ length: 6 }, mockRecord));

  await fetcher.performInitialSearch({ query: "first", parentGlobalId: "IC1" });
  await fetcher.performInitialSearch({ query: "second", parentGlobalId: "IC1" });

  expect(requests.map((r) => r.get("pageSize"))).toEqual(["6", "6"]);
  expect(fetcher.results).toHaveLength(3);
});
