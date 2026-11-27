import type { Temporal } from "@js-temporal/polyfill";
import { type AvailabilityInterval, buildAvailabilitySegments } from "@/modules/booking/domain/availability";

type CurrentDayAvailability = "available-now" | "free-later-today" | "unavailable-today";

/** The availability quick-filter category a mock item falls in, worked out from its events like the server does. */
export function classifyCurrentDayAvailability(
  intervals: readonly AvailabilityInterval[],
  dayStart: Temporal.Instant,
  dayEnd: Temporal.Instant,
  now: Temporal.Instant,
): CurrentDayAvailability {
  const segments = buildAvailabilitySegments(intervals, dayStart, dayEnd);
  const current = now.epochMilliseconds;
  if (current >= dayEnd.epochMilliseconds) return "unavailable-today";
  const currentIndex = segments.findIndex(({ startsAt, endsAt }) => startsAt <= current && current < endsAt);
  if (segments[currentIndex]?.state === "available") return "available-now";
  return segments
    .slice(currentIndex + 1)
    .some(({ startsAt, endsAt, state }) => state === "available" && endsAt > startsAt)
    ? "free-later-today"
    : "unavailable-today";
}
