import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { isEqual, pick } from "es-toolkit";
import { BellIcon, CalendarIcon, ClockIcon, GlobeIcon, WatchIcon } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import {
  type BookingDisplayPreferencesDocument,
  BookingDisplayPreferencesFormSchema,
  bookingDisplayPreferencesQueryOptions,
  browserTimeZone,
  displayPreferenceReplacementFieldNames,
} from "@/modules/booking/domain/bookingDisplayPreferences";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import {
  getGetMyBookingPreferencesQueryKey,
  resetMyBookingPreferences,
  useReplaceMyBookingPreferences,
} from "@/modules/common/api/v2/generated/users/users";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { SettingsLayout } from "@/modules/common/settings/SettingsLayout";
import { SubmitOnEnter, useSettingsDraft } from "@/modules/common/settings/settingsDrafts";
import { Button } from "@/modules/common/ui/button";
import { Separator } from "@/modules/common/ui/separator";
import { Heading } from "@/modules/common/ui/typography";
import { BookingDisplaySettingsFields, useBookingDisplaySettingsEntries } from "./BookingDisplaySettingsFields";
import {
  BookingNotificationPreferencesSection,
  useBookingNotificationSettingsEntries,
} from "./BookingNotificationPreferencesSection";
import { UserCalendarSubscription } from "./UserCalendarSubscription";

function inputFrom(document: BookingDisplayPreferencesDocument): BookingDisplayPreferencesReplacement {
  return pick(document, displayPreferenceReplacementFieldNames);
}

/** The sections whose fields differ between two versions of the display settings. */
function changedSections(
  left: BookingDisplayPreferencesReplacement,
  right: BookingDisplayPreferencesReplacement,
): string[] {
  const fieldsBySection = {
    "availability-window": ["availabilityWindowStart", "availabilityWindowEnd"],
    "time-zone": ["timezoneMode", "customTimezone"],
    "time-format": ["timeFormat"],
  } as const;
  return Object.entries(fieldsBySection)
    .filter(([, fields]) => !isEqual(pick(left, fields), pick(right, fields)))
    .map(([section]) => section);
}

export function BookingPreferencesContent() {
  const { t } = useTranslation("booking");
  const displayEntries = useBookingDisplaySettingsEntries();
  const notificationEntries = useBookingNotificationSettingsEntries();
  return (
    <main className="space-y-6 p-4 sm:p-8">
      <div>
        <Heading level={3} as="h1" className="mb-2">
          {t("preferences.title")}
        </Heading>
        <p className="text-sm text-muted-foreground">{t("preferences.description")}</p>
      </div>
      <Separator />
      <SettingsLayout
        sections={[
          { id: "availability-window", title: t("preferences.availabilityWindow.legend"), icon: ClockIcon },
          { id: "time-zone", title: t("preferences.timezone.legend"), icon: GlobeIcon },
          { id: "time-format", title: t("preferences.timeFormat.legend"), icon: WatchIcon },
          { id: "notifications", title: t("notificationSubscriptions.preferences.title"), icon: BellIcon },
          { id: "calendar-subscription", title: t("preferences.calendarSubscription.title"), icon: CalendarIcon },
        ]}
        entries={[
          ...displayEntries,
          { id: "reset", label: t("preferences.actions.reset"), keywords: t("preferences.search.reset") },
          ...notificationEntries,
          {
            id: "calendar-subscription",
            section: "calendar-subscription",
            label: t("preferences.calendarSubscription.copyPrompt"),
            keywords: t("preferences.search.calendarSubscription"),
          },
        ]}
      >
        <div className="space-y-6">
          <BookingDisplayPreferencesForm />
          <Separator />
          <BookingNotificationPreferencesSection />
          <Separator />
          <UserCalendarSubscription />
        </div>
      </SettingsLayout>
    </main>
  );
}

function BookingDisplayPreferencesForm() {
  const { t } = useTranslation("booking");
  const document = useSuspenseQuery(bookingDisplayPreferencesQueryOptions()).data;
  const [draft, setDraft] = useState<{
    baseline: BookingDisplayPreferencesReplacement;
    input: BookingDisplayPreferencesReplacement;
  }>();
  const input = draft?.input ?? inputFrom(document);
  const queryClient = useQueryClient();
  // Save answers with the stored document, so it goes straight into the cache. Reset answers with nothing, so it stays
  // pending until the defaults are loaded: the form is locked meanwhile, and a failed load is reported as a failure.
  const replace = useReplaceMyBookingPreferences({
    skipInvalidation: true,
    mutation: { onSuccess: (saved) => queryClient.setQueryData(getGetMyBookingPreferencesQueryKey(), saved) },
  });
  const reset = useMutation({
    mutationFn: async () => {
      await resetMyBookingPreferences();
      await queryClient.refetchQueries({ queryKey: getGetMyBookingPreferencesQueryKey() }, { throwOnError: true });
    },
    onSuccess: () => setDraft(undefined),
  });
  const browserZone = browserTimeZone() ?? document.institutionTimezone;

  const valid = v.is(BookingDisplayPreferencesFormSchema, input);
  const dirty = draft !== undefined;
  const pending = replace.isPending || reset.isPending;
  const formId = useSettingsDraft({
    changedSections: draft ? changedSections(draft.input, draft.baseline) : [],
    valid,
    pending,
    saved: replace.isSuccess && !dirty,
    failed: replace.isError || reset.isError,
    onDiscard: () => {
      replace.reset();
      reset.reset();
      setDraft(undefined);
    },
  });

  return (
    <>
      <DirtyNavigationGuard dirty={dirty} />
      <form
        id={formId}
        className="space-y-6"
        onSubmit={(event) => {
          event.preventDefault();
          if (valid && dirty && !pending) {
            reset.reset();
            replace.mutate({ data: input }, { onSuccess: () => setDraft(undefined) });
          }
        }}
      >
        <BookingDisplaySettingsFields
          value={input}
          onChange={(value) => {
            replace.reset();
            reset.reset();
            setDraft((current) => {
              const baseline = current?.baseline ?? inputFrom(document);
              return isEqual(value, baseline) ? undefined : { baseline, input: value };
            });
          }}
          browserTimezone={browserZone}
          institutionTimezone={document.institutionTimezone}
          disabled={pending}
        />
        {replace.isError || reset.isError ? (
          <p role="alert" className="text-sm text-destructive">
            {t("preferences.errors.save")}
          </p>
        ) : null}
        <p role="status" className={reset.isSuccess && !dirty ? "text-sm text-muted-foreground" : "sr-only"}>
          {reset.isSuccess && !dirty ? t("preferences.resetComplete") : null}
        </p>
        <div className="w-fit" data-setting="reset">
          <Button
            type="button"
            variant="outline"
            disabled={pending || (!document.overridden && !dirty)}
            aria-busy={reset.isPending}
            onClick={() => {
              replace.reset();
              reset.mutate();
            }}
          >
            {t("preferences.actions.reset")}
          </Button>
        </div>
        <SubmitOnEnter />
      </form>
    </>
  );
}
