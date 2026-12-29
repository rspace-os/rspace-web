import { Temporal } from "@js-temporal/polyfill";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import type { TFunction } from "i18next";
import { useRef } from "react";
import * as v from "valibot";
import type { BookingConflict } from "@/modules/booking/domain/availability";
import { type BookingMutation, createBooking } from "@/modules/booking/domain/booking";
import { invalidateBookingListOperation } from "@/modules/booking/domain/bookingInvalidation";
import { MAX_BOOKING_DURATION_MINUTES } from "@/modules/booking/domain/bookingOpeningHours";
import { formatDurationMinutes } from "@/modules/booking/domain/bookingTime";
import { ApiV2ProblemError, ApiV2SessionEndedError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { ErrorType } from "@/modules/common/api/v2/apiV2Fetch";

import {
  invalidateCountBookingConfigurations,
  invalidateGetBookingConfiguration,
  invalidateListBookingConfigurationAuditEvents,
  invalidateListBookingConfigurations,
} from "@/modules/common/api/v2/generated/booking-configurations/booking-configurations";
import {
  getCreateBookingMutationOptions,
  invalidateCountBookings,
  invalidateListBookings,
} from "@/modules/common/api/v2/generated/bookings/bookings";
import type { BookingsCreate } from "@/modules/common/api/v2/generated/models/bookingsCreate";
import { BookingEventKindSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { randomToken } from "@/modules/common/utils/randomToken";
import type { BookingFormSubmission } from "./BookingForm";
import type { BookableItemOption } from "./bookableItemOption";

const OVERLAP_CODE = "errors.booking.timeSlotBooking.overlap";
const BUFFER_CODE = "errors.booking.timeSlotBooking.buffer";
const MAXIMUM_DURATION_CODE = "errors.booking.timeSlotBooking.maximumDuration";

const ProblemMinutesSchema = v.fallback(v.optional(v.pipe(v.number(), v.integer(), v.minValue(0))), undefined);
const BookingProblemDetailsSchema = v.object({
  conflict: v.fallback(
    v.optional(v.object({ id: v.number(), kind: BookingEventKindSchema, start: v.string(), end: v.string() })),
    undefined,
  ),
  bufferBeforeMinutes: ProblemMinutesSchema,
  bufferAfterMinutes: ProblemMinutesSchema,
  maximumDurationMinutes: ProblemMinutesSchema,
});

/** Booking-specific problem members, read from the parsed response body on `ApiV2ProblemError.problem`. */
export function bookingProblemDetails(error: unknown): v.InferOutput<typeof BookingProblemDetailsSchema> {
  const body = error instanceof ApiV2ProblemError ? error.problem : undefined;
  const result = v.safeParse(BookingProblemDetailsSchema, body ?? {});
  return result.success ? result.output : {};
}

/** The server rejected the window because it overlaps, or is within the buffer of, another event. */
export function isBookingConflictError(error: unknown): boolean {
  return error instanceof ApiV2ProblemError && (error.code === OVERLAP_CODE || error.code === BUFFER_CODE);
}

/** The event a conflict rejection names, shaped like a client-side conflict so the form can list it. */
export function bookingProblemConflict(
  error: unknown,
  displayTimezone: string,
  instrumentTimeZone?: string | null,
): BookingConflict | undefined {
  if (!(error instanceof ApiV2ProblemError) || !isBookingConflictError(error)) return undefined;
  const { conflict } = bookingProblemDetails(error);
  if (!conflict) return undefined;
  return {
    ...conflict,
    // The problem never includes purpose or requester, so the list labels it "Booking #id".
    privacy: "full",
    purpose: null,
    bookedBy: null,
    timezone: displayTimezone,
    instrumentTimeZone: instrumentTimeZone ?? null,
    bufferOnly: error.code === BUFFER_CODE,
  };
}

/** Add a server-named conflict unless the client-side list already shows that event. */
export function withBookingProblemConflict(
  conflicts: readonly BookingConflict[],
  conflict: BookingConflict | undefined,
): readonly BookingConflict[] {
  return conflict && !conflicts.some(({ id }) => id === conflict.id) ? [...conflicts, conflict] : conflicts;
}

const BOOKING_PROBLEM_KEYS = {
  "errors.booking.timeSlotBooking.startInPast": "bookings.errors.startInPast",
  "errors.booking.timeSlotBooking.window": "bookings.errors.window",
  "errors.booking.timeSlotBooking.duration": "bookings.errors.duration",
  [MAXIMUM_DURATION_CODE]: "bookings.errors.maximumDuration",
  "errors.booking.timeSlotBooking.overlap": "bookings.errors.overlap",
  [BUFFER_CODE]: "bookings.errors.overlap",
  "errors.booking.timeSlotBooking.granularity": "bookings.errors.granularity",
  "errors.booking.timeSlotBooking.openingHours": "bookings.errors.openingHours",
  "errors.booking.timeSlotBooking.target.unavailable": "bookings.errors.targetUnavailable",
  "errors.api.v2.forbidden": "bookings.errors.forbidden",
  "errors.booking.timeSlotBooking.state.transition": "bookings.errors.noLongerEditable",
} as const;

type MappedBookingProblemKey = (typeof BOOKING_PROBLEM_KEYS)[keyof typeof BOOKING_PROBLEM_KEYS];
type BookingProblemKey = MappedBookingProblemKey | "bookings.errors.generic" | "bookings.errors.concurrentModification";

type BookingProblemCode = keyof typeof BOOKING_PROBLEM_KEYS;

function isMappedBookingProblemCode(code: string | undefined): code is BookingProblemCode {
  return code !== undefined && Object.hasOwn(BOOKING_PROBLEM_KEYS, code);
}

export function bookingProblemKey(error: unknown): BookingProblemKey {
  if (!(error instanceof ApiV2ProblemError)) return "bookings.errors.generic";
  if (error.status === 412 || error.code === "errors.booking.timeSlotBooking.concurrentModification") {
    return "bookings.errors.concurrentModification";
  }
  return isMappedBookingProblemCode(error.code) ? BOOKING_PROBLEM_KEYS[error.code] : "bookings.errors.generic";
}

export function bookingProblemMessage(
  error: unknown,
  t: TFunction<"booking">,
  maxBookingDurationMinutes?: number,
): string {
  if (error instanceof ApiV2ProblemError && error.code === BUFFER_CODE) {
    const { bufferBeforeMinutes = 0, bufferAfterMinutes = 0 } = bookingProblemDetails(error);
    const before = formatDurationMinutes(bufferBeforeMinutes);
    const after = formatDurationMinutes(bufferAfterMinutes);
    if (bufferBeforeMinutes > 0 && bufferAfterMinutes > 0) {
      return t("bookings.errors.buffer", {
        before,
        after,
      });
    }
    if (bufferBeforeMinutes > 0) {
      return t("bookings.errors.bufferBefore", {
        before,
      });
    }
    if (bufferAfterMinutes > 0) {
      return t("bookings.errors.bufferAfter", {
        after,
      });
    }
    return t("bookings.errors.bufferUnknown");
  }
  if (error instanceof ApiV2ProblemError && error.code === MAXIMUM_DURATION_CODE) {
    const limit = bookingProblemDetails(error).maximumDurationMinutes ?? maxBookingDurationMinutes;
    if (limit) return maximumDurationMessage(limit, t);
  }
  const key = bookingProblemKey(error);
  return key === "bookings.errors.duration" ? systemDurationMessage(t) : t(key);
}

/** The system-wide limit on any booking's length, in hours. */
function systemDurationMessage(t: TFunction<"booking">): string {
  return t("bookings.errors.duration", {
    duration: formatDurationMinutes(MAX_BOOKING_DURATION_MINUTES, undefined, { largestUnit: "hour" }),
  });
}

export function bookingCreationProblemKey(error: unknown): BookingProblemKey | "bookings.errors.outcomeUncertain" {
  return isBookingOutcomeUncertain(error) ? "bookings.errors.outcomeUncertain" : bookingProblemKey(error);
}

/** The maximum-duration rejection with the limit spelled out, shared with the client-side check. */
export function maximumDurationMessage(maxBookingDurationMinutes: number, t: TFunction<"booking">): string {
  // The system limit applies to every item, so it is not described as the item's own maximum.
  if (maxBookingDurationMinutes >= MAX_BOOKING_DURATION_MINUTES) return systemDurationMessage(t);
  return t("bookings.errors.maximumDurationLimit", {
    duration: formatDurationMinutes(maxBookingDurationMinutes),
  });
}

/** What a form shows for a failed save: a sentence, and the server-named conflict for the conflict list. */
export function bookingProblemFeedback(
  error: unknown,
  t: TFunction<"booking">,
  {
    displayTimezone,
    target,
    creation = false,
  }: {
    displayTimezone: string;
    target?: Pick<BookableItemOption, "timezone" | "maxBookingDurationMinutes">;
    creation?: boolean;
  },
): { message?: string; conflict?: BookingConflict } {
  if (!error) return {};
  const conflict = bookingProblemConflict(error, displayTimezone, target?.timezone);
  const message =
    creation && isBookingOutcomeUncertain(error)
      ? t("bookings.errors.outcomeUncertain")
      : bookingProblemMessage(error, t, target?.maxBookingDurationMinutes);
  // A listed overlap explains itself; a buffer conflict still needs the sentence naming the buffer.
  return { conflict, message: conflict && !conflict.bufferOnly ? undefined : message };
}

/**
 * A booking write may have committed even when its response was not received. An ended session is certain: either the
 * token was never issued, so the write was not sent, or the server rejected the token, and writes are never replayed.
 */
export function isBookingOutcomeUncertain(error: unknown): boolean {
  if (error == null || error instanceof ApiV2SessionEndedError) return false;
  return !(error instanceof ApiV2ProblemError) || error.status < 400 || error.status >= 500;
}

function createInput(submission: BookingFormSubmission): BookingsCreate {
  return {
    target: { relationTo: "instruments", value: submission.target.targetId },
    start: Temporal.Instant.from(submission.window.start),
    end: Temporal.Instant.from(submission.window.end),
    purpose: submission.purpose,
    kind: submission.eventKind,
  };
}

export function useCreateBooking() {
  const queryClient = useQueryClient();
  const generated = getCreateBookingMutationOptions(queryClient);
  const intent = useRef<{ fingerprint: string; key: string } | null>(null);
  return useMutation<BookingMutation, ErrorType<unknown>, BookingFormSubmission>({
    retry: false,
    mutationFn: (submission) => {
      const input = createInput(submission);
      const fingerprint = JSON.stringify(input);
      if (intent.current?.fingerprint !== fingerprint) intent.current = { fingerprint, key: randomToken() };
      return createBooking(input, intent.current.key);
    },
    onSuccess: (data, submission, result, context) => {
      intent.current = null;
      return generated.onSuccess?.(data, { data: createInput(submission) }, result, context);
    },
    onError: (error, submission) => {
      if (
        isBookingOutcomeUncertain(error) ||
        isBookingConflictError(error) ||
        (error instanceof ApiV2ProblemError && error.code === "errors.booking.timeSlotBooking.concurrentModification")
      ) {
        void Promise.all([
          invalidateListBookings(queryClient),
          invalidateCountBookings(queryClient),
          invalidateBookingListOperation(queryClient, "catalogue"),
          invalidateBookingListOperation(queryClient, "availabilityCounts"),
          invalidateBookingListOperation(queryClient, "locations"),
          invalidateBookingListOperation(queryClient, "calendarCatalogue"),
          invalidateBookingListOperation(queryClient, "calendarEvents"),
        ]);
      }
      if (error instanceof ApiV2ProblemError && error.code === "errors.booking.timeSlotBooking.target.unavailable") {
        const id = submission.target.configurationId;
        void Promise.all([
          invalidateListBookingConfigurations(queryClient),
          invalidateCountBookingConfigurations(queryClient),
          invalidateGetBookingConfiguration(queryClient, id),
          invalidateListBookingConfigurationAuditEvents(queryClient, id),
          invalidateBookingListOperation(queryClient, "catalogue"),
          invalidateBookingListOperation(queryClient, "availabilityCounts"),
          invalidateBookingListOperation(queryClient, "calendarCatalogue"),
        ]);
      }
    },
  });
}
