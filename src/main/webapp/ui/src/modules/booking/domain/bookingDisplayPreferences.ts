import { Temporal } from "@js-temporal/polyfill";
import { useSuspenseQuery } from "@tanstack/react-query";
import { uniq } from "es-toolkit";
import { createContext, createElement, type ReactNode, useContext } from "react";
import * as v from "valibot";
import type { BookingDisplayPreferences } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferences";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import type { BookingTimezoneMode } from "@/modules/common/api/v2/generated/models/bookingTimezoneMode";
import { getGetMyBookingPreferencesSuspenseQueryOptions } from "@/modules/common/api/v2/generated/users/users";
import { BookingDisplayPreferencesReplacementSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { validOpeningHours } from "./bookingOpeningHours";
import type { BookingTimeFormat } from "./bookingTime";

export type BookingDisplayPreferencesDocument = BookingDisplayPreferences;
/** The fields a display-preference replacement saves. */
export const displayPreferenceReplacementFieldNames = [
  "availabilityWindowStart",
  "availabilityWindowEnd",
  "timezoneMode",
  "customTimezone",
  "timeFormat",
] as const;
export type ResolvedBookingDisplayPreferences = {
  availabilityWindow: { start: string; end: string; startMinute: number; endMinute: number };
  timeZone: string;
  timezoneMode: BookingTimezoneMode;
  timeFormat: BookingTimeFormat;
  institutionTimezone: string;
  overridden: boolean;
};

/**
 * A display-preference replacement that can be saved: the wire schema, an availability window that ends after it
 * starts, and a custom time zone exactly when the mode is CUSTOM. Failures are forwarded to the field to fix.
 */
export const BookingDisplayPreferencesFormSchema = v.pipe(
  BookingDisplayPreferencesReplacementSchema,
  v.forward(
    v.check((input) => minuteOfDay(input.availabilityWindowStart) < minuteOfDay(input.availabilityWindowEnd)),
    ["availabilityWindowEnd"],
  ),
  v.forward(
    v.check((input) =>
      input.timezoneMode === "CUSTOM"
        ? Boolean(input.customTimezone && isValidTimeZone(input.customTimezone))
        : input.customTimezone == null,
    ),
    ["customTimezone"],
  ),
);

const BookingTimeFormatContext = createContext<BookingTimeFormat>("AUTOMATIC");

/** The current route's display choice; standalone components use Automatic when no provider is present. */
export function useBookingTimeFormat(): BookingTimeFormat {
  return useContext(BookingTimeFormatContext);
}

export function BookingTimeFormatProvider({
  timeFormat,
  children,
}: {
  timeFormat: BookingTimeFormat;
  children: ReactNode;
}) {
  return createElement(BookingTimeFormatContext.Provider, { value: timeFormat }, children);
}

export function hasValidAvailabilityWindow({
  availabilityWindowStart,
  availabilityWindowEnd,
}: Pick<BookingDisplayPreferencesReplacement, "availabilityWindowStart" | "availabilityWindowEnd">): boolean {
  return minuteOfDay(availabilityWindowStart) < minuteOfDay(availabilityWindowEnd);
}

export function hasValidCustomTimezone({
  timezoneMode,
  customTimezone,
}: Pick<BookingDisplayPreferencesReplacement, "timezoneMode" | "customTimezone">): boolean {
  return timezoneMode === "CUSTOM"
    ? typeof customTimezone === "string" && isValidTimeZone(customTimezone)
    : customTimezone === null;
}

export function checkBookingDisplayPreferences(
  input: Pick<
    BookingDisplayPreferencesReplacement,
    "availabilityWindowStart" | "availabilityWindowEnd" | "timezoneMode" | "customTimezone"
  >,
): void {
  if (
    !hasValidAvailabilityWindow(input) ||
    !validOpeningHours(input.availabilityWindowStart, input.availabilityWindowEnd)
  )
    throw new Error("Invalid availability window");
  if (!hasValidCustomTimezone({ ...input, customTimezone: input.customTimezone ?? null }))
    throw new Error("Invalid custom timezone");
}

export function mapBookingDisplayPreferences({
  availabilityWindowStart,
  availabilityWindowEnd,
  timezoneMode,
  customTimezone,
  timeFormat,
  institutionTimezone,
  overridden,
}: BookingDisplayPreferences): BookingDisplayPreferencesDocument {
  const document = {
    availabilityWindowStart,
    availabilityWindowEnd,
    timezoneMode,
    customTimezone,
    timeFormat,
    institutionTimezone,
    overridden,
  };
  checkBookingDisplayPreferences(document);
  if (!isValidTimeZone(document.institutionTimezone)) throw new Error("Invalid institution timezone");
  return document;
}

export function bookingDisplayPreferencesQueryOptions() {
  return getGetMyBookingPreferencesSuspenseQueryOptions<BookingDisplayPreferencesDocument>({
    query: { select: mapBookingDisplayPreferences, staleTime: Infinity },
  });
}

export function minuteOfDay(value: string): number {
  if (value === "24:00") return 24 * 60;
  const [hour, minute] = value.split(":").map(Number);
  return hour * 60 + minute;
}

export function isValidTimeZone(value: string): boolean {
  if (!value) return false;
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: value }).format();
    return true;
  } catch {
    return false;
  }
}

export function browserTimeZone(): string | null {
  const value = Intl.DateTimeFormat().resolvedOptions().timeZone;
  return value && isValidTimeZone(value) ? value : null;
}

function displayTimeZone(document: BookingDisplayPreferencesDocument, detectedBrowserTimeZone: string | null): string {
  switch (document.timezoneMode) {
    case "CUSTOM":
      return document.customTimezone ?? document.institutionTimezone;
    case "INSTITUTION":
      return document.institutionTimezone;
    case "BROWSER":
      return detectedBrowserTimeZone && isValidTimeZone(detectedBrowserTimeZone)
        ? detectedBrowserTimeZone
        : document.institutionTimezone;
  }
}

export function resolveBookingDisplayPreferences(
  document: BookingDisplayPreferencesDocument,
  detectedBrowserTimeZone: string | null = browserTimeZone(),
): ResolvedBookingDisplayPreferences {
  const timeZone = displayTimeZone(document, detectedBrowserTimeZone);
  return {
    availabilityWindow: {
      start: document.availabilityWindowStart,
      end: document.availabilityWindowEnd,
      startMinute: minuteOfDay(document.availabilityWindowStart),
      endMinute: minuteOfDay(document.availabilityWindowEnd),
    },
    timeZone,
    timezoneMode: document.timezoneMode,
    timeFormat: document.timeFormat,
    institutionTimezone: document.institutionTimezone,
    overridden: document.overridden,
  };
}

export function useBookingDisplayPreferences(): ResolvedBookingDisplayPreferences {
  return resolveBookingDisplayPreferences(
    useSuspenseQuery(
      getGetMyBookingPreferencesSuspenseQueryOptions<BookingDisplayPreferencesDocument>({
        query: { select: mapBookingDisplayPreferences, staleTime: Infinity },
      }),
    ).data,
  );
}

export function todayInTimeZone(timeZone: string, now = Temporal.Now.instant()): string {
  return now.toZonedDateTimeISO(timeZone).toPlainDate().toString();
}

export function bookingTimeZoneOptions(...required: Array<string | null | undefined>): string[] {
  const supported = typeof Intl.supportedValuesOf === "function" ? Intl.supportedValuesOf("timeZone") : [];
  return uniq([...supported, ...required.filter((value): value is string => Boolean(value)), "UTC"]).sort(
    (left, right) => left.localeCompare(right),
  );
}
