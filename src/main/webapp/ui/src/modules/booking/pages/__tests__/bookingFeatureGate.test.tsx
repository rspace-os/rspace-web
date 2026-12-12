import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRouteWithContext,
  createRoute,
  createRouter,
  Outlet,
  RouterProvider,
} from "@tanstack/react-router";
import { render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { describe, expect, it, vi } from "vitest";
import { v2ListEnvelope } from "@/__tests__/helpers/v2ListEnvelope";
import { server } from "@/__tests__/mswServer";
import { ViewportLoadingSpinner } from "@/modules/common/ui/spinner";
import { requireBookingEnabled } from "../bookingFeatureGate";

const destination = "Booking destination";

function renderBookingRoute() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const rootRoute = createRootRouteWithContext<{ queryClient: QueryClient }>()({ component: Outlet });
  const bookingRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/booking",
    beforeLoad: ({ context }) => requireBookingEnabled(context.queryClient),
    pendingComponent: ViewportLoadingSpinner,
    // The booking route keeps the router's default delay; none here makes the pending state observable.
    pendingMs: 0,
    component: () => <p>{destination}</p>,
  });
  const router = createRouter({
    context: { queryClient },
    routeTree: rootRoute.addChildren([bookingRoute]),
    history: createMemoryHistory({ initialEntries: ["/booking"] }),
  });
  const navigate = vi.spyOn(router, "navigate").mockResolvedValue(undefined);
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return navigate;
}

function serveBookingFlag(enabled: boolean | "unavailable", flagRead: Promise<void>) {
  server.use(
    http.get("/api/v2/feature-flags", async () => {
      await flagRead;
      if (enabled === "unavailable") return new HttpResponse(null, { status: 403 });
      return HttpResponse.json(
        v2ListEnvelope([
          { name: "bookingEnabled", value: enabled, baselineValue: enabled, source: "DEFAULT", canOverride: false },
        ]),
      );
    }),
  );
}

describe("requireBookingEnabled", () => {
  it("shows the spinner while the flags load, then the Booking page when Booking is enabled", async () => {
    const flagRead = Promise.withResolvers<void>();
    serveBookingFlag(true, flagRead.promise);
    const navigate = renderBookingRoute();

    expect(await screen.findByRole("status", { name: "common:loading" })).toHaveClass("animate-spin");
    expect(screen.queryByText("Booking destination")).not.toBeInTheDocument();
    flagRead.resolve();

    expect(await screen.findByText("Booking destination")).toBeVisible();
    expect(navigate).not.toHaveBeenCalled();
  });

  it.each([false, "unavailable"] as const)("reloads into the workspace when the flag is %s", async (enabled) => {
    serveBookingFlag(enabled, Promise.resolve());
    const navigate = renderBookingRoute();

    await waitFor(() =>
      expect(navigate).toHaveBeenCalledWith(expect.objectContaining({ href: "/workspace", reloadDocument: true })),
    );
    expect(screen.queryByText("Booking destination")).not.toBeInTheDocument();
  });
});
