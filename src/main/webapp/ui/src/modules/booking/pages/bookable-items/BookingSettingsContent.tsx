import { Form, isDirty, reset, useForm } from "@formisch/react";
import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { isEqual, pick } from "es-toolkit";
import { CalendarClockIcon, MonitorIcon } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import {
  SchedulingSettingsFields,
  useSchedulingSettingsEntries,
} from "@/modules/booking/configuration/SchedulingSettingsFields";
import { bookingAdminSettingsQuery, saveBookingSettings } from "@/modules/booking/configuration/schedulingSettingsApi";
import {
  type BookingAdminSettings,
  type SchedulingSettings,
  SchedulingSettingsSchema,
} from "@/modules/booking/configuration/schedulingSettingsSchema";
import {
  browserTimeZone,
  displayPreferenceReplacementFieldNames,
  hasValidAvailabilityWindow,
  hasValidCustomTimezone,
} from "@/modules/booking/domain/bookingDisplayPreferences";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import {
  getGetAdminBookingSettingsQueryKey,
  invalidateGetBookingSettings,
} from "@/modules/common/api/v2/generated/booking-settings/booking-settings";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import { invalidateGetMyBookingPreferences } from "@/modules/common/api/v2/generated/users/users";
import { BookingDisplayPreferencesReplacementSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { SettingsLayout } from "@/modules/common/settings/SettingsLayout";
import { SubmitOnEnter, useSettingsDraft } from "@/modules/common/settings/settingsDrafts";
import { FieldError } from "@/modules/common/ui/field";
import { Separator } from "@/modules/common/ui/separator";
import { Heading } from "@/modules/common/ui/typography";
import {
  BookingDisplaySettingsFields,
  useBookingDisplaySettingsEntries,
} from "../preferences/BookingDisplaySettingsFields";

function displayInput(settings: BookingAdminSettings): BookingDisplayPreferencesReplacement {
  return pick(settings, displayPreferenceReplacementFieldNames);
}

export function BookingSettingsContent() {
  const { t } = useTranslation("booking");
  const schedulingEntries = useSchedulingSettingsEntries("scheduling");
  const displayEntries = useBookingDisplaySettingsEntries("display-defaults");
  return (
    <main className="p-4 sm:p-8">
      <Heading level={3} as="h1" className="mb-2">
        {t("settings.title")}
      </Heading>
      <p className="mb-5 text-sm text-muted-foreground">{t("settings.description")}</p>
      <Separator className="mb-6" />
      <SettingsLayout
        sections={[
          { id: "scheduling", title: t("settings.fields.legend"), icon: CalendarClockIcon },
          { id: "display-defaults", title: t("settings.displayDefaults.title"), icon: MonitorIcon },
        ]}
        entries={[...schedulingEntries, ...displayEntries]}
      >
        <BookingSettingsForm />
      </SettingsLayout>
    </main>
  );
}

function BookingSettingsForm() {
  const { t } = useTranslation("booking");

  const queryClient = useQueryClient();
  const loadedSettings = useSuspenseQuery(bookingAdminSettingsQuery()).data;
  const [settings, setSettings] = useState(loadedSettings);
  const [editorVersion, setEditorVersion] = useState(0);
  const [displaySettings, setDisplaySettings] = useState(() => displayInput(settings));
  const form = useForm({ schema: SchedulingSettingsSchema, initialInput: settings });
  const adoptSettings = (next: typeof settings) => {
    setSettings(next);
    reset(form, { initialInput: next });
    setDisplaySettings(displayInput(next));
    setEditorVersion((version) => version + 1);
  };
  const mutation = useMutation({
    mutationFn: (input: SchedulingSettings) =>
      saveBookingSettings(
        {
          ...input,
          ...displaySettings,
        },
        settings.etag,
      ),
    onSuccess: async (saved) => {
      // The saved document goes into the cache first, so a failed refetch cannot bring back the values it replaced.
      queryClient.setQueryData(getGetAdminBookingSettingsQueryKey(), saved.response);
      adoptSettings(saved.settings);
      await invalidateGetBookingSettings(queryClient);
      await invalidateGetMyBookingPreferences(queryClient);
    },
  });
  const preferenceValues = { ...displaySettings, customTimezone: displaySettings.customTimezone ?? null };
  const displaySettingsValid =
    v.safeParse(BookingDisplayPreferencesReplacementSchema, displaySettings).success &&
    hasValidAvailabilityWindow(preferenceValues) &&
    hasValidCustomTimezone(preferenceValues);
  const schedulingDirty = isDirty(form);
  const displayDirty = !isEqual(displaySettings, displayInput(settings));
  const dirty = schedulingDirty || displayDirty;
  const formId = useSettingsDraft({
    changedSections: [...(schedulingDirty ? ["scheduling"] : []), ...(displayDirty ? ["display-defaults"] : [])],
    valid: displaySettingsValid,
    pending: mutation.isPending,
    saved: mutation.isSuccess && !dirty,
    failed: mutation.isError,
    onDiscard: () => {
      adoptSettings(settings);
      mutation.reset();
    },
  });

  return (
    <>
      <DirtyNavigationGuard dirty={dirty} />
      <Form
        of={form}
        id={formId}
        className="space-y-8"
        onSubmit={(input) => {
          if (mutation.isPending || !dirty || !displaySettingsValid) return;
          return mutation.mutateAsync(input);
        }}
      >
        <div data-settings-section="scheduling">
          <SchedulingSettingsFields key={editorVersion} form={form} disabled={mutation.isPending} />
        </div>
        <Separator />
        <section
          className="space-y-4"
          aria-labelledby="booking-display-defaults-heading"
          data-settings-section="display-defaults"
        >
          <div>
            <Heading level={3} as="h2" id="booking-display-defaults-heading">
              {t("settings.displayDefaults.title")}
            </Heading>
            <p className="text-sm text-muted-foreground">{t("settings.displayDefaults.description")}</p>
          </div>
          <BookingDisplaySettingsFields
            value={{ ...displaySettings, customTimezone: displaySettings.customTimezone ?? null }}
            onChange={setDisplaySettings}
            browserTimezone={browserTimeZone() ?? settings.institutionTimezone}
            institutionTimezone={settings.institutionTimezone}
            disabled={mutation.isPending}
          />
        </section>
        {!displaySettingsValid ? <FieldError>{t("preferences.errors.invalid")}</FieldError> : null}
        {mutation.isError ? (
          <FieldError>
            {t(
              mutation.error instanceof ApiV2ProblemError && mutation.error.status === 412
                ? "settings.errors.stale"
                : "settings.errors.save",
            )}
          </FieldError>
        ) : null}
        <SubmitOnEnter />
      </Form>
    </>
  );
}
