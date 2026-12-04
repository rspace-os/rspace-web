import { describe, expect, test } from "vitest";
import { mergeLegacyCatalogues } from "../legacyCatalogues";

describe("mergeLegacyCatalogues", () => {
  const english = { legacyjs: { cancel: "Cancel", save: "Save" } };

  test("gives a locale without its own legacy catalogue the English phrases", () => {
    expect(mergeLegacyCatalogues({ "en-US": english, "de-DE": undefined })["de-DE"]).toEqual({
      "legacyjs.cancel": "Cancel",
      "legacyjs.save": "Save",
    });
  });

  test("fills a partial catalogue from its base language, then English", () => {
    expect(
      mergeLegacyCatalogues({
        "en-US": english,
        fr: { legacyjs: { cancel: "Annuler" } },
        "fr-CA": { legacyjs: { save: "Enregistrer" } },
      })["fr-CA"],
    ).toEqual({ "legacyjs.cancel": "Annuler", "legacyjs.save": "Enregistrer" });
  });
});
