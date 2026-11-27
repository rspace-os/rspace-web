import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { isEqual } from "es-toolkit";
import { CheckIcon, SaveIcon } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import {
  type BookingDisplayPreferencesDocument,
  bookingDisplayPreferencesQueryOptions,
  browserTimeZone,
  isValidTimeZone,
  minuteOfDay,
} from "@/modules/booking/domain/bookingDisplayPreferences";
import type { BookingDisplayPreferencesReplacement } from "@/modules/common/api/v2/generated/models/bookingDisplayPreferencesReplacement";
import {
  getGetMyBookingPreferencesQueryKey,
  useReplaceMyBookingPreferences,
  useResetMyBookingPreferences,
} from "@/modules/common/api/v2/generated/users/users";
import { BookingDisplayPreferencesReplacementSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { Button } from "@/modules/common/ui/button";
import { Separator } from "@/modules/common/ui/separator";
import { Heading } from "@/modules/common/ui/typography";
import { BookingDisplaySettingsFields } from "./BookingDisplaySettingsFields";
import { UserCalendarSubscription } from "./UserCalendarSubscription";

function inputFrom(
  document: Pick<
    BookingDisplayPreferencesDocument,
    "availabilityWindowStart" | "availabilityWindowEnd" | "timezoneMode" | "customTimezone"
  >,
): BookingDisplayPreferencesReplacement {
  return {
    availabilityWindowStart: document.availabilityWindowStart,
    availabilityWindowEnd: document.availabilityWindowEnd,
    timezoneMode: document.timezoneMode,
    customTimezone: document.customTimezone,
  };
}

export function BookingPreferencesContent() {
  const { t } = useTranslation("booking");
  const document = useSuspenseQuery(bookingDisplayPreferencesQueryOptions()).data;
  const [draft, setDraft] = useState<{
    baseline: BookingDisplayPreferencesReplacement;
    input: BookingDisplayPreferencesReplacement;
  }>();
  const input = draft?.input ?? inputFrom(document);
  const queryClient = useQueryClient();
  // Save answers with the stored document, so it goes straight into the cache. Reset answers with nothing, so the
  // generated invalidation refetches; the draft stays until that refetch lands so the form never shows the old values.
  const replace = useReplaceMyBookingPreferences({
    skipInvalidation: true,
    mutation: { onSuccess: (saved) => queryClient.setQueryData(getGetMyBookingPreferencesQueryKey(), saved) },
  });
  const reset = useResetMyBookingPreferences();
  const adoptResetDocument = async () => {
    await queryClient.refetchQueries({ queryKey: getGetMyBookingPreferencesQueryKey() }, { cancelRefetch: false });
    setDraft(undefined);
  };
  const browserZone = browserTimeZone() ?? document.institutionTimezone;

  const valid =
    v.safeParse(BookingDisplayPreferencesReplacementSchema, input).success &&
    minuteOfDay(input.availabilityWindowStart) < minuteOfDay(input.availabilityWindowEnd) &&
    (input.timezoneMode === "CUSTOM"
      ? Boolean(input.customTimezone && isValidTimeZone(input.customTimezone))
      : input.customTimezone == null);
  const dirty = draft !== undefined;
  const pending = replace.isPending || reset.isPending;
  const saved = replace.isSuccess && !dirty;

  return (
    <main className="space-y-6 p-4 sm:p-8">
      <DirtyNavigationGuard dirty={dirty} />
      <div>
        <Heading level={3} as="h1" className="mb-2">
          {t("preferences.title")}
        </Heading>
        <p className="text-sm text-muted-foreground">{t("preferences.description")}</p>
      </div>
      <Separator />
      <form
        className="max-w-2xl space-y-6"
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
        {reset.isSuccess && !dirty ? <p role="status">{t("preferences.resetComplete")}</p> : null}
        <div className="flex flex-wrap gap-3">
          <Button
            type="submit"
            disabled={pending || !dirty || !valid}
            aria-busy={replace.isPending}
            className={
              saved
                ? "bg-emerald-600 text-white hover:bg-emerald-700 disabled:opacity-100 dark:bg-emerald-500 dark:hover:bg-emerald-400"
                : undefined
            }
          >
            {saved ? <CheckIcon aria-hidden="true" /> : <SaveIcon aria-hidden="true" />}
            {saved ? t("preferences.actions.saved") : t("preferences.actions.save")}
          </Button>
          <Button
            type="button"
            variant="outline"
            disabled={pending || (!document.overridden && !dirty)}
            aria-busy={reset.isPending}
            onClick={() => {
              replace.reset();
              reset.mutate(undefined, { onSuccess: adoptResetDocument });
            }}
          >
            {t("preferences.actions.reset")}
          </Button>
        </div>
      </form>
      <Separator />
      <UserCalendarSubscription />
    </main>
  );
}
