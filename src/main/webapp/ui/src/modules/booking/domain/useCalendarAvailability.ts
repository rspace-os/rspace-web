import { useQuery } from "@tanstack/react-query";
import { uniq } from "es-toolkit";
import {
  availabilityEnvelope,
  type CalendarAvailabilityRow,
  rowAvailabilityIntervals,
  type SourcedAvailabilityInterval,
} from "@/modules/booking/domain/availability";
import { BOOKING_READ_FIELDS, type Booking } from "@/modules/booking/domain/booking";
import { type AbsoluteDisplayInterval, displayInterval } from "@/modules/booking/domain/bookingTime";
import type { ErrorType } from "@/modules/common/api/v2/apiV2Fetch";
import { apiV2Fields } from "@/modules/common/api/v2/apiV2Selected";
import { getListBookingsQueryKey } from "@/modules/common/api/v2/generated/bookings/bookings";
import { navigationProgressQueryMeta } from "@/modules/common/queries/navigationProgress";
import { dayBookingsWhere, fetchDayBookings } from "./fetchDayBookings";

type AvailabilityRowInterval = {
  row: CalendarAvailabilityRow;
  interval: AbsoluteDisplayInterval;
};

function mapAvailability(rowIntervals: readonly AvailabilityRowInterval[], bookings: readonly Booking[]) {
  const bookingsByTarget = new Map<string, Booking[]>();
  for (const booking of bookings) {
    if (booking.target === null) continue;
    const targetBookings = bookingsByTarget.get(booking.target.globalId);
    if (targetBookings) targetBookings.push(booking);
    else bookingsByTarget.set(booking.target.globalId, [booking]);
  }
  return new Map(
    rowIntervals.map(({ row, interval }) => [
      row.globalId,
      rowAvailabilityIntervals(row, interval, bookingsByTarget.get(row.globalId) ?? []),
    ]),
  );
}

export async function loadCalendarAvailability(
  rows: readonly CalendarAvailabilityRow[],
  intervalOrDate: AbsoluteDisplayInterval | string,

  signal: AbortSignal,
): Promise<ReadonlyMap<string, readonly SourcedAvailabilityInterval[]>> {
  if (rows.length === 0) return new Map();
  const interval =
    typeof intervalOrDate === "string"
      ? displayInterval(intervalOrDate, rows[0].timezone, "00:00", "24:00")
      : intervalOrDate;
  if (interval.elapsedMinutes === 0) return new Map(rows.map((row) => [row.globalId, []]));
  return mapAvailability(
    rows.map((row) => ({ row, interval })),
    await fetchDayBookings(
      rows.map((row) => row.globalId),
      availabilityEnvelope(rows, interval),
      signal,
    ),
  );
}

/**
 * Bookings overlapping the rows over the interval. `failFast` skips the app's retries for a check the server repeats
 * on submit, so a failure is reported at once instead of after the retry back-off.
 */
export function useCalendarAvailability(
  rows: readonly CalendarAvailabilityRow[],
  intervalOrDate: AbsoluteDisplayInterval | string,
  { failFast = false }: { failFast?: boolean } = {},
) {
  const interval =
    typeof intervalOrDate === "string"
      ? displayInterval(intervalOrDate, rows[0]?.timezone ?? "UTC", "00:00", "24:00")
      : intervalOrDate;
  const envelope =
    rows.length > 0 ? availabilityEnvelope(rows, interval) : { start: interval.start, end: interval.end };
  // Plain useQuery: availability waits for visible rows and overlays a mounted calendar.
  return useQuery<Booking[], ErrorType<unknown>, ReadonlyMap<string, readonly SourcedAvailabilityInterval[]>>({
    queryKey: [
      ...getListBookingsQueryKey({
        where: dayBookingsWhere(uniq(rows.map((row) => row.globalId)).sort(), envelope),
        sort: "start,id",
        page: 1,
        limit: 100,
        depth: 1,
        fields: { bookings: apiV2Fields(BOOKING_READ_FIELDS), instruments: "id,globalId,name,deleted" },
      }),
      "calendarAvailability",
      // A separate entry, so the calendar's observers of the same bookings keep their retries.
      ...(failFast ? ["failFast"] : []),
    ],
    queryFn: ({ signal }) =>
      interval.elapsedMinutes === 0
        ? Promise.resolve([])
        : fetchDayBookings(
            rows.map((row) => row.globalId),
            envelope,
            signal,
          ),
    select: (bookings) =>
      mapAvailability(
        rows.map((row) => ({ row, interval })),
        bookings,
      ),
    enabled: rows.length > 0,
    ...(failFast ? { retry: false } : {}),
    staleTime: 30_000,
    meta: navigationProgressQueryMeta,
  });
}
