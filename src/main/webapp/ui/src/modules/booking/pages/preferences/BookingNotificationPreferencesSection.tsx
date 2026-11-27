import { Form, isDirty, reset, useField, useForm } from "@formisch/react";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { type Ref, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import {
  bookingNotificationPreferencesQuery,
  invalidateBookingNotificationSubscriptions,
  useReplaceBookingNotificationPreferences,
} from "@/modules/booking/domain/bookingNotificationSubscriptions";
import type { BookingNotificationPreferences } from "@/modules/common/api/v2/generated/models/bookingNotificationPreferences";
import { useUnsubscribeMyBookingNotifications } from "@/modules/common/api/v2/generated/users/users";
import { DirtyNavigationGuard } from "@/modules/common/navigation/DirtyNavigationGuard";
import { useCurrentUserQuery } from "@/modules/common/queries/currentUser";
import { SubmitOnEnter, useSettingsDraft } from "@/modules/common/settings/settingsDrafts";
import type { SettingsEntry } from "@/modules/common/settings/settingsSearch";
import { Button } from "@/modules/common/ui/button";
import { Checkbox } from "@/modules/common/ui/checkbox";
import { Field, FieldContent, FieldDescription, FieldLabel } from "@/modules/common/ui/field";
import { Switch } from "@/modules/common/ui/switch";
import { Heading } from "@/modules/common/ui/typography";
import {
  BookingNotificationChoiceFields,
  BookingNotificationChoiceSchema,
  bookingNotificationChoice,
} from "./BookingNotificationChoiceFields";

const NotificationPreferencesFormSchema = v.object({
  notifyOwnActions: v.boolean(),
  notifyOnCreated: v.boolean(),
  notifyOnCancelled: v.boolean(),
  ...BookingNotificationChoiceSchema.entries,
});

type NotificationPreferencesForm = v.InferOutput<typeof NotificationPreferencesFormSchema>;

function formInput(preferences: BookingNotificationPreferences): NotificationPreferencesForm {
  if (
    preferences.autoSubscribeOwnedItems === undefined ||
    preferences.notifyOwnActions === undefined ||
    preferences.notifyOnCreated === undefined ||
    preferences.notifyOnCancelled === undefined
  ) {
    throw new Error("Notification preferences are unavailable");
  }
  return {
    notifyOwnActions: preferences.notifyOwnActions,
    notifyOnCreated: preferences.notifyOnCreated,
    notifyOnCancelled: preferences.notifyOnCancelled,
    ...bookingNotificationChoice(preferences.autoSubscribeOwnedItems),
  };
}

function NotificationToggle({
  id,
  label,
  checked,
  disabled,
  inputRef,
  onCheckedChange,
}: {
  id: string;
  label: string;
  checked: boolean;
  disabled: boolean;
  inputRef: Ref<HTMLInputElement>;
  onCheckedChange: (checked: boolean) => void;
}) {
  return (
    <Field orientation="horizontal" data-disabled={disabled} data-setting={id}>
      <Checkbox
        id={id}
        className="rounded-sm"
        checked={checked}
        disabled={disabled}
        inputRef={inputRef}
        onCheckedChange={onCheckedChange}
      />
      <FieldLabel htmlFor={id}>{label}</FieldLabel>
    </Field>
  );
}

export function useBookingNotificationSettingsEntries(): SettingsEntry[] {
  const { t } = useTranslation("booking");
  const keywords = t("preferences.search.notifications");
  return [
    { id: "booking-notify-on-created", label: t("notificationSubscriptions.preferences.events.created") },
    { id: "booking-notify-on-cancelled", label: t("notificationSubscriptions.preferences.events.cancelled") },
    { id: "auto-subscribe", label: t("notificationSubscriptions.preferences.autoSubscribe.label") },
    { id: "email-delivery", label: t("notificationSubscriptions.preferences.emailDelivery.change") },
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
  const preferences = useSuspenseQuery({
    ...bookingNotificationPreferencesQuery(),
  }).data;
  const form = useForm({
    schema: NotificationPreferencesFormSchema,
    initialInput: formInput(preferences),
  });
  const notifyOwnActions = useField(form, { path: ["notifyOwnActions"] });
  const notifyOnCreated = useField(form, { path: ["notifyOnCreated"] });
  const notifyOnCancelled = useField(form, { path: ["notifyOnCancelled"] });
  const replace = useReplaceBookingNotificationPreferences();
  const queryClient = useQueryClient();
  const [unsubscribeCount, setUnsubscribeCount] = useState<number>();
  const unsubscribeAll = useUnsubscribeMyBookingNotifications({
    mutation: {
      onSuccess: (result) => {
        if (result.updatedCount === undefined) throw new Error("Unsubscribe count is unavailable");
        setUnsubscribeCount(result.updatedCount);
        void invalidateBookingNotificationSubscriptions(queryClient);
      },
    },
  });
  const dirty = isDirty(form);
  const pending = replace.isPending;
  const formId = useSettingsDraft({
    changedSections: dirty ? ["notifications"] : [],
    valid: true,
    pending,
    saved: replace.isSuccess && !dirty,
    failed: replace.isError,
    onDiscard: () => {
      reset(form, { initialInput: formInput(preferences) });
      replace.reset();
    },
  });

  // Copies a background refresh into a clean form only; a remount would destroy a dirty draft.
  useEffect(() => {
    if (!dirty) {
      reset(form, {
        initialInput: formInput(preferences),
      });
    }
  }, [
    dirty,
    form,
    preferences.autoSubscribeOwnedItems,
    preferences.notifyOwnActions,
    preferences.notifyOnCreated,
    preferences.notifyOnCancelled,
  ]);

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
        className="space-y-4 rounded-sm border p-4"
        onSubmit={(input) => {
          if (!dirty || pending) return;
          replace.reset();
          replace.mutate(
            {
              data: {
                autoSubscribeOwnedItems: input.choice === "ON",
                notifyOwnActions: input.notifyOwnActions,
                notifyOnCreated: input.notifyOnCreated,
                notifyOnCancelled: input.notifyOnCancelled,
              },
            },
            {
              onSuccess: (saved) => reset(form, { initialInput: formInput(saved) }),
            },
          );
        }}
      >
        <div className="space-y-3">
          <p className="text-sm text-muted-foreground">
            {t("notificationSubscriptions.preferences.events.description")}
          </p>
          <NotificationToggle
            id="booking-notify-on-created"
            label={t("notificationSubscriptions.preferences.events.created")}
            checked={notifyOnCreated.input === true}
            disabled={pending}
            inputRef={notifyOnCreated.props.ref}
            onCheckedChange={notifyOnCreated.onChange}
          />
          <NotificationToggle
            id="booking-notify-on-cancelled"
            label={t("notificationSubscriptions.preferences.events.cancelled")}
            checked={notifyOnCancelled.input === true}
            disabled={pending}
            inputRef={notifyOnCancelled.props.ref}
            onCheckedChange={notifyOnCancelled.onChange}
          />
        </div>
        <div data-setting="auto-subscribe">
          <BookingNotificationChoiceFields
            form={form}
            label={t("notificationSubscriptions.preferences.autoSubscribe.label")}
            description={t("notificationSubscriptions.preferences.autoSubscribe.description")}
            disabled={pending}
          />
        </div>
        <p className="text-sm text-muted-foreground" data-setting="email-delivery">
          {preferences.emailDelivery
            ? t("notificationSubscriptions.preferences.emailDelivery.on")
            : t("notificationSubscriptions.preferences.emailDelivery.off")}{" "}
          <a className="underline underline-offset-4" href="/userform#prefContainer">
            {t("notificationSubscriptions.preferences.emailDelivery.change")}
          </a>
        </p>
        {replace.isError ? (
          <p role="alert" className="text-sm text-destructive">
            {t("notificationSubscriptions.preferences.saveError")}
          </p>
        ) : null}
        <Field orientation="horizontal" data-setting="notify-own-actions">
          <FieldContent>
            <FieldLabel htmlFor="notify-own-actions">
              {t("notificationSubscriptions.preferences.ownActions.label")}
            </FieldLabel>
            <FieldDescription id="notify-own-actions-description">
              {t("notificationSubscriptions.preferences.ownActions.description")}
            </FieldDescription>
          </FieldContent>
          <Switch
            id="notify-own-actions"
            checked={notifyOwnActions.input ?? false}
            disabled={pending}
            aria-describedby="notify-own-actions-description"
            onCheckedChange={(checked) => notifyOwnActions.onChange(checked)}
          />
        </Field>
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
        <p role="status" className={unsubscribeCount !== undefined ? "text-sm text-muted-foreground" : "sr-only"}>
          {unsubscribeCount !== undefined
            ? t("notificationSubscriptions.preferences.unsubscribed", { count: unsubscribeCount })
            : null}
        </p>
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
