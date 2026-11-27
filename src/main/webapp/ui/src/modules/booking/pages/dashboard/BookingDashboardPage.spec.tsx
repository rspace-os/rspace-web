import { apiV2TokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { mapBookingDisplayPreferences } from "@/modules/booking/domain/bookingDisplayPreferences";
import { getListBookingsQueryKey } from "@/modules/common/api/v2/generated/bookings/bookings";
import { getGetCurrentUserQueryKey } from "@/modules/common/api/v2/generated/users/users";
import "@/modules/common/styles/index.css";
import { QueryClient } from "@tanstack/react-query";
import { createMemoryHistory, type RouterHistory } from "@tanstack/react-router";
import { act, cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { page, userEvent } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { currentUser } from "@/__tests__/helpers/currentUserFixture";
import { withViewport } from "@/__tests__/pageObjects/viewport";
import { institutionBookingPreferences } from "@/modules/booking/pages/preferences/bookingPreferencesFixtures";
import { BookingDashboardPageStory } from "./BookingDashboardPage.story";
import {
  bookingDashboardHandlers,
  bookingTarget,
  collectionResponse,
  dashboardBookingFixture,
  dashboardBookings,
} from "./mocks/bookingDashboardMocks";
import { BookingDashboardPageObject } from "./pageObjects/BookingDashboardPage";

const dashboard = new BookingDashboardPageObject();
let history: RouterHistory;
let browserUrl: string;
let requests: URL[];

function registerHandlers(options: Parameters<typeof bookingDashboardHandlers>[0] = {}): void {
  worker.use(
    ...bookingDashboardHandlers({
      ...options,
      onRequest: (url) => requests.push(url),
    }),
  );
}

async function closePopup(): Promise<void> {
  await userEvent.keyboard("{Escape}");
  await expect.element(dashboard.popup).not.toBeInTheDocument();
}

beforeEach(() => {
  worker.use(apiV2TokenHandler());
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-08-18T00:30:00Z"));
  history = createMemoryHistory({ initialEntries: ["/booking"] });
  browserUrl = window.location.href;
  requests = [];
  registerHandlers();
});

afterEach(() => {
  cleanup();
  expect(window.location.href).toBe(browserUrl);
  vi.useRealTimers();
});

describe("Booking dashboard", () => {
  test("shows quick actions and the first five upcoming bookings", async () => {
    render(<BookingDashboardPageStory history={history} />);

    await expect.element(dashboard.heading).toBeVisible();
    await expect
      .element(dashboard.quickAction("Calendar"))
      .toHaveAttribute("href", "/booking/calendar?date=2026-08-18");
    await expect
      .element(dashboard.quickAction("Find an instrument"))
      .toHaveAttribute("href", "/booking/all-items?date=2026-08-18");
    await expect
      .element(dashboard.quickAction("My Bookings"))
      .toHaveAttribute("href", "/booking/my-bookings?period=upcoming");
    await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
    await expect.element(dashboard.upcomingInstrument("Instrument 104")).toBeVisible();
    await expect.element(dashboard.upcomingInstrument("Instrument 200")).not.toBeInTheDocument();
    await expect.element(dashboard.upcomingViewAll).toHaveAttribute("href", "/booking/my-bookings?period=upcoming");
    await dashboard.upcomingInstrument("Instrument 100").click();
    await expect
      .element(dashboard.upcomingDetailsLink("Instrument 100"))
      .toHaveAttribute("href", "/booking/calendar/bookings/100");
  });

  test("keeps agenda expansion across a delayed minute refresh and error, then prunes a removed booking", async () => {
    vi.setSystemTime(new Date("2026-08-18T00:30:00.000Z"));
    let triggerMinute: (() => void) | undefined;
    const realSetTimeout = globalThis.setTimeout;
    const heldMinuteTimeouts: ReturnType<typeof setTimeout>[] = [];
    const timerSpy = vi.spyOn(globalThis, "setTimeout").mockImplementation((handler, delay, ...args) => {
      if (typeof handler === "function" && delay !== undefined && delay > 50_000 && delay <= 60_000) {
        // Hold the hook's scheduled callback until the booking is open.
        triggerMinute = () => handler(...args);
        const heldTimeout = realSetTimeout(() => {}, 60 * 60 * 1000);
        heldMinuteTimeouts.push(heldTimeout);
        return heldTimeout;
      }
      return realSetTimeout(handler, delay, ...args);
    });
    registerHandlers({ docs: [dashboardBookingFixture(100, 18)] });

    let releaseDelayedResponse: () => void = () => {};
    const delayedResponse = new Promise<void>((resolve) => {
      releaseDelayedResponse = resolve;
    });
    const expandedBooking = dashboardBookingFixture(100, 18);
    const replacementBooking = dashboardBookingFixture(101, 18);
    let upcomingAttempt = 0;
    worker.use(
      http.get("/api/v2/bookings", async ({ request }) => {
        const url = new URL(request.url);
        requests.push(url);
        if (url.searchParams.get("limit") !== "5") {
          return HttpResponse.json(collectionResponse(dashboardBookings, { limit: 100 }));
        }

        upcomingAttempt += 1;
        if (upcomingAttempt === 1) {
          return HttpResponse.json(collectionResponse([expandedBooking], { limit: 5 }));
        }
        if (upcomingAttempt === 2) {
          await delayedResponse;
          return HttpResponse.json(collectionResponse([expandedBooking], { limit: 5 }));
        }
        if (upcomingAttempt === 3) return new HttpResponse(null, { status: 503 });
        if (upcomingAttempt === 4) {
          return HttpResponse.json(collectionResponse([expandedBooking], { limit: 5 }));
        }
        if (upcomingAttempt === 5) {
          return HttpResponse.json(collectionResponse([replacementBooking], { limit: 5 }));
        }
        return HttpResponse.json(collectionResponse([expandedBooking], { limit: 5 }));
      }),
    );

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    try {
      render(<BookingDashboardPageStory history={history} queryClient={queryClient} />);
      await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
      await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
      await dashboard.upcomingInstrument("Instrument 100").click();
      await expect.element(dashboard.upcomingDetailsLink("Instrument 100")).toBeVisible();

      expect(triggerMinute).toBeDefined();
      vi.setSystemTime(new Date("2026-08-18T00:31:00.100Z"));
      act(() => triggerMinute?.());
      await expect.poll(() => upcomingAttempt).toBe(2);
      await expect.element(dashboard.upcomingLoading).not.toBeInTheDocument();
      await expect.element(dashboard.upcomingDetailsLink("Instrument 100")).toBeVisible();

      releaseDelayedResponse();
      await expect.poll(() => queryClient.isFetching()).toBe(0);
      await expect.element(dashboard.upcomingDetailsLink("Instrument 100")).toBeVisible();

      await queryClient.invalidateQueries({ queryKey: getListBookingsQueryKey() });
      await expect.element(dashboard.upcomingError).toBeVisible();
      await dashboard.upcomingRetry.click();
      await expect.element(dashboard.upcomingDetailsLink("Instrument 100")).toBeVisible();

      await queryClient.invalidateQueries({ queryKey: getListBookingsQueryKey() });
      await expect.element(dashboard.upcomingInstrument("Instrument 101")).toBeVisible();
      await expect.element(dashboard.upcomingInstrument("Instrument 101")).toBeVisible();
      await expect.element(dashboard.upcomingInstrument("Instrument 100")).not.toBeInTheDocument();
      await expect
        .poll(() => dashboard.upcomingInstrument("Instrument 101").element().parentElement?.hasAttribute("open"))
        .toBe(false);

      await queryClient.invalidateQueries({ queryKey: getListBookingsQueryKey() });
      await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
      await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
      await expect
        .poll(() => dashboard.upcomingInstrument("Instrument 100").element().parentElement?.hasAttribute("open"))
        .toBe(false);
    } finally {
      releaseDelayedResponse();
      timerSpy.mockRestore();
      heldMinuteTimeouts.forEach(clearTimeout);
    }
  });

  test("resets expanded bookings when the requester changes", async () => {
    registerHandlers();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<BookingDashboardPageStory history={history} queryClient={queryClient} />);

    await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
    await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
    await dashboard.upcomingInstrument("Instrument 100").click();
    await expect.element(dashboard.upcomingDetailsLink("Instrument 100")).toBeVisible();

    queryClient.setQueryData(getGetCurrentUserQueryKey(), { ...currentUser, id: currentUser.id + 1 });
    await expect
      .poll(() =>
        requests.some((url) => url.searchParams.get("where")?.includes(`requester.value==${currentUser.id + 1};`)),
      )
      .toBe(true);
    await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
    await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
    await expect
      .poll(() => dashboard.upcomingInstrument("Instrument 100").element().parentElement?.hasAttribute("open"))
      .toBe(false);
    await expect
      .poll(() =>
        requests.some((url) => url.searchParams.get("where")?.includes(`requester.value==${currentUser.id + 1};`)),
      )
      .toBe(true);
  });

  test("rejects an upcoming response that exposes busy-booking private details", async () => {
    const fullBooking = dashboardBookingFixture(700, 18, {
      target: bookingTarget(700, "Private full booking"),
      purpose: "Private purpose",
    });
    const busyBooking = dashboardBookingFixture(701, 18, {
      target: bookingTarget(701, "Private busy booking"),
      privacy: "busy",
      purpose: "Must stay hidden",
      canViewConfiguration: false,
    });
    registerHandlers({ docs: [fullBooking, busyBooking] });
    render(<BookingDashboardPageStory history={history} />);

    await expect.element(dashboard.upcomingError).toBeVisible();
    await expect.element(dashboard.upcomingInstrument("Private busy booking")).not.toBeInTheDocument();
    await expect.element(dashboard.upcomingPurpose("Must stay hidden")).not.toBeInTheDocument();
  });

  test("updates today's links and calendar highlight after midnight", async () => {
    // expect.element advances the faked Date by its 50 ms interval on every retry, so start a full
    // minute before midnight and fire the hook's minute timer explicitly instead of racing it.
    vi.setSystemTime(new Date("2026-08-18T23:59:00.000Z"));
    let triggerMinute: (() => void) | undefined;
    const realSetTimeout = globalThis.setTimeout;
    const heldMinuteTimeouts: ReturnType<typeof setTimeout>[] = [];
    const timerSpy = vi.spyOn(globalThis, "setTimeout").mockImplementation((handler, delay, ...args) => {
      if (typeof handler === "function" && delay !== undefined && delay > 50_000 && delay <= 60_000) {
        triggerMinute = () => handler(...args);
        const heldTimeout = realSetTimeout(() => {}, 60 * 60 * 1000);
        heldMinuteTimeouts.push(heldTimeout);
        return heldTimeout;
      }
      return realSetTimeout(handler, delay, ...args);
    });
    try {
      render(
        <BookingDashboardPageStory
          history={history}
          preferences={mapBookingDisplayPreferences(institutionBookingPreferences)}
        />,
      );

      await expect
        .element(dashboard.quickAction("Calendar"))
        .toHaveAttribute("href", "/booking/calendar?date=2026-08-18");
      await expect.element(dashboard.calendarDay("Tuesday, August 18, 2026")).toBeVisible();
      await expect
        .poll(() => dashboard.calendarDay("Tuesday, August 18, 2026").element().closest("[data-today=true]"))
        .not.toBeNull();

      expect(triggerMinute).toBeDefined();
      vi.setSystemTime(new Date("2026-08-19T00:00:00.100Z"));
      act(() => triggerMinute?.());
      await expect
        .element(dashboard.quickAction("Calendar"))
        .toHaveAttribute("href", "/booking/calendar?date=2026-08-19");
      await expect
        .poll(() => dashboard.calendarDay("Wednesday, August 19, 2026").element().closest("[data-today=true]"))
        .not.toBeNull();
    } finally {
      timerSpy.mockRestore();
      heldMinuteTimeouts.forEach(clearTimeout);
    }
  });

  test("provides localized calendar navigation and unbooked-day labels", async () => {
    render(<BookingDashboardPageStory history={history} />);

    await expect.element(page.getByRole("button", { name: "Go to previous month", exact: true })).toBeVisible();
    await expect.element(page.getByRole("button", { name: "Go to next month", exact: true })).toBeVisible();
    await expect.element(page.getByRole("button", { name: "Monday, August 17, 2026", exact: true })).toBeVisible();
  });

  test("caps the 99 and 100 booking badges without changing accessible counts", async () => {
    render(<BookingDashboardPageStory history={history} />);

    const day99 = dashboard.calendarDay("Friday, August 21, 2026");
    const day100 = dashboard.calendarDay("Saturday, August 22, 2026");
    await expect.element(day99).toHaveAccessibleName("Friday, August 21, 2026: you have 99 confirmed bookings");
    await expect.element(day100).toHaveAccessibleName("Saturday, August 22, 2026: you have 100 confirmed bookings");
    await expect.element(day99.getByText("99", { exact: true })).toBeVisible();
    await expect.element(day100.getByText("99+", { exact: true })).toBeVisible();
  });

  test("pages days with five, six, and twelve bookings without another request", async () => {
    render(<BookingDashboardPageStory history={history} />);

    await expect.element(dashboard.calendarDay("Tuesday, August 18, 2026")).toBeVisible();
    dashboard.calendarDay("Tuesday, August 18, 2026").element().focus();
    await userEvent.keyboard("{Enter}");
    await expect.element(dashboard.popup).toBeVisible();
    await expect.element(dashboard.previous).not.toBeInTheDocument();
    await expect.element(dashboard.next).not.toBeInTheDocument();
    await closePopup();

    await expect.element(dashboard.calendarDay("Wednesday, August 19, 2026")).toBeVisible();
    dashboard.calendarDay("Wednesday, August 19, 2026").element().focus();
    await userEvent.keyboard("{Enter}");
    await expect.element(dashboard.range).toHaveTextContent("1–5 of 6");
    await expect.element(dashboard.previous).toBeDisabled();
    await expect.element(dashboard.next).toBeEnabled();
    const requestCount = requests.length;
    await dashboard.next.click();
    await expect.element(dashboard.range).toHaveTextContent("6–6 of 6");
    await expect.element(dashboard.previous).toBeEnabled();
    await expect.element(dashboard.next).toBeDisabled();
    await expect.poll(() => requests.length).toBe(requestCount);
    await closePopup();

    await expect.element(dashboard.calendarDay("Thursday, August 20, 2026")).toBeVisible();
    dashboard.calendarDay("Thursday, August 20, 2026").element().focus();
    await userEvent.keyboard("{Enter}");
    await expect.element(dashboard.range).toHaveTextContent("1–5 of 12");
    const pagerTop = () => dashboard.next.element().getBoundingClientRect().top;
    const fullPagePagerTop = pagerTop();
    await dashboard.next.click();
    await expect.element(dashboard.range).toHaveTextContent("6–10 of 12");
    await dashboard.next.click();
    await expect.element(dashboard.range).toHaveTextContent("11–12 of 12");
    // The two-booking last page keeps a full page's height, so the pager stays under the pointer.
    expect(Math.abs(pagerTop() - fullPagePagerTop)).toBeLessThanOrEqual(1);
    await expect.element(dashboard.next).toBeDisabled();
    await expect.element(dashboard.previous).toBeEnabled();
    expect(dashboard.popup.getByRole("button").all()).toHaveLength(2);
  });

  test("keeps busy bookings private while full bookings retain purpose and details", async () => {
    render(<BookingDashboardPageStory history={history} />);

    await dashboard.calendarDay("Sunday, August 23, 2026").click();
    // WebKit reports descendants of a closed details element as hidden, even
    // inside its visible summary. Assert on the disclosure itself.
    await expect.element(dashboard.summaryDisclosure("Private full booking")).toBeVisible();
    await expect
      .element(dashboard.summaryDisclosure("Private full booking"))
      .toMatchTextContent("Private full booking");
    await expect.element(dashboard.summary("Private busy booking")).toBeVisible();
    await dashboard.summaryDisclosure("Private full booking").click();
    await expect.element(dashboard.popup.getByText("Private purpose", { exact: true })).toBeVisible();
    await expect
      .element(dashboard.popup.getByRole("link", { name: "Details", exact: true }))
      .toHaveAttribute("href", "/booking/calendar/bookings/700");
    await expect.element(dashboard.popup.getByText("Purpose 701", { exact: true })).not.toBeInTheDocument();
    await expect.poll(() => dashboard.popup.getByRole("link", { name: "Details", exact: true }).all().length).toBe(1);
  });

  test("keeps the calendar available when upcoming bookings fail", async () => {
    registerHandlers({ error: "upcoming" });
    render(<BookingDashboardPageStory history={history} />);

    await expect.element(dashboard.upcomingError).toBeVisible();
    await expect.element(dashboard.calendarDay("Friday, August 21, 2026")).toBeVisible();
  });

  test("keeps a retained booking visible without exposing its redacted target", async () => {
    registerHandlers({
      docs: [
        ...dashboardBookings,
        dashboardBookingFixture(702, 24, {
          target: null,
          timezone: null,
          canViewConfiguration: false,
          canEdit: false,
          canCancel: false,
          purpose: "Retained purpose",
        }),
      ],
    });
    render(<BookingDashboardPageStory history={history} />);

    await dashboard.calendarDay("Monday, August 24, 2026").click();
    await expect.element(dashboard.summaryDisclosure("Unknown item")).toBeVisible();
    await dashboard.summaryDisclosure("Unknown item").click();
    await expect.element(dashboard.popup.getByText("Retained purpose", { exact: true })).toBeVisible();
    await expect
      .element(dashboard.popup.getByRole("link", { name: "Details", exact: true }))
      .toHaveAttribute("href", "/booking/calendar/bookings/702");
  });

  test("keeps upcoming bookings available when the calendar fails", async () => {
    registerHandlers({ error: "monthly" });
    render(<BookingDashboardPageStory history={history} />);

    await expect.element(dashboard.upcomingInstrument("Instrument 100")).toBeVisible();
    await expect.element(dashboard.calendarError).toBeVisible();
  });

  test("leaves one popup open while hovering between booked days", async () => {
    render(<BookingDashboardPageStory history={history} />);

    await dashboard.calendarDay("Friday, August 21, 2026").hover();
    await expect.element(dashboard.popup).toBeVisible();
    await dashboard.calendarDay("Saturday, August 22, 2026").hover();
    await expect.element(dashboard.popup).toBeVisible();
    expect(page.getByRole("dialog").all()).toHaveLength(1);
  });

  test.each(["{Enter}", "{Space}"])(
    "opens a booked day with %s after arrow navigation and restores focus",
    async (key) => {
      render(<BookingDashboardPageStory history={history} />);

      const day18 = dashboard.calendarDay("Tuesday, August 18, 2026");
      const day19 = dashboard.calendarDay("Wednesday, August 19, 2026");
      await expect.element(day18).toBeVisible();
      await expect.element(day19).toBeVisible();
      // The preceding hover test leaves the physical pointer over a booked day.
      await dashboard.heading.hover();
      await closePopup();
      day18.element().focus();
      await expect.element(day18).toHaveFocus();
      await userEvent.keyboard("{ArrowRight}");
      await expect.element(day19).toHaveFocus();
      await userEvent.keyboard(key);
      await expect.element(dashboard.popup).toBeVisible();
      await expect.element(dashboard.popup).toHaveFocus();
      await userEvent.keyboard("{Escape}");
      await expect.element(dashboard.popup).not.toBeInTheDocument();
      expect(document.activeElement).toBe(day19.element());
    },
  );

  test.each(["{Enter}", "{Space}"])("keeps a hover-opened day open with %s and moves focus into it", async (key) => {
    render(<BookingDashboardPageStory history={history} />);

    const day18 = dashboard.calendarDay("Tuesday, August 18, 2026");
    const day19 = dashboard.calendarDay("Wednesday, August 19, 2026");
    await expect.element(day19).toBeVisible();
    await day19.hover();
    await expect.element(dashboard.popup).toHaveAccessibleName("Wednesday, August 19, 2026");
    // Base UI keeps a hover-opened popover open for a click in its first 500 ms and toggles it closed
    // after that. A keyboard user presses the key later, so wait out that window.
    await new Promise((resolve) => setTimeout(resolve, 600));
    day18.element().focus();
    await userEvent.keyboard("{ArrowRight}");
    await expect.element(day19).toHaveFocus();
    await userEvent.keyboard(key);
    await expect.element(dashboard.popup).toHaveFocus();
    await expect.element(dashboard.popup).toHaveAccessibleName("Wednesday, August 19, 2026");
    await userEvent.keyboard("{Escape}");
    await expect.element(dashboard.popup).not.toBeInTheDocument();
    await expect.element(day19).toHaveFocus();
  });

  test("keeps the mobile popup in the viewport and the pager in a stable position", async () => {
    await withViewport(
      320,
      async () => {
        registerHandlers({
          docs: dashboardBookings.map((booking) =>
            booking.id >= 200 && booking.id < 205 && booking.target
              ? {
                  ...booking,
                  target: {
                    ...booking.target,
                    value: {
                      ...booking.target.value,
                      name: `Instrument ${booking.id} with a deliberately long name that must not move the pager`,
                    },
                  },
                }
              : booking,
          ),
        });
        render(<BookingDashboardPageStory history={history} />);
        await dashboard.calendarDay("Wednesday, August 19, 2026").click();
        await expect.element(dashboard.popup).toBeVisible();
        const firstPagerTop = dashboard.next.element().getBoundingClientRect().top;
        await dashboard.next.click();
        await expect.element(dashboard.range).toHaveTextContent("6–6 of 6");
        const secondPagerTop = dashboard.next.element().getBoundingClientRect().top;
        expect(Math.abs(secondPagerTop - firstPagerTop)).toBeLessThanOrEqual(1);

        await closePopup();
        await dashboard.calendarDay("Saturday, August 22, 2026").click();
        await expect.element(dashboard.popup).toBeVisible();
        const popupBox = dashboard.popup.element().getBoundingClientRect();
        expect(popupBox.left).toBeGreaterThanOrEqual(0);
        expect(popupBox.right).toBeLessThanOrEqual(320);
      },
      800,
    );
  });

  test("keeps focus on the month button so it can be pressed again", async () => {
    render(<BookingDashboardPageStory history={history} />);
    const next = dashboard.calendar.getByRole("button", { name: "next month", exact: false });
    await expect.element(next).toBeVisible();
    (next.element() as HTMLElement).focus();
    await userEvent.keyboard("{Enter}");
    await expect.element(dashboard.calendar.getByText("September 2026", { exact: true })).toBeVisible();
    await expect.element(next).toHaveFocus();
    await userEvent.keyboard("{Enter}");
    await expect.element(dashboard.calendar.getByText("October 2026", { exact: true })).toBeVisible();
  });
});
