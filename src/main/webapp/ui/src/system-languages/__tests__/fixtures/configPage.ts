import { HttpResponse, http } from "msw/http";
import { afterAll, afterEach, beforeAll, beforeEach } from "vitest";
import bootstrapCustomFlatCss from "@/../../styles/bootstrap-custom-flat.css?raw";
import rsGlobalCss from "@/../../styles/rs-global.css?raw";
import simplicityThemeCss from "@/../../styles/simplicity/theme.css?raw";
import systemCss from "@/../../styles/system.css?raw";
import { worker } from "@/__tests__/browserMocks";
import { apiV2TokenHandler } from "@/__tests__/mocks/oauthTokenMocks";
import { closeLanguagesSection } from "../../LanguageSettingsEntrypoint";
import { languageSettingsServer } from "../mocks/languageSettingsMocks";

/*
 * A page shaped like system/config.jsp, styled by the legacy stylesheets the decorator links and never by the SPA's
 * index.css, so the island must bring every style it needs into its shadow root.
 */

const LEGACY_SETTINGS_URL = "/system/ajax/legacySettings";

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

export function languagesArea(): HTMLElement {
  const area = document.getElementById("languagesArea");
  if (!area) throw new Error("No #languagesArea");
  return area;
}

/** The wrapper element inside the island's shadow root. */
export function islandRoot(): HTMLElement {
  const container = languagesArea().firstElementChild?.shadowRoot?.firstElementChild;
  if (!(container instanceof HTMLElement)) throw new Error("No island root");
  return container;
}

/**
 * Mounts the configuration page before each test, with the settings endpoints and a legacy System Settings endpoint
 * that answers only when released, and closes the section after each test.
 */
export function setUpConfigPage() {
  let legacyStyle: HTMLStyleElement;
  const pageLang = document.documentElement.getAttribute("lang");
  let releaseLegacySettings: (() => void) | undefined;
  let settings: ReturnType<typeof languageSettingsServer>;

  /** Lets the pending legacy System Settings response through. */
  function releaseLegacy(): void {
    releaseLegacySettings?.();
    releaseLegacySettings = undefined;
  }

  beforeAll(async () => {
    legacyStyle = document.createElement("style");
    // Firefox and WebKit apply the sheet only once its leading @import has loaded.
    const loaded = new Promise((resolve) => {
      legacyStyle.addEventListener("load", resolve, { once: true });
      legacyStyle.addEventListener("error", resolve, { once: true });
    });
    legacyStyle.textContent = [bootstrapCustomFlatCss, simplicityThemeCss, rsGlobalCss, systemCss].join("\n");
    document.head.appendChild(legacyStyle);
    await loaded;
    // The entry point registers its listener when the page loads its bundle.
    await import("../../LanguageSettingsEntrypoint");
  });

  afterAll(() => {
    legacyStyle.remove();
  });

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

  return {
    /** The settings server of the current test. */
    get settings() {
      return settings;
    },
    releaseLegacy,
    legacyResponsePending: () => releaseLegacySettings !== undefined,
  };
}
