import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRouteWithContext,
  createRoute,
  createRouter,
  Outlet,
  RouterProvider,
  useMatches,
} from "@tanstack/react-router";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { Suspense } from "react";
import { describe, expect, it } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { currentUser as currentUserFixture } from "@/__tests__/helpers/currentUserFixture";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { v2ListEnvelope } from "@/__tests__/helpers/v2ListEnvelope";
import { server } from "@/__tests__/mswServer";
import { DEFAULT_SCHEDULING_SETTINGS } from "@/modules/booking/configuration/schedulingSettingsSchema";
import BookingPage from "@/modules/booking/pages/BookingPage";
import BookableItemPage from "@/modules/booking/pages/bookable-items/BookableItemPage";
import { ownerBookingAccess } from "@/modules/booking/pages/bookable-items/mocks/bookableItemsMocks";
import { bookableItemSearch } from "@/modules/booking/pages/bookable-items/search";
import BookingDashboardPage from "@/modules/booking/pages/dashboard/BookingDashboardPage";
import { collectionResponse } from "@/modules/booking/pages/mocks/bookingCalendarFixtures";
import { inheritedBrowserBookingPreferences } from "@/modules/booking/pages/preferences/bookingPreferencesFixtures";
import type { ApiV2CurrentUser } from "@/modules/common/api/v2/generated/models/apiV2CurrentUser";
import { getApiV2TokenProvider } from "@/modules/common/api/v2/tokenProvider";
import type { AppRouterContext } from "@/modules/common/app/router";
import { Sidebar, SidebarContent, SidebarInset, SidebarProvider, SidebarTrigger } from "@/modules/common/ui/sidebar";
import { Route as bookingRouteDefinition } from "@/routes/booking/route";

const currentUser: ApiV2CurrentUser = {
  ...currentUserFixture,
  hasSysAdminRole: true,
  capabilities: { ...currentUserFixture.capabilities, canUseInventory: false, canViewSystem: true },
};

/** Renders the inherited route sidebar without AppShell's auth/query dependencies. */
function TestShell() {
  const renderSidebar = useMatches({ select: (matches) => matches.at(-1)?.context.sidebar });

  return (
    <SidebarProvider defaultOpen={Boolean(renderSidebar)}>
      <SidebarTrigger />
      <Sidebar>
        <SidebarContent>{renderSidebar?.()}</SidebarContent>
      </Sidebar>
      <SidebarInset>
        <Outlet />
      </SidebarInset>
    </SidebarProvider>
  );
}

function renderAt(initialPath: string, hasSysAdminRole = true, preferencesReady = Promise.resolve()) {
  server.use(
    http.get("/api/v2/booking-configurations/42/notification-subscription", () =>
      HttpResponse.json(
        { configurationId: 42, enabled: false, createdEnabled: false, cancelledEnabled: false, emailEnabled: false },
        { headers: { ETag: '"v0-000"' } },
      ),
    ),
    http.get("/api/v2/users/me", () => HttpResponse.json({ ...currentUser, hasSysAdminRole })),
    http.get("/api/v2/bookings", () => HttpResponse.json(collectionResponse([], { limit: 100 }))),
    http.get("/api/v2/feature-flags", () =>
      HttpResponse.json(
        v2ListEnvelope([
          { name: "bookingEnabled", value: true, baselineValue: true, source: "DEFAULT", canOverride: false },
        ]),
      ),
    ),
    http.get("/api/v2/users/me/booking-preferences", async () => {
      await preferencesReady;
      return HttpResponse.json(inheritedBrowserBookingPreferences);
    }),
  );
  const rootRoute = createRootRouteWithContext<AppRouterContext>()({ component: TestShell });
  const bookingRoute = createRoute({
    getParentRoute: () => rootRoute,
    path: "/booking",
    beforeLoad: bookingRouteDefinition.options.beforeLoad,
    component: BookingPage,
  });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    context: { queryClient, tokenProvider: getApiV2TokenProvider() },
    routeTree: rootRoute.addChildren([
      bookingRoute.addChildren([
        createRoute({ getParentRoute: () => bookingRoute, path: "/", component: BookingDashboardPage }),
        createRoute({
          getParentRoute: () => bookingRoute,
          path: "/calendar/",
          component: () => (
            <main>
              <h1>{"Calendar destination"}</h1>
            </main>
          ),
        }),
        createRoute({
          getParentRoute: () => bookingRoute,
          path: "/calendar/bookings/add/",
          component: () => <main>{"Add booking destination"}</main>,
        }),
        createRoute({
          getParentRoute: () => bookingRoute,
          path: "/config/settings/",
          component: () => <main>{"Settings destination"}</main>,
        }),
        createRoute({
          getParentRoute: () => bookingRoute,
          path: "/bookable-items/$globalId/{-$tab}/",
          validateSearch: bookableItemSearch,
          component: BookableItemPage,
        }),
      ]),
    ]),
    history: createMemoryHistory({ initialEntries: [initialPath] }),
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <Suspense fallback={null}>
        <RouterProvider router={router as never} />
      </Suspense>
    </QueryClientProvider>,
  );
}

describe("booking layout", () => {
  it("omits breadcrumbs from the Booking root", async () => {
    renderAt("/booking");

    expect(await screen.findByRole("heading", { name: "booking:sidebar.dashboard" })).toBeVisible();
    expect(screen.queryByRole("navigation", { name: "booking:breadcrumbs.label" })).not.toBeInTheDocument();
  });

  it("shows linked ancestors and the current page on nested Booking routes", async () => {
    const { container } = renderAt("/booking/calendar/bookings/add");

    const breadcrumbs = await screen.findByRole("navigation", { name: "booking:breadcrumbs.label" });
    expect(within(breadcrumbs).getByRole("link", { name: "booking:sidebar.label" })).toHaveAttribute(
      "href",
      "/booking",
    );
    expect(within(breadcrumbs).getByRole("link", { name: "booking:calendar.title" })).toHaveAttribute(
      "href",
      "/booking/calendar",
    );
    expect(within(breadcrumbs).getByText("booking:bookings.addTitle")).toHaveAttribute("aria-current", "page");
    await expectAccessible(container);
  });

  it("keeps the shell mounted while preferences suspend the sidebar and inactive creation dialog", async () => {
    const preferences = Promise.withResolvers<void>();
    const { container } = renderAt("/booking", false, preferences.promise);
    try {
      const statuses = await screen.findAllByRole("status");
      expect(statuses.some((status) => status.textContent === "common:loading")).toBe(true);
      expect(statuses.every((status) => status.classList.contains("sr-only"))).toBe(true);
      expect(screen.queryByRole("link", { name: "booking:sidebar.settings" })).not.toBeInTheDocument();
      await expectAccessible(container);
    } finally {
      preferences.resolve();
    }
    expect(await screen.findByRole("link", { name: "booking:sidebar.calendar" })).toBeVisible();
  });

  it("is supplied to the shell by the booking route", async () => {
    renderAt("/booking");
    expect(await screen.findByRole("heading", { name: "booking:sidebar.dashboard" })).toHaveClass(
      "text-2xl",
      "font-semibold",
    );
    expect(screen.getAllByRole("main")).toHaveLength(1);

    expect(await screen.findByRole("button", { name: "booking:sidebar.administration" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "booking:sidebar.approvalQueue" })).not.toBeInTheDocument();
    expect(await screen.findByRole("link", { name: "booking:sidebar.dashboard" })).toHaveAttribute("href", "/booking");

    expect(await screen.findByRole("link", { name: "booking:sidebar.myBookings" })).toHaveAttribute(
      "href",
      "/booking/my-bookings?period=upcoming",
    );

    expect(await screen.findByRole("link", { name: "booking:sidebar.settings" })).toHaveAttribute(
      "href",
      "/booking/config/settings",
    );

    expect(await screen.findByRole("link", { name: "booking:sidebar.calendar" })).toHaveAttribute(
      "href",
      expect.stringMatching(/^\/booking\/calendar\?date=\d{4}-\d{2}-\d{2}$/),
    );

    expect(await screen.findByRole("link", { name: "booking:sidebar.allItems" })).toHaveAttribute(
      "href",
      "/booking/all-items",
    );

    expect(await screen.findByRole("link", { name: "booking:sidebar.addBooking" })).toHaveAttribute(
      "href",
      expect.stringMatching(/^\/booking\/calendar\/bookings\/add\?date=\d{4}-\d{2}-\d{2}$/),
    );

    expect(await screen.findByRole("link", { name: "booking:sidebar.bookableItems" })).toHaveAttribute(
      "href",
      "/booking/config/bookable-items",
    );
  });

  it("returns to Dashboard from Calendar for non-sysadmins", async () => {
    const user = userEvent.setup();
    renderAt("/booking/calendar?calendar-resources.q=Confocal", false);
    expect(await screen.findByRole("heading", { name: "Calendar destination" })).toBeVisible();
    const dashboard = await screen.findByRole("link", { name: "booking:sidebar.dashboard" });
    expect(dashboard).not.toHaveAttribute("aria-current", "page");

    await user.click(dashboard);

    expect(await screen.findByRole("heading", { name: "booking:sidebar.dashboard" })).toBeVisible();
    expect(dashboard).toHaveAttribute("aria-current", "page");
    expect(screen.queryByRole("heading", { name: "Calendar destination" })).not.toBeInTheDocument();
  });

  it("collapses the Administration sub-items", async () => {
    const user = userEvent.setup();
    renderAt("/booking");

    const administration = await screen.findByRole("button", { name: "booking:sidebar.administration" });
    expect(administration).toHaveAttribute("aria-expanded", "true");

    await user.click(administration);

    expect(administration).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("link", { name: "booking:sidebar.settings" })).not.toBeInTheDocument();
  });

  it("shows Bookable items but not Settings to users who are not sysadmins", async () => {
    renderAt("/booking", false);

    expect(await screen.findByRole("link", { name: "booking:sidebar.calendar" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "booking:sidebar.administration" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "booking:sidebar.bookableItems" })).toHaveAttribute(
      "href",
      "/booking/config/bookable-items",
    );
    expect(screen.queryByRole("link", { name: "booking:sidebar.settings" })).not.toBeInTheDocument();
  });

  it("links the Administration breadcrumb to the bookable items list", async () => {
    renderAt("/booking/config/settings");

    const breadcrumbs = await screen.findByRole("navigation", { name: "booking:breadcrumbs.label" });
    expect(within(breadcrumbs).getByRole("link", { name: "booking:sidebar.administration" })).toHaveAttribute(
      "href",
      "/booking/config/bookable-items",
    );
    expect(within(breadcrumbs).getByText("booking:settings.title")).toHaveAttribute("aria-current", "page");
  });

  it("stays mounted on the merged bookable item route", async () => {
    server.use(
      http.get("/api/v2/booking-configurations", () =>
        HttpResponse.json(
          collectionResponse(
            [
              {
                id: 42,
                configurationVersion: 0,
                target: {
                  relationTo: "instruments",
                  value: { id: 123, name: "Confocal microscope", deleted: false },
                  globalId: "IN123",
                },
                enabled: true,
                state: "ACTIVE",
                timezone: "Europe/Berlin",
                ...DEFAULT_SCHEDULING_SETTINGS,
                createdAt: null,
                createdByName: null,
                updatedAt: null,
                ...ownerBookingAccess,
              },
            ],
            { limit: 2 },
          ),
        ),
      ),
      http.get("/api/v2/bookings", () => HttpResponse.json(collectionResponse([], { limit: 10 }))),
    );
    renderAt("/booking/bookable-items/IN123/details?edit=true");

    expect(await screen.findByRole("link", { name: "booking:sidebar.calendar" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { level: 1, name: "Confocal microscope" })).toBeVisible();
    expect(await screen.findByRole("button", { name: "booking:bookableItems.actions.save" })).toBeVisible();
  });
});

describe("booking layout in English", () => {
  // In cimode the dashboard's today button is labelled by a key while it shows the day number, so axe's
  // label-content-name-mismatch rule could never pass.
  setupRealAppI18n();

  it("keeps the dashboard shell accessible", async () => {
    const { container } = renderAt("/booking");

    expect(await screen.findByRole("link", { name: "Calendar" })).toBeVisible();
    expect(await screen.findByRole("heading", { name: "Dashboard" })).toBeVisible();
    await expectAccessible(container);
  });
});
