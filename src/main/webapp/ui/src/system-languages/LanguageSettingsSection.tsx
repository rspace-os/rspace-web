import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { CheckIcon, SaveIcon } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import type { AdminLanguage } from "@/modules/common/api/v2/generated/models/adminLanguage";
import { Button } from "@/modules/common/ui/button";
import { Checkbox } from "@/modules/common/ui/checkbox";
import { FieldError } from "@/modules/common/ui/field";
import { RadioGroup, RadioGroupItem } from "@/modules/common/ui/radio-group";
import { Spinner } from "@/modules/common/ui/spinner";
import { Heading } from "@/modules/common/ui/typography";
import {
  type LanguageSettings,
  type LanguageSettingsDraft,
  languageSettingsQuery,
  languageSettingsQueryKey,
  saveLanguageSettings,
} from "./languageSettingsApi";

function toDraft(settings: LanguageSettings): LanguageSettingsDraft {
  return {
    enabledLanguages: settings.languages.filter((language) => language.enabled).map((language) => language.tag),
    defaultLanguage: settings.defaultLanguage,
    userChoiceEnabled: settings.userChoiceEnabled,
    browserLanguageDetection: settings.browserLanguageDetection,
  };
}

/** The three choices over the two stored switches: with choice off, browser detection is off too. */
type Audience = "everyone" | "choose" | "browser";

const AUDIENCES = ["everyone", "choose", "browser"] as const satisfies readonly Audience[];

const AUDIENCE_SWITCHES: Record<
  Audience,
  Pick<LanguageSettingsDraft, "userChoiceEnabled" | "browserLanguageDetection">
> = {
  everyone: { userChoiceEnabled: false, browserLanguageDetection: false },
  choose: { userChoiceEnabled: true, browserLanguageDetection: false },
  browser: { userChoiceEnabled: true, browserLanguageDetection: true },
};

const audienceOf = (draft: LanguageSettingsDraft): Audience =>
  !draft.userChoiceEnabled ? "everyone" : draft.browserLanguageDetection ? "browser" : "choose";

const sameDraft = (a: LanguageSettingsDraft, b: LanguageSettingsDraft) =>
  a.defaultLanguage === b.defaultLanguage &&
  a.userChoiceEnabled === b.userChoiceEnabled &&
  a.browserLanguageDetection === b.browserLanguageDetection &&
  a.enabledLanguages.length === b.enabledLanguages.length &&
  a.enabledLanguages.every((tag) => b.enabledLanguages.includes(tag));

function LanguageName({ language, id }: { language: AdminLanguage; id: string }) {
  return (
    <span id={id} className="flex flex-wrap gap-x-2">
      <span lang={language.tag} className="font-medium">
        {language.nativeName}
      </span>
      {language.nativeName === language.englishName ? null : (
        <span className="text-muted-foreground">{language.englishName}</span>
      )}
    </span>
  );
}

function AudienceLabel({ audience }: { audience: Audience }) {
  const { t } = useTranslation("system");
  switch (audience) {
    case "everyone":
      return t("languages.audience.everyone");
    case "choose":
      return t("languages.audience.choose");
    case "browser":
      return t("languages.audience.browser");
  }
}

/**
 * System > Configuration > Languages: who chooses the UI language, which languages are enabled, and the default.
 * Every shipped language is one row, in the order the server gives (English first, then by English name), so rows do
 * not move while they are toggled.
 */
export function LanguageSettingsSection() {
  const { t } = useTranslation(["system", "common"]);
  const ids = useId();
  const queryClient = useQueryClient();
  const query = useSuspenseQuery(languageSettingsQuery());
  const [baseline, setBaseline] = useState(query.data);
  const [draft, setDraft] = useState(() => toDraft(query.data));
  // A 412 sticks until Reload fetches the current version; editing the stale draft must not clear it.
  const [stale, setStale] = useState(false);
  const [reloadFailed, setReloadFailed] = useState(false);
  const reloadRef = useRef<HTMLButtonElement>(null);
  const mutation = useMutation({
    mutationFn: () => saveLanguageSettings(draft, baseline.etag),
    onSuccess: ({ response, settings }) => {
      queryClient.setQueryData(languageSettingsQueryKey(), response);
      setBaseline(settings);
      setDraft(toDraft(settings));
    },
    onError: (error) => {
      if (error instanceof ApiV2ProblemError && error.status === 412) {
        setStale(true);
      }
    },
  });

  useEffect(() => {
    if (stale) reloadRef.current?.focus();
  }, [stale]);

  const dirty = !sameDraft(draft, toDraft(baseline));
  const saved = mutation.isSuccess && !dirty;
  const pending = mutation.isPending;
  const languages = baseline.languages;
  const update = (next: Partial<LanguageSettingsDraft>) => {
    mutation.reset();
    setDraft((current) => ({ ...current, ...next }));
  };
  const setEnabled = (tag: string, enabled: boolean) =>
    update({
      enabledLanguages: enabled
        ? [...draft.enabledLanguages, tag]
        : draft.enabledLanguages.filter((enabledTag) => enabledTag !== tag),
    });
  const reload = async () => {
    const latest = await query.refetch();
    setReloadFailed(!latest.isSuccess);
    if (latest.isSuccess) {
      setBaseline(latest.data);
      setDraft(toDraft(latest.data));
      setStale(false);
      mutation.reset();
    }
  };

  const audienceId = `${ids}-audience`;
  const tableHeadingId = `${ids}-table`;
  const enabledColumnId = `${ids}-enabled-column`;
  const defaultColumnId = `${ids}-default-column`;
  const enabledWhileDefaultId = `${ids}-enabled-while-default`;
  const enabledCountId = `${ids}-enabled-count`;

  return (
    <form
      className="max-w-2xl space-y-5 p-4"
      onSubmit={(event) => {
        event.preventDefault();
        if (!pending && dirty && !stale) mutation.mutate();
      }}
    >
      <div className="flex items-center justify-between gap-4">
        <Heading level={3} as="h2">
          {t("languages.title")}
        </Heading>
        <div className="flex items-center gap-2">
          {stale ? (
            <Button ref={reloadRef} type="button" variant="outline" onClick={() => void reload()}>
              {t("languages.reload")}
            </Button>
          ) : null}
          <Button
            type="submit"
            variant={saved ? "saved" : "default"}
            disabled={pending || !dirty || stale}
            // keeps keyboard focus on Save after a save; the form's submit guard blocks repeats
            focusableWhenDisabled
            aria-busy={pending}
          >
            {pending ? <Spinner /> : saved ? <CheckIcon aria-hidden="true" /> : <SaveIcon aria-hidden="true" />}
            {saved ? t("languages.saved") : t("common:actions.save")}
          </Button>
        </div>
      </div>

      {stale ? (
        <FieldError role="alert">{reloadFailed ? t("languages.loadFailed") : t("languages.conflict")}</FieldError>
      ) : mutation.isError ? (
        <FieldError role="alert">{mutation.error.message}</FieldError>
      ) : null}
      <p role="status" className={saved ? "text-sm text-muted-foreground" : "sr-only"}>
        {saved ? t("languages.savedNotice") : null}
      </p>

      <div className="space-y-2">
        <p id={audienceId} className="text-sm font-medium">
          {t("languages.audience.label")}
        </p>
        {/* Plain labels: the kit's FieldLabel tints any label holding a checked control. */}
        <RadioGroup
          aria-labelledby={audienceId}
          value={audienceOf(draft)}
          onValueChange={(value: Audience) => update(AUDIENCE_SWITCHES[value])}
          disabled={pending}
          className="gap-2"
        >
          {AUDIENCES.map((audience) => (
            <div key={audience} className="flex items-center gap-2 text-sm">
              <RadioGroupItem id={`${ids}-audience-${audience}`} value={audience} />
              <label htmlFor={`${ids}-audience-${audience}`}>
                <AudienceLabel audience={audience} />
              </label>
            </div>
          ))}
        </RadioGroup>
      </div>

      <div>
        <h3 id={tableHeadingId} className="mb-2 text-sm font-medium">
          {t("languages.table.heading")}
        </h3>
        {/* The hidden column labels name each row's controls through aria-labelledby; the count stays readable. */}
        <div className="flex items-center gap-3 border-b px-3 pb-1 text-xs text-muted-foreground">
          <span aria-hidden="true" id={enabledColumnId} className="w-14 text-center">
            {t("languages.table.enabledColumn")}
          </span>
          <span aria-hidden="true" id={defaultColumnId} className="w-14 text-center">
            {t("languages.table.defaultColumn")}
          </span>
          <span aria-hidden="true" className="flex-1">
            {t("languages.table.languageColumn")}
          </span>
          <span id={enabledCountId}>
            {t("languages.table.enabledCount", { enabled: draft.enabledLanguages.length, total: languages.length })}
          </span>
        </div>
        <span id={enabledWhileDefaultId} hidden>
          {t("languages.table.enabledWhileDefault")}
        </span>
        {/* Every shipped language, in a box that scrolls past about nine rows. */}
        <section
          aria-labelledby={tableHeadingId}
          aria-describedby={enabledCountId}
          className="max-h-[25rem] overflow-y-auto overscroll-contain rounded-b-sm border border-t-0"
          // The Default radio group otherwise takes arrow keys pressed on a row's checkbox and selects the next
          // radio; keep them for scrolling. Capture here runs before the group's own capture handler.
          onKeyDownCapture={(event) => {
            if (event.key.startsWith("Arrow") && !(event.target as Element).closest('[role="radio"]')) {
              event.stopPropagation();
            }
          }}
        >
          <RadioGroup
            aria-label={t("languages.table.defaultLanguage")}
            value={draft.defaultLanguage}
            onValueChange={(tag: string) => update({ defaultLanguage: tag })}
            disabled={pending}
            className="gap-0 divide-y"
          >
            {languages.map((language) => {
              const nameId = `${ids}-name-${language.tag}`;
              const requiredId = `${ids}-required-${language.tag}`;
              const enabled = draft.enabledLanguages.includes(language.tag);
              const isDefault = language.tag === draft.defaultLanguage;
              return (
                <div key={language.tag} className="flex min-h-11 items-center gap-3 px-3 text-sm">
                  <span className="flex w-14 justify-center">
                    <Checkbox
                      aria-labelledby={`${enabledColumnId} ${nameId}`}
                      aria-describedby={language.required ? requiredId : isDefault ? enabledWhileDefaultId : undefined}
                      checked={enabled}
                      disabled={pending || language.required || isDefault}
                      onCheckedChange={(checked) => setEnabled(language.tag, checked)}
                    />
                  </span>
                  <span className="flex w-14 justify-center">
                    <RadioGroupItem
                      value={language.tag}
                      aria-labelledby={`${defaultColumnId} ${nameId}`}
                      disabled={!enabled}
                    />
                  </span>
                  <LanguageName language={language} id={nameId} />
                  {language.required ? (
                    <span id={requiredId} className="ml-auto text-muted-foreground">
                      {t("languages.table.alwaysEnabled")}
                    </span>
                  ) : null}
                </div>
              );
            })}
          </RadioGroup>
        </section>
      </div>
    </form>
  );
}
