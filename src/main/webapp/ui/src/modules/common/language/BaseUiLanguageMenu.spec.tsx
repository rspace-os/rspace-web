import "@/modules/common/styles/index.css";
import { QueryClient } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import { http } from "msw/http";
import { afterEach, beforeEach, describe, expect, onTestFinished, test } from "vitest";
import { page } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { getGetCurrentUserQueryKey, getGetCurrentUserUrl } from "@/modules/common/api/v2/generated/users/users";
import {
  ENGLISH,
  languagePreference,
  languagePreferenceHandlers,
  MANY_LANGUAGES,
  problemResponse,
} from "./__tests__/languageMocks";
import { BaseUiLanguageMenuStory } from "./LanguageMenus.story";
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

describe("Base UI app bar Language submenu", () => {
  test("lists Automatic, the suggestions, then every other language by native name", async () => {
    worker.use(...languagePreferenceHandlers({ preference: languagePreference({ suggested: ["fr-CA", "en-US"] }) }));
    render(<BaseUiLanguageMenuStory reload={countReload} />);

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
    render(<BaseUiLanguageMenuStory reload={countReload} />);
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
    render(<BaseUiLanguageMenuStory reload={countReload} />);

    await menu.choose(/^Deutsch/);

    await expect.poll(() => saved).toEqual([{ language: "de-DE" }]);
    await expect.poll(() => reloads).toBe(1);
    await expect.element(menu.languages.first()).not.toBeInTheDocument();
  });

  test("offers no choice while a save is pending", async () => {
    let releaseSave = () => {};
    const holdSave = new Promise<void>((resolve) => {
      releaseSave = resolve;
    });
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ holdSave, onSave: (body) => saved.push(body) }));
    render(<BaseUiLanguageMenuStory reload={countReload} />);
    await menu.choose(/^English/);
    await expect.poll(() => saved).toHaveLength(1);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Deutsch/)).toHaveAttribute("aria-disabled", "true");
    releaseSave();
    await expect.element(menu.language(/^Deutsch/)).not.toHaveAttribute("aria-disabled", "true");
    expect(saved).toEqual([{ language: "en-US" }]);
  });

  test("scrolls past eight languages", async () => {
    worker.use(...languagePreferenceHandlers({ preference: languagePreference({ available: MANY_LANGUAGES }) }));
    render(<BaseUiLanguageMenuStory reload={countReload} />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Svenska/)).toBeInTheDocument();
    await expect.poll(() => menu.submenuScrolls()).toBe(true);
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
    render(<BaseUiLanguageMenuStory reload={countReload} />);

    await menu.openSubmenu();

    await expect.element(menu.language(/^Svenska/)).toBeInTheDocument();
    await expect.poll(() => menu.languagesFitViewport()).toBe(true);
  });

  test("staying at an unsaved-work prompt keeps the page's language until the next full page load", async () => {
    worker.use(...languagePreferenceHandlers());
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<BaseUiLanguageMenuStory reload={countReload} queryClient={queryClient} />);
    await menu.choose(/^Deutsch/);
    await expect.poll(() => reloads).toBe(1);

    await page.getByRole("button", { name: "Second page" }).click();
    await expect.element(page.getByRole("heading", { name: "Second page" })).toBeVisible();
    expect(document.documentElement.lang).toBe("en-US");
    await menu.openSubmenu();
    await expect.element(menu.language(/^Deutsch/)).toHaveAttribute("aria-checked", "true");

    cleanup();
    document.documentElement.lang = "de-DE";
    render(<BaseUiLanguageMenuStory reload={countReload} />);
    await menu.accountMenuButton.click();

    await expect.element(menu.languageEntry).toHaveAccessibleName("Language Deutsch (Deutschland)");
    expect(reloads).toBe(1);
  });

  test("a failed read hides only the Language entry", async () => {
    let reads = 0;
    worker.use(...languagePreferenceHandlers({ failRead: true, onRead: () => reads++ }));
    render(<BaseUiLanguageMenuStory reload={countReload} />);

    await expect.poll(() => reads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.logOut).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });

  test("never reads the preference when the current user cannot be read", async () => {
    let reads = 0;
    worker.use(
      http.get(getGetCurrentUserUrl(), () =>
        problemResponse(500, "errors.api.v2.internal", "RSpace could not read it."),
      ),
      ...languagePreferenceHandlers({ onRead: () => reads++ }),
    );
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<BaseUiLanguageMenuStory reload={countReload} queryClient={queryClient} signedIn={false} />);

    await expect.poll(() => queryClient.getQueryState(getGetCurrentUserQueryKey())?.status).toBe("error");
    await expect.element(page.getByRole("link", { name: "Log In" })).toBeVisible();
    expect(reads).toBe(0);
  });

  test("a failed save shows an alert under the app bar and keeps the page", async () => {
    worker.use(...languagePreferenceHandlers({ failSave: true }));
    render(<BaseUiLanguageMenuStory reload={countReload} />);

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
    render(<BaseUiLanguageMenuStory reload={countReload} />);

    await expect.poll(() => reads).toBeGreaterThan(0);
    await menu.accountMenuButton.click();

    await expect.element(menu.aboutRSpace).toBeVisible();
    await expect.element(menu.languageEntry).not.toBeInTheDocument();
  });
});
