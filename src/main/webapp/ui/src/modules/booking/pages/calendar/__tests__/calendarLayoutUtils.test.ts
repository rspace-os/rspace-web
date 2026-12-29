import { Temporal } from "@js-temporal/polyfill";
import { describe, expect, it, vi } from "vitest";
import { toTimelineEvent } from "@/modules/booking/components/toTimelineEvent";
import { type TimelinePolicy, timelinePolicy } from "@/modules/booking/creation/timelineRange";
import type { IncrementUnit } from "@/modules/booking/domain/bookingIncrement";
import { ALWAYS_OPEN } from "@/modules/booking/domain/bookingOpeningHours";
import { ownBooking } from "../../mocks/bookingCalendarFixtures";
import { nextFreeRange, scrollCalendarWithArrowKeys, shiftDate, startOfWeek } from "../calendarLayoutUtils";

describe("calendar date layout", () => {
  it("keeps a retained booking while omitting its redacted target", () => {
    const event = toTimelineEvent(
      { ...ownBooking, target: null, timezone: null, canEdit: false, canViewConfiguration: false },
      "2026-08-17",
      "UTC",
    );

    expect(event).toMatchObject({
      kind: "booking",
      privacy: "full",
      title: "common:values.unknownItem",
      item: { name: "common:values.unknownItem", globalId: null },
      canEdit: false,
    });
  });

  it("starts weeks on the given ISO weekday", () => {
    expect(startOfWeek("2026-03-29", 1)).toBe("2026-03-23");
    expect(startOfWeek("2026-03-30", 1)).toBe("2026-03-30");
    expect(startOfWeek("2026-03-28", 7)).toBe("2026-03-22");
    expect(startOfWeek("2026-03-29", 7)).toBe("2026-03-29");
  });

  it("shifts months from the first day across year boundaries", () => {
    expect(shiftDate("2026-03-29", "month", -1)).toBe("2026-02-01");
    expect(shiftDate("2026-01-31", "month", -1)).toBe("2025-12-01");
  });
});

function policy(slotGranularityMinutes: number, { timezone = "UTC", incrementUnit = "MINUTES" as IncrementUnit } = {}) {
  return timelinePolicy({
    timezone,
    slotGranularityMinutes,
    incrementUnit,

    ...ALWAYS_OPEN,
    maxBookingDurationMinutes: 0,
  });
}

describe("nextFreeRange", () => {
  const propose = (
    date: string,
    timezone: string,
    startWindow: number,
    endWindow: number,
    rules: TimelinePolicy,
    unavailable: Parameters<typeof nextFreeRange>[5] = [],
    now = "2026-10-01T00:00:00Z",
  ) => nextFreeRange(date, timezone, startWindow, endWindow, rules, unavailable, Temporal.Instant.from(now));

  it("starts after the current minute, and never on a past day", () => {
    const at = (now: string, rules = policy(15)) => propose("2026-10-05", "UTC", 480, 1080, rules, [], now);
    expect(at("2026-10-05T15:00:20Z")).toEqual({ startMinute: 901, endMinute: 961 });
    expect(at("2026-10-05T18:00:00Z")).toBeUndefined();
    expect(at("2026-10-06T00:00:00Z")).toBeUndefined();
    const days = policy(1440, { incrementUnit: "DAYS" });
    expect(at("2026-10-05T15:00:00Z", days)?.startMinute ?? 901).toBeGreaterThan(900);
  });

  it("fits whole increments to a 30-minute opening", () => {
    const closed = [
      { startMinute: 0, endMinute: 10 * 60 },
      { startMinute: 10 * 60 + 30, endMinute: 24 * 60 },
    ];
    expect(propose("2026-10-05", "UTC", 8 * 60, 18 * 60, policy(15), closed)).toEqual({
      startMinute: 10 * 60,
      endMinute: 10 * 60 + 30,
    });
  });

  it("does not propose a slot on a wholly closed day", () => {
    expect(
      propose("2026-10-05", "UTC", 0, 24 * 60, policy(15), [{ startMinute: 0, endMinute: 24 * 60 }]),
    ).toBeUndefined();
  });

  it("fits a short window from its first free minute and respects the item maximum", () => {
    expect(propose("2026-10-05", "UTC", 607, 640, policy(15))).toEqual({
      startMinute: 607,
      endMinute: 637,
    });
    expect(propose("2026-10-05", "UTC", 600, 1080, { ...policy(15), maxBookingDurationMinutes: 30 })).toEqual({
      startMinute: 600,
      endMinute: 630,
    });
  });

  it("proposes a whole number of increments from the first free minute", () => {
    expect(propose("2026-10-05", "UTC", 600, 1080, policy(120))).toEqual({
      startMinute: 600,
      endMinute: 720,
    });
    expect(propose("2026-10-05", "UTC", 600, 1080, policy(45))).toEqual({ startMinute: 600, endMinute: 690 });
  });
  it("starts a proposal at the window start", () => {
    expect(propose("2026-10-05", "UTC", 607, 1080, policy(45, {}))).toEqual({
      startMinute: 607,
      endMinute: 697,
    });
  });
  it("extends a Day proposal past the displayed day at the same local time", () => {
    // 5 October 2026 has 24 hours in UTC, so a two-day proposal is 2880 elapsed minutes.
    expect(propose("2026-10-05", "UTC", 600, 1080, policy(2880, { incrementUnit: "DAYS" }))).toEqual({
      startMinute: 600,
      endMinute: 600 + 2880,
    });
  });
  it("skips unavailable ranges such as closed hours", () => {
    const closed = [
      { startMinute: 0, endMinute: 10 * 60 },
      { startMinute: 16 * 60, endMinute: 24 * 60 },
    ];
    expect(
      propose("2026-10-05", "Europe/Berlin", 9 * 60, 19 * 60, policy(15, { timezone: "Europe/Berlin" }), closed),
    ).toEqual({
      startMinute: 10 * 60,
      endMinute: 11 * 60,
    });
    expect(
      propose("2026-10-05", "Europe/Berlin", 17 * 60, 19 * 60, policy(15, { timezone: "Europe/Berlin" }), closed),
    ).toBeUndefined();
  });
});

describe("scrollCalendarWithArrowKeys", () => {
  it("scrolls only when the calendar region itself owns the event", () => {
    const region = document.createElement("section");
    const scrollBy = vi.fn();
    Object.defineProperty(region, "scrollBy", { value: scrollBy });
    const preventDefault = vi.fn();
    const event = {
      key: "ArrowRight",
      target: region,
      currentTarget: region,
      defaultPrevented: false,
      preventDefault,
    } as unknown as Parameters<typeof scrollCalendarWithArrowKeys>[0];

    scrollCalendarWithArrowKeys(event);

    expect(preventDefault).toHaveBeenCalledOnce();
    expect(scrollBy).toHaveBeenCalledWith({ left: 240, behavior: "smooth" });
  });

  it("leaves bubbled or already handled arrow keys alone", () => {
    const region = document.createElement("section");
    const child = document.createElement("button");
    region.append(child);
    const scrollBy = vi.fn();
    Object.defineProperty(region, "scrollBy", { value: scrollBy });
    const preventDefault = vi.fn();
    const keyEvent = (overrides: Partial<KeyboardEvent> = {}) => ({
      key: "ArrowRight",
      target: region,
      currentTarget: region,
      defaultPrevented: false,
      preventDefault,
      ...overrides,
    });

    for (const event of [keyEvent({ key: "ArrowLeft", target: child }), keyEvent({ defaultPrevented: true })]) {
      scrollCalendarWithArrowKeys(event as unknown as Parameters<typeof scrollCalendarWithArrowKeys>[0]);
    }

    expect(preventDefault).not.toHaveBeenCalled();
    expect(scrollBy).not.toHaveBeenCalled();
  });
});
