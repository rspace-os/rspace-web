import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { Suspense } from "react";
import { describe, expect, test } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { server } from "@/__tests__/mswServer";
import { FEATURE_FLAGS } from "@/featureFlags/generatedFeatureFlags";
import { collectionPage } from "@/modules/booking/pages/bookable-items/mocks/bookableItemsMocks";
import { invalidateListBookingConfigurations } from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import materialTheme from "@/theme";
import BookingAction from "../BookingAction";

const globalId = "IN123";

function featureFlagPage(value: boolean) {
  return {
    ...collectionPage([
      {
        name: FEATURE_FLAGS.bookingEnabled,
        value,
        baselineValue: false,
        source: "USER_OVERRIDE",
        canOverride: true,
      },
    ]),
    limit: 100,
  };
}

function renderAction({ isOwner = true }: { isOwner?: boolean } = {}) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const result = render(
    <ThemeProvider theme={materialTheme}>
      <QueryClientProvider client={queryClient}>
        <Suspense fallback={null}>
          <BookingAction globalId={globalId} isOwner={isOwner} />
        </Suspense>
      </QueryClientProvider>
    </ThemeProvider>,
  );
  return { ...result, queryClient };
}

function configuration({
  canBook = true,
  enabled = true,
  state = "ACTIVE",
}: {
  canBook?: boolean;
  enabled?: boolean;
  state?: "ACTIVE" | "ARCHIVED";
} = {}) {
  return {
    id: 456,
    configurationVersion: 0,
    target: {
      relationTo: "instruments",
      value: { id: 123, name: "Confocal microscope", deleted: false },
      globalId,
    },
    enabled,
    state,
    timezone: "UTC",
    slotGranularityMinutes: 5,
    incrementUnit: "MINUTES" as const,
    openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
    bufferBeforeMinutes: 0,
    bufferAfterMinutes: 0,
    maxBookingDurationMinutes: 0,
    allowDoubleBooking: false,
    capabilities: {
      canEditConfiguration: false,
      canViewAudit: false,
      canViewAccess: false,
      canManageAssignments: false,
      canManageOwners: false,
      canCreateBooking: canBook,
      canManageOwnBookings: canBook,
      canManageAllEvents: false,
      canCreateBlockout: false,
      canSubscribeCalendar: false,
      canLeaveConfiguration: false,
      canManageNotificationSubscription: false,
    },
    createdAt: null,
    createdByName: null,
    updatedAt: null,
    effectiveRole: null,
    roleSources: [],
  };
}

function bookingHandlers({ enabled, docs }: { enabled: boolean; docs: readonly unknown[] }) {
  return [
    http.get("/api/v2/feature-flags", () => HttpResponse.json(featureFlagPage(enabled))),
    http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage(docs))),
  ];
}

describe("Inventory instrument booking action", () => {
  test("links an owner to booking creation when booking is configured", async () => {
    server.use(...bookingHandlers({ enabled: true, docs: [configuration()] }));
    const { container } = renderAction();

    const link = await screen.findByRole("link", { name: "inventory:instrument.booking.configured.book" });

    expect(screen.getAllByRole("link")).toHaveLength(1);
    expect(link).toHaveAttribute("href", "/booking/calendar/bookings/add?target=IN123");
    expect(link).toHaveClass("MuiButton-colorCallToAction");
    expect(screen.getByText("inventory:instrument.booking.configured.title")).toBeInTheDocument();
    await expectAccessible(container);
  });

  test("links an owner to booking setup when booking is not configured", async () => {
    server.use(...bookingHandlers({ enabled: true, docs: [] }));
    const { container } = renderAction();

    const link = await screen.findByRole("link", { name: "inventory:instrument.booking.notConfigured.action" });

    expect(screen.getAllByRole("link")).toHaveLength(1);
    expect(link).toHaveAttribute("href", "/booking/bookable-items/add?target=IN123");
    expect(screen.getByText("inventory:instrument.booking.notConfigured.title")).toBeInTheDocument();
    await expectAccessible(container);
  });

  test("shows no booking UI when the booking feature flag is off", async () => {
    let featureFlagRequests = 0;
    let configurationRequests = 0;
    server.use(
      http.get("/api/v2/feature-flags", () => {
        featureFlagRequests += 1;
        return HttpResponse.json(featureFlagPage(false));
      }),
      http.get("/api/v2/booking-configurations", () => {
        configurationRequests += 1;
        return HttpResponse.json(collectionPage([]));
      }),
    );
    renderAction();

    await waitFor(() => expect(featureFlagRequests).toBe(1));
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
    expect(configurationRequests).toBe(0);
  });

  test("opens the booking page for a viewer without offering booking", async () => {
    server.use(...bookingHandlers({ enabled: true, docs: [configuration({ canBook: false })] }));
    renderAction({ isOwner: false });

    expect(await screen.findByRole("link", { name: "inventory:instrument.booking.configured.open" })).toHaveAttribute(
      "href",
      "/booking/bookable-items/IN123",
    );
  });

  test("opens an archived configuration without offering booking", async () => {
    server.use(...bookingHandlers({ enabled: true, docs: [configuration({ state: "ARCHIVED" })] }));
    renderAction();

    expect(await screen.findByRole("link", { name: "inventory:instrument.booking.configured.open" })).toHaveAttribute(
      "href",
      "/booking/bookable-items/IN123",
    );
    expect(
      screen.queryByRole("link", { name: "inventory:instrument.booking.configured.book" }),
    ).not.toBeInTheDocument();
  });

  test("follows the generated booking-configuration invalidation", async () => {
    let configured = false;
    server.use(
      http.get("/api/v2/feature-flags", () => HttpResponse.json(featureFlagPage(true))),
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(collectionPage(configured ? [configuration()] : [])),
      ),
    );
    const { queryClient } = renderAction();
    await screen.findByRole("link", { name: "inventory:instrument.booking.notConfigured.action" });

    configured = true;
    await act(() => invalidateListBookingConfigurations(queryClient));

    expect(await screen.findByRole("link", { name: "inventory:instrument.booking.configured.book" })).toHaveAttribute(
      "href",
      "/booking/calendar/bookings/add?target=IN123",
    );
  });

  test("does not request availability data", async () => {
    let availabilityRequests = 0;
    server.use(
      ...bookingHandlers({ enabled: true, docs: [configuration()] }),
      http.get("/api/v2/booking-availability", () => {
        availabilityRequests += 1;
        return HttpResponse.json({});
      }),
    );
    renderAction();

    await screen.findByRole("link", { name: "inventory:instrument.booking.configured.book" });
    expect(availabilityRequests).toBe(0);
  });
});
