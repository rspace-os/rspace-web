import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { RelationshipPicker } from "@/modules/common/relationship-picker/RelationshipPicker";
import { bookingConfigurationTargetSource } from "../bookingConfigurationTargetSource";

describe("bookingConfigurationTargetSource", () => {
  it("restores a non-canonical instrument global ID through its canonical form", async () => {
    const queries: (string | null)[] = [];
    server.use(
      http.get("/api/v2/booking-configuration-targets", ({ request }) => {
        queries.push(new URL(request.url).searchParams.get("q"));
        return HttpResponse.json({
          docs: [{ id: 12, name: "Confocal microscope", globalId: "IN12", deleted: false }],
        });
      }),
    );
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <RelationshipPicker
          sources={[bookingConfigurationTargetSource]}
          value="in0012"
          onChange={vi.fn()}
          ariaLabel="Booking target"
        />
      </QueryClientProvider>,
    );

    await waitFor(() =>
      expect(screen.getByRole("combobox", { name: "Booking target" })).toHaveValue("Confocal microscope"),
    );
    expect(queries).toEqual(["IN12"]);
  });
});
