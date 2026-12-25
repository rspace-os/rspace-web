import { Temporal } from "@js-temporal/polyfill";
import { pick } from "es-toolkit";
import { useId, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import {
  BookingDisplayPreferencesFormSchema,
  bookingTimeZoneOptions,
  useBookingTimeFormat,
} from "@/modules/booking/domain/bookingDisplayPreferences";
import {
  type BookingTimeFormat,
  bookingDateTimeLocale,
  formatWallClockTime,
} from "@/modules/booking/domain/bookingTime";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import type { BookingTimezoneMode } from "@/modules/common/api/v2/generated/models/bookingTimezoneMode";
import type { SettingsEntry } from "@/modules/common/settings/settingsSearch";
import { Checkbox } from "@/modules/common/ui/checkbox";
import { Input } from "@/modules/common/ui/input";
import { Label } from "@/modules/common/ui/label";

type RadioOption<Value extends string> = readonly [value: Value, label: string];

function RadioList<Value extends string>({
  name,
  selectedValue,
  options,
  onChange,
}: {
  name: string;
  selectedValue: Value;
  options: readonly RadioOption<Value>[];
  onChange: (value: Value) => void;
}) {
  return options.map(([value, label]) => (
    <Label key={value} className="flex items-start gap-3 font-normal">
      <input
        type="radio"
        name={name}
        value={value}
        checked={selectedValue === value}
        onChange={() => onChange(value)}
      />
      <span>{label}</span>
    </Label>
  ));
}

/**
 * An afternoon time written with `format`'s clock, so each Time format option shows what it looks like. The
 * 12-hour example drops the leading zero of the hour, as people usually write it.
 */
function timeFormatExample(format: BookingTimeFormat): string {
  return format === "H12"
    ? Temporal.PlainTime.from("14:30").toLocaleString(bookingDateTimeLocale(format), {
        hour: "numeric",
        minute: "2-digit",
      })
    : formatWallClockTime("14:30", bookingDateTimeLocale(format));
}

/** The search entries for these fields, for a `SettingsLayout` whose sections are the fieldsets or one `section`. */
export function useBookingDisplaySettingsEntries(section?: string): SettingsEntry[] {
  const { t } = useTranslation("booking");
  return [
    {
      id: "all-day",
      section: section ?? "availability-window",
      label: t("preferences.availabilityWindow.allDay"),
      keywords: t("preferences.search.allDay"),
    },
    {
      id: "window-start",
      section: section ?? "availability-window",
      label: t("preferences.availabilityWindow.start"),
      keywords: t("preferences.search.start"),
      requires: { setting: "all-day", hint: t("preferences.search.allDayFirst") },
    },
    {
      id: "window-end",
      section: section ?? "availability-window",
      label: t("preferences.availabilityWindow.end"),
      keywords: t("preferences.search.end"),
      requires: { setting: "all-day", hint: t("preferences.search.allDayFirst") },
    },
    {
      id: "time-zone",
      section: section ?? "time-zone",
      label: t("preferences.timezone.legend"),
      keywords: t("preferences.search.timezone"),
    },
    {
      id: "custom-time-zone",
      section: section ?? "time-zone",
      label: t("preferences.timezone.customLabel"),
      keywords: t("preferences.search.timezone"),
      requires: { setting: "time-zone", hint: t("preferences.search.customTimezoneFirst") },
    },
    {
      id: "time-format",
      section: section ?? "time-format",
      label: t("preferences.timeFormat.legend"),
      keywords: t("preferences.search.timeFormat"),
    },
  ];
}

export function BookingDisplaySettingsFields({
  value,
  onChange,
  browserTimezone,
  institutionTimezone,
  disabled = false,
}: {
  value: BookingDisplayPreferencesReplacement;
  onChange: (value: BookingDisplayPreferencesReplacement) => void;
  browserTimezone: string;
  institutionTimezone: string;
  disabled?: boolean;
}) {
  const { t } = useTranslation("booking");
  const timeFormat = useBookingTimeFormat();
  const id = useId();
  const timezoneListId = `${id}-timezones`;
  const endTimeDescriptionId = `${id}-end-description`;
  const timeFormatDescriptionId = `${id}-time-format-description`;
  const errorId = `${id}-error`;
  const validation = v.safeParse(BookingDisplayPreferencesFormSchema, value);
  const errors = validation.success ? undefined : v.flatten(validation.issues).nested;
  const timezoneOptions = useMemo(
    () => bookingTimeZoneOptions(browserTimezone, institutionTimezone, value.customTimezone),
    [browserTimezone, institutionTimezone, value.customTimezone],
  );
  const allDay = value.availabilityWindowStart === "00:00" && value.availabilityWindowEnd === "24:00";
  // Typing can pass through the all-day window, so only the checkbox disables the time inputs.
  const [typedAllDay, setTypedAllDay] = useState(false);
  const timesDisabled = disabled || (allDay && !typedAllDay);
  const previousWindow = useRef({ availabilityWindowStart: "08:00", availabilityWindowEnd: "18:00" });
  const patch = (next: Partial<BookingDisplayPreferencesReplacement>) => onChange({ ...value, ...next });
  /** Keeps the last window that was not all day, so clearing the checkbox restores it. */
  const rememberWindow = () => {
    if (allDay || errors?.availabilityWindowStart || errors?.availabilityWindowEnd) return;
    previousWindow.current = pick(value, ["availabilityWindowStart", "availabilityWindowEnd"]);
  };
  const typeWindow = (
    next: Partial<Pick<BookingDisplayPreferencesReplacement, "availabilityWindowStart" | "availabilityWindowEnd">>,
  ) => {
    rememberWindow();
    setTypedAllDay(true);
    patch(next);
  };
  const timezoneModeOptions = [
    ["BROWSER", t("preferences.timezone.browser", { timezone: browserTimezone })],
    ["INSTITUTION", t("preferences.timezone.institution", { timezone: institutionTimezone })],
    ["CUSTOM", t("preferences.timezone.custom")],
  ] as const satisfies readonly RadioOption<BookingTimezoneMode>[];
  // Outside Custom mode the submitted value must be null, so the last custom zone is kept here and
  // restored if the user switches back to Custom before saving.
  const rememberedCustomTimezone = useRef(value.customTimezone);
  const selectMode = (mode: BookingTimezoneMode) => {
    if (value.timezoneMode === "CUSTOM") rememberedCustomTimezone.current = value.customTimezone;
    patch({
      timezoneMode: mode,
      customTimezone: mode === "CUSTOM" ? (value.customTimezone ?? rememberedCustomTimezone.current ?? "UTC") : null,
    });
  };

  return (
    <div className="space-y-6">
      <fieldset className="space-y-3" disabled={disabled} data-settings-section="availability-window">
        <legend className="font-medium">{t("preferences.availabilityWindow.legend")}</legend>
        <p className="text-sm text-muted-foreground">{t("preferences.availabilityWindow.description")}</p>
        <Label className="flex w-fit items-center gap-2" htmlFor={`${id}-all-day`} data-setting="all-day">
          <Checkbox
            id={`${id}-all-day`}
            checked={allDay}
            disabled={disabled}
            onCheckedChange={(checked) => {
              setTypedAllDay(false);
              if (checked) {
                rememberWindow();
                patch({ availabilityWindowStart: "00:00", availabilityWindowEnd: "24:00" });
              } else patch(previousWindow.current);
            }}
          />
          {t("preferences.availabilityWindow.allDay")}
        </Label>
        <div className="grid gap-4 sm:grid-cols-2">
          <div className="space-y-2" data-setting="window-start">
            <Label htmlFor={`${id}-start`}>{t("preferences.availabilityWindow.start")}</Label>
            <Input
              id={`${id}-start`}
              type="time"
              disabled={timesDisabled}
              required
              aria-invalid={Boolean(errors?.availabilityWindowStart)}
              aria-describedby={errors?.availabilityWindowStart ? errorId : undefined}
              value={value.availabilityWindowStart}
              onChange={(event) => typeWindow({ availabilityWindowStart: event.currentTarget.value })}
            />
          </div>
          <div className="space-y-2" data-setting="window-end">
            <Label htmlFor={`${id}-end`}>{t("preferences.availabilityWindow.end")}</Label>
            <Input
              id={`${id}-end`}
              type="time"
              disabled={timesDisabled}
              required
              aria-invalid={Boolean(errors?.availabilityWindowEnd)}
              aria-describedby={`${endTimeDescriptionId}${errors?.availabilityWindowEnd ? ` ${errorId}` : ""}`}
              value={value.availabilityWindowEnd === "24:00" ? "00:00" : value.availabilityWindowEnd}
              onChange={(event) =>
                typeWindow({
                  availabilityWindowEnd: event.currentTarget.value === "00:00" ? "24:00" : event.currentTarget.value,
                })
              }
            />
            <p id={endTimeDescriptionId} className="text-sm text-muted-foreground">
              {t("preferences.availabilityWindow.endOfDay", {
                midnight: formatWallClockTime("00:00", bookingDateTimeLocale(timeFormat)),
              })}
            </p>
          </div>
        </div>
      </fieldset>

      <fieldset className="space-y-3" disabled={disabled} data-settings-section="time-zone" data-setting="time-zone">
        <legend className="font-medium">{t("preferences.timezone.legend")}</legend>
        <RadioList
          name={`${id}-timezone-mode`}
          selectedValue={value.timezoneMode}
          options={timezoneModeOptions}
          onChange={selectMode}
        />
        {value.timezoneMode === "CUSTOM" ? (
          <div className="space-y-2 pl-6" data-setting="custom-time-zone">
            <Label htmlFor={`${id}-custom-timezone`}>{t("preferences.timezone.customLabel")}</Label>
            <Input
              id={`${id}-custom-timezone`}
              role="combobox"
              aria-expanded="false"
              aria-invalid={Boolean(errors?.customTimezone)}
              aria-describedby={errors?.customTimezone ? errorId : undefined}
              list={timezoneListId}
              value={value.customTimezone ?? ""}
              disabled={disabled}
              onChange={(event) => patch({ customTimezone: event.currentTarget.value })}
            />
            <datalist id={timezoneListId}>
              {timezoneOptions.map((timeZone) => (
                <option key={timeZone} value={timeZone} />
              ))}
            </datalist>
          </div>
        ) : null}
      </fieldset>

      <fieldset
        className="space-y-3"
        disabled={disabled}
        aria-describedby={timeFormatDescriptionId}
        data-settings-section="time-format"
        data-setting="time-format"
      >
        <legend className="font-medium">{t("preferences.timeFormat.legend")}</legend>
        <p id={timeFormatDescriptionId} className="text-sm text-muted-foreground">
          {t("preferences.timeFormat.description")}
        </p>
        <RadioList
          name={`${id}-time-format`}
          selectedValue={value.timeFormat ?? "AUTOMATIC"}
          options={[
            ["AUTOMATIC", t("preferences.timeFormat.automatic", { example: timeFormatExample("AUTOMATIC") })],
            ["H12", t("preferences.timeFormat.twelveHour", { example: timeFormatExample("H12") })],
            ["H24", t("preferences.timeFormat.twentyFourHour", { example: timeFormatExample("H24") })],
          ]}
          onChange={(format) => patch({ timeFormat: format })}
        />
      </fieldset>
      {!validation.success ? (
        <p id={errorId} role="alert" className="text-sm text-destructive">
          {t("preferences.errors.invalid")}
        </p>
      ) : null}
    </div>
  );
}
