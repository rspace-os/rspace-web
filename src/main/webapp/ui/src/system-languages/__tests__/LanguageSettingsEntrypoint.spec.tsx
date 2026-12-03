import { describe, expect, test } from "vitest";
import { islandRoot, languagesArea, setUpConfigPage } from "./fixtures/configPage";
import { LanguagesSectionPage } from "./pageObjects/LanguagesSectionPage";

const sectionPage = new LanguagesSectionPage();
const configPage = setUpConfigPage();
const GERMAN = "Deutsch (Deutschland) German (Germany)";

describe("Languages entry point", () => {
  test("opens in #languagesArea and hides #mainArea", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    expect(document.getElementById("mainArea")).toHaveAttribute("hidden");
    expect(languagesArea()).not.toHaveAttribute("hidden");
    await expect.element(sectionPage.enabledCount).toHaveTextContent("2 of 65 enabled");
  });

  test("keeps unsaved edits when Languages is clicked again", async () => {
    await sectionPage.open();
    await sectionPage.enabled(GERMAN).click();
    await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();

    await sectionPage.open();

    await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
    await expect.element(sectionPage.save).not.toHaveAttribute("aria-disabled", "true");
    expect(languagesArea().childElementCount).toBe(1);
  });

  test("survives a legacy section that answers after Languages opened", async () => {
    await sectionPage.systemSettingsButton.click();
    await expect.poll(() => configPage.legacyResponsePending()).toBe(true);
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();

    configPage.releaseLegacy();
    await expect.poll(() => document.getElementById("legacySettings")).not.toBeNull();
    // The late response landed in the hidden #mainArea; the section is untouched.
    expect(document.getElementById("mainArea")).toHaveAttribute("hidden");
    await expect.element(sectionPage.heading).toBeVisible();

    await sectionPage.systemSettingsButton.click();
    expect(languagesArea()).toHaveAttribute("hidden");
    expect(languagesArea().childElementCount).toBe(0);
    expect(document.getElementById("mainArea")).not.toHaveAttribute("hidden");

    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    expect(languagesArea().childElementCount).toBe(1);
    expect(islandRoot().querySelectorAll("h2")).toHaveLength(1);
  });
});
