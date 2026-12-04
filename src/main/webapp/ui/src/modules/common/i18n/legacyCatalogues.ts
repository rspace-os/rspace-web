import { flattenMessages } from "./flattenMessages";

const FALLBACK_LOCALE = "en-US";

/**
 * The legacy message catalogue of every locale folder, as flat key-to-phrase maps. Each locale's
 * phrases sit over its base language's and then the English ones, the order `JsonMessageSource`
 * looks phrases up in, so a locale without its own `server.legacyJs.json` still gets a catalogue
 * and a phrase it has not translated shows in English rather than as its key.
 *
 * @param phrasesByLocale each locale folder's parsed `server.legacyJs.json`, or undefined when the
 *   folder has none
 */
export function mergeLegacyCatalogues(
  phrasesByLocale: Record<string, unknown>,
): Record<string, Record<string, string>> {
  const flat = (locale: string) => {
    const phrases = phrasesByLocale[locale];
    return phrases === undefined ? {} : flattenMessages(phrases);
  };
  const english = flat(FALLBACK_LOCALE);
  if (Object.keys(english).length === 0) {
    throw new Error(`No ${FALLBACK_LOCALE} legacy phrases; RS.msg would resolve nothing.`);
  }
  return Object.fromEntries(
    Object.keys(phrasesByLocale).map((locale) => [
      locale,
      { ...english, ...flat(new Intl.Locale(locale).language), ...flat(locale) },
    ]),
  );
}
