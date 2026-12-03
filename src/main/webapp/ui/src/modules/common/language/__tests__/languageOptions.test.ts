import { describe, expect, test } from "vitest";
import type { LanguagePreference } from "@/modules/common/api/v2/generated/models/languagePreference";
import { canChoose, nameInPageLanguage, needsReload, orderLanguages } from "../languageOptions";

const english = { tag: "en-US", englishName: "English (United States)", nativeName: "English (United States)" };
const german = { tag: "de-DE", englishName: "German (Germany)", nativeName: "Deutsch (Deutschland)" };
const french = { tag: "fr-CA", englishName: "French (Canada)", nativeName: "Français (Canada)" };
const japanese = { tag: "ja", englishName: "Japanese", nativeName: "日本語" };
const czech = { tag: "cs", englishName: "Czech", nativeName: "Čeština" };

function preference(overrides: Partial<LanguagePreference> = {}): LanguagePreference {
  return {
    language: null,
    effectiveLanguage: "en-US",
    automaticLanguage: "en-US",
    automaticSource: "default",
    defaultLanguage: "en-US",
    available: [english, german, french, japanese, czech],
    suggested: ["en-US"],
    userChoiceEnabled: true,
    ...overrides,
  };
}

describe("orderLanguages", () => {
  test("puts the suggestions first, in their order, then the rest by native name", () => {
    const ordered = orderLanguages(preference({ suggested: ["fr-CA", "en-US"] }), "en-US");

    expect(ordered.map((language) => language.tag)).toEqual(["fr-CA", "en-US", "cs", "de-DE", "ja"]);
  });

  test("skips suggestions that are not available and repeated ones", () => {
    const ordered = orderLanguages(preference({ suggested: ["pt-BR", "de-DE", "de-DE"] }), "en-US");

    expect(ordered.map((language) => language.tag)).toEqual(["de-DE", "cs", "en-US", "fr-CA", "ja"]);
  });
});

describe("nameInPageLanguage", () => {
  test("gives the English name on an English page", () => {
    expect(nameInPageLanguage(german, "en-US")).toBe("German (Germany)");
  });

  test("gives nothing when the name in the page's language is the native name", () => {
    expect(nameInPageLanguage(english, "en-GB")).toBeNull();
  });
});

describe("needsReload", () => {
  test("ignores the case of the tags", () => {
    expect(needsReload("en-US", "en-us")).toBe(false);
  });

  test("reloads when the next page load uses another language", () => {
    expect(needsReload("de-DE", "en-US")).toBe(true);
  });
});

describe("canChoose", () => {
  test("hides the choice when the sysadmin sets one language for everyone", () => {
    expect(canChoose(preference({ userChoiceEnabled: false }))).toBe(false);
  });

  test("hides the choice when only one language is enabled", () => {
    expect(canChoose(preference({ available: [english] }))).toBe(false);
  });
});
