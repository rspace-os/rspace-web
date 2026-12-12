import { Temporal } from "@js-temporal/polyfill";
import { QueryClient } from "@tanstack/react-query";
import { describe, expect, it, vi } from "vitest";
import { getSearchCalendarEventsQueryKey } from "@/modules/common/api/v2/generated/booking-calendar/booking-calendar";
import {
  getCountBookingCatalogueAvailabilityQueryKey,
  getSearchBookingCatalogueLocationsQueryKey,
  getSearchBookingCatalogueQueryKey,
  getSearchCalendarCatalogueQueryKey,
} from "@/modules/common/api/v2/generated/booking-catalogue/booking-catalogue";
import { getSearchBookingConfigurationTargetsQueryKey } from "@/modules/common/api/v2/generated/booking-configuration-targets/booking-configuration-targets";
import {
  getCountBookingsQueryKey,
  getGetBookingQueryKey,
  getListBookingsQueryKey,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import {
  invalidateBookingCatalogueQueries,
  invalidateBookingListOperation,
  invalidateBookingRecord,
} from "../bookingInvalidation";

const window = {
  start: Temporal.Instant.from("2026-08-17T00:00:00Z"),
  end: Temporal.Instant.from("2026-08-18T00:00:00Z"),
  page: 1,
  limit: 20,
};
const keys = {
  catalogue: getSearchBookingCatalogueQueryKey({ page: 1, limit: 20 }),
  locations: getSearchBookingCatalogueLocationsQueryKey({ page: 1, limit: 20 }),
  calendarCatalogue: getSearchCalendarCatalogueQueryKey(window),
  availabilityCounts: getCountBookingCatalogueAvailabilityQueryKey(window),
  calendarEvents: getSearchCalendarEventsQueryKey(window),
};

it.each(["catalogue", "locations", "calendarCatalogue", "availabilityCounts", "calendarEvents"] as const)(
  "refreshes every cached parameter variant of %s and leaves other operations alone",
  async (operation) => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const base = keys[operation];
    const variants = [base, [base[0], { q: "microscope", page: 2 }], [...base, "aggregate"]];
    const unrelated = [
      ...Object.entries(keys)
        .filter(([name]) => name !== operation)
        .map(([, key]) => key),
      getGetBookingQueryKey(42),
      getListBookingsQueryKey({ page: 2 }),
    ];
    for (const key of [...variants, ...unrelated]) client.setQueryData(key, {});
    await invalidateBookingListOperation(client, operation);
    for (const key of variants) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
    for (const key of unrelated) expect(client.getQueryState(key)?.isInvalidated).toBe(false);
    client.clear();
  },
);

function seededClient(keys: ReadonlyArray<readonly unknown[]>) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  for (const key of keys) client.setQueryData(key, {});
  return client;
}

function invalidatedKeys(client: QueryClient) {
  return client
    .getQueryCache()
    .findAll({ predicate: (query) => query.state.isInvalidated })
    .map((query) => query.queryKey);
}

describe("invalidateBookingCatalogueQueries", () => {
  const cached = [
    ...Object.values(keys),
    [keys.catalogue[0], { q: "microscope", page: 2 }],
    [keys.locations[0]],
    getSearchBookingConfigurationTargetsQueryKey({}),
    getGetBookingQueryKey(42),
    getListBookingsQueryKey({ page: 2 }),
  ];

  it("invalidates the same queries as the generated catalogue key prefixes", async () => {
    const prefixes = seededClient(cached);
    await Promise.all(
      [
        getSearchBookingCatalogueQueryKey(),
        getSearchBookingCatalogueLocationsQueryKey(),
        getSearchCalendarCatalogueQueryKey(),
        getCountBookingCatalogueAvailabilityQueryKey(),
      ].map((queryKey) => prefixes.invalidateQueries({ queryKey })),
    );
    const wrapper = seededClient(cached);
    await invalidateBookingCatalogueQueries(wrapper);

    expect(invalidatedKeys(wrapper)).toEqual([
      keys.catalogue,
      keys.locations,
      keys.calendarCatalogue,
      keys.availabilityCounts,
      [keys.catalogue[0], { q: "microscope", page: 2 }],
      [keys.locations[0]],
    ]);
    expect(invalidatedKeys(wrapper)).toEqual(invalidatedKeys(prefixes));
  });

  it("passes invalidate options through", async () => {
    const client = seededClient(cached);
    const invalidate = vi.spyOn(client, "invalidateQueries");
    await invalidateBookingCatalogueQueries(client, { cancelRefetch: false });
    expect(invalidate).toHaveBeenCalledTimes(4);
    for (const [, options] of invalidate.mock.calls) expect(options).toEqual({ cancelRefetch: false });
  });
});

it("invalidateBookingRecord refreshes the booking and every booking list and count", async () => {
  const client = seededClient([
    getGetBookingQueryKey(42),
    getGetBookingQueryKey(7),
    getListBookingsQueryKey({ page: 2 }),
    getCountBookingsQueryKey({}),
    keys.calendarEvents,
  ]);
  await invalidateBookingRecord(client, 42);
  expect(invalidatedKeys(client)).toEqual([
    getGetBookingQueryKey(42),
    getListBookingsQueryKey({ page: 2 }),
    getCountBookingsQueryKey({}),
  ]);
});
