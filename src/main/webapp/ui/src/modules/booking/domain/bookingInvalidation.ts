import { Temporal } from "@js-temporal/polyfill";
import type { InvalidateOptions, QueryClient } from "@tanstack/react-query";
import { getSearchCalendarEventsQueryKey } from "@/modules/common/api/v2/generated/booking-calendar/booking-calendar";
import {
  getCountBookingCatalogueAvailabilityQueryKey,
  getSearchBookingCatalogueLocationsQueryKey,
  getSearchBookingCatalogueQueryKey,
  getSearchCalendarCatalogueQueryKey,
} from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import { getSearchBookingConfigurationTargetsQueryKey } from "@/modules/common/api/v2/generated/booking-configuration-targets/booking-configuration-targets";
import {
  invalidateCountBookings,
  invalidateGetBooking,
  invalidateListBookings,
} from "@/modules/common/api/v2/generated/bookings/bookings";

const window = {
  start: Temporal.Instant.from("1970-01-01T00:00:00Z"),
  end: Temporal.Instant.from("1970-01-02T00:00:00Z"),
  page: 1,
  limit: 1,
};
const operationPaths = {
  targets: getSearchBookingConfigurationTargetsQueryKey({})[0],
  catalogue: getSearchBookingCatalogueQueryKey({ page: 1, limit: 1 })[0],
  locations: getSearchBookingCatalogueLocationsQueryKey({ page: 1, limit: 1 })[0],
  calendarCatalogue: getSearchCalendarCatalogueQueryKey(window)[0],
  availabilityCounts: getCountBookingCatalogueAvailabilityQueryKey()[0],
  calendarEvents: getSearchCalendarEventsQueryKey(window)[0],
};

/** Refresh every parameter variant of a list operation, including its aggregate queries. */
export async function invalidateBookingListOperation(
  queryClient: QueryClient,
  operation: keyof typeof operationPaths,
  options?: InvalidateOptions,
): Promise<void> {
  const path = operationPaths[operation];
  await queryClient.invalidateQueries({ predicate: ({ queryKey }) => queryKey[0] === path }, options);
}

const catalogueOperations = ["catalogue", "locations", "calendarCatalogue", "availabilityCounts"] as const;

/** Refresh every booking catalogue read: the item list, its locations, the calendar catalogue and availability counts. */
export async function invalidateBookingCatalogueQueries(
  queryClient: QueryClient,
  options?: InvalidateOptions,
): Promise<void> {
  await Promise.all(
    catalogueOperations.map((operation) => invalidateBookingListOperation(queryClient, operation, options)),
  );
}

/** Refresh one booking and the booking list and count reads that may include it. */
export async function invalidateBookingRecord(queryClient: QueryClient, id: number): Promise<void> {
  await Promise.all([
    invalidateListBookings(queryClient),
    invalidateCountBookings(queryClient),
    invalidateGetBooking(queryClient, id),
  ]);
}
