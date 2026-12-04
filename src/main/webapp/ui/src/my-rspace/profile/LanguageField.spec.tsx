import { QueryClient } from "@tanstack/react-query";
import { cleanup, render } from "@testing-library/react";
import type { Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import {
  ENGLISH,
  FRENCH,
  GERMAN,
  languagePreference,
  languagePreferenceHandlers,
  MANY_LANGUAGES,
} from "@/modules/common/language/__tests__/languageMocks";
import { MuiLanguageMenuStory } from "@/modules/common/language/LanguageMenus.story";
import { LanguageMenuPage } from "@/modules/common/language/pageObjects/LanguageMenuPage";
import { mountLanguagePreference } from "./LanguagePreferenceEntrypoint";

const field = () => page.getByRole("combobox", { name: "Language" });

let root: Root | undefined;
let container: HTMLElement;
let reloads = 0;
let reads = 0;

const newQueryClient = () => new QueryClient({ defaultOptions: { queries: { retry: false } } });

function mount(queryClient = newQueryClient()) {
  container = document.createElement("div");
  container.id = "languagePreference";
  document.body.append(container);
  root = mountLanguagePreference(container, {
    queryClient,
    reload: () => {
      reloads += 1;
    },
  });
}

beforeEach(() => {
  document.documentElement.lang = "en-US";
  reloads = 0;
  reads = 0;
});

afterEach(() => {
  cleanup();
  root?.unmount();
  root = undefined;
  container.remove();
});

describe("My Profile Language field", () => {
  test("shares one read of the preference with the app bar", async () => {
    worker.use(...languagePreferenceHandlers({ onRead: () => reads++ }));
    const queryClient = newQueryClient();
    render(<MuiLanguageMenuStory queryClient={queryClient} />);
    mount(queryClient);
    await expect.element(field()).toHaveValue("automatic");

    const menu = new LanguageMenuPage(/^Account Menu/);
    await menu.accountMenuButton.click();

    await expect.element(menu.languageEntry).toBeVisible();
    expect(reads).toBe(1);
  });

  test("is absent when only one language is enabled", async () => {
    worker.use(
      ...languagePreferenceHandlers({
        preference: languagePreference({ available: [ENGLISH] }),
        onRead: () => reads++,
      }),
    );
    mount();

    await expect.poll(() => reads).toBeGreaterThan(0);
    await expect.element(field()).not.toBeInTheDocument();
    expect(container).toBeEmptyDOMElement();
  });

  test("shows the language as text when the system administrator sets it for everyone", async () => {
    worker.use(
      ...languagePreferenceHandlers({
        preference: languagePreference({
          userChoiceEnabled: false,
          defaultLanguage: "de-DE",
          effectiveLanguage: "de-DE",
        }),
      }),
    );
    mount();

    await expect.element(page.getByText("Deutsch (Deutschland)")).toHaveAttribute("lang", "de-DE");
    await expect.element(page.getByText("Language:")).toBeVisible();
    await expect.element(field()).not.toBeInTheDocument();
  });

  test("offers a short list as a select and reloads after saving another language", async () => {
    const saved: unknown[] = [];
    worker.use(...languagePreferenceHandlers({ onSave: (body) => saved.push(body) }));
    mount();
    await expect.element(field()).toHaveValue("automatic");
    // An option holds text only, so it shows just the name that its lang describes.
    expect(
      [...field().element().querySelectorAll("option")].map((option) => [option.text, option.getAttribute("lang")]),
    ).toEqual([
      ["Automatic: English (United States)", null],
      ...[ENGLISH, GERMAN, FRENCH].map(({ nativeName, tag }) => [nativeName, tag]),
    ]);
    await expectNoAxeViolations();

    await userEvent.selectOptions(field(), "de-DE");

    await expect.poll(() => saved).toEqual([{ language: "de-DE" }]);
    await expect.poll(() => reloads).toBe(1);
  });

  test("keeps the page when the saved choice does not change its language", async () => {
    worker.use(...languagePreferenceHandlers());
    mount();
    await expect.element(field()).toHaveValue("automatic");

    await userEvent.selectOptions(field(), "en-US");

    await expect.element(field()).toHaveValue("en-US");
    await expect.element(field()).toBeEnabled();
    expect(reloads).toBe(0);
  });

  test("offers a long list as a searchable field", async () => {
    const saved: unknown[] = [];
    worker.use(
      ...languagePreferenceHandlers({
        preference: languagePreference({ available: MANY_LANGUAGES }),
        onSave: (body) => saved.push(body),
      }),
    );
    mount();
    await expect.element(field()).toHaveValue("Automatic: English (United States)");

    await userEvent.click(field());
    await userEvent.clear(field());
    await userEvent.type(field(), "japan");
    await expect.poll(() => page.getByRole("option").elements().length).toBe(1);
    const japanese = page.getByRole("option", { name: /日本語/ });
    await expect.element(japanese.getByText("日本語", { exact: true })).toHaveAttribute("lang", "ja");
    await expect.element(japanese.getByText("Japanese", { exact: true })).not.toHaveAttribute("lang");
    await japanese.click();

    await expect.poll(() => saved).toEqual([{ language: "ja" }]);
    await expect.poll(() => reloads).toBe(1);
  });

  test("reports a failed save next to the field", async () => {
    worker.use(...languagePreferenceHandlers({ failSave: true }));
    mount();
    await expect.element(field()).toHaveValue("automatic");

    await userEvent.selectOptions(field(), "fr-CA");

    await expect.element(page.getByRole("alert")).toMatchTextContent(/^Your language was not changed\./);
    expect(reloads).toBe(0);
  });
});
