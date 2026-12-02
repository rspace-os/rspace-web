import { Temporal } from "@js-temporal/polyfill";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderHook, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import type { PropsWithChildren } from "react";
import type * as v from "valibot";
import { describe, expect, it } from "vitest";
import { server } from "@/__tests__/mswServer";
import type { BookingWindowDraft } from "@/modules/booking/domain/bookingTime";
import type { ListBookingsResponse } from "@/modules/common/api/v2/generated/valibot/native";
import type { BookingsReadSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { retryUnlessClientError } from "@/modules/common/queries/queryRetry";
import type { BookingFormState } from "../BookingForm";
import type { BookableItemOption } from "../bookableItemOption";
import { useBookingDraftAvailability } from "../useBookingDraftAvailability";
import { confocalBooking, confocalTarget as target } from "./creationTestFixtures";

/** Response bodies as JSON carries them, before the transport decodes their date-times. */
type BookingsRead = v.InferInput<typeof BookingsReadSchema>;
type ListBookings200 = v.InferInput<typeof ListBookingsResponse>;

const draft: BookingWindowDraft = {
  startDate: "2026-10-19",
  startTime: "10:00",
  endDate: "2026-10-19",
  endTime: "11:00",
};

function page(docs: readonly BookingsRead[]) {
  return HttpResponse.json<ListBookings200>({
    docs: [...docs],
    page: 1,
    hasNextPage: false,
    limit: 100,
  });
}

function formState({
  item = target,
  value = draft,
  start = "2026-10-19T08:00:00Z",
  end = "2026-10-19T09:00:00Z",
  eventKind = "BOOKING",
  meetsRules = true,
}: {
  item?: BookableItemOption;
  value?: BookingWindowDraft;
  start?: string;
  end?: string;
  eventKind?: "BOOKING" | "MAINTENANCE";
  meetsRules?: boolean;
} = {}): BookingFormState {
  return {
    target: item,
    draft: value,
    window: meetsRules ? { start, end } : undefined,
    enteredWindow: { start, end },
    purpose: "Purpose",
    eventKind,
    dirty: true,
  };
}

function renderAvailability(
  {
    state = formState(),
    originalWindow,
    excludedBookingId,
  }: {
    state?: BookingFormState;
    originalWindow?: { start: Temporal.Instant; end: Temporal.Instant };
    excludedBookingId?: number;
  } = {},
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  const wrapper = ({ children }: PropsWithChildren) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  );
  const hook = renderHook(
    () =>
      useBookingDraftAvailability({
        formState: state,
        displayTimezone: "Europe/Berlin",

        eventKind: state.eventKind,
        originalWindow,
        excludedBookingId,
      }),
    { wrapper },
  );
  return { ...hook, client };
}

describe("useBookingDraftAvailability", () => {
  it("checks conflicts as soon as both endpoints are entered, before the item's rules are met", async () => {
    server.use(
      http.get("/api/v2/bookings", () =>
        page([confocalBooking({ id: 1, start: "2026-10-19T08:30:00Z", end: "2026-10-19T09:30:00Z" })]),
      ),
    );
    const { result } = renderAvailability({ state: formState({ meetsRules: false }) });

    await waitFor(() => expect(result.current.checking).toBe(false));
    expect(result.current.conflicts).toHaveLength(1);
    expect(result.current.blocksSubmission).toBe(true);
  });

  it("does not treat the item's closed hours as an overlap", async () => {
    server.use(http.get("/api/v2/bookings", () => page([])));
    // 08:00Z to 09:00Z is 10:00 to 11:00 in Berlin, after this item closes.
    const { result } = renderAvailability({
      state: formState({
        item: {
          ...target,
          openingHours: target.openingHours.map((entry) => ({ ...entry, start: "08:00", end: "09:00" })),
        },
        meetsRules: false,
      }),
    });

    await waitFor(() => expect(result.current.checking).toBe(false));
    expect(result.current.violation).toBe(false);
    expect(result.current.conflicts).toHaveLength(0);
    expect(result.current.blocksSubmission).toBe(false);
  });

  it("allows ordinary overlap with a warning when double booking is enabled", async () => {
    server.use(
      http.get("/api/v2/bookings", () =>
        page([confocalBooking({ id: 1, start: "2026-10-19T08:30:00Z", end: "2026-10-19T09:30:00Z" })]),
      ),
    );
    const { result } = renderAvailability({ state: formState({ item: { ...target, allowDoubleBooking: true } }) });

    await waitFor(() => expect(result.current.checking).toBe(false));
    expect(result.current.conflicts).toHaveLength(1);
    expect(result.current.blocksSubmission).toBe(false);
    expect(result.current.conflictSeverity).toBe("warning");
  });

  it("blocks maintenance over an ordinary booking even when the item permits double booking", async () => {
    server.use(
      http.get("/api/v2/bookings", () =>
        page([confocalBooking({ id: 1, start: "2026-10-19T08:30:00Z", end: "2026-10-19T09:30:00Z" })]),
      ),
    );
    const { result } = renderAvailability({
      state: formState({ item: { ...target, allowDoubleBooking: true }, eventKind: "MAINTENANCE" }),
    });

    await waitFor(() => expect(result.current.checking).toBe(false));
    expect(result.current.blocksSubmission).toBe(true);
    expect(result.current.conflictSeverity).toBe("error");
  });

  it("applies the target buffer when deciding whether a booking overlaps", async () => {
    server.use(
      http.get("/api/v2/bookings", () =>
        page([confocalBooking({ id: 2, start: "2026-10-19T07:50:00Z", end: "2026-10-19T07:55:00Z" })]),
      ),
    );
    const { result } = renderAvailability({
      state: formState({ item: { ...target, bufferAfterMinutes: 10, allowDoubleBooking: true } }),
    });

    await waitFor(() => expect(result.current.checking).toBe(false));
    expect(result.current.conflicts).toHaveLength(1);
    expect(result.current.blocksSubmission).toBe(false);
    expect(result.current.conflictSeverity).toBe("warning");
  });

  it("excludes the booking being edited from its own availability conflicts", async () => {
    const current = confocalBooking({ id: 41, start: "2026-10-19T08:00:00Z", end: "2026-10-19T10:00:00Z" });
    server.use(http.get("/api/v2/bookings", () => page([current])));
    const { result } = renderAvailability({
      state: formState({ start: "2026-10-19T08:05:00Z", end: "2026-10-19T10:05:00Z" }),
      originalWindow: { start: Temporal.Instant.from(current.start), end: Temporal.Instant.from(current.end) },
      excludedBookingId: current.id,
    });

    await waitFor(() => expect(result.current.checking).toBe(false));
    expect(result.current.violation).toBe(false);
    expect(result.current.conflicts).toEqual([]);
    expect(result.current.blocksSubmission).toBe(false);
  });

  it("allows submission with a warning as soon as the availability request fails, without the app's retries", async () => {
    let requests = 0;
    server.use(
      http.get("/api/v2/bookings", () => {
        requests += 1;
        return new HttpResponse(null, { status: 503 });
      }),
    );
    const { result } = renderAvailability(
      {},
      new QueryClient({ defaultOptions: { queries: { retry: retryUnlessClientError } } }),
    );

    await waitFor(() => expect(result.current.failed).toBe(true));
    expect(requests).toBe(1);
    expect(result.current.checking).toBe(false);
    expect(result.current.blocksSubmission).toBe(false);
  });
});
