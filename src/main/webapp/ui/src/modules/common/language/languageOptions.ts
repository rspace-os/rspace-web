import type { LanguageOption } from "@/modules/common/api/v2/generated/models/languageOption";
import type { LanguagePreference } from "@/modules/common/api/v2/generated/models/languagePreference";

/** The value that stands for Automatic in menus and fields; a saved Automatic is `language: null`. */
export const AUTOMATIC = "automatic";

/** Up to this many languages, My Profile offers a plain select; past it, a searchable field. */
export const SHORT_LIST_LIMIT = 8;

/** The language this page was rendered in; the frontend reads it once at load. */
export function pageLanguage(): string {
  return document.documentElement.lang || "en-US";
}

/** Hidden on single-language deployments and when the sysadmin sets one language for everyone. */
export function canChoose(preference: LanguagePreference): boolean {
  return preference.userChoiceEnabled && preference.available.length > 1;
}

/** The saved choice as a menu value. */
export function currentChoice(preference: LanguagePreference): string {
  return preference.language ?? AUTOMATIC;
}

export function findLanguage(preference: LanguagePreference, tag: string): LanguageOption {
  return preference.available.find((language) => language.tag === tag) ?? { tag, nativeName: tag, englishName: tag };
}

/** The suggestions first (the browser's enabled languages, then the default), then the rest by native name. */
export function orderLanguages(preference: LanguagePreference, inLanguage: string): LanguageOption[] {
  const byTag = new Map(preference.available.map((language) => [language.tag, language]));
  const suggested = [...new Set(preference.suggested)].flatMap((tag) => byTag.get(tag) ?? []);
  const isSuggested = new Set(suggested.map((language) => language.tag));
  const collator = new Intl.Collator(inLanguage);
  return [
    ...suggested,
    ...preference.available
      .filter((language) => !isSuggested.has(language.tag))
      .sort((a, b) => collator.compare(a.nativeName, b.nativeName)),
  ];
}

const sameBaseLanguage = (a: string, b: string) => a.split("-")[0]?.toLowerCase() === b.split("-")[0]?.toLowerCase();

function displayName(tag: string, inLanguage: string): string | null {
  try {
    const name = new Intl.DisplayNames([inLanguage], { type: "language", languageDisplay: "standard" }).of(tag);
    return name ? name.charAt(0).toLocaleUpperCase(inLanguage) + name.slice(1) : null;
  } catch {
    return null;
  }
}

/**
 * The language's name in the page's language, or null when that is its native name. English pages use the server's
 * English name; other pages ask the browser, whose locale data can be trimmed, so the English name is the fallback.
 */
export function nameInPageLanguage(language: LanguageOption, inLanguage: string): string | null {
  const name = sameBaseLanguage(inLanguage, "en")
    ? language.englishName
    : (displayName(language.tag, inLanguage) ?? language.englishName);
  return name === language.nativeName ? null : name;
}

/** A saved choice needs a reload only when the next page load would use another language than this page. */
export function needsReload(effectiveLanguage: string, inLanguage: string): boolean {
  return effectiveLanguage.toLowerCase() !== inLanguage.toLowerCase();
}

const fold = (text: string) => text.normalize("NFD").replace(/\p{M}/gu, "").toLocaleLowerCase();

/** Search by native name, English name, name in the page's language or tag, ignoring case and accents. */
export function matchesLanguage(language: LanguageOption, query: string, inLanguage: string): boolean {
  const wanted = fold(query.trim());
  return [language.nativeName, language.englishName, nameInPageLanguage(language, inLanguage), language.tag].some(
    (text) => text !== null && fold(text).includes(wanted),
  );
}
