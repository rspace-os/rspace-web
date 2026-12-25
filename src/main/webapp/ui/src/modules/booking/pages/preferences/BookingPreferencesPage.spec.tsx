import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import type { BookingNotificationPreferences } from "@/modules/common/api/v2/generated/models/bookingNotificationPreferences";
import "@/modules/common/styles/index.css";
import { createMemoryHistory } from "@tanstack/react-router";
import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import type { BookingDisplayPreferences } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferences";
import { bookingPagesHandlers } from "../mocks/bookingPagesMocks";
import { BookingPreferencesPageStory } from "./BookingPreferencesPage.story";
import { inheritedBrowserBookingPreferences } from "./bookingPreferencesFixtures";
import { BookingPreferencesPage } from "./pageObjects/BookingPreferencesPage";

const preferences = new BookingPreferencesPage();
let stored: BookingDisplayPreferences;

function registerHandlers() {
  worker.use(
    ...bookingPagesHandlers(),
    http.get<never, never, BookingDisplayPreferences>("/api/v2/users/me/booking-preferences", () =>
      HttpResponse.json(stored),
    ),
    http.put<never, BookingDisplayPreferencesReplacement, BookingDisplayPreferences | ApiV2Problem>(
      "/api/v2/users/me/booking-preferences",
      async ({ request }) => {
        stored = {
          ...inheritedBrowserBookingPreferences,
          ...(await request.json()),
          overridden: true,
        };
        return HttpResponse.json(stored);
      },
    ),
    http.delete("/api/v2/users/me/booking-preferences", () => {
      stored = inheritedBrowserBookingPreferences;
      return new HttpResponse(null, { status: 204 });
    }),
    http.get<never, never, BookingNotificationPreferences | ApiV2Problem>(
      "/api/v2/users/me/booking-notification-preferences",
      () =>
        HttpResponse.json({
          autoSubscribeOwnedItems: true,
          notifyOwnActions: true,
          notifyOnCreated: true,
          notifyOnCancelled: true,
          emailDelivery: false,
        }),
    ),
  );
}

registerHandlers();

beforeEach(() => {
  stored = inheritedBrowserBookingPreferences;
  registerHandlers();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("Booking display preferences", () => {
  test("associates invalid windows and timezones with fields and clears errors after correction", async () => {
    render(<BookingPreferencesPageStory />);
    await expect.element(preferences.heading).toBeVisible();
    await preferences.start.fill("20:00");
    await preferences.end.fill("18:00");
    await expect.element(preferences.end).toHaveAttribute("aria-invalid", "true");
    await expect
      .element(preferences.end)
      .toHaveAccessibleDescription(
        "12:00 AM means midnight at the end of the day. Choose a valid same-day window and, for Custom, a valid IANA time zone.",
      );
    await expect.element(preferences.save).toBeDisabled();
    await preferences.end.fill("00:00");
    await expect.element(preferences.end).toHaveAttribute("aria-invalid", "false");
    await expect.element(preferences.end).toHaveAccessibleDescription("12:00 AM means midnight at the end of the day.");
    await expect.element(preferences.save).toBeEnabled();
    await preferences.start.fill("");
    await expect.element(preferences.start).toHaveAttribute("aria-invalid", "true");
    await expect
      .element(preferences.start)
      .toHaveAccessibleDescription("Choose a valid same-day window and, for Custom, a valid IANA time zone.");
    await preferences.start.fill("09:00");
    await preferences.custom.click();
    await preferences.customTimezone.fill("Not/A-Timezone");
    await expect.element(preferences.customTimezone).toHaveAttribute("aria-invalid", "true");
    await expect
      .element(preferences.customTimezone)
      .toHaveAccessibleDescription("Choose a valid same-day window and, for Custom, a valid IANA time zone.");
    await expect.element(preferences.save).toBeDisabled();
    await preferences.customTimezone.fill("Europe/Berlin");
    await expect.element(preferences.customTimezone).toHaveAttribute("aria-invalid", "false");
    await expect
      .element(page.getByText("Choose a valid same-day window and, for Custom, a valid IANA time zone."))
      .not.toBeInTheDocument();
    await expect.element(preferences.save).toBeEnabled();
    // Let the disabled-opacity transition finish before measuring contrast.
    await Promise.all(
      preferences.save
        .element()
        .getAnimations()
        .map((animation) => animation.finished),
    );
    await expectNoAxeViolations();
  });

  test("a custom preference survives reload and remains authoritative across Booking routes", async () => {
    vi.setSystemTime(new Date("2026-08-28T16:00:00Z"));
    const browserUrl = window.location.href;
    const first = render(<BookingPreferencesPageStory />);
    await expect.element(preferences.heading).toBeVisible();
    await preferences.start.fill("09:00");
    await preferences.end.fill("17:00");
    await preferences.custom.click();
    await preferences.customTimezone.fill("America/New_York");
    await preferences.save.click();
    await expect.element(preferences.saved).toHaveClass("bg-emerald-600");
    await expect.element(preferences.saved).toBeDisabled();
    expect(stored).toMatchObject({
      availabilityWindowStart: "09:00",
      availabilityWindowEnd: "17:00",
      timezoneMode: "CUSTOM",
      customTimezone: "America/New_York",
      overridden: true,
    });

    first.unmount();
    const history = createMemoryHistory({ initialEntries: ["/booking/preferences"] });
    render(<BookingPreferencesPageStory history={history} />);
    await expect.element(preferences.custom).toBeChecked();
    await expect.element(preferences.customTimezone).toHaveValue("America/New_York");

    history.push("/booking/calendar?date=2026-08-17");
    await expect
      .element(
        page.getByRole("region", {
          name: "24-hour calendar for Confocal microscope on Monday, August 17, 2026 in America/New_York",
          exact: true,
        }),
      )
      .toBeVisible();
    await expect.element(page.getByRole("region", { name: "Resource booking schedule" })).toBeVisible();

    history.push("/booking/all-items");
    await expect.element(page.getByRole("heading", { name: "All items" })).toBeVisible();
    const itemNames = ["Confocal microscope", "Electron microscope", "Mass spectrometer", "Flow cytometer"];
    for (const name of itemNames) {
      await expect.element(page.getByRole("link", { name, exact: true })).toBeVisible();
    }

    history.push("/booking/calendar?layout=availability&date=2026-08-28");
    await expect.element(page.getByRole("heading", { name: "Calendar", exact: true })).toBeVisible();
    await expect.element(page.getByLabelText("Time zone: America/New_York")).not.toBeInTheDocument();
    // Wait for every bar before polling marker positions.
    for (const name of itemNames) {
      await expect.element(page.getByRole("link", { name, exact: true })).toBeVisible();
      await expect
        .element(page.getByRole("img", { name: `${name} availability` }).getByTitle("Current time", { exact: false }))
        .toBeInTheDocument();
    }
    await expect
      .poll(
        () =>
          new Set(
            itemNames.map(
              (name) =>
                page
                  .getByRole("img", { name: `${name} availability` })
                  .getByTitle("Current time", { exact: false })
                  .element().style.left,
            ),
          ),
      )
      .toEqual(new Set(["37.5%"]));
    await expectNoAxeViolations();
    expect(window.location.href).toBe(browserUrl);
  });

  test("keeps the time fields while a typed time passes through midnight", async () => {
    stored = {
      ...inheritedBrowserBookingPreferences,
      availabilityWindowStart: "09:00",
      availabilityWindowEnd: "24:00",
    };
    render(<BookingPreferencesPageStory />);
    await expect.element(preferences.start).toHaveValue("09:00");
    await preferences.start.fill("00:00");
    await expect.element(preferences.start).toBeEnabled();
    await preferences.start.fill("08:00");
    await expect.element(preferences.start).toHaveValue("08:00");
    await expect.element(preferences.end).toHaveValue("00:00");
  });
});
