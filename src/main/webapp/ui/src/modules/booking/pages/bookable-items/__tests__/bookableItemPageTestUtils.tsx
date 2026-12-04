import type { BookingNotificationSubscriptionStatus } from "@/modules/common/api/v2/generated/models/bookingNotificationSubscriptionStatus";
import { getGetMyBookingPreferencesQueryKey } from "@/modules/common/api/v2/generated/users/users";
import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRouteWithContext,
  createRoute,
  createRouter,
  Outlet,
  RouterProvider,
  redirect,
} from "@tanstack/react-router";
import { render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { type ReactNode, Suspense } from "react";
import type * as v from "valibot";
import { vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { BookingCreationStoreProvider } from "@/modules/booking/creation/bookingCreationStore";
import { BookingNoticesProvider } from "@/modules/booking/feedback/BookingNotices";
import BookableItemPage from "@/modules/booking/pages/bookable-items/BookableItemPage";
import {
  bookableItemParams,
  bookableItemSearch,
  isBookableItemTabHidden,
} from "@/modules/booking/pages/bookable-items/search";
import type { BookingConfigurationsReadSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { DirtyNavigationProvider } from "@/modules/common/navigation/DirtyNavigationGuard";
import { useCurrentUserQuery } from "@/modules/common/queries/currentUser";
import { inheritedBrowserBookingPreferences } from "../../preferences/bookingPreferencesFixtures";
import { bookableItemFixtures } from "../mocks/bookableItemsMocks";

/** Response bodies as JSON carries them, before the transport decodes their date-times. */
type BookingConfigurationsRead = v.InferInput<typeof BookingConfigurationsReadSchema>;

export const configuration = {
  ...bookableItemFixtures[0],
  configurationVersion: 0,
  timezone: "UTC",
  slotGranularityMinutes: 5,
  incrementUnit: "MINUTES",
  openingHours: [
    { dayOfWeek: 1, start: "08:00", end: "17:30" },
    { dayOfWeek: 2, start: "10:00", end: "16:00" },
  ],
  bufferBeforeMinutes: 5,
  bufferAfterMinutes: 15,
  createdAt: "2026-08-17T00:00:00Z",
  createdByName: "Grace Hopper",
  updatedAt: null,
} satisfies BookingConfigurationsRead;
export const mockedUseCurrentUserQuery = vi.mocked(useCurrentUserQuery);

export function setupPage() {
  let notificationSubscription = {
    configurationId: 7,
    enabled: false,
    createdEnabled: true,
    cancelledEnabled: true,
    emailEnabled: false,
  };
  server.use(
    http.get("/api/v2/users/me/booking-preferences", () =>
      HttpResponse.json({
        timezoneMode: "INSTITUTION",
        timeFormat: "H24",
        institutionTimezone: "UTC",
        availabilityWindowStart: "08:00",
        availabilityWindowEnd: "18:00",
        overridden: false,
      }),
    ),
    http.get("/api/v2/booking-configurations/7/notification-subscription", () =>
      HttpResponse.json<BookingNotificationSubscriptionStatus>(notificationSubscription, {
        headers: { ETag: '"v0-000"' },
      }),
    ),
    http.put("/api/v2/booking-configurations/7/notification-subscription", () => {
      notificationSubscription = { ...notificationSubscription, enabled: true };
      return HttpResponse.json<BookingNotificationSubscriptionStatus>(notificationSubscription, {
        headers: { ETag: '"v0-000"' },
      });
    }),
  );
  mockedUseCurrentUserQuery.mockReturnValue({
    data: { id: 1, hasSysAdminRole: true, session: { operatedAs: false } },
  } as ReturnType<typeof useCurrentUserQuery>);
}

export function renderPage(
  initialEntry = "/booking/bookable-items/IN123",
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
  /** Rendered beside the page inside the booking layout, as the creation dialog is. */
  layoutExtra?: ReactNode,
) {
  queryClient.setQueryData(getGetMyBookingPreferencesQueryKey(), inheritedBrowserBookingPreferences);
  const root = createRootRouteWithContext<{ queryClient: QueryClient }>()({
    component: () => (
      <DirtyNavigationProvider>
        <Outlet />
      </DirtyNavigationProvider>
    ),
  });
  const bookingRoute = createRoute({
    getParentRoute: () => root,
    path: "/booking",
    component: () => (
      <BookingNoticesProvider>
        {layoutExtra}
        <Outlet />
      </BookingNoticesProvider>
    ),
  });
  const router = createRouter({
    routeTree: root.addChildren([
      bookingRoute.addChildren([
        createRoute({
          getParentRoute: () => bookingRoute,
          path: "/bookable-items/$globalId/{-$tab}/",
          params: bookableItemParams,
          validateSearch: bookableItemSearch,
          staticData: { bookingNoticeHost: "item-detail" },
          // Mirrors the app route's tab check.
          beforeLoad: async ({ context, params, search }) => {
            if (await isBookableItemTabHidden(context.queryClient, params.globalId, params.tab)) {
              throw redirect({
                to: "/booking/bookable-items/$globalId/{-$tab}",
                params: { globalId: params.globalId, tab: undefined },
                search,
                replace: true,
              });
            }
          },
          component: BookableItemPage,
        }),
      ]),
    ]),
    history: createMemoryHistory({ initialEntries: [initialEntry] }),
    context: { queryClient },
  });
  const result = render(
    <QueryClientProvider client={queryClient}>
      <BookingCreationStoreProvider>
        <Suspense fallback={null}>
          <RouterProvider router={router as never} />
        </Suspense>
      </BookingCreationStoreProvider>
    </QueryClientProvider>,
  );
  return { ...result, queryClient, router };
}
