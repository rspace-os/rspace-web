import { mapBookingDisplayPreferences } from "@/modules/booking/domain/bookingDisplayPreferences";
import "@/modules/common/styles/index.css";
import { createMemoryHistory, type RouterHistory } from "@tanstack/react-router";
import { cleanup, render } from "@testing-library/react";
import { getResponse, HttpResponse, http } from "msw";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { bookableItemsHandlers } from "../bookable-items/mocks/bookableItemsMocks";
import { collectionResponse, ownBooking } from "../mocks/bookingCalendarFixtures";
import { resetBookingPageRequests } from "../mocks/bookingPagesMocks";
import { institutionBookingPreferences } from "../preferences/bookingPreferencesFixtures";
import { CalendarPageStory } from "./CalendarPage.story";
import { calendar, registerHandlers } from "./calendarPageBrowserTestUtils";

registerHandlers();
let history: RouterHistory;

function show(url: string) {
  history = createMemoryHistory({ initialEntries: [url] });
  render(
    <CalendarPageStory history={history} preferences={mapBookingDisplayPreferences(institutionBookingPreferences)} />,
  );
}

beforeEach(async () => {
  await page.viewport(1440, 1000);
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-08-01T00:00:00Z"));
  resetBookingPageRequests();
  registerHandlers();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

const add = page.getByRole("button", { name: "Add booking for Mass spectrometer" });

async function expectProposal(start: string, end: string) {
  await expect.element(add).toBeEnabled();
  await add.click();
  await expect.element(calendar.bookingDialog.getByLabelText("Start time")).toHaveValue(start);
  await expect.element(calendar.bookingDialog.getByLabelText("End time")).toHaveValue(end);
  await expect.element(calendar.bookingDialog.getByRole("button", { name: "Book", exact: true })).toBeEnabled();
}

test("Add proposes a time that is still ahead", async () => {
  vi.setSystemTime(new Date("2026-08-17T15:00:00Z"));
  worker.use(http.get("/api/v2/bookings", () => HttpResponse.json(collectionResponse([]))));
  show("/booking/calendar?date=2026-08-17");
  await expectProposal("15:01", "16:01");
});

test("Add is unavailable on a past day", async () => {
  vi.setSystemTime(new Date("2026-08-17T15:00:00Z"));
  show("/booking/calendar?date=2026-08-10");
  await expect.element(add).toBeDisabled();
});

test("Add proposes a time outside the buffers around bookings", async () => {
  const booking = {
    ...ownBooking,
    target: { ...ownBooking.target, value: { id: 125, name: "Mass spectrometer", deleted: false }, globalId: "IN125" },
    start: "2026-08-17T08:00:00Z",
    end: "2026-08-17T09:00:00Z",
    timezone: "UTC",
  };
  worker.use(
    http.get(/\/api\/v2\/booking-catalogue(?:\/calendar)?$/, async ({ request }) => {
      const response = await getResponse(
        bookableItemsHandlers(() => {}),
        request,
      );
      const body = (await response?.json()) as { items: object[] };
      const buffers = { bufferBeforeMinutes: 15, bufferAfterMinutes: 15 };
      return HttpResponse.json({ ...body, items: body.items.map((item) => ({ ...item, ...buffers })) });
    }),
    http.get("/api/v2/booking-calendar/events", () => HttpResponse.json(collectionResponse([booking]))),
    http.get("/api/v2/bookings", () =>
      HttpResponse.json(collectionResponse([{ ...booking, cancellationReason: null }])),
    ),
  );
  show("/booking/calendar?date=2026-08-17");
  // The gap between two bookings is one item's buffer after plus its buffer before.
  await expectProposal("09:30", "10:30");
});
