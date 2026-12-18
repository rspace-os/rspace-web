import type IntlMessageFormatType from "intl-messageformat";
import type { PrimitiveType } from "intl-messageformat";
import { formatList as formatLocalizedList } from "./listFormat";

declare global {
  var RSpaceIntlMessageFormat: typeof IntlMessageFormatType;
}

// The ICU formatting half of `RS.msg`; `RS.i18n` comes from a separate script rendered alongside.

const legacyWindow = window as Window & {
  RS?: {
    i18n?: Record<string, string>;
    formatIcuMessage?: (pattern: string, args: PrimitiveType[], patternLocale?: string) => string;
    formatList?: (items: Array<string | number>) => string;
  };
};

legacyWindow.RS = legacyWindow.RS || {};

const locale = document.documentElement.lang || "en-US";
const formatterCache = new Map<string, IntlMessageFormatType>();

/**
 * @param patternLocale the language the pattern is written in, which picks its plural rules; the
 *   page's language unless the phrase was borrowed from another catalogue
 */
function formatIcuMessage(pattern: string, args: PrimitiveType[], patternLocale: string = locale): string {
  const cacheKey = `${patternLocale}\0${pattern}`;
  let formatter = formatterCache.get(cacheKey);
  if (!formatter) {
    formatter = new globalThis.RSpaceIntlMessageFormat(pattern, patternLocale, undefined, { ignoreTag: true });
    formatterCache.set(cacheKey, formatter);
  }
  const values = Object.fromEntries(args.map((value, index) => [index, value]));
  return formatter.format(values) as string;
}

legacyWindow.RS.formatIcuMessage = formatIcuMessage;
legacyWindow.RS.formatList = (items) => formatLocalizedList(items, locale);
