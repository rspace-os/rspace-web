import { Temporal } from "@js-temporal/polyfill";
import type { ReactElement, ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { browserTimeZone, useBookingTimeFormat } from "@/modules/booking/domain/bookingDisplayPreferences";
import {
  bookingDisplayLocale,
  bookingHourCycle,
  formatInstantRange,
  instrumentZoneDiffers,
} from "@/modules/booking/domain/bookingTime";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/modules/common/ui/tooltip";

export type BookingInstrumentTimeTooltipProps = {
  start?: Temporal.Instant | string;
  end?: Temporal.Instant | string;
  /** Already formatted instrument-local text, for values that are not instants, such as weekly opening hours. */
  time?: string;
  displayTimeZone: string;
  instrumentTimeZone: string | null | undefined;
  trigger?: ReactElement;
  children?: ReactNode;
};

function formatInterval(
  formatter: Intl.DateTimeFormat,
  start: Temporal.Instant | string | undefined,
  end: Temporal.Instant | string | undefined,
): string {
  if (!start) return "";
  const startMs = Temporal.Instant.from(start).epochMilliseconds;
  if (!end) return formatter.format(startMs);
  return formatInstantRange(formatter, startMs, Temporal.Instant.from(end).epochMilliseconds);
}

export function BookingInstrumentTimeTooltip({
  start,
  end,
  time,
  displayTimeZone,
  instrumentTimeZone,
  trigger,
  children,
}: BookingInstrumentTimeTooltipProps) {
  const { t } = useTranslation("booking");
  const browserZone = browserTimeZone();
  const timeFormat = useBookingTimeFormat();

  // Aliases such as Asia/Kolkata and the Asia/Calcutta a browser may report are one zone, so they need no tooltip.
  const showTooltip =
    (!!start || !!time) &&
    !!instrumentTimeZone &&
    instrumentZoneDiffers(instrumentTimeZone, displayTimeZone, browserZone);

  if (!showTooltip && !trigger) return children ?? null;

  const formatter = new Intl.DateTimeFormat(bookingDisplayLocale(timeFormat), {
    year: "numeric",
    month: "short",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
    hourCycle: bookingHourCycle(timeFormat),
    timeZoneName: "shortOffset",
    timeZone: instrumentTimeZone ?? "UTC",
  });
  const dateTime = time ?? formatInterval(formatter, start, end);
  const tooltipTrigger = trigger ?? (
    <button
      type="button"
      className="inline cursor-help appearance-none rounded-sm border-0 bg-transparent p-0 text-inherit focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring"
    />
  );

  return (
    <Tooltip disabled={!showTooltip}>
      <TooltipTrigger render={tooltipTrigger}>{children}</TooltipTrigger>
      {showTooltip && (
        <TooltipContent role="tooltip">
          {t("bookings.instrumentTimeTooltip", {
            dateTime,
            timezone: instrumentTimeZone,
          })}
        </TooltipContent>
      )}
    </Tooltip>
  );
}
