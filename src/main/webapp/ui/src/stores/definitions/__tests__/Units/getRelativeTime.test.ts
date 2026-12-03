import fc from "fast-check";
import { describe, expect, test, vi } from "vitest";
import { getRelativeTime } from "../../Units";

describe("getRelativeTime", () => {
  test("Simple example", () => {
    // Midday, so two hours ahead stays on the same calendar day.
    const now = new Date(2026, 10, 23, 12, 0);
    const futureDate = new Date(2026, 10, 23, 14, 0);
    vi.useFakeTimers();
    vi.setSystemTime(now);
    expect(getRelativeTime(futureDate)).toBe("in 2 hours");
    vi.useRealTimers();
  });
  // this is important so that callers get the grammar right
  test("Always starts with 'in'", () => {
    const now = new Date();
    vi.useFakeTimers();
    vi.setSystemTime(now);
    const futureDate = fc.date().filter((d) => d > new Date());
    fc.assert(
      fc.property(futureDate, (date) => {
        expect(getRelativeTime(date)).toMatch(/^in /);
      }),
    );
    vi.useRealTimers();
  });
});
