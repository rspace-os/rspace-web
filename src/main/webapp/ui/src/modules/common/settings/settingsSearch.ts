import type { LucideIcon } from "lucide-react";

/** One entry in the section menu. Its element carries `data-settings-section={id}`. */
export type SettingsSection = { id: string; title: string; icon: LucideIcon };

/** One setting the search can find. The block that holds its label and control carries `data-setting={id}`. */
export type SettingsEntry = {
  id: string;
  /** The section named under the result, and where a jump lands when the setting is not on the page. */
  section?: string;
  label: string;
  /** Extra words people may type for this setting, such as "timezone utc". */
  keywords?: string;
  /** The setting that can hide or disable this one. While it does, the result shows `hint` and the jump goes there. */
  requires?: { setting: string; hint: string };
};

/** Folds case, accents, spaces and punctuation, so "timezone", "24h" and "francais" match "Time zone", "24-hour" and "Français". */
function fold(text: string): string {
  return text
    .normalize("NFKD")
    .replace(/\p{Diacritic}/gu, "")
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}]+/gu, "");
}

/**
 * The entries whose label or keywords contain every typed word, with label matches first. Section titles count only
 * when that finds nothing, so a word in a title does not list the whole section beside the setting it names.
 */
export function searchSettings(
  query: string,
  entries: readonly SettingsEntry[],
  sections: readonly SettingsSection[],
): SettingsEntry[] {
  const words = query.split(/\s+/).map(fold).filter(Boolean);
  if (words.length === 0) return [];
  const rank = (entry: SettingsEntry) => {
    const label = fold(entry.label);
    if (label.startsWith(words.join(""))) return 0;
    return words.every((word) => label.includes(word)) ? 1 : 2;
  };
  const matching = (textOf: (entry: SettingsEntry) => string[]) =>
    entries.filter((entry) => {
      const text = textOf(entry).map(fold).join(" ");
      return words.every((word) => text.includes(word));
    });
  const own = (entry: SettingsEntry) => [entry.label, entry.keywords ?? ""];
  const found = matching(own);
  if (found.length > 0) return found.toSorted((left, right) => rank(left) - rank(right));
  return matching((entry) => [...own(entry), sections.find(({ id }) => id === entry.section)?.title ?? ""]);
}
