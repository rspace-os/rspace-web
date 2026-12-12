import { Temporal } from "@js-temporal/polyfill";
import { intlFormatDistance } from "date-fns";
import { parseInstant } from "@/modules/common/time/instant";

const toDate = (value: Date | Temporal.Instant) =>
  value instanceof Temporal.Instant ? new Date(value.epochMilliseconds) : value;

export function formatNumber(value: number, language: string | undefined): string {
  return new Intl.NumberFormat(language).format(value);
}

type WeekInfoLocale = Intl.Locale & { getWeekInfo?: () => { firstDay: number }; weekInfo?: { firstDay: number } };

/** The first day of the week where the language is used, as an ISO weekday: 1 is Monday and 7 is Sunday. */
export function firstDayOfWeek(language: string | undefined): number {
  try {
    const locale = new Intl.Locale(language || "en-US") as WeekInfoLocale;
    return (locale.getWeekInfo?.() ?? locale.weekInfo)?.firstDay ?? 1;
  } catch {
    return 1;
  }
}

/** The time from `now` to `target`, such as "in 2 hours" or "yesterday". */
export function formatRelativeTime(
  target: Date | Temporal.Instant,
  language: string | undefined,
  now: Date | Temporal.Instant = Temporal.Now.instant(),
): string {
  return intlFormatDistance(toDate(target), toDate(now), { locale: language, numeric: "auto" });
}

export function firstGrapheme(value: string, language: string | undefined): string {
  return (
    new Intl.Segmenter(language, { granularity: "grapheme" }).segment(value)[Symbol.iterator]().next().value?.segment ??
    ""
  );
}

/** An instant, given as a `Temporal.Instant` or an ISO 8601 date-time string, in the viewer's time zone. */
export function formatDateTime(value: Temporal.Instant | string, language: string | undefined): string {
  const instant = typeof value === "string" ? parseInstant(value) : value;
  return instant === null
    ? String(value)
    : instant.toLocaleString(language, { dateStyle: "medium", timeStyle: "short" });
}

/** A calendar date (`YYYY-MM-DD`), kept on the same day in every time zone. */
export function formatDate(value: string, language: string | undefined): string {
  try {
    return Temporal.PlainDate.from(value).toLocaleString(language, { dateStyle: "medium" });
  } catch {
    return value;
  }
}

/** A wall-clock time (`HH:mm` or `HH:mm:ss`). */
export function formatTime(value: string, language: string | undefined): string {
  try {
    return Temporal.PlainTime.from(value).toLocaleString(language, { timeStyle: "short" });
  } catch {
    return value;
  }
}
