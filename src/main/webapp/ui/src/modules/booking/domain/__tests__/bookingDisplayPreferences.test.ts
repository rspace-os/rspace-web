import { Temporal } from "@js-temporal/polyfill";
import { describe, expect, it } from "vitest";
import {
  bookingTimeZoneOptions,
  minuteOfDay,
  resolveBookingDisplayPreferences,
  todayInTimeZone,
} from "../bookingDisplayPreferences";

const inherited = {
  availabilityWindowStart: "08:00",
  availabilityWindowEnd: "18:00",
  timezoneMode: "BROWSER" as const,
  customTimezone: null,
  institutionTimezone: "Europe/Berlin",
  overridden: false,
};

describe("Booking display preferences", () => {
  it("resolves browser, institution, and custom modes from one document shape", () => {
    expect(resolveBookingDisplayPreferences(inherited, "Pacific/Auckland")).toMatchObject({
      timeZone: "Pacific/Auckland",
      availabilityWindow: { startMinute: 480, endMinute: 1080 },
    });
    expect(
      resolveBookingDisplayPreferences({ ...inherited, timezoneMode: "INSTITUTION" }, "Pacific/Auckland"),
    ).toMatchObject({ timeZone: "Europe/Berlin" });
    expect(
      resolveBookingDisplayPreferences(
        { ...inherited, timezoneMode: "CUSTOM", customTimezone: "America/New_York", overridden: true },
        "Pacific/Auckland",
      ),
    ).toMatchObject({ timeZone: "America/New_York", overridden: true });
  });

  it("falls back to the institution zone when browser detection is missing or invalid", () => {
    expect(resolveBookingDisplayPreferences(inherited, null).timeZone).toBe("Europe/Berlin");
    expect(resolveBookingDisplayPreferences(inherited, "Not/A_Zone").timeZone).toBe("Europe/Berlin");
  });

  it("supports 24:00 and computes today in an explicit zone", () => {
    expect(minuteOfDay("24:00")).toBe(1440);
    expect(todayInTimeZone("Pacific/Auckland", Temporal.Instant.from("2026-08-28T12:30:00Z"))).toBe("2026-08-29");
    expect(todayInTimeZone("America/New_York", Temporal.Instant.from("2026-08-28T02:30:00Z"))).toBe("2026-08-27");
  });

  it("always includes required timezone identifiers in the options", () => {
    expect(bookingTimeZoneOptions("Etc/GMT+1", "Pacific/Auckland", "America/New_York")).toEqual(
      expect.arrayContaining(["UTC", "Etc/GMT+1", "Pacific/Auckland", "America/New_York"]),
    );
  });
});
