import { Form, isDirty, reset, useForm } from "@formisch/react";
import { useSuspenseQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import {
  bookingNotificationPreferencesQuery,
  useReplaceBookingNotificationPreferences,
} from "@/modules/booking/domain/bookingNotificationSubscriptions";
import { useUnsubscribeMyBookingNotifications } from "@/modules/common/api/v2/generated/users/users";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { useCurrentUserQuery } from "@/modules/common/queries/currentUser";
import { SubmitOnEnter, useSettingsDraft } from "@/modules/common/settings/settingsDrafts";
import type { SettingsEntry } from "@/modules/common/settings/settingsSearch";
import { Button } from "@/modules/common/ui/button";
import { Switch } from "@/modules/common/ui/switch";
import { Heading } from "@/modules/common/ui/typography";
import {
  BookingNotificationChoiceFields,
  BookingNotificationChoiceSchema,
  bookingNotificationChoice,
} from "./BookingNotificationChoiceFields";

export function useBookingNotificationSettingsEntries(): SettingsEntry[] {
  const { t } = useTranslation("booking");
  const keywords = t("preferences.search.notifications");
  return [
    { id: "auto-subscribe", label: t("notificationSubscriptions.preferences.autoSubscribe.label") },
    { id: "notify-own-actions", label: t("notificationSubscriptions.preferences.ownActions.label") },
    { id: "unsubscribe-all", label: t("notificationSubscriptions.preferences.unsubscribeAll") },
  ].map((entry) => ({ ...entry, section: "notifications", keywords }));
}

export function BookingNotificationPreferencesSection() {
  const { data: currentUser } = useCurrentUserQuery();
  return <BookingNotificationPreferencesForUser key={currentUser.id} />;
}

function BookingNotificationPreferencesForUser() {
  const { t } = useTranslation("booking");
  const preferences = useSuspenseQuery(bookingNotificationPreferencesQuery()).data;
  if (preferences.autoSubscribeOwnedItems === undefined || preferences.notifyOwnActions === undefined) {
    throw new Error("Notification preferences are unavailable");
  }
  const autoSubscribeOwnedItems = preferences.autoSubscribeOwnedItems;
  const form = useForm({
    schema: BookingNotificationChoiceSchema,
    initialInput: bookingNotificationChoice(autoSubscribeOwnedItems),
  });
  const replace = useReplaceBookingNotificationPreferences();
  const [unsubscribeCount, setUnsubscribeCount] = useState<number>();
  const unsubscribeAll = useUnsubscribeMyBookingNotifications({
    mutation: {
      onSuccess: (result) => {
        if (result.updatedCount === undefined) throw new Error("Unsubscribe count is unavailable");
        setUnsubscribeCount(result.updatedCount);
      },
    },
  });
  const [ownActions, setOwnActions] = useState<boolean>();
  const notifyOwnActions = ownActions ?? preferences.notifyOwnActions;
  const dirty = isDirty(form) || ownActions !== undefined;
  const pending = replace.isPending;
  const formId = useSettingsDraft({
    changedSections: dirty ? ["notifications"] : [],
    valid: true,
    pending,
    saved: replace.isSuccess && !dirty,
    failed: replace.isError,
    onDiscard: () => {
      reset(form, { initialInput: bookingNotificationChoice(autoSubscribeOwnedItems) });
      setOwnActions(undefined);
      replace.reset();
    },
  });

  useEffect(() => {
    if (!dirty) reset(form, { initialInput: bookingNotificationChoice(autoSubscribeOwnedItems) });
  }, [dirty, form, autoSubscribeOwnedItems]);

  return (
    <section
      className="space-y-4"
      aria-labelledby="booking-notifications-heading"
      data-settings-section="notifications"
    >
      <DirtyNavigationGuard dirty={dirty} />
      <Heading level={4} as="h2" id="booking-notifications-heading">
        {t("notificationSubscriptions.preferences.title")}
      </Heading>
      <Form
        of={form}
        id={formId}
        className="space-y-3 rounded-sm border p-4"
        onSubmit={(input) => {
          if (!dirty || pending) return;
          replace.reset();
          replace.mutate(
            { data: { autoSubscribeOwnedItems: input.choice === "ON", notifyOwnActions } },
            {
              onSuccess: (saved) => {
                if (saved.autoSubscribeOwnedItems === undefined)
                  throw new Error("Notification preferences are unavailable");
                reset(form, { initialInput: bookingNotificationChoice(saved.autoSubscribeOwnedItems) });
                setOwnActions(undefined);
              },
            },
          );
        }}
      >
        <div data-setting="auto-subscribe">
          <BookingNotificationChoiceFields
            form={form}
            labelKey="notificationSubscriptions.preferences.autoSubscribe.label"
            descriptionKey="notificationSubscriptions.preferences.autoSubscribe.description"
            disabled={pending}
          />
        </div>
        <div className="space-y-2" data-setting="notify-own-actions">
          <label htmlFor="notify-own-actions" className="flex items-center gap-3">
            <Switch
              id="notify-own-actions"
              checked={notifyOwnActions}
              disabled={pending}
              aria-describedby="own-actions-help"
              onCheckedChange={(checked) => {
                replace.reset();
                setOwnActions(checked === preferences.notifyOwnActions ? undefined : checked);
              }}
            />
            {t("notificationSubscriptions.preferences.ownActions.label")}
          </label>
          <p id="own-actions-help" className="text-sm text-muted-foreground">
            {t("notificationSubscriptions.preferences.ownActions.description")}
          </p>
        </div>
        {replace.isError ? (
          <p role="alert" className="text-sm text-destructive">
            {t("notificationSubscriptions.preferences.saveError")}
          </p>
        ) : null}
        <SubmitOnEnter />
      </Form>
      <div className="space-y-3 rounded-sm border p-4" data-setting="unsubscribe-all">
        <p className="text-sm text-muted-foreground">
          {t("notificationSubscriptions.preferences.existingSubscriptions.description")}
        </p>
        {unsubscribeAll.isError ? (
          <p role="alert" className="text-sm text-destructive">
            {t("notificationSubscriptions.preferences.unsubscribeError")}
          </p>
        ) : null}
        {unsubscribeCount !== undefined ? (
          <p role="status" className="text-sm text-muted-foreground">
            {t("notificationSubscriptions.preferences.unsubscribed", { count: unsubscribeCount })}
          </p>
        ) : null}
        <Button
          type="button"
          variant="outline"
          disabled={unsubscribeAll.isPending}
          aria-busy={unsubscribeAll.isPending}
          onClick={() => {
            setUnsubscribeCount(undefined);
            unsubscribeAll.mutate();
          }}
        >
          {t("notificationSubscriptions.preferences.unsubscribeAll")}
        </Button>
      </div>
    </section>
  );
}
