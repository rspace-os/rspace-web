import { beforeAll as beforeBookingCatalog } from "vitest";
import appI18n from "@/modules/common/i18n";

beforeBookingCatalog(async () => {
  appI18n.addResourceBundle(
    "en-US",
    "booking",
    (await import("@/modules/common/i18n/locales/en-US/booking.json")).default,
  );
});

import { Temporal } from "@js-temporal/polyfill";
import { describe, expect, it } from "vitest";
import { bookingListDocument } from "@/modules/booking/domain/bookingAgendaFixtures";
import { formatDayDate, formatMinute, formatMinuteWithDayOffset, period } from "./DayTimelineEvent";
import { toTimelineEvent } from "./toTimelineEvent";

describe("DayTimelineEvent formatting", () => {
  it("writes visible dates and times in the app locale", () => {
    expect(formatDayDate("2026-08-17")).toBe("08/17/2026");
    expect(formatMinuteWithDayOffset("2026-08-17", "UTC", 14 * 60 + 5)).toBe("02:05 PM");
  });

  it("keeps the day offset and the clock-change offset", () => {
    expect(formatMinuteWithDayOffset("2026-08-17", "UTC", 25 * 60)).toBe("01:00 AM (+1)");
    expect(formatMinuteWithDayOffset("2026-10-25", "Europe/Berlin", 165)).toBe("02:45 AM +02:00");
    expect(formatMinuteWithDayOffset("2026-10-25", "Europe/Berlin", 225)).toBe("02:45 AM +01:00");
  });

  it("keeps machine-readable times for dateTime attributes", () => {
    expect(formatMinute("2026-08-17", "UTC", 14 * 60 + 5)).toBe("14:05");
  });

  it("keeps the order and the endpoint annotations of a midnight-crossing booking", () => {
    const booking = bookingListDocument({
      start: Temporal.Instant.from("2026-10-24T22:30:00Z"),
      end: Temporal.Instant.from("2026-10-25T01:30:00Z"),
    });
    // Read on the clock-change day: the start falls on the day before, the end after the repeated hour.
    const event = toTimelineEvent(booking, "2026-10-25", "Europe/London");
    const start = formatMinuteWithDayOffset("2026-10-25", "Europe/London", event.startMinute);
    const end = formatMinuteWithDayOffset("2026-10-25", "Europe/London", event.endMinute);
    const text = period(event, "2026-10-25", "Europe/London");

    expect(event.startMinute).toBeLessThan(event.endMinute);
    expect(start).toContain("(-1)");
    expect(end).not.toMatch(/\([+-]1\)/);
    expect(end).toContain("+00:00");
    expect(text.indexOf(start)).toBe(0);
    expect(text.endsWith(end)).toBe(true);
  });
});
