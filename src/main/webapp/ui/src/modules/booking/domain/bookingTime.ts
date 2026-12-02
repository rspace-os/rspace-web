import { Temporal } from "@js-temporal/polyfill";
import type { BookingTimeFormat } from "@/modules/common/api/v2/generated/models/bookingTimeFormat";
import i18n from "@/modules/common/i18n";
import { formatList } from "@/modules/common/i18n/listFormat";

/** Reuse the 128 most recently used values in long-lived sessions. */
function cachedValue<T>(cache: Map<string, T>, key: string, create: () => T): T {
  const existing = cache.get(key);
  if (existing !== undefined) {
    cache.delete(key);
    cache.set(key, existing);
    return existing;
  }
  const value = create();
  const oldest = cache.keys().next().value;
  if (cache.size >= 128 && oldest !== undefined) cache.delete(oldest);
  cache.set(key, value);
  return value;
}

const dateTimeFormatters = new Map<string, Intl.DateTimeFormat>();
const dayBounds = new Map<string, ZonedDayBounds>();
const regionalClocks = new Map<string, { locale: string; hourCycle: Intl.DateTimeFormatOptions["hourCycle"] }>();

export function bookingDateTimeFormatter(
  locale?: string,
  options: Intl.DateTimeFormatOptions = {},
): Intl.DateTimeFormat {
  const key = JSON.stringify([
    locale,
    Object.entries(options)
      .filter(([, value]) => value !== undefined)
      .sort(),
  ]);
  return cachedValue(dateTimeFormatters, key, () => new Intl.DateTimeFormat(locale, options));
}

export type ZonedDayBounds = {
  start: string;
  end: string;
  elapsedMinutes: number;
};

export type AbsoluteDisplayInterval = ZonedDayBounds & {
  date: string;
  timeZone: string;
};

export type WallClockResolution =
  | { kind: "unique"; instant: string }
  | { kind: "ambiguous"; earlier: string; later: string }
  | { kind: "nonexistent" };

export type BookingWindowDraft = {
  startDate: string;
  startTime: string;
  startOccurrence?: "earlier" | "later";
  endDate: string;
  endTime: string;
  endOccurrence?: "earlier" | "later";
};

export function sameDraft(left: BookingWindowDraft, right: BookingWindowDraft): boolean {
  return (
    left.startDate === right.startDate &&
    left.startTime === right.startTime &&
    left.startOccurrence === right.startOccurrence &&
    left.endDate === right.endDate &&
    left.endTime === right.endTime &&
    left.endOccurrence === right.endOccurrence
  );
}

export type NowPosition = "before" | "inside" | "after";

/** Where `now` falls against a window from `start` to `end`; `endInside` says whether `end` itself is inside. */
export function nowPosition(now: number, start: number, end: number, endInside: boolean): NowPosition {
  if (now < start) return "before";
  if (now > end || (now === end && !endInside)) return "after";
  return "inside";
}

export function parsePlainDate(value: string): Temporal.PlainDate {
  return Temporal.PlainDate.from(value);
}

/** Whether two timezone names are the same zone, such as `Etc/UTC` and the `UTC` a browser reports. */
export function sameTimeZone(first: string, second: string): boolean {
  const canonical = (timeZone: string) => bookingDateTimeFormatter("en-US", { timeZone }).resolvedOptions().timeZone;
  return first === second || canonical(first) === canonical(second);
}

/** Whether instrument-local time differs from either the selected display zone or the browser zone. */
export function instrumentZoneDiffers(instrument: string, display: string, browser: string | null): boolean {
  return !sameTimeZone(instrument, display) || (browser !== null && !sameTimeZone(instrument, browser));
}

export function isPlainDate(value: string): boolean {
  try {
    return parsePlainDate(value).toString() === value;
  } catch {
    return false;
  }
}

export function addCalendarDays(value: string, days: number): string {
  return parsePlainDate(value).add({ days }).toString();
}

export function zonedDayBounds(date: string, timezone: string): ZonedDayBounds {
  const bounds = cachedValue(dayBounds, JSON.stringify([date, timezone]), () => {
    const start = parsePlainDate(date).toZonedDateTime({ timeZone: timezone, plainTime: "00:00" });
    const end = parsePlainDate(date).add({ days: 1 }).toZonedDateTime({ timeZone: timezone, plainTime: "00:00" });
    return {
      start: start.toInstant().toString(),
      end: end.toInstant().toString(),
      elapsedMinutes: Number(end.toInstant().since(start.toInstant()).total("minutes")),
    };
  });
  // Keep callers from mutating the cached value through the returned object.
  return { ...bounds };
}

/** The preferred wall-clock range. A window wholly inside a DST gap has zero elapsed minutes. */
export function displayInterval(
  date: string,
  timeZone: string,
  startTime: string,
  endTime: string,
): AbsoluteDisplayInterval {
  const startMinute = Temporal.PlainTime.from(startTime).since("00:00").total("minutes");
  const endMinute = endTime === "24:00" ? 1440 : Temporal.PlainTime.from(endTime).since("00:00").total("minutes");
  if (endMinute <= startMinute) {
    throw new RangeError("Availability window end must be after its start");
  }
  const start = dayMinuteToZonedTime(date, timeZone, wallClockToDayMinute(date, timeZone, startMinute));
  const end = dayMinuteToZonedTime(date, timeZone, wallClockToDayMinute(date, timeZone, endMinute));
  return {
    date,
    timeZone,
    start: start.toInstant().toString(),
    end: end.toInstant().toString(),
    elapsedMinutes: Number(end.toInstant().since(start.toInstant()).total("minutes")),
  };
}

export function currentWallClock(
  instant: string | Temporal.Instant,
  timezone: string,
): { date: string; minute: number } {
  const zoned = Temporal.Instant.from(instant).toZonedDateTimeISO(timezone);
  return {
    date: zoned.toPlainDate().toString(),
    minute: zoned.hour * 60 + zoned.minute + zoned.second / 60,
  };
}

export function instantToWallClockMinute(instant: Temporal.Instant | string, date: string, timezone: string): number {
  const wallClock = Temporal.Instant.from(instant).toZonedDateTimeISO(timezone).toPlainDateTime();
  const midnight = parsePlainDate(date).toPlainDateTime("00:00");
  return Number(wallClock.since(midnight, { largestUnit: "day" }).total("minutes"));
}

/** Timeline coordinates are elapsed minutes, so both occurrences of a repeated hour have space. */
export function instantToDayMinute(instant: Temporal.Instant | string, date: string, timezone: string): number {
  return Temporal.Instant.from(instant).since(zonedDayBounds(date, timezone).start).total("minutes");
}

export function dayMinuteToZonedTime(date: string, timezone: string, minute: number): Temporal.ZonedDateTime {
  return parsePlainDate(date)
    .toZonedDateTime({ timeZone: timezone, plainTime: "00:00" })
    .add({ milliseconds: Math.round(minute * 60_000) });
}

/** Convert a preferred wall-clock boundary to the timeline's elapsed coordinate. */
export function wallClockToDayMinute(date: string, timezone: string, minute: number): number {
  const plain = parsePlainDate(date).toPlainDateTime("00:00").add({ minutes: minute });
  let zoned = plain.toZonedDateTime(timezone);
  if (!zoned.toPlainDateTime().equals(plain)) {
    // A boundary inside a skipped hour starts at the first real instant after the gap.
    zoned = zoned.add({ nanoseconds: 1 }).getTimeZoneTransition("previous") ?? zoned;
  }
  return instantToDayMinute(zoned.toInstant().toString(), date, timezone);
}

export function sliceAcrossZonedDay(
  start: Temporal.Instant | string,
  end: Temporal.Instant | string,
  date: string,
  timezone: string,
): { startMinute: number; endMinute: number } {
  return {
    startMinute: instantToDayMinute(start, date, timezone),
    endMinute: instantToDayMinute(end, date, timezone),
  };
}

export function resolveWallClock(date: string, time: string, timezone: string): WallClockResolution {
  const plain = parsePlainDate(date).toPlainDateTime(Temporal.PlainTime.from(time));
  const earlier = plain.toZonedDateTime(timezone, { disambiguation: "earlier" });
  const later = plain.toZonedDateTime(timezone, { disambiguation: "later" });
  const earlierMatches = earlier.toPlainDateTime().equals(plain);
  const laterMatches = later.toPlainDateTime().equals(plain);
  if (!earlierMatches || !laterMatches) return { kind: "nonexistent" };
  if (Temporal.Instant.compare(earlier.toInstant(), later.toInstant()) === 0) {
    return { kind: "unique", instant: earlier.toInstant().toString() };
  }
  return {
    kind: "ambiguous",
    earlier: earlier.toInstant().toString(),
    later: later.toInstant().toString(),
  };
}

export function wallClockDraftFromInstants(
  start: Temporal.Instant | string,
  end: Temporal.Instant | string,
  timezone: string,
): BookingWindowDraft {
  const endpoint = (instant: Temporal.Instant | string) => {
    const zoned = Temporal.Instant.from(instant).toZonedDateTimeISO(timezone);
    const date = zoned.toPlainDate().toString();
    const time = `${String(zoned.hour).padStart(2, "0")}:${String(zoned.minute).padStart(2, "0")}`;
    const resolution = resolveWallClock(date, time, timezone);
    const occurrence =
      resolution.kind === "ambiguous"
        ? Temporal.Instant.compare(instant, resolution.earlier) === 0
          ? ("earlier" as const)
          : ("later" as const)
        : undefined;
    return { date, time, occurrence };
  };
  const startValue = endpoint(start);
  const endValue = endpoint(end);
  return {
    startDate: startValue.date,
    startTime: startValue.time,
    startOccurrence: startValue.occurrence,
    endDate: endValue.date,
    endTime: endValue.time,
    endOccurrence: endValue.occurrence,
  };
}

/** One instant as its wall-clock date, time and repeated-hour occurrence in `timezone`. */
export function wallClockEndpointFromInstant(instant: Temporal.Instant | string, timezone: string) {
  const draft = wallClockDraftFromInstants(instant, instant, timezone);
  return { date: draft.startDate, time: draft.startTime, occurrence: draft.startOccurrence };
}

export function wallClockInstant(
  resolution: WallClockResolution | undefined,
  occurrence: "earlier" | "later" | undefined,
): string | undefined {
  if (!resolution || resolution.kind === "nonexistent") return undefined;
  if (resolution.kind === "unique") return resolution.instant;
  return occurrence ? resolution[occurrence] : undefined;
}

/** The app language when Intl can format it, otherwise en-US; for words such as durations. */
export function bookingLocale(): string {
  const language = i18n.resolvedLanguage ?? i18n.language;
  try {
    return language && Intl.DateTimeFormat.supportedLocalesOf([language]).length > 0 ? language : "en-US";
  } catch {
    return "en-US";
  }
}

/** The Booking "Time format" preference: the browser region's clock, or an explicit 12- or 24-hour one. */
export type { BookingTimeFormat };

function regionalClock(format: BookingTimeFormat) {
  const regionalLocale = new Intl.DateTimeFormat().resolvedOptions().locale;
  return cachedValue(regionalClocks, `${regionalLocale}|${format}`, () => {
    const locale =
      format === "AUTOMATIC"
        ? regionalLocale
        : new Intl.Locale(regionalLocale, { hourCycle: format === "H24" ? "h23" : "h12" }).toString();
    return {
      locale,
      hourCycle: bookingDateTimeFormatter(locale, { hour: "numeric" }).resolvedOptions().hourCycle,
    };
  });
}

/**
 * The browser's regional format with the clock of `format`: the region's own for Automatic, otherwise a `-u-hc-`
 * extension for an explicit 12- or 24-hour clock. Numeric dates keep the region's order either way.
 */
export function bookingDateTimeLocale(format: BookingTimeFormat = "AUTOMATIC"): string {
  return regionalClock(format).locale;
}

/** The preferred regional clock, also used when words follow the app language. */
export function bookingHourCycle(format: BookingTimeFormat = "AUTOMATIC"): Intl.DateTimeFormatOptions["hourCycle"] {
  return regionalClock(format).hourCycle;
}

/**
 * The app language with the clock of `format`, for dates and times that contain words such as month or weekday
 * names. Numeric-only formats keep `bookingDateTimeLocale`, whose order follows the browser region.
 */
export function bookingDisplayLocale(format: BookingTimeFormat = "AUTOMATIC"): string {
  const hourCycle = bookingHourCycle(format);
  return new Intl.Locale(bookingLocale(), hourCycle ? { hourCycle } : {}).toString();
}

/** A wall-clock `HH:mm` time as the locale writes it, which is also how native time inputs display it. */
export function formatWallClockTime(time: string, locale = bookingDateTimeLocale()): string {
  return Temporal.PlainTime.from(time === "24:00" ? "00:00" : time).toLocaleString(locale, {
    hour: "2-digit",
    minute: "2-digit",
  });
}

export function formatTimeWithDayOffset(time: string, days: number, locale = bookingDateTimeLocale()): string {
  return days === 0
    ? time
    : i18n.t("booking:time.withDayOffset", {
        time,
        lng: bookingLocale(),
        days: new Intl.NumberFormat(locale, { signDisplay: "always" }).format(days),
      });
}

/** A plain `YYYY-MM-DD` date as the locale writes it, which is also how native date inputs display it. */
export function formatPlainDate(date: string, locale = bookingDateTimeLocale()): string {
  return Temporal.PlainDate.from(date).toLocaleString(locale, {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  });
}

/** A whole-minute duration in words, for example "2 hours" or "1 day, 30 minutes". */
export function formatDurationMinutes(
  totalMinutes: number,
  locale = bookingLocale(),
  options: { largestUnit?: "day" | "hour" } = {},
): string {
  const parts = (
    options.largestUnit === "hour"
      ? ([
          ["hour", Math.floor(totalMinutes / 60)],
          ["minute", totalMinutes % 60],
        ] as const)
      : ([
          ["day", Math.floor(totalMinutes / 1440)],
          ["hour", Math.floor((totalMinutes % 1440) / 60)],
          ["minute", totalMinutes % 60],
        ] as const)
  ).filter(([, value]) => value > 0);
  return formatList(
    (parts.length > 0 ? parts : [["minute", 0] as const]).map(([unit, value]) =>
      new Intl.NumberFormat(locale, { style: "unit", unit, unitDisplay: "long" }).format(value),
    ),
    locale,
    { type: "unit", style: "long" },
  );
}

/**
 * The UTC offset, such as " +02:00", after a time on a day whose clock changes, so the two occurrences of a repeated
 * hour (and the times either side of a skipped one) read differently; empty on other days. `day` is the date the time
 * is read against, by default its own.
 */
export function clockChangeOffsetLabel(time: Temporal.ZonedDateTime, day = time.toPlainDate().toString()): string {
  if (zonedDayBounds(day, time.timeZoneId).elapsedMinutes === 24 * 60) return "";
  return ` ${time.offset}`;
}

function zonedDateTime(value: Temporal.Instant | string, timeZone: string): Temporal.ZonedDateTime {
  return Temporal.Instant.from(value).toZonedDateTimeISO(timeZone);
}

function dateTimeFormatter(
  timeZone: string,
  locale: string,
  timeFormat: BookingTimeFormat,
  timeStyle: "short" | "long" = "short",
): Intl.DateTimeFormat {
  return bookingDateTimeFormatter(locale, {
    dateStyle: "medium",
    timeStyle,
    hourCycle: bookingHourCycle(timeFormat),
    timeZone,
  });
}

/**
 * A date and time, with an optional long time style for audit records and a clock-change offset when needed. Month
 * names follow the app language unless `locale` is given.
 */
export function formatBookingDateTime(
  value: Temporal.Instant | string,
  timeZone: string,
  locale: string | undefined = undefined,
  timeFormat: BookingTimeFormat = "AUTOMATIC",
  options: { timeStyle?: "short" | "long" } = {},
): string {
  const formatted = dateTimeFormatter(
    timeZone,
    locale ?? bookingDisplayLocale(timeFormat),
    timeFormat,
    options.timeStyle,
  ).format(Temporal.Instant.from(value).epochMilliseconds);
  const offset = clockChangeOffsetLabel(zonedDateTime(value, timeZone)).trim();
  return offset
    ? i18n.t("booking:time.rangeWithOffset", { period: formatted, offset, lng: bookingLocale() })
    : formatted;
}

/**
 * A booking's start and end with the date, e.g. "Oct 8, 2026, 06:00 – 07:00", for sentences outside a dated list such
 * as the cancel confirmation. Words follow the app language; the clock follows the browser region. The date appears
 * once for same-day ranges; clock-change offsets remain on both endpoints.
 */
export function formatBookingPeriod(
  start: Temporal.Instant | string,
  end: Temporal.Instant | string,
  timezone: string,
  displayLocale: string | undefined = undefined,
  timeFormat: BookingTimeFormat = "AUTOMATIC",
): string {
  const locale = displayLocale ?? bookingDisplayLocale(timeFormat);
  const startZoned = zonedDateTime(start, timezone);
  const endZoned = zonedDateTime(end, timezone);
  let endLabel: string;
  if (startZoned.toPlainDate().equals(endZoned.toPlainDate())) {
    const formatted = bookingDateTimeFormatter(locale, {
      timeZone: timezone,
      timeStyle: "short",
      hourCycle: bookingHourCycle(timeFormat),
    }).format(endZoned.epochMilliseconds);
    const offset = clockChangeOffsetLabel(endZoned).trim();
    endLabel = offset
      ? i18n.t("booking:time.rangeWithOffset", { period: formatted, offset, lng: bookingLocale() })
      : formatted;
  } else {
    endLabel = formatBookingDateTime(end, timezone, locale, timeFormat);
  }
  return i18n.t("booking:time.dateTimeRange", {
    start: formatBookingDateTime(start, timezone, locale, timeFormat),
    end: endLabel,
    lng: bookingLocale(),
  });
}

function wallClockIsAmbiguous(zoned: Temporal.ZonedDateTime, timeZone: string): boolean {
  const localTime = `${String(zoned.hour).padStart(2, "0")}:${String(zoned.minute).padStart(2, "0")}`;
  return resolveWallClock(zoned.toPlainDate().toString(), localTime, timeZone).kind === "ambiguous";
}

/**
 * Whether a range's times need their UTC offsets to be read correctly: the endpoints' offsets differ, or either wall
 * time falls in a repeated hour.
 */
export function needsOffset(
  startZoned: Temporal.ZonedDateTime,
  endZoned: Temporal.ZonedDateTime,
  timeZone: string,
): boolean {
  return (
    startZoned.offset !== endZoned.offset ||
    wallClockIsAmbiguous(startZoned, timeZone) ||
    wallClockIsAmbiguous(endZoned, timeZone)
  );
}

/**
 * Formats two instants as a range. A time-only formatter (no date field, `dateStyle` included, and no time zone name)
 * uses Intl's range format, which shares the day period, when both instants fall on the same local date and format
 * differently. Every other range keeps both endpoints whole: Intl would add dates to an overnight range and merge the
 * repeated clock-change hour, and a shown offset or date already tells the endpoints apart.
 */
export function formatInstantRange(formatter: Intl.DateTimeFormat, start: number, end: number): string {
  const values = { start: formatter.format(start), end: formatter.format(end), lng: bookingLocale() };
  if (values.start !== values.end && isTimeOnly(formatter) && sameLocalDate(formatter, start, end))
    return formatter.formatRange(start, end);
  return i18n.t("booking:time.range", values);
}

function isTimeOnly(formatter: Intl.DateTimeFormat): boolean {
  const options = formatter.resolvedOptions();
  return [
    options.era,
    options.year,
    options.month,
    options.day,
    options.weekday,
    options.dateStyle,
    options.timeZoneName,
  ].every((option) => option === undefined);
}

function sameLocalDate(formatter: Intl.DateTimeFormat, start: Date | number, end: Date | number): boolean {
  const { timeZone } = formatter.resolvedOptions();
  const localDate = (value: Date | number) =>
    Temporal.Instant.fromEpochMilliseconds(Number(value)).toZonedDateTimeISO(timeZone).toPlainDate();
  return localDate(start).equals(localDate(end));
}

export function formatAgendaPeriod(
  start: Temporal.Instant | string,
  end: Temporal.Instant | string,
  timezone: string,
  locale: string | undefined = undefined,
  timeFormat: BookingTimeFormat = "AUTOMATIC",
): string {
  const resolvedLocale = locale ?? bookingDateTimeLocale(timeFormat);
  const hourCycle =
    locale !== undefined && timeFormat !== "AUTOMATIC" ? { hourCycle: bookingHourCycle(timeFormat) } : {};
  const timeFormatter = bookingDateTimeFormatter(resolvedLocale, {
    timeZone: timezone,
    hour: "2-digit",
    minute: "2-digit",
    ...hourCycle,
  });
  const startZoned = zonedDateTime(start, timezone);
  const endZoned = zonedDateTime(end, timezone);
  const startMilliseconds = startZoned.epochMilliseconds;
  const endMilliseconds = endZoned.epochMilliseconds;

  if (!needsOffset(startZoned, endZoned, timezone)) {
    return formatInstantRange(timeFormatter, startMilliseconds, endMilliseconds);
  }

  const withOffset = bookingDateTimeFormatter(resolvedLocale, {
    ...hourCycle,
    timeZone: timezone,
    hour: "2-digit",
    minute: "2-digit",
    timeZoneName: "shortOffset",
  });
  return formatInstantRange(withOffset, startMilliseconds, endMilliseconds);
}

export function bookingAddedNoticeValues(
  start: Temporal.Instant,
  end: Temporal.Instant,
  timeZone: string,
  timeFormat: BookingTimeFormat,
) {
  const locale = bookingDisplayLocale(timeFormat);
  const clock = bookingDateTimeFormatter(locale, { timeZone, hour: "numeric", minute: "2-digit" });
  const startMilliseconds = start.epochMilliseconds;
  return {
    date: bookingDateTimeFormatter(locale, { timeZone, dateStyle: "medium" }).format(startMilliseconds),
    start: clock.format(startMilliseconds),
    end: clock.format(end.epochMilliseconds),
  };
}
