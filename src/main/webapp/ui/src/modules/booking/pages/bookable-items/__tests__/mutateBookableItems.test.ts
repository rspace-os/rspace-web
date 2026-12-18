import { HttpResponse, http } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/__tests__/mswServer";
import { mutateBookableItems } from "../mutateBookableItems";

describe("mutateBookableItems", () => {
  it("rejects 101 IDs before a request is sent", async () => {
    let bulkRequests = 0;
    server.use(
      http.patch("/api/v2/booking-configurations", () => {
        bulkRequests += 1;
        return HttpResponse.json({ docs: [{ id: 7 }, { id: 8 }] });
      }),
    );
    const ids = Array.from({ length: 101 }, (_, index) => String(index + 1));

    await expect(mutateBookableItems("enable", ids)).rejects.toThrow("more than 100 row IDs");
    expect(bulkRequests).toBe(0);
  });

  it.each([
    ["a body that fails its schema", () => HttpResponse.json({ docs: [{ id: "invalid" }] })],
    ["malformed JSON", () => new HttpResponse("{", { status: 200, headers: { "Content-Type": "application/json" } })],
  ])("accepts a committed bulk success with %s as an unreadable receipt", async (_, response) => {
    server.use(http.patch("/api/v2/booking-configurations", response));
    await expect(mutateBookableItems("disable", ["7"])).resolves.toBeNull();
  });

  it("rejects an undeclared bulk response instead of treating it as committed", async () => {
    server.use(
      http.patch(
        "/api/v2/booking-configurations",
        () => new HttpResponse("<html></html>", { status: 200, headers: { "Content-Type": "text/html" } }),
      ),
    );
    await expect(mutateBookableItems("disable", ["7"])).rejects.toMatchObject({ reason: "undeclared" });
  });
});
