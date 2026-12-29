import { describe, expect, test, vi } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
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
    await expect.element(sectionPage.save).toBeEnabled();
    expect(languagesArea().childElementCount).toBe(1);
  });

  test("loads again after Retry when the first load failed", async () => {
    const restoreReads = configPage.settings.failReads();
    await sectionPage.open();
    await expect
      .element(sectionPage.alert.getByText("The language settings could not be loaded.", { exact: true }))
      .toBeVisible();

    restoreReads();
    await sectionPage.retry.click();
    await expect.element(sectionPage.heading).toBeVisible();
    await expect.element(sectionPage.alert).not.toBeInTheDocument();
  });

  test("shows the other sections again when the section cannot open, and opens on the next click", async () => {
    const restoreConsole = silenceConsole(["error"], ["The Languages section failed to load"]);
    const appendChild = vi.spyOn(ShadowRoot.prototype, "appendChild").mockImplementationOnce(() => {
      throw new Error("The section cannot render");
    });
    try {
      await sectionPage.open();
      await expect.poll(() => appendChild.mock.calls.length).toBe(1);
      await expect.poll(() => languagesArea().hasAttribute("hidden")).toBe(true);
      expect(document.getElementById("mainArea")).not.toHaveAttribute("hidden");
    } finally {
      appendChild.mockRestore();
      restoreConsole();
    }

    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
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
