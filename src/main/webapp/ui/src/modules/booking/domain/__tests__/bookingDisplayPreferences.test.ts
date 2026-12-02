import { Temporal } from "@js-temporal/polyfill";
import { HttpResponse, http } from "msw";
import * as v from "valibot";
import { describe, expect, it } from "vitest";
import { server } from "@/__tests__/mswServer";
import { getMyBookingPreferences } from "@/modules/common/api/v2/generated/users/users";
import {
  BookingDisplayPreferencesFormSchema,
  bookingTimeZoneOptions,
  mapBookingDisplayPreferences,
  minuteOfDay,
  resolveBookingDisplayPreferences,
  todayInTimeZone,
} from "../bookingDisplayPreferences";

const inherited = {
  availabilityWindowStart: "08:00",
  availabilityWindowEnd: "18:00",
  timezoneMode: "BROWSER" as const,
  customTimezone: null,
  timeFormat: "AUTOMATIC" as const,
  institutionTimezone: "Europe/Berlin",
  overridden: false,
};

const readDocument = async () => mapBookingDisplayPreferences(await getMyBookingPreferences());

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

  it("reads the time format and rejects unknown ones", async () => {
    let document: object = inherited;
    server.use(http.get("/api/v2/users/me/booking-preferences", () => HttpResponse.json(document)));

    const automatic = await readDocument();
    expect(automatic.timeFormat).toBe("AUTOMATIC");
    expect(resolveBookingDisplayPreferences(automatic).timeFormat).toBe("AUTOMATIC");

    document = { ...inherited, timeFormat: "H24" };
    expect(resolveBookingDisplayPreferences(await readDocument()).timeFormat).toBe("H24");

    document = { ...inherited, timeFormat: "SOMETIMES" };
    await expect(readDocument()).rejects.toThrow();
  });
});

describe("BookingDisplayPreferencesFormSchema", () => {
  const replacement = {
    availabilityWindowStart: "08:00",
    availabilityWindowEnd: "18:00",
    timezoneMode: "BROWSER" as const,
    customTimezone: null,
    timeFormat: "AUTOMATIC" as const,
  };

  it.each([
    ["an inherited replacement", {}],
    ["a window ending at midnight", { availabilityWindowEnd: "24:00" }],
    ["a valid custom time zone", { timezoneMode: "CUSTOM", customTimezone: "America/New_York" }],
  ] as const)("accepts %s", (_name, change) => {
    expect(v.is(BookingDisplayPreferencesFormSchema, { ...replacement, ...change })).toBe(true);
  });

  it.each([
    ["an undefined custom time zone", { customTimezone: undefined }],
    ["a missing time format", { timeFormat: undefined }],
    ["a window that ends before it starts", { availabilityWindowStart: "18:00", availabilityWindowEnd: "08:00" }],
    ["an empty window", { availabilityWindowStart: "08:00", availabilityWindowEnd: "08:00" }],
    ["a start outside the opening-hours format", { availabilityWindowStart: "8:00" }],
    ["a custom mode without a time zone", { timezoneMode: "CUSTOM", customTimezone: null }],
    ["an unknown custom time zone", { timezoneMode: "CUSTOM", customTimezone: "Mars/Olympus" }],
    ["a time zone outside custom mode", { customTimezone: "America/New_York" }],
  ] as const)("rejects %s", (_name, change) => {
    expect(v.is(BookingDisplayPreferencesFormSchema, { ...replacement, ...change })).toBe(false);
  });
});
