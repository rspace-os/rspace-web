import { mapBookingDisplayPreferences } from "@/modules/booking/domain/bookingDisplayPreferences";
import "@/modules/common/styles/index.css";
import { createMemoryHistory, type RouterHistory } from "@tanstack/react-router";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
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

const filter = "target.customFields.SF152==BSL-2";
const stored = `calendar-resources.where=${encodeURIComponent(filter)}&calendar-events.where=${encodeURIComponent(filter)}`;
const param = (name: string) => new URLSearchParams(history.location.search).get(name);

function expectFiltersKept() {
  expect(param("calendar-resources.where")).toBe(filter);
  expect(param("calendar-events.where")).toBe(filter);
}

/** Custom field definitions never load, so the page cannot check the filters in the URL. */
async function showWithoutDefinitions(url: string) {
  worker.use(http.get("/api/v2/instruments/fields/customFields", () => new HttpResponse(null, { status: 503 })));
  show(url);
  await expect.element(page.getByRole("button", { name: "Retry" }).first()).toBeVisible();
}

test("a search keeps filters that could not be checked", async () => {
  await showWithoutDefinitions(`/booking/calendar?date=2026-08-17&${stored}`);
  await calendar.search.fill("microscope");
  await expect.poll(() => param("calendar-resources.q")).toBe("microscope");
  expectFiltersKept();
});

test.each(["My Bookings", "Owned Items"] as const)("the %s switch does not replace them", async (name) => {
  await showWithoutDefinitions(`/booking/calendar?date=2026-08-17&${stored}`);
  await calendar.toggleQuickFilter(name);
  expectFiltersKept();
});

test("changing the date or the layout in Availability keeps them", async () => {
  await showWithoutDefinitions(`/booking/calendar?layout=availability&date=2026-08-17&${stored}`);
  await calendar.next.click();
  await expect.poll(() => param("date")).toBe("2026-08-18");
  expectFiltersKept();
  await calendar.chooseView("By Item");
  await expect.poll(() => param("layout")).toBe("resources");
  expectFiltersKept();
});
