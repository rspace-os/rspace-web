import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { MUI_DARK_SCHEME_STORAGE_KEY, MUI_MODE_STORAGE_KEY } from "@/colorScheme";

// Vitest runs from src/main/webapp/ui.
const SOURCE = readFileSync(resolve(process.cwd(), "../scripts/darkMode.js"), "utf8");

type RsDarkMode = {
  whenReady(mode: string, callback: () => void): void;
  setMode(mode: string): void;
  storedMode(): string;
};

const added: Array<[string, EventListenerOrEventListenerObject]> = [];

/** Runs scripts/darkMode.js as a legacy page would, in a browser with @scope, after a stylesheet. */
function load(): RsDarkMode {
  (window as unknown as { CSSScopeRule: unknown }).CSSScopeRule = class {};
  const pageStyles = document.createElement("link");
  pageStyles.rel = "stylesheet";
  pageStyles.href = "/styles/page.css";
  pageStyles.setAttribute("data-test-page-styles", "");
  document.head.append(pageStyles);
  // The script sees a window that records its listeners, so each test removes them.
  const recordingWindow = new Proxy(window, {
    get(target, property) {
      if (property === "addEventListener") {
        return (type: string, listener: EventListenerOrEventListenerObject) => {
          added.push([type, listener]);
          target.addEventListener(type, listener);
        };
      }
      const value: unknown = Reflect.get(target, property);
      return typeof value === "function" ? value.bind(target) : value;
    },
  });
  new Function("window", SOURCE)(recordingWindow);
  return (window as unknown as { rsDarkMode: RsDarkMode }).rsDarkMode;
}

/** jsdom loads no stylesheets, so the dark ones are marked loaded by hand. */
function loadDarkSheets() {
  for (const link of document.querySelectorAll("link[data-dark-mode-sheet]")) link.dispatchEvent(new Event("load"));
}

function store(mode: string | null, darkScheme: string | null) {
  if (mode !== null) window.localStorage.setItem(MUI_MODE_STORAGE_KEY, mode);
  if (darkScheme !== null) window.localStorage.setItem(MUI_DARK_SCHEME_STORAGE_KEY, darkScheme);
}

function cookie(): string | undefined {
  return /(?:^|; )rs-color-mode=([^;]*)/.exec(document.cookie)?.[1];
}

describe("scripts/darkMode.js", () => {
  afterEach(() => {
    for (const [type, listener] of added.splice(0)) window.removeEventListener(type, listener);
    for (const link of document.querySelectorAll("link[data-dark-mode-sheet], link[data-test-page-styles]")) {
      link.remove();
    }
    delete (window as unknown as { rsDarkMode?: unknown }).rsDarkMode;
    window.localStorage.clear();
    document.documentElement.className = "";
  });

  it.each([null, "system", "light"])("resets a leftover amoled scheme with mui-mode %s", (muiMode) => {
    store(muiMode, "amoled");

    const darkMode = load();

    expect(window.localStorage.getItem(MUI_DARK_SCHEME_STORAGE_KEY)).toBe("dark");
    expect(darkMode.storedMode()).toBe(muiMode ?? "system");
    expect(document.documentElement).not.toHaveClass("amoled");
  });

  it("shows a stored AMOLED mode before first paint", () => {
    store("dark", "amoled");

    load();

    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
    expect(cookie()).toBe("amoled");
  });

  it("stores a chosen mode scheme first and tells the page's React roots in the same order", () => {
    store("light", "dark");
    const darkMode = load();
    const events: Array<[string | null, string | null]> = [];
    const record = (event: StorageEvent) => events.push([event.key, event.newValue]);
    window.addEventListener("storage", record);

    darkMode.setMode("amoled");
    loadDarkSheets();
    window.removeEventListener("storage", record);

    expect(events).toEqual([
      [MUI_DARK_SCHEME_STORAGE_KEY, "amoled"],
      [MUI_MODE_STORAGE_KEY, "dark"],
    ]);
    expect(window.localStorage.getItem(MUI_MODE_STORAGE_KEY)).toBe("dark");
    expect(window.localStorage.getItem(MUI_DARK_SCHEME_STORAGE_KEY)).toBe("amoled");
    expect(cookie()).toBe("amoled");
    expect(document.documentElement).toHaveClass("amoled");
  });

  it("follows other documents, not this page's own storage events", () => {
    store("dark", "dark");
    load();
    store("light", "dark");

    window.dispatchEvent(new StorageEvent("storage", { key: MUI_MODE_STORAGE_KEY, newValue: "light" }));
    expect(document.documentElement).toHaveClass("dark");

    window.dispatchEvent(
      new StorageEvent("storage", { key: MUI_MODE_STORAGE_KEY, newValue: "light", storageArea: window.localStorage }),
    );
    expect(document.documentElement).toHaveClass("light");
  });

  it("calls back only for the latest choice", () => {
    store("light", "dark");
    const darkMode = load();
    const shown: string[] = [];

    darkMode.whenReady("dark", () => shown.push("dark"));
    darkMode.whenReady("light", () => shown.push("light"));
    loadDarkSheets();

    expect(shown).toEqual(["light"]);
  });
});
