import { mapBookingDisplayPreferences } from "@/modules/booking/domain/bookingDisplayPreferences";
import "@/modules/common/styles/index.css";
import { createMemoryHistory, type RouterHistory } from "@tanstack/react-router";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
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

/** What the browser does when the user returns to the tab after the 30 s stale time. */
function returnToTab() {
  vi.setSystemTime(new Date(Date.now() + 40_000));
  window.dispatchEvent(new Event("visibilitychange"));
}

const purpose = page.getByRole("textbox", { name: "Purpose" });

test("a failed configuration read keeps the open form and offers to read again", async () => {
  let fail = false;
  worker.use(
    http.get("/api/v2/booking-configurations", () => (fail ? new HttpResponse(null, { status: 503 }) : undefined)),
  );
  show("/booking/calendar?date=2026-08-17");
  await calendar.showEventDetails("Confocal microscope").click();
  await calendar.editBooking.click();
  await purpose.fill("Unsaved draft text");
  fail = true;
  returnToTab();
  const retry = page
    .getByRole("dialog")
    .filter({ hasText: "Confocal microscope" })
    .getByRole("button", { name: "Retry" });
  await expect.element(retry).toBeVisible();
  await expect.element(purpose).toHaveValue("Unsaved draft text");
  fail = false;
  await retry.click();
  await expect.element(retry).not.toBeInTheDocument();
  await expect.element(purpose).toHaveValue("Unsaved draft text");
});

test("a new overlapping booking does not collapse the one being edited", async () => {
  const earlier = { ...ownBooking, id: 46, start: "2026-08-17T07:00:00Z", end: "2026-08-17T09:00:00Z" };
  let docs = [earlier, ownBooking];
  worker.use(http.get("/api/v2/booking-calendar/events", () => HttpResponse.json(collectionResponse(docs))));
  show("/booking/calendar?date=2026-08-17&layout=time-grid&view=week");
  const slot = page.getByCSS('[data-event-id="41"]');
  await slot.getByRole("button", { name: "Show details", exact: false }).click();
  await calendar.editBooking.click();
  await purpose.fill("Unsaved draft text");
  docs = [earlier, ownBooking, { ...ownBooking, id: 47, start: "2026-08-17T08:30:00Z", end: "2026-08-17T09:30:00Z" }];
  returnToTab();
  await expect.element(page.getByCSS('[data-event-id="47"]')).toBeInTheDocument();
  await expect.element(purpose).toHaveValue("Unsaved draft text");
});

test("saving works without crypto.randomUUID, as on a plain HTTP page", async () => {
  Object.defineProperty(crypto, "randomUUID", { value: undefined, configurable: true });
  try {
    worker.use(
      http.patch("/api/v2/bookings/41", async ({ request }) =>
        HttpResponse.json({
          ...ownBooking,
          cancellationReason: null,
          ...((await request.json()) as object),
          version: 1,
        }),
      ),
    );
    show("/booking/calendar?date=2026-08-17");
    await calendar.showEventDetails("Confocal microscope").click();
    await calendar.editBooking.click();
    await purpose.fill("Saved text");
    await calendar.inlineSave.click();
    await expect.element(page.getByRole("link", { name: "Focus on calendar" })).toBeVisible();
    await expect.element(calendar.heading).toBeVisible();
  } finally {
    Reflect.deleteProperty(crypto, "randomUUID");
  }
});
