import { describe, expect, it } from "vitest";
import type { AvailabilityInterval } from "@/modules/booking/domain/availability";
import { classifyCurrentDayAvailability } from "../currentDayAvailability";

const start = new Date("2026-08-17T00:00:00Z");
const end = new Date("2026-08-18T00:00:00Z");
const occupied = (from: string, to: string, kind: AvailabilityInterval["kind"] = "booking") => ({
  kind,
  startsAt: new Date(from),
  endsAt: new Date(to),
});

describe("classifyCurrentDayAvailability", () => {
  it("classifies half-open current and future availability", () => {
    const intervals = [occupied("2026-08-17T08:00:00Z", "2026-08-17T10:00:00Z")];
    expect(classifyCurrentDayAvailability(intervals, start, end, new Date("2026-08-17T09:00:00Z"))).toBe(
      "free-later-today",
    );
    expect(classifyCurrentDayAvailability(intervals, start, end, new Date("2026-08-17T10:00:00Z"))).toBe(
      "available-now",
    );
  });

  it("does not claim future availability when occupied through day end", () => {
    const intervals = [occupied("2026-08-17T08:00:00Z", "2026-08-18T01:00:00Z")];
    expect(classifyCurrentDayAvailability(intervals, start, end, new Date("2026-08-17T09:00:00Z"))).toBe(
      "unavailable-today",
    );
  });

  it("classifies times before and after the displayed availability window", () => {
    const windowStart = new Date("2026-08-17T08:00:00Z");
    const windowEnd = new Date("2026-08-17T18:00:00Z");
    expect(classifyCurrentDayAvailability([], windowStart, windowEnd, new Date("2026-08-17T07:00:00Z"))).toBe(
      "free-later-today",
    );
    expect(
      classifyCurrentDayAvailability(
        [occupied("2026-08-17T08:00:00Z", "2026-08-17T18:00:00Z")],
        windowStart,
        windowEnd,
        new Date("2026-08-17T07:00:00Z"),
      ),
    ).toBe("unavailable-today");
    expect(classifyCurrentDayAvailability([], windowStart, windowEnd, windowEnd)).toBe("unavailable-today");
    expect(classifyCurrentDayAvailability([], windowStart, windowEnd, new Date("2026-08-17T19:00:00Z"))).toBe(
      "unavailable-today",
    );
  });

  it("rejects an invalid current time", () => {
    expect(() => classifyCurrentDayAvailability([], start, end, new Date("invalid"))).toThrow(RangeError);
  });
});
