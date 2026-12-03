import { HttpResponse, http } from "msw/http";
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, test } from "vitest";
import { server } from "vitest/browser";
import bootstrapCustomFlatCss from "@/../../styles/bootstrap-custom-flat.css?raw";
import rsGlobalCss from "@/../../styles/rs-global.css?raw";
import simplicityThemeCss from "@/../../styles/simplicity/theme.css?raw";
import systemCss from "@/../../styles/system.css?raw";
import { worker } from "@/__tests__/browserMocks";
import { apiV2TokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { emulateHighContrast, expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import { closeLanguagesSection } from "../LanguageSettingsEntrypoint";
import { languageSettingsServer } from "./mocks/languageSettingsMocks";
import { LanguagesSectionPage } from "./pageObjects/LanguagesSectionPage";

/*
 * The entry point on a page shaped like system/config.jsp, styled by the legacy stylesheets the decorator links and
 * never by the SPA's index.css, so the island must bring every style it needs into its shadow root.
 */

const sectionPage = new LanguagesSectionPage();
// Rows name their language natively, then in English when the two differ.
const ENGLISH = "English (United States)";
const FRENCH = "Français (France) French (France)";
const GERMAN = "Deutsch (Deutschland) German (Germany)";
const LEGACY_SETTINGS_URL = "/system/ajax/legacySettings";
let legacyStyle: HTMLStyleElement;
const pageLang = document.documentElement.getAttribute("lang");
let releaseLegacySettings: (() => void) | undefined;

/** Lets the pending legacy System Settings response through. */
function releaseLegacy(): void {
  releaseLegacySettings?.();
  releaseLegacySettings = undefined;
}

function mountConfigPage(): void {
  document.body.innerHTML = `
    <div id="topSection" class="bootstrap-custom-flat"><h1 id="legacyHeading">System</h1></div>
    <div class="buttonsBelowTopBar">
      <a href="#" class="topSectionTextIconBtn" id="whitelistLink">Sysadmin IP White List</a>
      <a href="#" class="topSectionTextIconBtn" id="systemSettingsLink">System Settings</a>
      <a href="#" class="topSectionTextIconBtn" id="languagesLink">Languages</a>
    </div>
    <div id="mainArea"><p id="legacyParagraph">Choose a section.</p></div>
    <div id="languagesArea" hidden></div>`;
  // As settings_mod.js does: fetch the section, then write it into #mainArea.
  document.getElementById("systemSettingsLink")?.addEventListener("click", (event) => {
    event.preventDefault();
    void fetch(LEGACY_SETTINGS_URL)
      .then((response) => response.text())
      .then((html) => {
        const mainArea = document.getElementById("mainArea");
        if (mainArea) mainArea.innerHTML = html;
      });
  });
}

function languagesArea(): HTMLElement {
  const area = document.getElementById("languagesArea");
  if (!area) throw new Error("No #languagesArea");
  return area;
}

/** The wrapper element inside the island's shadow root. */
function islandRoot(): HTMLElement {
  const container = languagesArea().firstElementChild?.shadowRoot?.firstElementChild;
  if (!(container instanceof HTMLElement)) throw new Error("No island root");
  return container;
}

beforeAll(async () => {
  legacyStyle = document.createElement("style");
  legacyStyle.textContent = [bootstrapCustomFlatCss, simplicityThemeCss, rsGlobalCss, systemCss].join("\n");
  document.head.appendChild(legacyStyle);
  // The entry point registers its listener when the page loads its bundle.
  await import("../LanguageSettingsEntrypoint");
});

afterAll(() => {
  legacyStyle.remove();
});

let settings: ReturnType<typeof languageSettingsServer>;

beforeEach(() => {
  settings = languageSettingsServer({
    enabled: ["en-US", "fr-FR"],
    defaultLanguage: "fr-FR",
    userChoiceEnabled: true,
    browserLanguageDetection: false,
  });
  worker.use(
    apiV2TokenHandler(),
    ...settings.handlers,
    http.get(LEGACY_SETTINGS_URL, async () => {
      await new Promise<void>((resolve) => {
        releaseLegacySettings = resolve;
      });
      return HttpResponse.text('<h2 id="legacySettings">System settings</h2>');
    }),
  );
  mountConfigPage();
});

afterEach(() => {
  releaseLegacy();
  closeLanguagesSection();
  document.body.replaceChildren();
  if (pageLang === null) document.documentElement.removeAttribute("lang");
  else document.documentElement.setAttribute("lang", pageLang);
});

describe("Languages section", () => {
  test("opens in #languagesArea and hides #mainArea", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    expect(document.getElementById("mainArea")).toHaveAttribute("hidden");
    expect(languagesArea()).not.toHaveAttribute("hidden");
    await expect.element(sectionPage.enabledCount).toHaveTextContent("2 of 65 enabled");
  });

  test("keeps the legacy page and the island's styles apart", async () => {
    const legacyHeadingWeight = getComputedStyle(document.getElementById("legacyHeading") as HTMLElement).fontWeight;
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();

    // Into the island: the body's Arial at 76% and its colour stop at the shadow host.
    const root = islandRoot();
    const rootStyle = getComputedStyle(root);
    expect(rootStyle.fontFamily).toMatch(/^"?Noto Sans Variable"?/);
    expect(rootStyle.fontSize).toBe("16px");
    expect(rootStyle.color).toMatch(/^oklch\(0\.148 0\.004 228\.8/);
    expect(rootStyle.backgroundColor).toMatch(/oklch\(1 0 0\)|rgb\(255, 255, 255\)/);
    // rem sizing follows the document root, which Bootstrap 3 leaves at 16px here.
    expect(getComputedStyle(document.documentElement).fontSize).toBe("16px");
    expect(sectionPage.save.element().getBoundingClientRect().height).toBe(36);

    // Out of the island: no preflight reaches the page, and the document gains only @property and @font-face.
    expect(getComputedStyle(document.getElementById("legacyHeading") as HTMLElement).fontWeight).toBe(
      legacyHeadingWeight,
    );
    const documentRules = document.adoptedStyleSheets.flatMap((sheet) => [...sheet.cssRules]);
    expect(documentRules.length).toBeGreaterThan(0);
    expect(documentRules.every((rule) => rule instanceof CSSPropertyRule || rule instanceof CSSFontFaceRule)).toBe(
      true,
    );
  });

  test("draws a focus ring from Tailwind's registered properties", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.audience("choose")).toBeVisible();
    await sectionPage.tabTo(sectionPage.audience("choose"));
    const radio = sectionPage.audience("choose").element();
    expect(radio.matches(":focus-visible")).toBe(true);
    // ring-3 is a box-shadow built from --tw-* properties that only @property gives defaults.
    expect(getComputedStyle(radio).boxShadow).not.toBe("none");
    expect(getComputedStyle(radio).boxShadow).toMatch(/3px/);
  });

  test("uses the CJK font stack of the page's language", async () => {
    document.documentElement.setAttribute("lang", "zh");
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    expect(getComputedStyle(islandRoot()).fontFamily).toContain("Noto Sans SC Variable");
  });

  test("raises contrast when the user asks for more", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    const host = languagesArea().firstElementChild as HTMLElement;
    const normal = getComputedStyle(host).getPropertyValue("--muted-foreground").trim();
    expect(normal).toBe("oklch(0.52 0.021 213.5)");
    // Media emulation is Chromium-only.
    if (server.browser !== "chromium") return;
    await emulateHighContrast();
    await expect
      .poll(() => getComputedStyle(host).getPropertyValue("--muted-foreground").trim())
      .toBe("oklch(0.46 0.021 213.5)");
  });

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
    const hasFocus = (locator: typeof sectionPage.save) => locator.element().matches(":focus");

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
      await expect.element(sectionPage.save).toHaveAttribute("aria-disabled", "true");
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
    await expect.element(sectionPage.save).toHaveAttribute("aria-disabled", "true");
    await sectionPage.audience(audience).click();
    await sectionPage.saveChanges();
    await expect.element(sectionPage.status).toBeVisible();
    await expect.element(sectionPage.save).toHaveAccessibleName("Saved");
    expect(settings.patches).toEqual([{ enabledLanguages: ["en-US", "fr-FR"], defaultLanguage: "fr-FR", ...switches }]);

    // A second save uses the ETag the first returned.
    await sectionPage.audience("choose").click();
    await sectionPage.saveChanges();
    await expect.poll(() => settings.patches).toHaveLength(2);
    await expect.element(sectionPage.alert).not.toBeInTheDocument();
  });

  test("reports a concurrent change, moves focus to Reload, then to the heading after reloading", async () => {
    await sectionPage.open();
    await sectionPage.audience("everyone").click();
    settings.changeElsewhere({ enabled: ["en-US", "fr-FR", "de-DE"] });
    await sectionPage.saveChanges();
    await expect
      .element(sectionPage.alert)
      .toHaveTextContent(
        "Another system administrator changed these settings. Reload to see their changes, then make yours again.",
      );
    // document.activeElement is the shadow host, so toHaveFocus cannot see into the island.
    await expect.poll(() => sectionPage.reload.element().matches(":focus")).toBe(true);
    await expect.element(sectionPage.save).toHaveAttribute("aria-disabled", "true");

    await sectionPage.reload.click();
    await expect.element(sectionPage.alert).not.toBeInTheDocument();
    await expect.element(sectionPage.enabled(GERMAN)).toBeChecked();
    await expect.element(sectionPage.audience("choose")).toBeChecked();
    // Reload is gone; focus stays in the section, on its heading.
    await expect.element(sectionPage.reload).not.toBeInTheDocument();
    await expect.poll(() => sectionPage.heading.element().matches(":focus")).toBe(true);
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

  test("has no accessibility violations", async () => {
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();
    await expectNoAxeViolations();
  });

  test("survives a legacy section that answers after Languages opened", async () => {
    await sectionPage.systemSettingsButton.click();
    await expect.poll(() => releaseLegacySettings).toBeDefined();
    await sectionPage.open();
    await expect.element(sectionPage.heading).toBeVisible();

    releaseLegacy();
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
