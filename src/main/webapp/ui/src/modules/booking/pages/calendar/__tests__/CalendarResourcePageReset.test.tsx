import "@/__tests__/__mocks__/matchMedia";
import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { afterAll, beforeAll, beforeEach, describe, expect, it, onTestFinished, vi } from "vitest";
import { server } from "@/__tests__/mswServer";
import { bookableItemFixtures } from "../../bookable-items/mocks/bookableItemsMocks";
import { collectionResponse, ownBooking } from "../../mocks/bookingCalendarFixtures";
import {
  restoreCalendarScrollTo,
  setupCalendarBookableItems,
  setupCalendarScrollTo,
  toggleQuickFilter,
} from "./calendarPageTestUtils";
import { renderCalendar } from "./calendarTestHarness";

/** Switch clicks, table `setPage` calls and the remote table query pausing or resuming, in order. */
const timeline = vi.hoisted((): string[] => []);

vi.mock("@/modules/common/table-list/hooks/useTableList", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/modules/common/table-list/hooks/useTableList")>();
  let queryEnabled: boolean | undefined;
  return {
    ...actual,
    useTableList: <TDocument extends Record<string, unknown>>(
      options: Parameters<typeof actual.useTableList<TDocument>>[0],
    ) => {
      // The calendar pauses its resource query on the render that sees a changed filter scope, before the effect.
      const enabled = options.dataSource.type === "remote" ? options.dataSource.enabled !== false : true;
      if (enabled !== queryEnabled) timeline.push(enabled ? "query resumed" : "query paused");
      queryEnabled = enabled;
      const table = actual.useTableList(options);
      return {
        ...table,
        setPage: (page: (typeof table.state)["page"]) => {
          timeline.push(`setPage ${page.pageIndex}`);
          table.setPage(page);
        },
      };
    },
  };
});

function recordSwitchClicks() {
  const start = (event: Event) =>
    event.target instanceof Element && event.target.closest('[role="switch"]') && timeline.push("switch click");
  window.addEventListener("click", start, true);
  onTestFinished(() => window.removeEventListener("click", start, true));
}

beforeAll(() => setupCalendarScrollTo());
beforeEach(() => {
  timeline.length = 0;
  setupCalendarBookableItems();
});
afterAll(() => restoreCalendarScrollTo());

/** Serves 21 resources, one page of 20 and one of 1, and returns the page each catalogue request asked for. */
function serveTwoResourcePages(): number[] {
  const pages: number[] = [];
  const items = Array.from({ length: 21 }, (_, index) => {
    const fixture = bookableItemFixtures[index % bookableItemFixtures.length];
    return {
      configurationId: 100 + index,
      configurationVersion: fixture.configurationVersion,
      targetType: "INSTRUMENT",
      targetId: 1_000 + index,
      globalId: `IN${900 + index}`,
      name: `Paged microscope ${index + 1}`,
      timezone: fixture.timezone,
      slotGranularityMinutes: fixture.slotGranularityMinutes,
      incrementUnit: "MINUTES" as const,
      openingHours: fixture.openingHours,
      bufferBeforeMinutes: fixture.bufferBeforeMinutes,
      bufferAfterMinutes: fixture.bufferAfterMinutes,
      maxBookingDurationMinutes: fixture.maxBookingDurationMinutes,
      allowDoubleBooking: fixture.allowDoubleBooking,
      effectiveRole: fixture.effectiveRole,
      capabilities: fixture.capabilities,
      location: null,
    };
  });
  server.use(
    http.get("/api/v2/booking-calendar/events", () => HttpResponse.json(collectionResponse([ownBooking]))),
    http.get("/api/v2/booking-catalogue/calendar", ({ request }) => {
      const url = new URL(request.url);
      const page = Number(url.searchParams.get("page") ?? "1");
      const pageSize = Number(url.searchParams.get("limit") ?? "20");
      pages.push(page);
      const start = (page - 1) * pageSize;
      return HttpResponse.json({
        items: items.slice(start, start + pageSize),
        page,
        pageSize,
        total: items.length,
        facets: { types: ["INSTRUMENT"] },
      });
    }),
  );
  return pages;
}

async function renderOnSecondResourcePage(user: ReturnType<typeof userEvent.setup>, pages: number[]) {
  await renderCalendar();
  expect(await screen.findByText("Paged microscope 1")).toBeVisible();
  await user.click(screen.getByRole("button", { name: "Next page" }));
  expect(await screen.findByText("Paged microscope 21")).toBeVisible();
  expect(pages.at(-1)).toBe(2);
}

describe("the calendar resource table returns to its first page", () => {
  it.each(["My Bookings", "Owned Items"])("from the handler when the %s quick filter changes", async (filter) => {
    const pages = serveTwoResourcePages();
    const user = userEvent.setup();
    await renderOnSecondResourcePage(user, pages);
    recordSwitchClicks();

    await toggleQuickFilter(user, filter);

    // The handler resets the page before the changed scope renders, so before the filter-scope effect can.
    const clicked = timeline.indexOf("switch click");
    expect(timeline.slice(clicked, clicked + 3)).toEqual(["switch click", "setPage 0", "query paused"]);
    expect(await screen.findByText("Paged microscope 1")).toBeVisible();
    expect(screen.queryByText("Paged microscope 21")).not.toBeInTheDocument();
    await waitFor(() => expect(pages.at(-1)).toBe(1));
  });

  it("when the calendar search changes", async () => {
    const pages = serveTwoResourcePages();
    const user = userEvent.setup();
    await renderOnSecondResourcePage(user, pages);

    await user.type(screen.getByRole("textbox", { name: "Search Calendar" }), "microscope");

    expect(await screen.findByText("Paged microscope 1", {}, { timeout: 3_000 })).toBeVisible();
    expect(screen.queryByText("Paged microscope 21")).not.toBeInTheDocument();
    await waitFor(() => expect(pages.at(-1)).toBe(1));
  });
});
