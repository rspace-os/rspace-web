import { beforeAll as beforeBookingCatalog } from "vitest";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import { getListBookingsQueryKey } from "@/modules/common/api/v2/generated/bookings/bookings";
import type { ApiV2CurrentUser } from "@/modules/common/api/v2/generated/models/apiV2CurrentUser";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import { getGetMyBookingPreferencesQueryKey } from "@/modules/common/api/v2/generated/users/users";
import appI18n from "@/modules/common/i18n";

beforeBookingCatalog(async () => {
  appI18n.addResourceBundle(
    "en-US",
    "booking",
    (await import("@/modules/common/i18n/locales/en-US/booking.json")).default,
  );
});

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
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { currentUser as currentUserFixture } from "@/__tests__/helpers/currentUserFixture";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { oauthTokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { server } from "@/__tests__/mswServer";
import { createBooking } from "@/modules/booking/domain/booking";
import { bookerBookingAccess } from "@/modules/booking/pages/bookable-items/mocks/bookableItemsMocks";
import { bookingFormSearch } from "@/modules/booking/pages/bookingFormSearch";
import AddBookingPage from "@/modules/booking/pages/bookings/AddBookingPage";
import { inheritedBrowserBookingPreferences } from "../../preferences/bookingPreferencesFixtures";

// Delegates to the real request unless a test rejects with a problem carrying its parsed body.
vi.mock("@/modules/booking/domain/booking", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/modules/booking/domain/booking")>();
  return { ...actual, createBooking: vi.fn(actual.createBooking) };
});

function problem(status: number, code: string, body: Record<string, unknown>) {
  return new ApiV2ProblemError(status, code, "private server detail", {
    title: "Booking request failed",
    status,
    code,
    detail: "private server detail",
    ...body,
  });
}

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}

beforeAll(() => vi.stubGlobal("ResizeObserver", ResizeObserverStub));
afterAll(() => vi.unstubAllGlobals());

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-08-01T00:00:00Z"));
});
afterEach(() => vi.useRealTimers());

const currentUser: ApiV2CurrentUser = {
  ...currentUserFixture,
  capabilities: { ...currentUserFixture.capabilities, canUseInventory: false },
};

function currentUserHandler(hasSysAdminRole: boolean) {
  return http.get("/api/v2/users/me", () => HttpResponse.json({ ...currentUser, hasSysAdminRole }));
}

const optionDocument = {
  id: 7,
  configurationVersion: 0,
  target: {
    relationTo: "instruments",
    globalId: "IN123",
    value: { id: 123, name: "Confocal microscope", deleted: false },
  },
  timezone: "Europe/Berlin",
  slotGranularityMinutes: 5,
  incrementUnit: "MINUTES",
  openingHours: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, start: "00:00", end: "24:00" })),
  bufferBeforeMinutes: 0,
  bufferAfterMinutes: 0,
  maxBookingDurationMinutes: 0,
  allowDoubleBooking: false,
};

const createdBooking = {
  id: 41,
  version: 0,
  target: optionDocument.target,
  timezone: optionDocument.timezone,
  start: "2026-08-17T07:00:00Z",
  end: "2026-08-17T08:00:00Z",
  state: "CONFIRMED",
  kind: "BOOKING",
  privacy: "full",
  purpose: null,
  bookedBy: "Ada Lovelace",
  canEdit: true,
  canCancel: true,
  createdAt: "2026-08-17T06:00:00Z",
  updatedAt: "2026-08-17T06:00:00Z",
  canViewConfiguration: true,
  location: null,
  createdBy: null,
};

const catalogueOption = {
  configurationId: optionDocument.id,
  configurationVersion: optionDocument.configurationVersion,
  targetType: "INSTRUMENT",
  targetId: optionDocument.target.value.id,
  globalId: optionDocument.target.globalId,
  name: optionDocument.target.value.name,
  timezone: optionDocument.timezone,
  slotGranularityMinutes: optionDocument.slotGranularityMinutes,
  incrementUnit: optionDocument.incrementUnit,
  openingHours: optionDocument.openingHours,
  bufferBeforeMinutes: optionDocument.bufferBeforeMinutes,
  bufferAfterMinutes: optionDocument.bufferAfterMinutes,
  maxBookingDurationMinutes: optionDocument.maxBookingDurationMinutes,
  allowDoubleBooking: optionDocument.allowDoubleBooking,
  effectiveRole: bookerBookingAccess.effectiveRole,
  capabilities: bookerBookingAccess.capabilities,
  location: null,
};

function page(items: readonly unknown[]) {
  return {
    items,
    page: 1,
    pageSize: 20,
    total: items.length,
    facets: { types: ["INSTRUMENT"] },
  };
}

function renderPage(hasSysAdminRole = false, scheduleBookings: readonly unknown[] | null = []) {
  server.use(
    currentUserHandler(hasSysAdminRole),
    http.get("/api/v2/bookings", () =>
      scheduleBookings === null
        ? new HttpResponse(null, { status: 503 })
        : HttpResponse.json({
            docs: scheduleBookings,
            page: 1,
            hasNextPage: false,
            limit: 100,
          }),
    ),
  );
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  queryClient.setQueryData(getGetMyBookingPreferencesQueryKey(), {
    ...inheritedBrowserBookingPreferences,
    timezoneMode: "CUSTOM",
    customTimezone: "Europe/Berlin",
    overridden: true,
  });
  const root = createRootRoute({ component: Outlet });
  const booking = createRoute({ getParentRoute: () => root, path: "/booking", component: Outlet });
  const calendar = createRoute({
    getParentRoute: () => booking,
    path: "/calendar/",
    component: () => <h1>{"Calendar destination"}</h1>,
  });
  const router = createRouter({
    routeTree: root.addChildren([
      booking.addChildren([
        calendar,
        createRoute({
          getParentRoute: () => booking,
          path: "/calendar/bookings/add/",
          validateSearch: bookingFormSearch,
          component: AddBookingPage,
        }),
      ]),
    ]),
    history: createMemoryHistory({
      initialEntries: ["/booking/calendar/bookings/add?target=IN123&date=2026-08-17"],
    }),
  });
  render(
    <QueryClientProvider client={queryClient}>
      <Suspense fallback={null}>
        <RouterProvider router={router as never} />
      </Suspense>
    </QueryClientProvider>,
  );
  return { queryClient, router };
}

async function fillWindow(user: ReturnType<typeof userEvent.setup>) {
  const start = await screen.findByRole("group", { name: "booking:bookings.form.start" });
  const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
  await user.type(within(start).getByLabelText("booking:bookings.form.time"), "09:00");
  await user.type(within(end).getByLabelText("booking:bookings.form.time"), "10:00");
}

describe("AddBookingPage", () => {
  it("keeps the picker active when the URL target is unavailable", async () => {
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([]))),
    );
    renderPage();

    expect(await screen.findByRole("alert")).toHaveTextContent("booking:bookings.errors.targetUnavailable");
    expect(screen.getByRole("combobox", { name: "booking:bookings.form.item" })).toBeEnabled();
    expect(screen.getByLabelText("booking:bookings.form.startDate")).toHaveValue("2026-08-17");
    expect(screen.getByLabelText("booking:bookings.form.endDate")).toHaveValue("2026-08-17");
  });

  it("resolves Calendar search, creates a booking, invalidates, and returns", async () => {
    const user = userEvent.setup();
    let body: unknown;
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
      http.post("/api/v2/bookings", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(createdBooking, { status: 201 });
      }),
    );
    const { queryClient, router } = renderPage();
    queryClient.setQueryData(getListBookingsQueryKey(), { docs: [] });

    const itemInformation = await screen.findByRole("complementary", {
      name: "booking:bookings.itemInformation.title",
    });
    expect(within(itemInformation).getByText("Confocal microscope")).toBeVisible();
    expect(within(itemInformation).getByText("booking:bookings.itemInformation.open")).toBeVisible();
    expect(within(itemInformation).getByText("booking:bookings.itemInformation.doubleBookingAllowed")).toBeVisible();
    expect(within(itemInformation).queryByText("booking:bookings.itemInformation.buffer")).not.toBeInTheDocument();
    expect(
      within(itemInformation).queryByRole("button", {
        name: "booking:bookings.itemInformation.timeWithInstrumentTime",
      }),
    ).not.toBeInTheDocument();
    const mobileItemInformation = screen.getByRole("region", {
      name: "booking:bookings.itemInformation.title",
    });
    expect(within(mobileItemInformation).getByText("booking:bookings.itemInformation.open")).toBeVisible();
    expect(screen.queryByRole("button", { name: "booking:bookings.itemInformation.title" })).not.toBeInTheDocument();
    expect(screen.queryByText("booking:bookings.form.openingHours")).not.toBeInTheDocument();
    expect(screen.getAllByRole("combobox")).toHaveLength(1);
    await fillWindow(user);
    for (const endpoint of ["start", "end"]) {
      const date = screen.getByLabelText(`booking:bookings.form.${endpoint}Date`);
      await user.clear(date);
      await user.type(date, "2026-08-18");
    }
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(await screen.findByRole("heading", { name: "Calendar destination" })).toBeVisible();
    expect(body).toEqual({
      target: { relationTo: "instruments", value: 123 },
      start: "2026-08-18T07:00:00Z",
      end: "2026-08-18T08:00:00Z",
      purpose: null,
      kind: "BOOKING",
    });
    expect(router.state.location.search).toMatchObject({ date: "2026-08-18", target: "IN123" });
    expect(queryClient.getQueryState(getListBookingsQueryKey())?.isInvalidated).toBe(true);
  });

  it("submits a five-minute field-edited range and keeps the entered purpose", async () => {
    const user = userEvent.setup();
    let body: unknown;
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
      http.post("/api/v2/bookings", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(createdBooking, { status: 201 });
      }),
    );
    renderPage();
    await fillWindow(user);
    for (const endpoint of ["start", "end"]) {
      const date = screen.getByLabelText(`booking:bookings.form.${endpoint}Date`);
      await user.clear(date);
      await user.type(date, "2026-10-19");
    }
    const end = screen.getByRole("group", { name: "booking:bookings.form.end" });
    const endTime = within(end).getByLabelText("booking:bookings.form.time");
    await user.clear(endTime);
    await user.type(endTime, "09:05");
    await user.type(screen.getByLabelText("booking:bookings.form.purpose"), "Microscopy run");

    const start = screen.getByRole("group", { name: "booking:bookings.form.start" });
    await waitFor(() => {
      expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveValue("09:00");
      expect(endTime).toHaveValue("09:05");
    });
    const submit = screen.getByRole("button", { name: "booking:bookings.form.submit" });
    await waitFor(() => expect(submit).toBeEnabled());
    await user.click(submit);

    expect(await screen.findByRole("heading", { name: "Calendar destination" })).toBeVisible();
    expect(body).toEqual({
      target: { relationTo: "instruments", value: 123 },
      start: "2026-10-19T07:00:00Z",
      end: "2026-10-19T07:05:00Z",
      purpose: "Microscopy run",
      kind: "BOOKING",
    });
  });

  it.each([
    [5, 0, "booking:bookings.itemInformation.bufferBefore", "booking:bookings.itemInformation.bufferAfter"],
    [0, 10, "booking:bookings.itemInformation.bufferAfter", "booking:bookings.itemInformation.bufferBefore"],
  ])("shows only the non-zero buffer side", async (before, after, shown, hidden) => {
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () =>
        HttpResponse.json(page([{ ...catalogueOption, bufferBeforeMinutes: before, bufferAfterMinutes: after }])),
      ),
    );
    renderPage();

    const itemInformation = await screen.findByRole("complementary", {
      name: "booking:bookings.itemInformation.title",
    });
    expect(within(itemInformation).getByText("booking:bookings.itemInformation.buffer")).toBeVisible();
    expect(within(itemInformation).getByText(shown)).toBeVisible();
    expect(within(itemInformation).queryByText(hidden)).not.toBeInTheDocument();
  });

  it("offers the item's own opening hours in the instrument-time tooltip when its timezone differs", async () => {
    const user = userEvent.setup();
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () =>
        HttpResponse.json(page([{ ...catalogueOption, timezone: "America/New_York" }])),
      ),
    );
    renderPage();

    const itemInformation = await screen.findByRole("complementary", {
      name: "booking:bookings.itemInformation.title",
    });
    expect(within(itemInformation).getByText("booking:bookings.itemInformation.everyDay")).toBeVisible();
    // The whole time is the trigger, so its name keeps the visible time and carries the tooltip text.
    await user.hover(
      within(itemInformation).getByRole("button", {
        name: "booking:bookings.itemInformation.timeWithInstrumentTime",
      }),
    );
    expect(await screen.findByRole("tooltip")).toHaveTextContent("booking:bookings.instrumentTimeTooltip");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("gives every open day's time its own globe button when the timezones differ", async () => {
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () =>
        HttpResponse.json(
          page([
            {
              ...catalogueOption,
              timezone: "America/New_York",
              openingHours: catalogueOption.openingHours.filter((entry) => [1, 2, 3, 4, 5].includes(entry.dayOfWeek)),
            },
          ]),
        ),
      ),
    );
    renderPage();

    const itemInformation = await screen.findByRole("complementary", {
      name: "booking:bookings.itemInformation.title",
    });
    expect(within(itemInformation).getAllByText("booking:bookings.itemInformation.closedDay")).toHaveLength(2);
    expect(
      within(itemInformation).getAllByRole("button", {
        name: "booking:bookings.itemInformation.timeWithInstrumentTime",
      }),
    ).toHaveLength(5);
    for (const closed of within(itemInformation).getAllByText("booking:bookings.itemInformation.closedDay")) {
      expect(closed.closest("li")).not.toHaveClass("text-muted-foreground");
    }
  });

  it("retains input and maps an overlap conflict to localized text", async () => {
    const user = userEvent.setup();
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
      http.post("/api/v2/bookings", () =>
        HttpResponse.json<ApiV2Problem>(
          {
            title: "Booking request failed",
            status: 409,
            code: "errors.booking.timeSlotBooking.overlap",
            detail: "private server detail",
          },
          { status: 409 },
        ),
      ),
    );
    renderPage();
    await fillWindow(user);

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(await screen.findByText("booking:bookings.errors.overlap")).toBeVisible();
    expect(screen.queryByText("private server detail")).not.toBeInTheDocument();
    const start = screen.getByRole("group", { name: "booking:bookings.form.start" });
    expect(within(start).getByLabelText("booking:bookings.form.time")).toHaveValue("09:00");
    const submit = screen.getByRole("button", { name: "booking:bookings.form.submit" });
    expect(submit).toBeDisabled();

    await user.clear(within(start).getByLabelText("booking:bookings.form.time"));
    await user.type(within(start).getByLabelText("booking:bookings.form.time"), "09:05");

    expect(screen.queryByText("booking:bookings.errors.overlap")).not.toBeInTheDocument();
    expect(submit).not.toBeDisabled();
  });

  it("lists the booking a server overlap names and keeps submission blocked", async () => {
    const user = userEvent.setup();
    const create = vi.mocked(createBooking);
    create.mockRejectedValueOnce(
      problem(409, "errors.booking.timeSlotBooking.overlap", {
        conflict: { id: 59, kind: "BOOKING", start: "2026-08-17T07:30:00Z", end: "2026-08-17T08:30:00Z" },
      }),
    );
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
    );
    renderPage();
    await fillWindow(user);

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toMatchTextContent("booking:bookings.errors.overlapSummary");
    expect(within(alert).getByRole("listitem")).toMatchTextContent(/booking:bookings\.errors\.overlapBooking · 0?9:30/);
    expect(screen.queryByText("booking:bookings.errors.overlap")).not.toBeInTheDocument();
    expect(screen.queryByText("private server detail")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "booking:bookings.form.submit" })).toBeDisabled();
  });

  it("explains a server buffer rejection and lists the booking as within its buffer", async () => {
    const user = userEvent.setup();
    vi.mocked(createBooking).mockRejectedValueOnce(
      problem(409, "errors.booking.timeSlotBooking.buffer", {
        conflict: { id: 60, kind: "MAINTENANCE", start: "2026-08-17T08:00:00Z", end: "2026-08-17T09:00:00Z" },
        bufferBeforeMinutes: 15,
        bufferAfterMinutes: 15,
      }),
    );
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
    );
    renderPage();
    await fillWindow(user);

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    const alert = await screen.findByRole("alert");
    expect(alert).toMatchTextContent("booking:bookings.errors.buffer");
    expect(alert).toMatchTextContent("booking:bookings.errors.bufferSummary");
    expect(alert).not.toMatchTextContent("booking:bookings.errors.overlapSummary");
    expect(within(alert).getByRole("listitem")).toMatchTextContent("booking:bookings.errors.overlapMaintenance");
    expect(screen.getByRole("button", { name: "booking:bookings.form.submit" })).toBeDisabled();
  });

  it("blocks resubmission after a buffer rejection without conflict details", async () => {
    const user = userEvent.setup();
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
      http.post("/api/v2/bookings", () =>
        HttpResponse.json<ApiV2Problem>(
          { title: "Booking request failed", status: 409, code: "errors.booking.timeSlotBooking.buffer" },
          { status: 409 },
        ),
      ),
    );
    renderPage();
    await fillWindow(user);

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(await screen.findByText("booking:bookings.errors.bufferUnknown")).toBeVisible();
    expect(screen.queryByText("booking:bookings.errors.overlap")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "booking:bookings.form.submit" })).toBeDisabled();
  });

  it("keeps the full-page add route booking-only for a sysadmin", async () => {
    const user = userEvent.setup();
    let body: unknown;
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
      http.post("/api/v2/bookings", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(createdBooking, { status: 201 });
      }),
    );
    renderPage(true);

    expect(await screen.findByRole("complementary", { name: "booking:bookings.itemInformation.title" })).toBeVisible();
    expect(screen.queryByRole("group", { name: "booking:bookings.form.type" })).not.toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: "booking:bookings.form.typeBlockout" })).not.toBeInTheDocument();

    await fillWindow(user);
    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(await screen.findByRole("heading", { name: "Calendar destination" })).toBeVisible();
    expect(body).toEqual({
      target: { relationTo: "instruments", value: 123 },
      start: "2026-08-17T07:00:00Z",
      end: "2026-08-17T08:00:00Z",
      purpose: null,
      kind: "BOOKING",
    });
  });

  it("hides the booking type from users who are not sysadmins", async () => {
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
    );
    renderPage();

    expect(await screen.findByRole("complementary", { name: "booking:bookings.itemInformation.title" })).toBeVisible();
    expect(screen.queryByRole("group", { name: "booking:bookings.form.type" })).not.toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: "booking:bookings.form.typeBlockout" })).not.toBeInTheDocument();
  });

  it.each([
    ["errors.booking.timeSlotBooking.maximumDuration", "booking:bookings.errors.maximumDuration"],
    ["errors.booking.timeSlotBooking.window", "booking:bookings.errors.window"],
  ])("maps a server-side %s rejection to accurate localized text", async (code, message) => {
    const user = userEvent.setup();
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
      http.post("/api/v2/bookings", () =>
        HttpResponse.json<ApiV2Problem>(
          { title: "Booking request failed", status: 400, code, detail: "private server detail" },
          { status: 400 },
        ),
      ),
    );
    renderPage();
    await fillWindow(user);

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(await screen.findByText(message)).toBeVisible();
    expect(screen.queryByText("private server detail")).not.toBeInTheDocument();
  });

  it.each([
    ["the problem", 0, { maximumDurationMinutes: 45 }],
    ["the selected item", 120, {}],
  ])("names the maximum duration from %s", async (_source, maxBookingDurationMinutes, body) => {
    const user = userEvent.setup();
    vi.mocked(createBooking).mockRejectedValueOnce(
      problem(400, "errors.booking.timeSlotBooking.maximumDuration", body),
    );
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () =>
        HttpResponse.json(page([{ ...catalogueOption, maxBookingDurationMinutes }])),
      ),
    );
    renderPage();
    await fillWindow(user);

    await user.click(screen.getByRole("button", { name: "booking:bookings.form.submit" }));

    expect(await screen.findByText("booking:bookings.errors.maximumDurationLimit")).toBeVisible();
  });
});

describe("AddBookingPage in English", () => {
  // In cimode the item's record link is labelled by a key while it shows the global ID, so axe's
  // label-content-name-mismatch rule could never pass.
  setupRealAppI18n();

  it("keeps the resolved booking form accessible", async () => {
    server.use(
      oauthTokenHandler(),
      http.get("/api/v2/booking-catalogue", () => HttpResponse.json(page([catalogueOption]))),
    );
    const { queryClient } = renderPage();
    queryClient.setQueryData(getListBookingsQueryKey(), { docs: [] });

    const itemInformation = await screen.findByRole("complementary", { name: "Item information" });
    expect(within(itemInformation).getByRole("link", { name: "Open IN123" })).toBeVisible();
    await expectAccessible(document.body);
  });
});
