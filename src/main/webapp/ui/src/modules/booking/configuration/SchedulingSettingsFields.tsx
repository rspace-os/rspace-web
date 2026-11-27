import { type FormStore, getInput, useField } from "@formisch/react";
import { useId, useState } from "react";
import { useTranslation } from "react-i18next";
import { formatIncrement } from "@/modules/booking/configuration/incrementFacts";
import { OpeningHoursEditor } from "@/modules/booking/configuration/OpeningHoursEditor";
import { MAX_BUFFER_MINUTES, type SchedulingSettings } from "@/modules/booking/configuration/schedulingSettingsSchema";
import {
  INCREMENT_UNIT_MINUTES,
  INCREMENT_UNITS,
  type IncrementSettings,
  type IncrementUnit,
  openAllDayEveryDay,
  validIncrementForSchedule,
  validMaximumForIncrement,
} from "@/modules/booking/domain/bookingIncrement";
import { MAX_BOOKING_DURATION_MINUTES, type OpeningSchedule } from "@/modules/booking/domain/bookingOpeningHours";
import { formatDurationMinutes } from "@/modules/booking/domain/bookingTime";
import {
  InlineFieldGroup,
  inlineFieldRowClassName,
  inlineFieldSpanClassName,
} from "@/modules/common/collection-form/InlineFieldGroup";
import type { SettingsEntry } from "@/modules/common/settings/settingsSearch";
import { Checkbox } from "@/modules/common/ui/checkbox";
import { Field, FieldDescription, FieldError, FieldLabel } from "@/modules/common/ui/field";
import { Input } from "@/modules/common/ui/input";
import { DurationUnitInput, durationUnit } from "./DurationUnitInput";

function numberInput(value: unknown): number | undefined {
  return typeof value === "number" && Number.isFinite(value) ? value : undefined;
}

function incrementUnitInput(value: unknown): IncrementUnit {
  return INCREMENT_UNITS.find((unit) => unit === value) ?? "MINUTES";
}

/** Why an increment cannot be saved; null when `validIncrementForSchedule` accepts it. */
export type IncrementProblem = "range" | "wholeMinutes" | "wholeDays" | "daysNeedFullWeek" | "opening";

export function incrementProblem(settings: OpeningSchedule & IncrementSettings): IncrementProblem | null {
  if (validIncrementForSchedule(settings)) return null;
  const minutes = settings.slotGranularityMinutes;
  if (!Number.isFinite(minutes) || minutes < 1 || minutes > MAX_BOOKING_DURATION_MINUTES) return "range";
  if (settings.incrementUnit === "DAYS") {
    return minutes % INCREMENT_UNIT_MINUTES.DAYS === 0 ? "daysNeedFullWeek" : "wholeDays";
  }
  if (!Number.isInteger(minutes)) return "wholeMinutes";
  return "opening";
}

const INCREMENT_PROBLEM_KEYS = {
  range: "settings.errors.incrementRange",
  wholeMinutes: "settings.errors.incrementWholeMinutes",
  wholeDays: "settings.errors.incrementWholeDays",
  daysNeedFullWeek: "settings.errors.incrementDaysNeedFullWeek",
  opening: "settings.errors.incrementOpening",
} as const satisfies Record<IncrementProblem, string>;

/** The increment number and unit remain distinct, including 24 Hours and 1 Day. */
function TimeIncrementField({ form, id, disabled }: { form: FormStore; id: string; disabled: boolean }) {
  const { t } = useTranslation("booking");
  const field = useField(form, { path: ["slotGranularityMinutes"] });
  const unitField = useField(form, { path: ["incrementUnit"] });
  // Reading the whole input subscribes this field to the opening hours that decide Days and the fit checks.
  const values = getInput(form) as SchedulingSettings;
  const minutes = numberInput(field.input);
  const unit = incrementUnitInput(unitField.input);
  const factor = INCREMENT_UNIT_MINUTES[unit];
  const daysAvailable = openAllDayEveryDay(values);
  const problem: IncrementProblem | null =
    minutes === undefined
      ? field.errors?.length
        ? "range"
        : null
      : incrementProblem({
          ...values,
          slotGranularityMinutes: minutes,
          incrementUnit: unit,
        });
  return (
    <Field>
      <DurationUnitInput
        id={id}
        minutes={minutes}
        unit={unit}
        onMinutesChange={field.onChange}
        onUnitChange={unitField.onChange}
        unitLabel={t("settings.fields.incrementUnit")}
        daysAvailable={daysAvailable}
        min={unit === "DAYS" ? 1 : 1 / factor}
        step={unit === "DAYS" ? 1 : "any"}
        required
        disabled={disabled}
        ref={field.props.ref}
        onFocus={field.props.onFocus}
        onBlur={field.props.onBlur}
        aria-invalid={problem ? true : undefined}
        aria-describedby={problem ? `${id}-error` : undefined}
      />
      {problem ? (
        <FieldError id={`${id}-error`}>
          {t(INCREMENT_PROBLEM_KEYS[problem], { max: MAX_BOOKING_DURATION_MINUTES })}
        </FieldError>
      ) : null}
    </Field>
  );
}

/** The item maximum in elapsed minutes; Day increments need at least their nominal minutes, without divisibility. */
function MaximumDurationField({ form, id, disabled }: { form: FormStore; id: string; disabled: boolean }) {
  const { t } = useTranslation("booking");
  const maximumDuration = useField(form, { path: ["maxBookingDurationMinutes"] });
  // TimeIncrementField owns the increment's controls; these subscriptions only read it.
  const incrementField = useField(form, { path: ["slotGranularityMinutes"] });
  const unitField = useField(form, { path: ["incrementUnit"] });
  const maximum = numberInput(maximumDuration.input);
  const increment = numberInput(incrementField.input);
  const unit = incrementUnitInput(unitField.input);
  const [maximumUnit, setMaximumUnit] = useState(() => durationUnit(maximum ?? 0, unit));
  const invalid =
    maximum !== undefined &&
    increment !== undefined &&
    !validMaximumForIncrement(maximum, {
      slotGranularityMinutes: increment,
      incrementUnit: unit,
    });
  return (
    <Field>
      <DurationUnitInput
        id={id}
        minutes={maximum}
        unit={maximumUnit}
        onMinutesChange={maximumDuration.onChange}
        onUnitChange={setMaximumUnit}
        unitLabel={t("settings.fields.maximumDurationUnit")}
        min={0}
        step="any"
        required
        disabled={disabled}
        ref={maximumDuration.props.ref}
        onFocus={maximumDuration.props.onFocus}
        onBlur={maximumDuration.props.onBlur}
        aria-invalid={invalid || undefined}
        aria-describedby={[`${id}-description`, invalid ? `${id}-error` : null].filter(Boolean).join(" ")}
      />
      <FieldDescription id={`${id}-description`}>{t("settings.fields.maximumDurationDescription")}</FieldDescription>
      {invalid ? (
        <FieldError id={`${id}-error`}>
          {unit === "DAYS" && increment !== undefined
            ? t("settings.errors.maximumDurationDays", {
                minutes: increment,
                days: increment / INCREMENT_UNIT_MINUTES.DAYS,
              })
            : t("settings.errors.maximumDuration", {
                increment:
                  increment === undefined
                    ? ""
                    : formatIncrement({ slotGranularityMinutes: increment, incrementUnit: unit }, t),
                limit: formatDurationMinutes(MAX_BOOKING_DURATION_MINUTES),
              })}
        </FieldError>
      ) : null}
    </Field>
  );
}

/** The search entries for these fields, for a `SettingsLayout` that holds them in `section`. */
export function useSchedulingSettingsEntries(section: string): SettingsEntry[] {
  const { t } = useTranslation("booking");
  return [
    {
      id: "opening-hours",
      section,
      label: t("bookableItemDetails.fields.openingHours"),
      keywords: t("settings.search.openingHours"),
    },
    {
      id: "increment",
      section,
      label: t("settings.fields.granularity"),
      keywords: t("settings.search.increment"),
    },
    {
      id: "buffer-before",
      section,
      label: t("settings.fields.bufferBefore"),
      keywords: t("settings.search.buffer"),
    },
    {
      id: "buffer-after",
      section,
      label: t("settings.fields.bufferAfter"),
      keywords: t("settings.search.buffer"),
    },
    {
      id: "maximum-duration",
      section,
      label: t("settings.fields.maximumDuration"),
      keywords: t("settings.search.maximumDuration"),
    },
    {
      id: "double-booking",
      section,
      label: t("settings.fields.allowDoubleBooking"),
      keywords: t("settings.search.doubleBooking"),
    },
  ];
}

/** Scheduling controls shared by add-item, edit-item, and global-default forms. */
export function SchedulingSettingsFields({
  form,
  disabled = false,
  layout = "stacked",
}: {
  form: FormStore;
  disabled?: boolean;
  layout?: "stacked" | "inline";
}) {
  const { t } = useTranslation("booking");
  const id = useId();
  const allowDoubleBooking = useField(form, { path: ["allowDoubleBooking"] });
  const before = useField(form, { path: ["bufferBeforeMinutes"] });
  const after = useField(form, { path: ["bufferAfterMinutes"] });
  const bufferControl = (buffer: typeof before | typeof after, direction: "Before" | "After") => {
    const bufferId = `${id}-buffer-${direction}`;
    const errorId = `${bufferId}-error`;
    return (
      <div className="space-y-2">
        <Input
          id={bufferId}
          type="number"
          min={0}
          max={MAX_BUFFER_MINUTES}
          step={1}
          required
          disabled={disabled}
          value={numberInput(buffer.input) ?? ""}
          ref={buffer.props.ref}
          onFocus={buffer.props.onFocus}
          onBlur={buffer.props.onBlur}
          aria-invalid={Boolean(buffer.errors?.length) || undefined}
          aria-describedby={buffer.errors?.length ? errorId : undefined}
          onChange={(event) => buffer.onChange(event.currentTarget.valueAsNumber)}
        />
        {buffer.errors?.length ? (
          <FieldError id={errorId}>{t("settings.errors.buffer", { max: MAX_BUFFER_MINUTES })}</FieldError>
        ) : null}
      </div>
    );
  };
  const doubleBooking = (
    <Checkbox
      id={`${id}-double-booking`}
      checked={allowDoubleBooking.input === true}
      disabled={disabled}
      inputRef={allowDoubleBooking.props.ref}
      onCheckedChange={(checked) => allowDoubleBooking.onChange(checked)}
    />
  );
  const inline = layout === "inline";
  const rowClass = inline ? inlineFieldRowClassName : "space-y-2";
  const openingHours = <OpeningHoursEditor form={form} disabled={disabled} layout={layout} />;
  const maximumDuration = (
    <div className={rowClass} data-setting="maximum-duration">
      <FieldLabel htmlFor={`${id}-maximum-duration`}>
        {inline ? t("bookableItemDetails.fields.maximumDuration") : t("settings.fields.maximumDuration")}
      </FieldLabel>
      <MaximumDurationField form={form} id={`${id}-maximum-duration`} disabled={disabled} />
    </div>
  );
  const bufferRowClass = inline ? "min-w-0 space-y-2" : rowClass;
  const buffers = (
    <>
      <div className={bufferRowClass} data-setting="buffer-before">
        <FieldLabel htmlFor={`${id}-buffer-Before`}>
          {inline ? t("bookableItemDetails.fields.bufferBefore") : t("settings.fields.bufferBefore")}
        </FieldLabel>
        {bufferControl(before, "Before")}
      </div>
      <div className={bufferRowClass} data-setting="buffer-after">
        <FieldLabel htmlFor={`${id}-buffer-After`}>
          {inline ? t("bookableItemDetails.fields.bufferAfter") : t("settings.fields.bufferAfter")}
        </FieldLabel>
        {bufferControl(after, "After")}
      </div>
    </>
  );
  const legendAndRows = (
    <>
      <legend className={inline ? "sr-only" : "text-base font-medium"}>{t("settings.fields.legend")}</legend>
      {inline ? openingHours : null}
      <div className={rowClass} data-setting="increment">
        <FieldLabel htmlFor={`${id}-granularity`}>
          {inline ? t("bookableItemDetails.fields.granularity") : t("settings.fields.granularity")}
        </FieldLabel>
        <TimeIncrementField form={form} id={`${id}-granularity`} disabled={disabled} />
      </div>
      {inline ? null : openingHours}
      {inline ? maximumDuration : null}
      {inline ? (
        <div className={`grid min-w-0 grid-cols-2 items-start gap-4 ${inlineFieldSpanClassName}`}>{buffers}</div>
      ) : (
        buffers
      )}
      {inline ? null : maximumDuration}
      <div className={rowClass} data-setting="double-booking">
        <FieldLabel htmlFor={`${id}-double-booking`}>
          {inline ? t("bookableItemDetails.fields.doubleBooking") : t("settings.fields.allowDoubleBooking")}
        </FieldLabel>
        <div className="flex min-h-9 items-center">{doubleBooking}</div>
      </div>
    </>
  );
  return inline ? (
    <InlineFieldGroup render={<fieldset />}>{legendAndRows}</InlineFieldGroup>
  ) : (
    <fieldset className="space-y-6">{legendAndRows}</fieldset>
  );
}
