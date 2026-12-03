import { type AvailabilityInterval, buildAvailabilitySegments, timestamp } from "@/modules/booking/domain/availability";

type CurrentDayAvailability = "available-now" | "free-later-today" | "unavailable-today";

/** The availability quick-filter category a mock item falls in, worked out from its events like the server does. */
export function classifyCurrentDayAvailability(
  intervals: readonly AvailabilityInterval[],
  dayStart: Date,
  dayEnd: Date,
  now: Date,
): CurrentDayAvailability {
  const segments = buildAvailabilitySegments(intervals, dayStart, dayEnd);
  const current = timestamp(now, "now");
  if (current >= dayEnd.getTime()) return "unavailable-today";
  const currentIndex = segments.findIndex(({ startsAt, endsAt }) => startsAt <= current && current < endsAt);
  if (segments[currentIndex]?.state === "available") return "available-now";
  return segments
    .slice(currentIndex + 1)
    .some(({ startsAt, endsAt, state }) => state === "available" && endsAt > startsAt)
    ? "free-later-today"
    : "unavailable-today";
}
