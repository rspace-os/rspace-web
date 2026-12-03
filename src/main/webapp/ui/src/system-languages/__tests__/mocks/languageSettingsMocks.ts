import { HttpResponse, http, type RequestHandler } from "msw";
import type { AdminLanguage } from "@/modules/common/api/v2/generated/models/adminLanguage";
import type { AdminLanguageSettings } from "@/modules/common/api/v2/generated/models/adminLanguageSettings";
import type { AdminLanguageSettingsPatch } from "@/modules/common/api/v2/generated/models/adminLanguageSettingsPatch";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";

// 65 shipped catalogs, enough to scroll the table.
const TAGS = [
  "en-US",
  "af",
  "am",
  "ar",
  "az",
  "be",
  "bg",
  "bn",
  "bs",
  "ca",
  "cs",
  "cy",
  "da",
  "de-DE",
  "el",
  "es-ES",
  "et",
  "eu",
  "fa",
  "fi",
  "fr-FR",
  "ga",
  "gl",
  "gu",
  "he",
  "hi",
  "hr",
  "hu",
  "hy",
  "id",
  "is",
  "it-IT",
  "ja-JP",
  "ka",
  "kk",
  "km",
  "kn",
  "ko-KR",
  "lt",
  "lv",
  "mk",
  "ml",
  "mn",
  "mr",
  "ms",
  "nb",
  "nl",
  "pl",
  "pt-BR",
  "ro",
  "ru",
  "sk",
  "sl",
  "sq",
  "sr",
  "sv",
  "sw",
  "ta",
  "te",
  "th",
  "tr",
  "uk",
  "ur",
  "vi",
  "zh-CN",
];

/** Names as the server derives them from CLDR, first letter capitalised. */
function displayName(tag: string, inLocale: string): string {
  const name = new Intl.DisplayNames([inLocale], { type: "language", languageDisplay: "standard" }).of(tag) ?? tag;
  return name.charAt(0).toLocaleUpperCase(inLocale) + name.slice(1);
}

/** English first, then by English name, as the server orders them. */
export function shippedLanguages(): Omit<AdminLanguage, "enabled">[] {
  const languages = TAGS.map((tag) => ({
    tag,
    englishName: displayName(tag, "en"),
    nativeName: displayName(tag, tag),
    required: tag === "en-US",
  }));
  return [
    ...languages.filter((language) => language.tag === "en-US"),
    ...languages
      .filter((language) => language.tag !== "en-US")
      .sort((a, b) => a.englishName.localeCompare(b.englishName, "en")),
  ];
}

/** A row's language as its controls name it: the native name, then the English name when it differs. */
export function languageName(tag: string): string {
  const language = shippedLanguages().find((candidate) => candidate.tag === tag);
  if (!language) throw new Error(`No shipped language ${tag}`);
  return language.nativeName === language.englishName
    ? language.nativeName
    : `${language.nativeName} ${language.englishName}`;
}

export type StoredSettings = {
  enabled: string[];
  defaultLanguage: string;
  userChoiceEnabled: boolean;
  browserLanguageDetection: boolean;
  version: number;
};

/** The admin endpoints over one in-memory row, with ETag and If-Match as the server checks them. */
export function languageSettingsServer(initial: Omit<StoredSettings, "version">) {
  const state: StoredSettings = { ...initial, version: 1 };
  const patches: AdminLanguageSettingsPatch[] = [];
  const etag = () => `"v${state.version}"`;
  const body = (): AdminLanguageSettings => ({
    languages: shippedLanguages().map((language) => ({ ...language, enabled: state.enabled.includes(language.tag) })),
    defaultLanguage: state.defaultLanguage,
    userChoiceEnabled: state.userChoiceEnabled,
    browserLanguageDetection: state.browserLanguageDetection,
  });
  const handlers: RequestHandler[] = [
    http.get("/api/v2/admin/language-settings", () => HttpResponse.json(body(), { headers: { ETag: etag() } })),
    http.patch("/api/v2/admin/language-settings", async ({ request }) => {
      if (request.headers.get("If-Match") !== etag()) {
        return HttpResponse.json<ApiV2Problem>(
          {
            type: "about:blank",
            title: "Precondition Failed",
            status: 412,
            code: "errors.api.v2.preconditionFailed",
            detail: "The settings changed since they were read.",
          },
          { status: 412, headers: { "Content-Type": "application/problem+json" } },
        );
      }
      const patch = (await request.json()) as AdminLanguageSettingsPatch;
      patches.push(patch);
      state.enabled = patch.enabledLanguages ?? state.enabled;
      state.defaultLanguage = patch.defaultLanguage ?? state.defaultLanguage;
      state.userChoiceEnabled = patch.userChoiceEnabled ?? state.userChoiceEnabled;
      state.browserLanguageDetection = state.userChoiceEnabled
        ? (patch.browserLanguageDetection ?? state.browserLanguageDetection)
        : false;
      state.version++;
      return HttpResponse.json(body(), { headers: { ETag: etag() } });
    }),
  ];
  return {
    handlers,
    patches,
    /** Another system administrator saves in the meantime. */
    changeElsewhere(change: Partial<Omit<StoredSettings, "version">>) {
      Object.assign(state, change);
      state.version++;
    },
  };
}
