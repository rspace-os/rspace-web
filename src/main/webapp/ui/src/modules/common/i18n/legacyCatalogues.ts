import { flattenMessages } from "./flattenMessages";

const FALLBACK_LOCALE = "en-US";

/** One locale's legacy catalogue. */
export type LegacyCatalogue = {
  /** Every key's phrase. */
  messages: Record<string, string>;
  /**
   * The locale each borrowed phrase came from, for keys the locale's own catalogue lacks, so ICU
   * formats a borrowed phrase with the plural rules of the language it is written in.
   */
  phraseLocales: Record<string, string>;
};

/**
 * The legacy message catalogue of every locale folder, as flat key-to-phrase maps. Each locale's
 * phrases sit over its base language's and then the English ones, the order `JsonMessageSource`
 * looks phrases up in, so a locale without its own `server.legacyJs.json` still gets a catalogue
 * and a phrase it has not translated shows in English rather than as its key.
 *
 * @param phrasesByLocale each locale folder's parsed `server.legacyJs.json`, or undefined when the
 *   folder has none
 */
export function mergeLegacyCatalogues(phrasesByLocale: Record<string, unknown>): Record<string, LegacyCatalogue> {
  const flat = (locale: string) => {
    const phrases = phrasesByLocale[locale];
    return phrases === undefined ? {} : flattenMessages(phrases);
  };
  const english = flat(FALLBACK_LOCALE);
  if (Object.keys(english).length === 0) {
    throw new Error(`No ${FALLBACK_LOCALE} legacy phrases; RS.msg would resolve nothing.`);
  }
  return Object.fromEntries(
    Object.keys(phrasesByLocale).map((locale) => {
      const baseLanguage = new Intl.Locale(locale).language;
      const messages: Record<string, string> = {};
      const phraseLocales: Record<string, string> = {};
      for (const [source, phrases] of [
        [FALLBACK_LOCALE, english],
        [baseLanguage, flat(baseLanguage)],
        [locale, flat(locale)],
      ] as const) {
        for (const [key, phrase] of Object.entries(phrases)) {
          messages[key] = phrase;
          if (source === locale) {
            delete phraseLocales[key];
          } else {
            phraseLocales[key] = source;
          }
        }
      }
      return [locale, { messages, phraseLocales }];
    }),
  );
}
