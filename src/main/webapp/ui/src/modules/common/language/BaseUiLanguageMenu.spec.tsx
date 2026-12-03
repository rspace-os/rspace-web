import "@/modules/common/styles/index.css";
import { QueryClient } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { ENGLISH, languagePreference, languagePreferenceHandlers, MANY_LANGUAGES } from "./__tests__/languageMocks";
import { BaseUiLanguageMenuStory } from "./LanguageMenus.story";
import { LanguageMenuPage } from "./pageObjects/LanguageMenuPage";
import { setPageReload } from "./reloadPage";

const menu = new LanguageMenuPage(/^Account Menu/);

let reloads = 0;
let restoreReload: () => void;

beforeEach(() => {
  document.documentElement.lang = "en-US";
  reloads = 0;
  // A reload the test cannot perform; also what staying at an unsaved-work prompt looks like.
  restoreReload = setPageReload(() => {
    reloads += 1;
  });
});

afterEach(() => {
  cleanup();
  restoreReload();
});

describe("Base UI app bar Language submenu", () => {
  test("lists Automatic, the suggestions, then every other language by native name", async () => {
    worker.use(...languagePreferenceHandlers({ preference: languagePreference({ suggested: ["fr-CA", "en-US"] }) }));
    render(<BaseUiLanguageMenuStory />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Automatic/)).toHaveAttribute("aria-checked", "true");
    expect(menu.languageNames()).toEqual([
      "AutomaticEnglish (United States)",
      "Français (Canada)French (Canada)",
      "English (United States)",
      "Deutsch (Deutschland)German (Germany)",
    ]);
    await expect.element(menu.nativeName("Deutsch (Deutschland)")).toHaveAttribute("lang", "de-DE");
    await expectNoAxeViolations(menu.submenu());
  });

  test("works from the keyboard: type-ahead, then Escape returns to Language", async () => {
    worker.use(...languagePreferenceHandlers());
    render(<BaseUiLanguageMenuStory />);
    await menu.accountMenuButton.click();
    await expect.element(menu.languageEntry).toBeVisible();

    await menu.languageEntry.click();
    await expect.element(menu.language(/^Automatic/)).toBeVisible();
    await menu.press("d");
    await expect.element(menu.language(/^Deutsch/)).toHaveFocus();
    await menu.press("{Escape}");

    await expect.element(menu.language(/^Deutsch/)).not.toBeInTheDocument();
    await expect.element(menu.languageEntry).toHaveFocus();
  });

  test("saves the choice and reloads the page in it", async () => {
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ onSave: (body) => saved.push(body) }));
    render(<BaseUiLanguageMenuStory />);

    await menu.choose(/^Deutsch/);

    await expect.poll(() => saved).toEqual([{ language: "de-DE" }]);
    await expect.poll(() => reloads).toBe(1);
    await expect.element(menu.languages.first()).not.toBeInTheDocument();
  });

  test("scrolls past eight languages", async () => {
    worker.use(...languagePreferenceHandlers({ preference: languagePreference({ available: MANY_LANGUAGES }) }));
    render(<BaseUiLanguageMenuStory />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Svenska/)).toBeInTheDocument();
    await expect.poll(() => menu.submenuScrolls()).toBe(true);
  });

  test("staying at an unsaved-work prompt keeps the page's language until the next full page load", async () => {
    worker.use(...languagePreferenceHandlers());
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<BaseUiLanguageMenuStory queryClient={queryClient} />);
    await menu.choose(/^Deutsch/);
    await expect.poll(() => reloads).toBe(1);

    await page.getByRole("button", { name: "Second page" }).click();
    await expect.element(page.getByRole("heading", { name: "Second page" })).toBeVisible();
    expect(document.documentElement.lang).toBe("en-US");
    await menu.openSubmenu();
    await expect.element(menu.language(/^Deutsch/)).toHaveAttribute("aria-checked", "true");

    cleanup();
    document.documentElement.lang = "de-DE";
    render(<BaseUiLanguageMenuStory />);
    await menu.accountMenuButton.click();

    await expect.element(menu.languageEntry).toHaveAccessibleName("Language Deutsch (Deutschland)");
    expect(reloads).toBe(1);
  });

  test("a failed read hides only the Language entry", async () => {
    let reads = 0;
    worker.use(...languagePreferenceHandlers({ failRead: true, onRead: () => reads++ }));
    render(<BaseUiLanguageMenuStory />);

    await expect.poll(() => reads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.logOut).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });

  test("a failed save shows an alert under the app bar and keeps the page", async () => {
    worker.use(...languagePreferenceHandlers({ failSave: true }));
    render(<BaseUiLanguageMenuStory />);

    await menu.choose(/^Deutsch/);

    await expect.element(menu.notChangedAlert).toBeVisible();
    expect(reloads).toBe(0);
    await menu.dismiss.click();
    await expect.element(menu.notChangedAlert).not.toBeInTheDocument();
  });

  test("has no Language entry when the system administrator sets one language for everyone", async () => {
    let reads = 0;
    worker.use(
      ...languagePreferenceHandlers({
        preference: languagePreference({ userChoiceEnabled: false, available: [ENGLISH] }),
        onRead: () => reads++,
      }),
    );
    render(<BaseUiLanguageMenuStory />);

    await expect.poll(() => reads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });
});
