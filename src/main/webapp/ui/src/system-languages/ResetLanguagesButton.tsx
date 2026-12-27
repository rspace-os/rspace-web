import { type RefObject, useState } from "react";
import { useTranslation } from "react-i18next";
import { useResetAllLanguagePreferences } from "@/modules/common/api/v2/generated/admin/admin";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/modules/common/ui/alert-dialog";
import { Button } from "@/modules/common/ui/button";
import { FieldError } from "@/modules/common/ui/field";
import { failureMessage, type LanguageSettings } from "./languageSettingsApi";

/** What people get instead of the language they chose, under the saved settings. */
function ResetConsequence({ settings }: { settings: LanguageSettings }) {
  const { t } = useTranslation("system");
  const language =
    settings.languages.find(({ tag }) => tag === settings.defaultLanguage)?.nativeName ?? settings.defaultLanguage;
  if (!settings.userChoiceEnabled) return t("languages.reset.descriptionEveryone", { language });
  if (settings.browserLanguageDetection) return t("languages.reset.descriptionBrowser", { language });
  return t("languages.reset.descriptionDefault", { language });
}

/** Clears the language every person chose, after a confirmation. It acts at once and leaves the unsaved form alone. */
export function ResetLanguagesButton({
  settings,
  disabled,
  dialogContainer,
}: {
  /** The saved settings, not the form's draft: they decide what people see after the reset. */
  settings: LanguageSettings;
  disabled: boolean;
  dialogContainer: RefObject<HTMLElement | null>;
}) {
  const { t } = useTranslation(["system", "common"]);
  const [open, setOpen] = useState(false);
  const reset = useResetAllLanguagePreferences({ mutation: { onSuccess: () => setOpen(false) } });

  return (
    <div className="flex flex-wrap items-center gap-3">
      <p role="status" className="text-sm text-muted-foreground">
        {reset.isSuccess ? t("languages.reset.done") : null}
      </p>
      <AlertDialog
        open={open}
        onOpenChange={(nextOpen) => {
          if (reset.isPending) return;
          if (nextOpen) reset.reset();
          setOpen(nextOpen);
        }}
      >
        <AlertDialogTrigger render={<Button type="button" variant="outline" size="sm" />} disabled={disabled}>
          {t("languages.reset.button")}
        </AlertDialogTrigger>
        <AlertDialogContent portalContainer={dialogContainer}>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("languages.reset.title")}</AlertDialogTitle>
            <AlertDialogDescription>
              <ResetConsequence settings={settings} />
            </AlertDialogDescription>
          </AlertDialogHeader>
          {reset.error ? (
            <FieldError role="alert">{failureMessage(reset.error, t("languages.reset.failed"))}</FieldError>
          ) : null}
          <AlertDialogFooter>
            <AlertDialogCancel disabled={reset.isPending}>{t("common:actions.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              type="button"
              variant="destructive"
              disabled={reset.isPending}
              aria-busy={reset.isPending}
              onClick={() => reset.mutate()}
            >
              {t("languages.reset.confirm")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
