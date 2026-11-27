import { useId, useMemo } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import {
  bookingTimeZoneOptions,
  isValidTimeZone,
  minuteOfDay,
} from "@/modules/booking/domain/bookingDisplayPreferences";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import type { BookingTimezoneMode } from "@/modules/common/api/v2/generated/models/bookingTimezoneMode";
import { BookingDisplayPreferencesReplacementSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import type { SettingsEntry } from "@/modules/common/settings/settingsSearch";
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

/** The search entries for these fields, for a `SettingsLayout` whose sections are the fieldsets or one `section`. */
export function useBookingDisplaySettingsEntries(section?: string): SettingsEntry[] {
  const { t } = useTranslation("booking");
  return [
    {
      id: "window-start",
      section: section ?? "availability-window",
      label: t("preferences.availabilityWindow.start"),
      keywords: t("preferences.search.start"),
    },
    {
      id: "window-end",
      section: section ?? "availability-window",
      label: t("preferences.availabilityWindow.end"),
      keywords: t("preferences.search.end"),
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
  const id = useId();
  const timezoneListId = `${id}-timezones`;
  const endTimeDescriptionId = `${id}-end-description`;
  const errorId = `${id}-error`;
  const validation = v.safeParse(
    v.pipe(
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
    ),
    value,
  );
  const errors = validation.success ? undefined : v.flatten(validation.issues).nested;
  const timezoneOptions = useMemo(
    () => bookingTimeZoneOptions(browserTimezone, institutionTimezone, value.customTimezone),
    [browserTimezone, institutionTimezone, value.customTimezone],
  );
  const patch = (next: Partial<BookingDisplayPreferencesReplacement>) => onChange({ ...value, ...next });
  const timezoneModeOptions = [
    ["BROWSER", t("preferences.timezone.browser", { timezone: browserTimezone })],
    ["INSTITUTION", t("preferences.timezone.institution", { timezone: institutionTimezone })],
    ["CUSTOM", t("preferences.timezone.custom")],
  ] as const satisfies readonly RadioOption<BookingTimezoneMode>[];

  return (
    <div className="space-y-6">
      <fieldset className="space-y-3" disabled={disabled} data-settings-section="availability-window">
        <legend className="font-medium">{t("preferences.availabilityWindow.legend")}</legend>
        <p className="text-sm text-muted-foreground">{t("preferences.availabilityWindow.description")}</p>
        <div className="grid gap-4 sm:grid-cols-2">
          <div className="space-y-2" data-setting="window-start">
            <Label htmlFor={`${id}-start`}>{t("preferences.availabilityWindow.start")}</Label>
            <Input
              id={`${id}-start`}
              type="time"
              required
              aria-invalid={Boolean(errors?.availabilityWindowStart)}
              aria-describedby={errors?.availabilityWindowStart ? errorId : undefined}
              value={value.availabilityWindowStart}
              onChange={(event) => patch({ availabilityWindowStart: event.currentTarget.value })}
            />
          </div>
          <div className="space-y-2" data-setting="window-end">
            <Label htmlFor={`${id}-end`}>{t("preferences.availabilityWindow.end")}</Label>
            <Input
              id={`${id}-end`}
              type="time"
              required
              aria-invalid={Boolean(errors?.availabilityWindowEnd)}
              aria-describedby={`${endTimeDescriptionId}${errors?.availabilityWindowEnd ? ` ${errorId}` : ""}`}
              value={value.availabilityWindowEnd === "24:00" ? "00:00" : value.availabilityWindowEnd}
              onChange={(event) =>
                patch({
                  availabilityWindowEnd: event.currentTarget.value === "00:00" ? "24:00" : event.currentTarget.value,
                })
              }
            />
            <p id={endTimeDescriptionId} className="text-sm text-muted-foreground">
              {t("preferences.availabilityWindow.endOfDay")}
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
          onChange={(mode) =>
            patch({
              timezoneMode: mode,
              customTimezone: mode === "CUSTOM" ? (value.customTimezone ?? "UTC") : null,
            })
          }
        />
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
            disabled={disabled || value.timezoneMode !== "CUSTOM"}
            onChange={(event) => patch({ customTimezone: event.currentTarget.value })}
          />
          <datalist id={timezoneListId}>
            {timezoneOptions.map((timeZone) => (
              <option key={timeZone} value={timeZone} />
            ))}
          </datalist>
        </div>
      </fieldset>
      {!validation.success ? (
        <p id={errorId} role="alert" className="text-sm text-destructive">
          {t("preferences.errors.invalid")}
        </p>
      ) : null}
    </div>
  );
}
