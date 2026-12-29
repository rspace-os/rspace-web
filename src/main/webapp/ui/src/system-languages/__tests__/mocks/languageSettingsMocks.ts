import { HttpResponse, http, type RequestHandler } from "msw";
import type { AdminLanguage } from "@/modules/common/api/v2/generated/models/adminLanguage";
import type { AdminLanguageSettings } from "@/modules/common/api/v2/generated/models/adminLanguageSettings";
import type { AdminLanguageSettingsPatch } from "@/modules/common/api/v2/generated/models/adminLanguageSettingsPatch";
import type { ApiV2Problem } from "@/modules/common/api/v2/generated/models/apiV2Problem";

/**
 * 65 shipped catalogs, enough to scroll the table, as the server returns them: English first, then by English name,
 * with names from CLDR. Fixed here because Chromium's ICU lacks some native names that Firefox and WebKit have.
 */
const SHIPPED: readonly (readonly [tag: string, englishName: string, nativeName: string])[] = [
  ["en-US", "English (United States)", "English (United States)"],
  ["af", "Afrikaans", "Afrikaans"],
  ["sq", "Albanian", "Shqip"],
  ["am", "Amharic", "አማርኛ"],
  ["ar", "Arabic", "العربية"],
  ["hy", "Armenian", "Հայերեն"],
  ["az", "Azerbaijani", "Azərbaycan"],
  ["bn", "Bangla", "বাংলা"],
  ["eu", "Basque", "Euskara"],
  ["be", "Belarusian", "Беларуская"],
  ["bs", "Bosnian", "Bosanski"],
  ["bg", "Bulgarian", "Български"],
  ["ca", "Catalan", "Català"],
  ["zh-CN", "Chinese (China)", "中文（中国）"],
  ["hr", "Croatian", "Hrvatski"],
  ["cs", "Czech", "Čeština"],
  ["da", "Danish", "Dansk"],
  ["nl", "Dutch", "Nederlands"],
  ["et", "Estonian", "Eesti"],
  ["fi", "Finnish", "Suomi"],
  ["fr-FR", "French (France)", "Français (France)"],
  ["gl", "Galician", "Galego"],
  ["ka", "Georgian", "Ქართული"],
  ["de-DE", "German (Germany)", "Deutsch (Deutschland)"],
  ["el", "Greek", "Ελληνικά"],
  ["gu", "Gujarati", "ગુજરાતી"],
  ["he", "Hebrew", "עברית"],
  ["hi", "Hindi", "हिन्दी"],
  ["hu", "Hungarian", "Magyar"],
  ["is", "Icelandic", "Íslenska"],
  ["id", "Indonesian", "Indonesia"],
  ["ga", "Irish", "Gaeilge"],
  ["it-IT", "Italian (Italy)", "Italiano (Italia)"],
  ["ja-JP", "Japanese (Japan)", "日本語 (日本)"],
  ["kn", "Kannada", "ಕನ್ನಡ"],
  ["kk", "Kazakh", "Қазақ тілі"],
  ["km", "Khmer", "ខ្មែរ"],
  ["ko-KR", "Korean (South Korea)", "한국어(대한민국)"],
  ["lv", "Latvian", "Latviešu"],
  ["lt", "Lithuanian", "Lietuvių"],
  ["mk", "Macedonian", "Македонски"],
  ["ms", "Malay", "Melayu"],
  ["ml", "Malayalam", "മലയാളം"],
  ["mr", "Marathi", "मराठी"],
  ["mn", "Mongolian", "Монгол"],
  ["nb", "Norwegian Bokmål", "Norsk bokmål"],
  ["fa", "Persian", "فارسی"],
  ["pl", "Polish", "Polski"],
  ["pt-BR", "Portuguese (Brazil)", "Português (Brasil)"],
  ["ro", "Romanian", "Română"],
  ["ru", "Russian", "Русский"],
  ["sr", "Serbian", "Српски"],
  ["sk", "Slovak", "Slovenčina"],
  ["sl", "Slovenian", "Slovenščina"],
  ["es-ES", "Spanish (Spain)", "Español (España)"],
  ["sw", "Swahili", "Kiswahili"],
  ["sv", "Swedish", "Svenska"],
  ["ta", "Tamil", "தமிழ்"],
  ["te", "Telugu", "తెలుగు"],
  ["th", "Thai", "ไทย"],
  ["tr", "Turkish", "Türkçe"],
  ["uk", "Ukrainian", "Українська"],
  ["ur", "Urdu", "اردو"],
  ["vi", "Vietnamese", "Tiếng Việt"],
  ["cy", "Welsh", "Cymraeg"],
];

function shippedLanguages(): Omit<AdminLanguage, "enabled">[] {
  return SHIPPED.map(([tag, englishName, nativeName]) => ({ tag, englishName, nativeName, required: tag === "en-US" }));
}

function problem(status: number, title: string, code: string) {
  return HttpResponse.json<ApiV2Problem>(
    { type: "about:blank", title, status, code, detail: title },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );
}

type StoredSettings = {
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
  // While set, every read waits for it.
  let heldReads: Promise<void> | undefined;
  let failingReads = false;
  let failingResets = false;
  let resets = 0;
  const etag = () => `"v${state.version}"`;
  const body = (): AdminLanguageSettings => ({
    languages: shippedLanguages().map((language) => ({ ...language, enabled: state.enabled.includes(language.tag) })),
    defaultLanguage: state.defaultLanguage,
    userChoiceEnabled: state.userChoiceEnabled,
    browserLanguageDetection: state.browserLanguageDetection,
  });
  const handlers: RequestHandler[] = [
    http.get("/api/v2/admin/language-settings", async () => {
      await heldReads;
      if (failingReads) return problem(403, "Forbidden", "errors.api.v2.forbidden");
      return HttpResponse.json(body(), { headers: { ETag: etag() } });
    }),
    http.patch("/api/v2/admin/language-settings", async ({ request }) => {
      if (request.headers.get("If-Match") !== etag()) {
        return problem(412, "Precondition Failed", "errors.api.v2.preconditionFailed");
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
    http.delete("/api/v2/admin/language-settings/user-choices", ({ request }) => {
      if (failingResets) return problem(403, "Sysadmin access is required", "errors.api.v2.forbidden");
      if (request.headers.get("If-Match") !== etag()) {
        return problem(412, "Precondition Failed", "errors.api.v2.preconditionFailed");
      }
      resets++;
      return new HttpResponse(null, { status: 204 });
    }),
  ];
  return {
    handlers,
    patches,
    /** How many times everyone's language was reset. */
    get resets() {
      return resets;
    },
    /** Fails every reset with a 403 until the returned function restores them. */
    failResets(): () => void {
      failingResets = true;
      return () => {
        failingResets = false;
      };
    },
    /** Another system administrator saves in the meantime. */
    changeElsewhere(change: Partial<Omit<StoredSettings, "version">>) {
      Object.assign(state, change);
      state.version++;
    },
    /** Fails every read with a 403, which is not retried, until the returned function restores them. */
    failReads(): () => void {
      failingReads = true;
      return () => {
        failingReads = false;
      };
    },
    /** Holds every read until the returned function releases them. */
    holdReads(): () => void {
      const { promise, resolve } = Promise.withResolvers<void>();
      heldReads = promise;
      return () => {
        heldReads = undefined;
        resolve();
      };
    },
  };
}
