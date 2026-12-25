import { type Locator, page } from "vitest/browser";

export class BookingPreferencesPage {
  readonly heading: Locator = page.getByRole("heading", { name: "Booking preferences" });
  readonly start: Locator = page.getByLabelText("Start time");
  readonly end: Locator = page.getByLabelText("End time");
  readonly custom: Locator = page.getByRole("radio", { name: "Use custom time zone" });
  readonly customTimezone: Locator = page.getByRole("combobox", { name: "Custom time zone" });
  readonly save: Locator = page.getByRole("button", { name: "Save" });
  readonly saved: Locator = page.getByRole("button", { name: "Saved" });
  readonly reset: Locator = page.getByRole("button", { name: "Reset to global defaults" });
  readonly resetComplete: Locator = page.getByText("Global Booking defaults restored.");
}
