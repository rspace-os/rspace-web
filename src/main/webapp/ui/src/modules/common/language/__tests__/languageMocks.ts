import type { RequestHandler } from "msw";
import { HttpResponse, http } from "msw/http";
import type { LanguageOption } from "@/modules/common/api/v2/generated/models/languageOption";
import type { LanguagePreference } from "@/modules/common/api/v2/generated/models/languagePreference";

export const LANGUAGE_PREFERENCE_URL = "/api/v2/users/me/language-preference";

export const ENGLISH: LanguageOption = {
  tag: "en-US",
  englishName: "English (United States)",
  nativeName: "English (United States)",
};
export const FRENCH: LanguageOption = { tag: "fr-CA", englishName: "French (Canada)", nativeName: "Français (Canada)" };
export const GERMAN: LanguageOption = {
  tag: "de-DE",
  englishName: "German (Germany)",
  nativeName: "Deutsch (Deutschland)",
};
export const JAPANESE: LanguageOption = { tag: "ja", englishName: "Japanese", nativeName: "日本語" };

/** English, French (Canada) and German: a short list. */
export const FEW_LANGUAGES = [ENGLISH, FRENCH, GERMAN];

/** Twelve languages, past the eight that fit without scrolling or searching. */
export const MANY_LANGUAGES: LanguageOption[] = [
  ...FEW_LANGUAGES,
  JAPANESE,
  { tag: "cs", englishName: "Czech", nativeName: "Čeština" },
  { tag: "es-ES", englishName: "Spanish (Spain)", nativeName: "Español (España)" },
  { tag: "it", englishName: "Italian", nativeName: "Italiano" },
  { tag: "ko", englishName: "Korean", nativeName: "한국어" },
  { tag: "nl", englishName: "Dutch", nativeName: "Nederlands" },
  { tag: "pl", englishName: "Polish", nativeName: "Polski" },
  { tag: "pt-BR", englishName: "Portuguese (Brazil)", nativeName: "Português (Brasil)" },
  { tag: "sv", englishName: "Swedish", nativeName: "Svenska" },
];

export function languagePreference(overrides: Partial<LanguagePreference> = {}): LanguagePreference {
  return {
    language: null,
    effectiveLanguage: "en-US",
    automaticLanguage: "en-US",
    automaticSource: "default",
    defaultLanguage: "en-US",
    available: FEW_LANGUAGES,
    suggested: ["en-US"],
    userChoiceEnabled: true,
    ...overrides,
  };
}

export const problemResponse = (status: number, code: string, detail: string) =>
  HttpResponse.json(
    { status, code, title: "Request failed", detail },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

type ServerOptions = {
  preference?: LanguagePreference;
  /** Every GET answers 500. */
  failRead?: boolean;
  /** Every PUT answers 503. */
  failSave?: boolean;
  /** Called on each GET. */
  onRead?: () => void;
  /** Receives each PUT body. */
  onSave?: (body: { language?: string | null }) => void;
  /** Each PUT answers once this settles. */
  holdSave?: Promise<void>;
};

/**
 * A preference endpoint that stores each choice. The effective language follows the choice, or Automatic's language
 * for null, as the server's resolution does when the person may choose.
 */
export function languagePreferenceHandlers(options: ServerOptions = {}): RequestHandler[] {
  let stored = options.preference ?? languagePreference();
  return [
    http.get(LANGUAGE_PREFERENCE_URL, () => {
      options.onRead?.();
      return options.failRead
        ? problemResponse(500, "errors.api.v2.internal", "RSpace could not read it.")
        : HttpResponse.json(stored);
    }),
    http.put(LANGUAGE_PREFERENCE_URL, async ({ request }) => {
      const body = (await request.json()) as { language?: string | null };
      options.onSave?.(body);
      await options.holdSave;
      if (options.failSave) return problemResponse(503, "errors.api.v2.unavailable", "RSpace could not save it.");
      const language = body.language ?? null;
      stored = { ...stored, language, effectiveLanguage: language ?? stored.automaticLanguage };
      return HttpResponse.json(stored);
    }),
  ];
}
