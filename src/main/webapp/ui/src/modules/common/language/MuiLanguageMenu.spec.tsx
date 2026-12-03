import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { languagePreference, languagePreferenceHandlers, MANY_LANGUAGES } from "./__tests__/languageMocks";
import { MuiLanguageMenuStory } from "./LanguageMenus.story";
import { LanguageMenuPage } from "./pageObjects/LanguageMenuPage";
import { setPageReload } from "./reloadPage";

const menu = new LanguageMenuPage(/^Account Menu/);

let reloads = 0;
let restoreReload: () => void;

beforeEach(() => {
  document.documentElement.lang = "en-US";
  reloads = 0;
  restoreReload = setPageReload(() => {
    reloads += 1;
  });
});

afterEach(() => {
  cleanup();
  restoreReload();
});

describe("MUI app bar Language submenu", () => {
  test("lists the languages with the current choice checked and focused", async () => {
    worker.use(
      ...languagePreferenceHandlers({
        preference: languagePreference({
          language: "de-DE",
          effectiveLanguage: "de-DE",
          suggested: ["fr-CA", "en-US"],
        }),
      }),
    );
    render(<MuiLanguageMenuStory />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Deutsch/)).toHaveAttribute("aria-checked", "true");
    await expect.element(menu.language(/^Deutsch/)).toHaveFocus();
    await expect.element(menu.language(/^Automatic/)).toHaveAttribute("aria-checked", "false");
    expect(menu.languageNames()).toEqual([
      "AutomaticEnglish (United States)",
      "Français (Canada)French (Canada)",
      "English (United States)",
      "Deutsch (Deutschland)German (Germany)",
    ]);
    await expect.element(menu.nativeName("Français (Canada)")).toHaveAttribute("lang", "fr-CA");
    await expectNoAxeViolations();
  });

  test("works from the keyboard: type-ahead, then Escape returns to Language", async () => {
    worker.use(...languagePreferenceHandlers());
    render(<MuiLanguageMenuStory />);
    await menu.openSubmenu();
    await expect.element(menu.language(/^Automatic/)).toHaveFocus();

    await menu.press("f");
    await expect.element(menu.language(/^Français/)).toHaveFocus();
    await menu.press("{Escape}");

    await expect.element(menu.language(/^Français/)).not.toBeInTheDocument();
    await expect.element(menu.languageEntry).toHaveFocus();
  });

  test("saves the choice, closes both menus and reloads the page in it", async () => {
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ onSave: (body) => saved.push(body) }));
    render(<MuiLanguageMenuStory />);

    await menu.choose(/^Deutsch/);

    await expect.poll(() => saved).toEqual([{ language: "de-DE" }]);
    await expect.poll(() => reloads).toBe(1);
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });

  test("scrolls past eight languages, with the current choice in view", async () => {
    worker.use(
      ...languagePreferenceHandlers({
        preference: languagePreference({ available: MANY_LANGUAGES, language: "sv", effectiveLanguage: "sv" }),
      }),
    );
    render(<MuiLanguageMenuStory />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Svenska/)).toHaveFocus();
    await expect.poll(() => menu.submenuScrolls()).toBe(true);
    await expect.poll(() => menu.isVisibleInSubmenu(menu.language(/^Svenska/))).toBe(true);
  });

  test("a failed read hides only the Language entry", async () => {
    let reads = 0;
    worker.use(...languagePreferenceHandlers({ failRead: true, onRead: () => reads++ }));
    render(<MuiLanguageMenuStory />);

    await expect.poll(() => reads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.logOut).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });

  test("a failed save shows an alert under the app bar and keeps the page", async () => {
    worker.use(...languagePreferenceHandlers({ failSave: true }));
    render(<MuiLanguageMenuStory />);

    await menu.choose(/^Deutsch/);

    await expect.element(menu.notChangedAlert).toBeVisible();
    expect(reloads).toBe(0);
    await menu.dismiss.click();
    await expect.element(menu.notChangedAlert).not.toBeInTheDocument();
  });
});
