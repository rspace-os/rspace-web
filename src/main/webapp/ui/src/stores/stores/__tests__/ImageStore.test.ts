import { HttpResponse, http } from "msw/http";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import ImageStore from "../ImageStore";
import type { RootStore } from "../RootStore";

const ICON_URL = "/api/inventory/v1/sampleTemplates/0/icon/-1";

describe("ImageStore", () => {
  beforeEach(() => {
    vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:icon");
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("fetches a shared URL again after a failed request", async () => {
    let requests = 0;
    server.use(
      http.get(ICON_URL, () => {
        requests += 1;
        return requests === 1
          ? new HttpResponse(null, { status: 500 })
          : HttpResponse.arrayBuffer(new ArrayBuffer(4), { headers: { "Content-Type": "image/png" } });
      }),
    );
    const store = new ImageStore({} as RootStore);

    await expect(store.fetchImage(ICON_URL)).rejects.toThrow();
    await expect(store.fetchImage(ICON_URL)).resolves.toBe("blob:icon");
    await expect(store.fetchImage(ICON_URL)).resolves.toBe("blob:icon");
    expect(requests).toBe(2);
  });
});
