import { HttpResponse, http } from "msw";
import { expect, test, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import type { Alert } from "@/stores/contexts/Alert";
import { makeMockSample } from "../SampleModel/mocking";

const addAlert = vi.fn<(alert: Alert) => void>();

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({
    authStore: { isSynchronizing: false },
    uiStore: { addAlert },
    searchStore: { activeResult: null },
    trackingStore: { trackEvent: () => {} },
    unitStore: { getUnit: () => ({ label: "ml" }) },
    peopleStore: { currentUser: null },
  }),
}));

test("Retry after a rejected create sends the create request again", async () => {
  let posts = 0;
  server.use(
    http.post("*/api/inventory/v1/samples", () => {
      posts++;
      return HttpResponse.json(
        { data: { validationErrors: [{ field: "name", message: "Name is invalid" }] } },
        { status: 400 },
      );
    }),
  );
  const sample = makeMockSample({ id: null, globalId: null });

  await expect(sample.create()).rejects.toThrow();
  const retry = addAlert.mock.calls.at(-1)?.[0].retryFunction;
  if (!retry) throw new Error("The failed create offered no retry");
  await expect(retry()).rejects.toThrow();

  expect(posts).toBe(2);
});
