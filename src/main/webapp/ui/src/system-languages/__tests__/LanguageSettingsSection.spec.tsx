import { describe, expect, test } from "vitest";
import type { Locator } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { setUpConfigPage } from "./fixtures/configPage";
import { LanguagesSectionPage } from "./pageObjects/LanguagesSectionPage";

const sectionPage = new LanguagesSectionPage();
const configPage = setUpConfigPage();
// Rows name their language natively, then in English when the two differ.
const ENGLISH = "English (United States)";
const FRENCH = "Français (France) French (France)";
const GERMAN = "Deutsch (Deutschland) German (Germany)";
// document.activeElement is the shadow host, so toHaveFocus cannot see into the island.
const hasFocus = (locator: Locator) => locator.element().matches(":focus");

describe("Languages section", () => {
  test("scrolls every shipped language within the table", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.tableRegion).toBeVisible();
    const region = sectionPage.tableRegion.element();
    expect(region.scrollHeight).toBeGreaterThan(region.clientHeight);
    expect(region.querySelectorAll('[role="checkbox"]')).toHaveLength(65);
    const last = "Cymraeg Welsh";
    await sectionPage.enabled(last).click();
    await expect.element(sectionPage.enabled(last)).toBeChecked();
    expect(region.scrollTop).toBeGreaterThan(0);
  });

  test("locks English and the default, and offers only enabled languages as the default", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.enabled(ENGLISH)).toBeDisabled();
    await expect.element(sectionPage.enabled(ENGLISH)).toHaveAccessibleDescription("Always enabled");
    await expect.element(sectionPage.enabled(FRENCH)).toBeDisabled();
    await expect.element(sectionPage.enabled(FRENCH)).toHaveAccessibleDescription("Enabled while it is the default");
    await expect.element(sectionPage.defaultRadio(FRENCH)).toBeChecked();

    await expect.element(sectionPage.defaultRadio(GERMAN)).toBeDisabled();
    await sectionPage.enabled(GERMAN).click();
    await expect.element(sectionPage.defaultRadio(GERMAN)).toBeEnabled();
    await sectionPage.defaultRadio(GERMAN).click();
    // The former default can now be disabled.
    await expect.element(sectionPage.enabled(FRENCH)).toBeEnabled();
    await expect.element(sectionPage.enabledCount).toHaveTextContent("3 of 65 enabled");
  });

  describe("from the keyboard", () => {
    // English is locked in the first row; the next two rows are the first languages a keyboard user can enable.
    const second = "Afrikaans";
    const third = "Shqip Albanian";
    test("tabs through the Enabled checkboxes in row order and toggles one with Space", async () => {
      await sectionPage.open();
      await expect.element(sectionPage.enabled(second)).toBeVisible();
      await sectionPage.tabTo(sectionPage.enabled(second));
      expect(hasFocus(sectionPage.enabled(second))).toBe(true);
      await sectionPage.press("Tab");
      expect(hasFocus(sectionPage.enabled(third))).toBe(true);

      await sectionPage.press("Space");
      await expect.element(sectionPage.enabled(third)).toBeChecked();
      await expect.element(sectionPage.enabledCount).toHaveTextContent("3 of 65 enabled");
      await sectionPage.press("Space");
      await expect.element(sectionPage.enabled(third)).not.toBeChecked();
    });

    test("leaves the default alone when arrow keys are pressed on a checkbox", async () => {
      await sectionPage.open();
      await expect.element(sectionPage.enabled(second)).toBeVisible();
      await sectionPage.tabTo(sectionPage.enabled(second));
      expect(hasFocus(sectionPage.enabled(second))).toBe(true);

      await sectionPage.press("ArrowDown");
      await sectionPage.press("ArrowUp");
      await expect.element(sectionPage.defaultRadio(FRENCH)).toBeChecked();
      await expect.element(sectionPage.save).not.toBeInTheDocument();
      expect(hasFocus(sectionPage.enabled(second))).toBe(true);
    });

    test("moves the default among enabled languages with arrow keys", async () => {
      await sectionPage.open();
      await expect.element(sectionPage.defaultRadio(FRENCH)).toBeVisible();
      // The group is one tab stop, on the checked radio.
      await sectionPage.tabTo(sectionPage.defaultRadio(FRENCH), 80);
      expect(hasFocus(sectionPage.defaultRadio(FRENCH))).toBe(true);

      // Only English and French are enabled, so the arrows skip every disabled radio between them.
      await sectionPage.press("ArrowUp");
      await expect.element(sectionPage.defaultRadio(ENGLISH)).toBeChecked();
      await sectionPage.press("ArrowDown");
      await expect.element(sectionPage.defaultRadio(FRENCH)).toBeChecked();
      expect(hasFocus(sectionPage.defaultRadio(FRENCH))).toBe(true);
    });
  });

  test.each([
    ["everyone", { userChoiceEnabled: false, browserLanguageDetection: false }],
    ["browser", { userChoiceEnabled: true, browserLanguageDetection: true }],
  ] as const)("saves %s as the two switches", async (audience, switches) => {
    await sectionPage.open();
    await expect.element(sectionPage.audience("choose")).toBeChecked();
    await expect.element(sectionPage.save).not.toBeInTheDocument();
    await sectionPage.audience(audience).click();
    await sectionPage.saveChanges();
    await expect.element(sectionPage.status).toBeInTheDocument();
    await expect.element(sectionPage.save).toHaveAccessibleName("Saved");
    expect(configPage.settings.patches).toEqual([
      { enabledLanguages: ["en-US", "fr-FR"], defaultLanguage: "fr-FR", ...switches },
    ]);

    // A second save uses the ETag the first returned.
    await sectionPage.audience("choose").click();
    await sectionPage.saveChanges();
    await expect.poll(() => configPage.settings.patches).toHaveLength(2);
    await expect.element(sectionPage.alert).not.toBeInTheDocument();
  });

  test("saves the enabled languages in row order after rows are toggled on and off", async () => {
    await sectionPage.open();
    // Afrikaans sorts before French, so enabling it inserts a row in the middle of the list.
    await sectionPage.enabled("Afrikaans").click();
    await sectionPage.enabled(GERMAN).click();
    await sectionPage.enabled("Afrikaans").click();
    await expect.element(sectionPage.enabledCount).toHaveTextContent("3 of 65 enabled");
    await sectionPage.saveChanges();
    await expect.element(sectionPage.save).toHaveAccessibleName("Saved");
    expect(configPage.settings.patches).toEqual([
      {
        enabledLanguages: ["en-US", "fr-FR", "de-DE"],
        defaultLanguage: "fr-FR",
        userChoiceEnabled: true,
        browserLanguageDetection: false,
      },
    ]);
  });

  test("has nothing to save once a row is toggled back", async () => {
    await sectionPage.open();
    await sectionPage.enabled("Afrikaans").click();
    await expect.element(sectionPage.save).toBeEnabled();
    await sectionPage.enabled("Afrikaans").click();
    await expect.element(sectionPage.save).not.toBeInTheDocument();
  });

  test("discards the draft from the save bar", async () => {
    await sectionPage.open();
    await sectionPage.audience("everyone").click();
    await sectionPage.enabled(GERMAN).click();
    await sectionPage.discard.click();
    await expect.element(sectionPage.audience("choose")).toBeChecked();
    await expect.element(sectionPage.enabled(GERMAN)).not.toBeChecked();
    await expect.element(sectionPage.save).not.toBeInTheDocument();
    expect(configPage.settings.patches).toEqual([]);
  });

  describe("resetting everyone's language", () => {
    test("asks first, then resets without touching the unsaved draft", async () => {
      await sectionPage.open();
      await sectionPage.enabled(GERMAN).click();
      await sectionPage.resetLanguages.click();
      await expect
        .element(sectionPage.resetDialog)
        .toHaveAccessibleDescription(
          "This replaces the language each person chose, including yours, with the default, Français (France), and cannot be undone. They can choose again afterwards.",
        );
      // The dialog renders inside the island, where its styles are.
      const dialog = sectionPage.resetDialog.element();
      expect(getComputedStyle(dialog).position).toBe("fixed");
      await Promise.all(dialog.getAnimations().map((animation) => animation.finished));
      // Only the dialog: axe does not see that a modal in a shadow root keeps focus out of the hidden page behind it.
      await expectNoAxeViolations(dialog);

      await sectionPage.cancelReset.click();
      await expect.element(sectionPage.resetDialog).not.toBeInTheDocument();
      await expect.poll(() => hasFocus(sectionPage.resetLanguages)).toBe(true);
      expect(configPage.settings.resets).toBe(0);

      await sectionPage.resetLanguages.click();
      await sectionPage.confirmReset.click();
      await expect.element(sectionPage.resetDialog).not.toBeInTheDocument();
      await expect.element(sectionPage.resetStatus).toBeVisible();
      expect(configPage.settings.resets).toBe(1);
      expect(configPage.settings.patches).toEqual([]);
      await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
      await expect.element(sectionPage.save).toBeEnabled();
    });

    test("reports a failure in the dialog and can be tried again", async () => {
      await sectionPage.open();
      const restoreResets = configPage.settings.failResets();
      await sectionPage.resetLanguages.click();
      await sectionPage.confirmReset.click();
      await expect.element(sectionPage.resetDialog.getByRole("alert")).toBeVisible();
      await expect.element(sectionPage.resetStatus).not.toBeInTheDocument();

      restoreResets();
      await sectionPage.confirmReset.click();
      await expect.element(sectionPage.resetStatus).toBeVisible();
    });

    test("is refused once the settings changed elsewhere, and describes the new outcome after Reload", async () => {
      await sectionPage.open();
      await sectionPage.resetLanguages.click();
      configPage.settings.changeElsewhere({ defaultLanguage: "en-US" });
      await sectionPage.confirmReset.click();

      await expect.element(sectionPage.resetDialog).not.toBeInTheDocument();
      await expect.element(sectionPage.reload).toBeVisible();
      await expect.poll(() => hasFocus(sectionPage.reload)).toBe(true);
      await expect.element(sectionPage.resetLanguages).toBeDisabled();
      expect(configPage.settings.resets).toBe(0);

      await sectionPage.reload.click();
      await sectionPage.resetLanguages.click();
      await expect
        .element(sectionPage.resetDialog)
        .toHaveAccessibleDescription(/with the default, English \(United States\)/);
      await sectionPage.confirmReset.click();
      await expect.element(sectionPage.resetStatus).toBeVisible();
      expect(configPage.settings.resets).toBe(1);
    });

    test.each([
      ["browser", /^This clears .* People will see their browser's language if it is enabled, otherwise Français/],
      ["everyone", /^Everyone already sees the default, Français \(France\)\./],
    ] as const)("explains the outcome once %s is saved", async (audience, description) => {
      await sectionPage.open();
      await sectionPage.audience(audience).click();
      await sectionPage.saveChanges();
      await expect.element(sectionPage.save).toHaveAccessibleName("Saved");
      await sectionPage.resetLanguages.click();
      await expect.element(sectionPage.resetDialog).toHaveAccessibleDescription(description);
    });
  });

  describe("after a concurrent change", () => {
    /** Saves over another administrator's change, which leaves focus on Reload. */
    async function saveOverConcurrentChange(): Promise<void> {
      await sectionPage.open();
      await sectionPage.audience("everyone").click();
      configPage.settings.changeElsewhere({ enabled: ["en-US", "fr-FR", "de-DE"] });
      await sectionPage.saveChanges();
      // Redrawing all 65 rows after the refused save can take Firefox longer than the default second.
      await expect.poll(() => hasFocus(sectionPage.reload), { timeout: 5000 }).toBe(true);
    }

    test("reports it, moves focus to Reload, then to the heading after reloading", async () => {
      await saveOverConcurrentChange();
      await expect
        .element(
          sectionPage.alert.getByText(
            "Another system administrator changed these settings. Reload to see their changes, then make yours again.",
            { exact: true },
          ),
        )
        .toBeVisible();
      await expect.element(sectionPage.saveFailedStatus).toBeInTheDocument();
      await expect.element(sectionPage.save).toBeDisabled();

      await sectionPage.reload.click();
      await expect.element(sectionPage.alert).not.toBeInTheDocument();
      await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
      await expect.element(sectionPage.audience("choose")).toBeChecked();
      // Reload is gone; focus stays in the section, on its heading.
      await expect.element(sectionPage.reload).not.toBeInTheDocument();
      await expect.poll(() => hasFocus(sectionPage.heading)).toBe(true);
    });

    test("leaves focus where the administrator moved it while reloading", async () => {
      await saveOverConcurrentChange();
      const releaseReads = configPage.settings.holdReads();
      await sectionPage.press("Space");
      // Back out of the island, to the page's own Languages button.
      await sectionPage.press("Shift+Tab");
      await expect.element(sectionPage.languagesButton).toHaveFocus();

      releaseReads();
      // Focus is decided before the reloaded draft renders.
      await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
      await expect.element(sectionPage.reload).not.toBeInTheDocument();
      await expect.element(sectionPage.languagesButton).toHaveFocus();
    });

    test("locks the draft until the reload arrives", async () => {
      await saveOverConcurrentChange();
      const releaseReads = configPage.settings.holdReads();
      await sectionPage.press("Space");
      await expect.element(sectionPage.enabled(GERMAN)).toBeDisabled();
      await expect.element(sectionPage.defaultRadio(FRENCH)).toBeDisabled();
      await expect.element(sectionPage.audience("choose")).toBeDisabled();

      releaseReads();
      await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
      await expect.element(sectionPage.enabled(GERMAN)).toBeEnabled();
      await expect.element(sectionPage.audience("choose")).toBeEnabled();
    });
  });

  test("has no accessibility violations", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    await expectNoAxeViolations();
  });
});
