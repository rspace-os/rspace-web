import { describe, expect, test } from "vitest";
import type { Locator } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { islandRoot, setUpConfigPage } from "./fixtures/configPage";
import { LanguagesSectionPage } from "./pageObjects/LanguagesSectionPage";

const sectionPage = new LanguagesSectionPage();
const configPage = setUpConfigPage();
// Rows name their language natively, then in English when the two differ.
const ENGLISH = "English (United States)";
const FRENCH = "Français (France) French (France)";
const GERMAN = "Deutsch (Deutschland) German (Germany)";
// document.activeElement is the shadow host, so toHaveFocus cannot see into the island.
const hasFocus = (locator: Locator) => locator.element().matches(":focus");
/** The focused element inside the island. */
const focusedInIsland = () => (islandRoot().getRootNode() as ShadowRoot).activeElement;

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

  describe("search", () => {
    test("finds a language by its English name and jumps to its row in the scrolling table", async () => {
      await sectionPage.open();
      await sectionPage.search.fill("welsh");
      await sectionPage.searchResult("Cymraeg Welsh").click();
      await expect.poll(() => hasFocus(sectionPage.enabled("Cymraeg Welsh"))).toBe(true);
      const region = sectionPage.tableRegion.element().getBoundingClientRect();
      await expect
        .poll(() => {
          const row = sectionPage.enabled("Cymraeg Welsh").element().getBoundingClientRect();
          return row.top >= region.top && row.bottom <= region.bottom;
        })
        .toBe(true);
      await expect.element(sectionPage.enabled("Cymraeg Welsh")).toBeInViewport();
    });

    test("finds the default language and focuses its radio", async () => {
      await sectionPage.open();
      await sectionPage.search.fill("default language");
      await sectionPage.searchResult("Default language").click();
      await expect.poll(() => hasFocus(sectionPage.defaultRadio(FRENCH))).toBe(true);
    });

    test("moves to a section from the section menu", async () => {
      await sectionPage.open();
      await sectionPage.sectionLink("Enabled Languages").click();
      await expect.element(sectionPage.sectionLink("Enabled Languages")).toHaveAttribute("aria-current", "location");
    });
  });

  describe("after a concurrent change", () => {
    /** Saves over another administrator's change, which leaves focus on Reload. */
    async function saveOverConcurrentChange(): Promise<void> {
      await sectionPage.open();
      await sectionPage.audience("everyone").click();
      configPage.settings.changeElsewhere({ enabled: ["en-US", "fr-FR", "de-DE"] });
      await sectionPage.saveChanges();
      await expect.poll(() => hasFocus(sectionPage.reload)).toBe(true);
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
      // Back to the section menu, which stays put while the draft reloads.
      await sectionPage.press("Shift+Tab");
      expect(hasFocus(sectionPage.sectionLink("Enabled Languages"))).toBe(true);
      const moved = focusedInIsland();

      releaseReads();
      // Focus is decided before the reloaded draft renders.
      await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
      await expect.element(sectionPage.reload).not.toBeInTheDocument();
      expect(focusedInIsland()).toBe(moved);
      expect(hasFocus(sectionPage.heading)).toBe(false);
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
