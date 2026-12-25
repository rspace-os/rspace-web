import "@/__tests__/__mocks__/matchMedia";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  Outlet,
  RouterProvider,
} from "@tanstack/react-router";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { Suspense } from "react";
import { beforeEach, expect, it, vi } from "vitest";
import { MemoryHistoryNuqsAdapter as NuqsAdapter } from "@/__tests__/MemoryHistoryNuqsAdapter";
import { server } from "@/__tests__/mswServer";
import { BookingNoticesProvider } from "@/modules/booking/feedback/BookingNotices";
import BookableItemsPage from "@/modules/booking/pages/all-bookable-items/AllBookableItemsPage";
import { allBookableItemsTable } from "@/modules/booking/pages/all-bookable-items/allBookableItemsTableConfig";
import { useCurrentUserQuery } from "@/modules/common/queries/currentUser";
import { parameterNames } from "@/modules/common/table-list/persistence";
import { tableViewRouteOptions } from "@/modules/common/table-list/tableViewRoute";
import { bookableItemFixtures, collectionPage } from "../bookable-items/mocks/bookableItemsMocks";

vi.mock("@/modules/common/queries/currentUser", () => ({ useCurrentUserQuery: vi.fn() }));

beforeEach(() => {
  vi.mocked(useCurrentUserQuery).mockReturnValue({
    data: { hasSysAdminRole: true, session: { operatedAs: false } },
  } as ReturnType<typeof useCurrentUserQuery>);
  server.use(
    http.get("/api/v2/booking-configuration-targets", () => HttpResponse.json({ docs: [] })),
    http.get("/api/v2/booking-configurations", () => HttpResponse.json(collectionPage([bookableItemFixtures[0]]))),
  );
});

function renderAllBookableItems(initialEntry: string) {
  const rootRoute = createRootRoute({
    component: () => (
      <NuqsAdapter>
        <BookingNoticesProvider>
          <Outlet />
        </BookingNoticesProvider>
      </NuqsAdapter>
    ),
  });
  const router = createRouter({
    routeTree: rootRoute.addChildren([
      createRoute({
        getParentRoute: () => rootRoute,
        path: "/booking/all-items/",
        ...tableViewRouteOptions([allBookableItemsTable]),
        staticData: { bookingNoticeHost: "bookable-items" },
        component: BookableItemsPage,
      }),
    ]),
    history: createMemoryHistory({ initialEntries: [initialEntry] }),
  });
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <Suspense fallback={null}>
        <RouterProvider router={router as never} />
      </Suspense>
    </QueryClientProvider>,
  );
  return router.history;
}

it("resets search, sorting and columns together, leaving none of them in the URL and focus on Filters", async () => {
  const names = parameterNames(allBookableItemsTable);
  const view = new URLSearchParams({
    [names.search]: "confocal",
    [names.sort]: "-updatedAt",
    [names.columns]: JSON.stringify({ fields: ["target"] }),
  });
  const history = renderAllBookableItems(`/booking/all-items?${view}`);
  const user = userEvent.setup();
  expect(await screen.findByRole("textbox", { name: "common:tableList.search.label" })).toHaveValue("confocal");

  await user.click(screen.getByRole("button", { name: "common:tableList.actions.resetToDefaults" }));

  await waitFor(() => {
    const search = new URLSearchParams(history.location.search);
    expect([search.get(names.search), search.get(names.sort), search.get(names.columns)]).toEqual([null, null, null]);
  });
  expect(screen.getByRole("textbox", { name: "common:tableList.search.label" })).toHaveValue("");
  expect(screen.queryByRole("button", { name: "common:tableList.actions.resetToDefaults" })).not.toBeInTheDocument();
  expect(document.activeElement).toHaveAttribute("data-table-list-filters");
});

it("clears the selection on a search, so a bulk action cannot reach rows that are no longer listed", async () => {
  const [confocal, electron] = bookableItemFixtures;
  server.use(
    http.get("/api/v2/booking-configurations", ({ request }) => {
      const where = new URL(request.url).searchParams.get("where") ?? "";
      return HttpResponse.json(collectionPage(where.includes("electron") ? [electron] : [confocal, electron]));
    }),
  );
  renderAllBookableItems("/booking/all-items");
  const user = userEvent.setup();
  await screen.findByText("Confocal microscope");
  await user.click(within(screen.getByRole("table")).getAllByRole("checkbox")[1]);
  const archive = { name: /archiveSelected|bulk.*archive|actions\.archive/ };
  expect(screen.getByRole("button", archive)).toBeEnabled();

  await user.type(screen.getByRole("textbox", { name: "common:tableList.search.label" }), "electron{Enter}");

  await waitFor(() => expect(screen.queryByText("Confocal microscope")).not.toBeInTheDocument());
  expect(screen.queryByRole("button", archive)).not.toBeInTheDocument();
});
