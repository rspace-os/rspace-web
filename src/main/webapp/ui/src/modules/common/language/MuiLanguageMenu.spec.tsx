import { cleanup, render } from "@testing-library/react";
import { http } from "msw/http";
import { afterEach, beforeEach, describe, expect, onTestFinished, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import {
  languagePreference,
  languagePreferenceHandlers,
  MANY_LANGUAGES,
  problemResponse,
} from "./__tests__/languageMocks";
import { MuiLanguageMenuStory } from "./LanguageMenus.story";
import { LanguageMenuPage } from "./pageObjects/LanguageMenuPage";

const menu = new LanguageMenuPage(/^Account Menu/);

let reloads = 0;
// A reload the test cannot perform; also what staying at an unsaved-work prompt looks like.
const countReload = () => {
  reloads += 1;
};

beforeEach(() => {
  document.documentElement.lang = "en-US";
  reloads = 0;
});

afterEach(() => {
  cleanup();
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
    render(<MuiLanguageMenuStory reload={countReload} />);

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
    // The account menu stays in the accessibility tree: a hidden ancestor would leave these unfound.
    await expect.element(menu.languageEntry).toHaveAttribute("aria-expanded", "true");
    await expect.element(menu.aboutRSpace).toBeInTheDocument();
    await expect.poll(() => menu.submenuLevelWithEntry()).toBe(true);
    // Contrast is checked once the account menu has faded in.
    await expect.poll(() => menu.accountMenuSettled()).toBe(true);
    await expectNoAxeViolations();
    // The open submenu must leave the account menu holding only menu items, which the default scan lets pass.
    const accountMenu = menu.languageEntry.element().closest('[role="menu"]');
    if (!accountMenu) throw new Error("The account menu is not open");
    await expectNoAxeViolations(accountMenu, { rules: ["aria-required-children"] });
  });

  test("works from the keyboard: type-ahead, then Escape returns to Language", async () => {
    worker.use(...languagePreferenceHandlers());
    render(<MuiLanguageMenuStory reload={countReload} />);
    await menu.openSubmenu();
    await expect.element(menu.language(/^Automatic/)).toHaveFocus();

    await menu.press("f");
    await expect.element(menu.language(/^Français/)).toHaveFocus();
    await menu.press("{Escape}");

    await expect.element(menu.language(/^Français/)).not.toBeInTheDocument();
    await expect.element(menu.languageEntry).toHaveFocus();
  });

  test("opens from the keyboard with ArrowRight", async () => {
    worker.use(...languagePreferenceHandlers());
    render(<MuiLanguageMenuStory reload={countReload} />);
    await menu.accountMenuButton.click();
    await expect.element(menu.languageEntry).toBeVisible();

    await menu.press("la");
    await expect.element(menu.languageEntry).toHaveFocus();
    await expect.element(menu.languageEntry).toHaveAttribute("aria-expanded", "false");
    await menu.press("{ArrowRight}");

    await expect.element(menu.language(/^Automatic/)).toHaveFocus();
    await expect.element(menu.languageEntry).toHaveAttribute("aria-expanded", "true");
  });

  test("ArrowLeft closes the submenu and returns to Language with the account menu open", async () => {
    worker.use(...languagePreferenceHandlers());
    render(<MuiLanguageMenuStory reload={countReload} />);
    await menu.accountMenuButton.click();
    await menu.press("la");
    await menu.press("{ArrowRight}");
    await expect.element(menu.language(/^Automatic/)).toHaveFocus();

    await menu.press("{ArrowLeft}");

    await expect.element(menu.language(/^Automatic/)).not.toBeInTheDocument();
    await expect.element(menu.languageEntry).toHaveFocus();
    await expect.element(menu.languageEntry).toHaveAttribute("aria-expanded", "false");
    await expect.element(menu.aboutRSpace).toBeVisible();
  });

  test.each([
    ["Tab", "{Tab}"],
    ["Shift+Tab", "{Shift>}{Tab}{/Shift}"],
  ])("%s closes both menus in one press", async (_name, keys) => {
    worker.use(...languagePreferenceHandlers());
    render(<MuiLanguageMenuStory reload={countReload} />);
    await menu.openSubmenu();
    await expect.element(menu.language(/^Automatic/)).toHaveFocus();

    await menu.press(keys);

    await expect.element(menu.language(/^Automatic/)).not.toBeInTheDocument();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });

  test.each([
    ["an English", "en-US"],
    ["a German", "de-DE"],
  ])("keeps every language name on screen at phone width on %s page", async (_page, lang) => {
    document.documentElement.lang = lang;
    const { innerWidth: width, innerHeight: height } = window;
    await page.viewport(320, 640);
    onTestFinished(() => page.viewport(width, height));
    worker.use(...languagePreferenceHandlers({ preference: languagePreference({ available: MANY_LANGUAGES }) }));
    render(<MuiLanguageMenuStory reload={countReload} />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Automatic/)).toHaveFocus();
    await expect.poll(() => menu.languagesFitViewport()).toBe(true);
  });

  test("stays where it opened while the account menu finishes opening", async () => {
    worker.use(...languagePreferenceHandlers());
    render(<MuiLanguageMenuStory reload={countReload} />);
    await menu.accountMenuButton.click();
    await menu.press("la");
    await menu.press("{ArrowRight}");
    await expect.element(menu.language(/^Automatic/)).toHaveFocus();
    const opened = menu.submenuPosition();

    // A transform on the account menu while it opens would hold the submenu, which would move when it ends.
    await expect.poll(() => menu.accountMenuSettled()).toBe(true);

    expect(menu.submenuPosition()).toEqual(opened);
  });

  test("a save that keeps the page's language closes both menus and returns focus to the account menu button", async () => {
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ onSave: (body) => saved.push(body) }));
    render(<MuiLanguageMenuStory reload={countReload} />);

    await menu.choose(/^English/);

    await expect.poll(() => saved).toEqual([{ language: "en-US" }]);
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
    await expect.element(menu.accountMenuButton).toHaveFocus();
    // Shown once the save has settled; one still in flight would reach the next test's menu when it lands.
    await menu.openSubmenu();
    await expect.element(menu.language(/^English/)).toHaveAttribute("aria-checked", "true");
    expect(reloads).toBe(0);
  });

  test("offers no choice while a save is pending", async () => {
    let releaseSave = () => {};
    const holdSave = new Promise<void>((resolve) => {
      releaseSave = resolve;
    });
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ holdSave, onSave: (body) => saved.push(body) }));
    render(<MuiLanguageMenuStory reload={countReload} />);
    await menu.choose(/^English/);
    await expect.poll(() => saved).toHaveLength(1);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Deutsch/)).toHaveAttribute("aria-disabled", "true");
    releaseSave();
    await expect.element(menu.language(/^Deutsch/)).not.toHaveAttribute("aria-disabled", "true");
    expect(saved).toEqual([{ language: "en-US" }]);
  });

  test("never reads the preference when the current user cannot be read", async () => {
    let userReads = 0;
    let reads = 0;
    worker.use(
      http.get("/api/v1/userDetails/whoami", () => {
        userReads += 1;
        return problemResponse(500, "errors.api.internal", "RSpace could not read it.");
      }),
      ...languagePreferenceHandlers({ onRead: () => reads++ }),
    );
    render(<MuiLanguageMenuStory reload={countReload} />);

    await expect.poll(() => userReads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
    expect(reads).toBe(0);
  });

  test("saves the choice, closes both menus and reloads the page in it", async () => {
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ onSave: (body) => saved.push(body) }));
    render(<MuiLanguageMenuStory reload={countReload} />);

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
    render(<MuiLanguageMenuStory reload={countReload} />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Svenska/)).toHaveFocus();
    await expect.poll(() => menu.submenuScrolls()).toBe(true);
    await expect.poll(() => menu.isVisibleInSubmenu(menu.language(/^Svenska/))).toBe(true);
  });

  test("a failed read hides only the Language entry", async () => {
    let reads = 0;
    worker.use(...languagePreferenceHandlers({ failRead: true, onRead: () => reads++ }));
    render(<MuiLanguageMenuStory reload={countReload} />);

    await expect.poll(() => reads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.logOut).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });

  test("a failed save shows an alert under the app bar and keeps the page", async () => {
    worker.use(...languagePreferenceHandlers({ failSave: true }));
    render(<MuiLanguageMenuStory reload={countReload} />);

    await menu.choose(/^Deutsch/);

    await expect.element(menu.notChangedAlert).toBeVisible();
    expect(reloads).toBe(0);
    await expect.element(menu.accountMenuButton).toHaveFocus();
    await menu.dismiss.click();
    await expect.element(menu.notChangedAlert).not.toBeInTheDocument();
  });
});
