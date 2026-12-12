import { Form, isDirty, useForm } from "@formisch/react";
import { pick } from "es-toolkit";
import { useEffect, useLayoutEffect, useState } from "react";

import { useTranslation } from "react-i18next";
import * as v from "valibot";
import { SchedulingSettingsFields } from "@/modules/booking/configuration/SchedulingSettingsFields";
import {
  SchedulingSettingsSchema,
  schedulingSettingsEntries,
  schedulingSettingsFieldNames,
} from "@/modules/booking/configuration/schedulingSettingsSchema";
import type { BookingConfigurationsUpdate } from "@/modules/common/api/v2/generated/models/bookingConfigurationsUpdate";
import { BookingConfigurationsUpdateSchema } from "@/modules/common/api/v2/generated/valibot/schemas";
import { RenderFields } from "@/modules/common/collection-form/RenderFields";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/modules/common/ui/alert-dialog";
import { type BookingConfiguration, bookingConfigurationFields } from "./bookingConfiguration";

const bookableItemConfigurationFormSchema = v.intersect([
  v.object({ ...BookingConfigurationsUpdateSchema.entries, enabled: v.boolean(), ...schedulingSettingsEntries }),
  SchedulingSettingsSchema,
]);

function configurationInput(configuration: BookingConfiguration) {
  return {
    ...pick(configuration, ["enabled", ...schedulingSettingsFieldNames]),
  };
}

/** Each edit session keeps the version and input it opened with, even after a refetch. */
function SaveErrorAlert({ staleEdit, failed }: { staleEdit: boolean; failed: boolean }) {
  const { t } = useTranslation("booking");
  if (!staleEdit && !failed) return null;
  return (
    <p role="alert" className="text-sm text-destructive">
      {staleEdit ? t("bookableItems.staleEdit") : t("bookableItems.editError")}
    </p>
  );
}

export function BookableItemConfigurationForm({
  configuration,
  formId,
  pending,
  staleEdit,
  failed,
  onSubmit,
  onSaveBlockedChange,
  onDirtyChange,
}: {
  configuration: BookingConfiguration;
  formId: string;
  pending: boolean;
  staleEdit: boolean;
  failed: boolean;
  onDirtyChange: (dirty: boolean) => void;
  onSubmit: (input: BookingConfigurationsUpdate, version: number) => Promise<unknown>;
  /** True until a field changes; the owner disables Save. */
  onSaveBlockedChange?: (blocked: boolean) => void;
}) {
  const { t } = useTranslation(["booking", "common"]);
  const [version] = useState(configuration.configurationVersion);
  const [openedEnabled] = useState(configuration.enabled);
  const [pendingDisable, setPendingDisable] = useState<{
    input: BookingConfigurationsUpdate;
    version: number;
  } | null>(null);
  const form = useForm({
    schema: bookableItemConfigurationFormSchema,
    initialInput: configurationInput(configuration),
  });
  const dirty = isDirty(form);
  useLayoutEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);
  useEffect(() => {
    onSaveBlockedChange?.(!dirty);
  }, [dirty, onSaveBlockedChange]);
  return (
    <>
      <Form
        id={formId}
        of={form}
        className="min-w-0 space-y-4"
        onSubmit={(input) => {
          if (!dirty) return;
          if (openedEnabled && !input.enabled) {
            setPendingDisable({ input, version });
            return;
          }
          return onSubmit(input, version);
        }}
      >
        <RenderFields
          fields={bookingConfigurationFields.filter((field) => field.name !== "target" && field.name !== "timezone")}
          form={form}
          disabled={pending}
          layout="inline"
        />
        <SchedulingSettingsFields form={form} disabled={pending} layout="inline" />
        <SaveErrorAlert staleEdit={staleEdit} failed={failed} />
      </Form>
      <AlertDialog
        open={pendingDisable !== null}
        onOpenChange={(open) => {
          if (!open) setPendingDisable(null);
        }}
      >
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("bookableItemDetails.disableDialog.title", {})}</AlertDialogTitle>
            <AlertDialogDescription>
              {t("bookableItemDetails.disableDialog.description", {
                item: configuration.target?.value.name ?? t("common:values.unknownItem"),
              })}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={pending}>{t("common:actions.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              disabled={pending}
              onClick={() => {
                const submission = pendingDisable;
                setPendingDisable(null);
                if (submission) void onSubmit(submission.input, submission.version).catch(() => undefined);
              }}
            >
              {t("bookableItemDetails.disableDialog.confirm", {})}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </>
  );
}
