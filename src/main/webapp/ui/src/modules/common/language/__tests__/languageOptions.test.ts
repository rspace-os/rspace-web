import { describe, expect, test } from "vitest";
import { canChoose, nameInPageLanguage, needsReload, orderLanguages } from "../languageOptions";
import { ENGLISH, FEW_LANGUAGES, GERMAN, JAPANESE, languagePreference } from "./languageMocks";

const withJapanese = { available: [...FEW_LANGUAGES, JAPANESE] };

describe("orderLanguages", () => {
  test("puts the suggestions first, in their order, then the rest by native name", () => {
    const ordered = orderLanguages(languagePreference({ ...withJapanese, suggested: ["fr-CA", "en-US"] }), "en-US");

    expect(ordered.map((language) => language.tag)).toEqual(["fr-CA", "en-US", "de-DE", "ja"]);
  });

  test("skips suggestions that are not available and repeated ones", () => {
    const ordered = orderLanguages(
      languagePreference({ ...withJapanese, suggested: ["pt-BR", "de-DE", "de-DE"] }),
      "en-US",
    );

    expect(ordered.map((language) => language.tag)).toEqual(["de-DE", "en-US", "fr-CA", "ja"]);
  });
});

describe("nameInPageLanguage", () => {
  test("gives the English name on an English page", () => {
    expect(nameInPageLanguage(GERMAN, "en-US")).toBe("German (Germany)");
  });

  test("gives nothing when the name in the page's language is the native name", () => {
    expect(nameInPageLanguage(ENGLISH, "en-GB")).toBeNull();
  });
});

describe("needsReload", () => {
  test("reloads when the next page load uses another language", () => {
    expect(needsReload("de-DE", "en-US")).toBe(true);
  });
});

describe("canChoose", () => {
  test("hides the choice when the sysadmin sets one language for everyone", () => {
    expect(canChoose(languagePreference({ userChoiceEnabled: false }))).toBe(false);
  });

  test("hides the choice when only one language is enabled", () => {
    expect(canChoose(languagePreference({ available: [ENGLISH] }))).toBe(false);
  });
});
