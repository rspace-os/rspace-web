import { Form, getInput, isDirty, reset, setInput, useForm } from "@formisch/react";
import { useMutation, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { LanguagesIcon, UsersIcon } from "lucide-react";
import { type RefObject, useCallback, useId, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { useTranslation } from "react-i18next";
import * as v from "valibot";
import { ApiV2Error, ApiV2ProblemError } from "@/modules/common/api/v2/ApiV2ProblemError";
import { getGetAdminLanguageSettingsQueryKey } from "@/modules/common/api/v2/generated/admin/admin";
import type { AdminLanguage } from "@/modules/common/api/v2/generated/models/adminLanguage";
import { ApiV2IdentityChangedError } from "@/modules/common/api/v2/tokenProvider";
import { SettingsLayout } from "@/modules/common/settings/SettingsLayout";
import { SubmitOnEnter, useSettingsDraft } from "@/modules/common/settings/settingsDrafts";
import type { SettingsEntry, SettingsSection } from "@/modules/common/settings/settingsSearch";
import { Alert, AlertAction, AlertDescription } from "@/modules/common/ui/alert";
import { Button } from "@/modules/common/ui/button";
import { Checkbox } from "@/modules/common/ui/checkbox";
import { FieldError } from "@/modules/common/ui/field";
import { RadioGroup, RadioGroupItem } from "@/modules/common/ui/radio-group";
import { Heading } from "@/modules/common/ui/typography";
import {
  type LanguageSettings,
  type LanguageSettingsDraft,
  languageSettingsQuery,
  saveLanguageSettings,
} from "./languageSettingsApi";

/** The three choices over the two stored switches: with choice off, browser detection is off too. */
const AUDIENCES = ["everyone", "choose", "browser"] as const;

type Audience = (typeof AUDIENCES)[number];

const AUDIENCE_SWITCHES: Record<
  Audience,
  Pick<LanguageSettingsDraft, "userChoiceEnabled" | "browserLanguageDetection">
> = {
  everyone: { userChoiceEnabled: false, browserLanguageDetection: false },
  choose: { userChoiceEnabled: true, browserLanguageDetection: false },
  browser: { userChoiceEnabled: true, browserLanguageDetection: true },
};

function audienceOf(settings: LanguageSettings): Audience {
  if (!settings.userChoiceEnabled) return "everyone";
  if (settings.browserLanguageDetection) return "browser";
  return "choose";
}

/**
 * The form edits the audience instead of its two switches. `enabledLanguages` stays in row order, so comparing it
 * with the defaults does not depend on the order the checkboxes were toggled in.
 */
const LanguageSettingsFormSchema = v.object({
  audience: v.picklist(AUDIENCES),
  enabledLanguages: v.array(v.string()),
  defaultLanguage: v.string(),
});

type LanguageSettingsForm = v.InferOutput<typeof LanguageSettingsFormSchema>;

function formValues(settings: LanguageSettings): LanguageSettingsForm {
  return {
    audience: audienceOf(settings),
    enabledLanguages: settings.languages.filter((language) => language.enabled).map((language) => language.tag),
    defaultLanguage: settings.defaultLanguage,
  };
}

function toPatch({ audience, ...values }: LanguageSettingsForm): LanguageSettingsDraft {
  return { ...values, ...AUDIENCE_SWITCHES[audience] };
}

/** "Français (France) French (France)", or one name when both are the same; names the row's controls. */
const spokenName = (language: AdminLanguage) =>
  language.nativeName === language.englishName ? language.nativeName : `${language.nativeName} ${language.englishName}`;

function LanguageName({ language }: { language: AdminLanguage }) {
  return (
    <span className="flex flex-wrap gap-x-2">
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

/** API v2 failures carry translated messages; anything else gets a generic one. */
function saveFailedMessage(error: Error, genericMessage: string): string {
  if (error instanceof ApiV2Error || error instanceof ApiV2IdentityChangedError) return error.message;
  return genericMessage;
}

/** Whether `element` has focus in its own tree; in a shadow root, `document.activeElement` is the host. */
function hasFocus(element: Element): boolean {
  const root = element.getRootNode();
  return (root instanceof Document || root instanceof ShadowRoot) && root.activeElement === element;
}

const AUDIENCE_SECTION = "audience";
const LANGUAGES_SECTION = "languages";
const DEFAULT_LANGUAGE_SETTING = "default-language";
const languageSetting = (language: AdminLanguage) => `language-${language.tag}`;

/**
 * System > Configuration > Languages: who chooses the UI language, which languages are enabled, and the default.
 * Search finds each language by its native or English name and jumps to its row.
 */
export function LanguageSettingsSection() {
  const { t } = useTranslation("system");
  const { data: settings } = useSuspenseQuery(languageSettingsQuery());
  // Reload disappears once it succeeds; focus on it moves here instead of leaving the section.
  const headingRef = useRef<HTMLHeadingElement>(null);
  const audienceTitle = t("languages.audience.label");
  const sections: SettingsSection[] = [
    { id: AUDIENCE_SECTION, title: audienceTitle, icon: UsersIcon },
    { id: LANGUAGES_SECTION, title: t("languages.table.heading"), icon: LanguagesIcon },
  ];
  const entries: SettingsEntry[] = [
    {
      id: AUDIENCE_SECTION,
      section: AUDIENCE_SECTION,
      label: audienceTitle,
      keywords: [
        t("languages.audience.everyone"),
        t("languages.audience.choose"),
        t("languages.audience.browser"),
      ].join(" "),
    },
    { id: DEFAULT_LANGUAGE_SETTING, section: LANGUAGES_SECTION, label: t("languages.table.defaultLanguage") },
    ...settings.languages.map((language) => ({
      id: languageSetting(language),
      section: LANGUAGES_SECTION,
      label: spokenName(language),
      keywords: language.tag,
    })),
  ];

  return (
    <div className="space-y-4 p-4">
      <Heading ref={headingRef} level={3} as="h2" tabIndex={-1} className="outline-none">
        {t("languages.title")}
      </Heading>
      <SettingsLayout sections={sections} entries={entries}>
        <LanguageSettingsForm headingRef={headingRef} />
      </SettingsLayout>
    </div>
  );
}

/**
 * Every shipped language is one row, in the order the server gives (English first, then by English name), so rows do
 * not move while they are toggled. The page's save bar submits the form.
 */
function LanguageSettingsForm({ headingRef }: { headingRef: RefObject<HTMLHeadingElement | null> }) {
  const { t } = useTranslation("system");
  const ids = useId();
  const queryClient = useQueryClient();
  const { data: settings, refetch, isRefetching: reloading } = useSuspenseQuery(languageSettingsQuery());
  const form = useForm({ schema: LanguageSettingsFormSchema, initialInput: formValues(settings) });
  // Every field is set from the start, so the input always parses; parsing gives it its full type.
  const values = v.parse(LanguageSettingsFormSchema, getInput(form));
  const audienceDirty = isDirty(form, { path: ["audience"] });
  const languagesDirty = isDirty(form, { path: ["enabledLanguages"] }) || isDirty(form, { path: ["defaultLanguage"] });
  const dirty = audienceDirty || languagesDirty;
  // A 412 sticks until Reload fetches the current version; editing or discarding the stale draft must not clear it.
  const [stale, setStale] = useState(false);
  const [reloadFailed, setReloadFailed] = useState(false);
  const [checkboxCells, setCheckboxCells] = useState<ReadonlyMap<string, HTMLElement>>(() => new Map());
  // Stable ref callback: a new one each render would detach and reattach every cell, setting state in a loop.
  const checkboxCell = useCallback((cell: HTMLElement) => {
    const tag = cell.dataset.languageTag;
    if (tag === undefined) return;
    setCheckboxCells((cells) => new Map(cells).set(tag, cell));
    return () =>
      setCheckboxCells((cells) => {
        const next = new Map(cells);
        next.delete(tag);
        return next;
      });
  }, []);
  const mutation = useMutation({
    mutationFn: (draft: LanguageSettingsForm) => saveLanguageSettings(toPatch(draft), settings.etag),
    onSuccess: ({ response, settings: saved }) => {
      queryClient.setQueryData(getGetAdminLanguageSettingsQueryKey(), response);
      reset(form, { initialInput: formValues(saved) });
    },
    onError: (error) => {
      if (error instanceof ApiV2ProblemError && error.status === 412) {
        setStale(true);
      }
    },
  });

  const pending = mutation.isPending;
  // A reload replaces the draft when it arrives, so nothing may be edited until then.
  const locked = pending || reloading;
  const formId = useSettingsDraft({
    changedSections: [...(audienceDirty ? [AUDIENCE_SECTION] : []), ...(languagesDirty ? [LANGUAGES_SECTION] : [])],
    // A stale draft can't be saved until Reload, so the bar disables Save; other failures can be retried.
    valid: !stale,
    pending,
    saved: mutation.isSuccess && !dirty,
    failed: stale || mutation.isError,
    onDiscard: () => {
      reset(form, { initialInput: formValues(settings) });
      if (!stale) mutation.reset();
    },
  });
  const languages = settings.languages;
  const setAudience = (audience: Audience) => {
    if (!stale) mutation.reset();
    setInput(form, { path: ["audience"], input: audience });
  };
  const setDefaultLanguage = (tag: string) => {
    if (!stale) mutation.reset();
    setInput(form, { path: ["defaultLanguage"], input: tag });
  };
  const setEnabled = (tag: string, enabled: boolean) => {
    if (!stale) mutation.reset();
    setInput(form, {
      path: ["enabledLanguages"],
      input: languages
        .filter((language) => (language.tag === tag ? enabled : values.enabledLanguages.includes(language.tag)))
        .map((language) => language.tag),
    });
  };
  const reload = async (reloadButton: HTMLButtonElement) => {
    const latest = await refetch();
    setReloadFailed(!latest.isSuccess);
    if (latest.isSuccess) {
      // Checked now, not on activation: the administrator may have moved on while the settings were fetched.
      if (hasFocus(reloadButton)) headingRef.current?.focus();
      reset(form, { initialInput: formValues(latest.data) });
      setStale(false);
      mutation.reset();
    }
  };

  const audienceId = `${ids}-audience`;
  const tableHeadingId = `${ids}-table`;
  const enabledWhileDefaultId = `${ids}-enabled-while-default`;
  const enabledCountId = `${ids}-enabled-count`;
  const requiredId = (language: AdminLanguage) => `${ids}-required-${language.tag}`;
  /** Why a row's checkbox is locked, if it is. */
  const lockReasonId = (language: AdminLanguage, isDefault: boolean) => {
    if (language.required) return requiredId(language);
    if (isDefault) return enabledWhileDefaultId;
    return undefined;
  };

  return (
    <Form
      of={form}
      id={formId}
      className="space-y-6"
      onSubmit={(draft) => {
        if (!locked && dirty && !stale) mutation.mutate(draft);
      }}
    >
      {stale ? (
        <Alert variant="destructive">
          <AlertDescription>{reloadFailed ? t("languages.loadFailed") : t("languages.conflict")}</AlertDescription>
          <AlertAction>
            {/* Mounts exactly when a save answers 412, and takes focus from the save bar. */}
            <Button
              type="button"
              variant="outline"
              size="sm"
              autoFocus
              disabled={reloading}
              // keeps keyboard focus on Reload while it fetches, so focus can follow it to the heading
              focusableWhenDisabled
              aria-busy={reloading}
              onClick={(event) => void reload(event.currentTarget)}
            >
              {t("languages.reload")}
            </Button>
          </AlertAction>
        </Alert>
      ) : null}
      {!stale && mutation.error ? (
        <FieldError role="alert">{saveFailedMessage(mutation.error, t("languages.saveFailed"))}</FieldError>
      ) : null}

      <div className="space-y-2" data-settings-section={AUDIENCE_SECTION}>
        <h3 id={audienceId} className="text-sm font-medium">
          {t("languages.audience.label")}
        </h3>
        {/* Plain labels: the kit's FieldLabel tints any label holding a checked control. */}
        <RadioGroup
          aria-labelledby={audienceId}
          value={values.audience}
          onValueChange={setAudience}
          disabled={locked}
          className="w-fit gap-2"
          data-setting={AUDIENCE_SECTION}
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

      <div data-settings-section={LANGUAGES_SECTION}>
        <h3 id={tableHeadingId} className="mb-2 text-sm font-medium">
          {t("languages.table.heading")}
        </h3>
        {/* Each row's controls name their own column, so screen readers skip these labels; the count stays readable. */}
        <div className="flex items-center gap-3 border-b px-3 pb-1 text-xs text-muted-foreground">
          <span aria-hidden="true" className="w-14 text-center">
            {t("languages.table.enabledColumn")}
          </span>
          <span aria-hidden="true" className="w-14 text-center">
            {t("languages.table.defaultColumn")}
          </span>
          <span aria-hidden="true" className="flex-1">
            {t("languages.table.languageColumn")}
          </span>
          <span id={enabledCountId}>
            {t("languages.table.enabledCount", { enabled: values.enabledLanguages.length, total: languages.length })}
          </span>
        </div>
        <span id={enabledWhileDefaultId} hidden>
          {t("languages.table.enabledWhileDefault")}
        </span>
        {/* Every shipped language, in a box that scrolls past about nine rows. */}
        <section
          aria-labelledby={tableHeadingId}
          aria-describedby={enabledCountId}
          className="max-h-100 overflow-y-auto overscroll-contain rounded-b-sm border border-t-0"
        >
          <RadioGroup
            aria-label={t("languages.table.defaultLanguage")}
            value={values.defaultLanguage}
            onValueChange={setDefaultLanguage}
            disabled={locked}
            className="gap-0 divide-y"
          >
            {languages.map((language) => {
              const enabled = values.enabledLanguages.includes(language.tag);
              return (
                <div
                  key={language.tag}
                  className="flex min-h-11 items-center gap-3 px-3 text-sm"
                  data-setting={languageSetting(language)}
                >
                  <span ref={checkboxCell} data-language-tag={language.tag} className="flex w-14 justify-center" />
                  <span
                    className="flex w-14 justify-center"
                    data-setting={language.tag === values.defaultLanguage ? DEFAULT_LANGUAGE_SETTING : undefined}
                  >
                    <RadioGroupItem
                      value={language.tag}
                      aria-label={t("languages.table.defaultFor", { language: spokenName(language) })}
                      disabled={!enabled}
                    />
                  </span>
                  <LanguageName language={language} />
                  {language.required ? (
                    <span id={requiredId(language)} className="ml-auto text-muted-foreground">
                      {t("languages.table.alwaysEnabled")}
                    </span>
                  ) : null}
                </div>
              );
            })}
          </RadioGroup>
          {/*
           * Each row's checkbox renders outside the Default radio group and is portalled into its row's first cell.
           * Inside the group in the React tree, Base UI's Checkbox joins the group's roving-focus composite: it loses
           * its tab stop and its arrow keys select the next radio. The DOM keeps whole rows for screen readers.
           */}
          {languages.map((language) => {
            const cell = checkboxCells.get(language.tag);
            if (!cell) return null;
            const isDefault = language.tag === values.defaultLanguage;
            return createPortal(
              <Checkbox
                aria-label={t("languages.table.enabledFor", { language: spokenName(language) })}
                aria-describedby={lockReasonId(language, isDefault)}
                checked={values.enabledLanguages.includes(language.tag)}
                disabled={locked || language.required || isDefault}
                onCheckedChange={(checked) => setEnabled(language.tag, checked)}
              />,
              cell,
              language.tag,
            );
          })}
        </section>
      </div>
      <SubmitOnEnter />
    </Form>
  );
}
