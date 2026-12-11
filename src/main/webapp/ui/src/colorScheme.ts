/**
 * Shared colour mode for every React root on a page.
 *
 * The user picks system, light, dark or AMOLED (dark with true-black
 * surfaces). MUI's ThemeProvider keeps the choice in localStorage under two
 * keys, `mui-mode` (light, dark or system) and `mui-color-scheme-dark` (the
 * scheme dark mode uses: dark or amoled), and listens for `storage` events,
 * but browsers only fire those events in other tabs. Legacy pages mount many
 * separate React roots, so `setColorMode` dispatches the events itself to
 * keep every root in step. `storageKeysFor` and `colorModeFrom` are the one
 * mapping between the user's mode and the two keys; scripts/darkMode.js
 * repeats it for pages React does not render.
 *
 * The resolved mode is also mirrored to the booking stack's contract (the
 * `rspace-ds-theme` key and the `dark` class on <html>) so Tailwind-styled
 * newApp pages and the MUI pages agree. AMOLED adds the `amoled` class.
 */

import { flushSync } from "react-dom";

export type ColorMode = "light" | "dark" | "amoled" | "system";

/**
 * Pages rendered entirely by React, which have no JSP decorator. Other pages
 * opt in through `scripts/darkMode.js` (included by
 * `common/legacyDarkMode.jsp` and by pages opened in frames), which marks
 * <html> with `data-dark-mode`. Anything else stays light, and so do the MUI
 * elements embedded in it.
 */
const DARK_MODE_PATHS = [
  /^\/gallery(\/|$)/,
  /^\/inventory(\/|$)/,
  /^\/listOfMaterials\//,
  /^\/public\/inventory\//,
  /^\/apps$/,
  /^\/about(\/|$)/,
];

export function isDarkModePath(pathname: string): boolean {
  return DARK_MODE_PATHS.some((path) => path.test(pathname));
}

export const darkModeAvailable: boolean =
  typeof window !== "undefined" &&
  (isDarkModePath(window.location.pathname) || document.documentElement.hasAttribute("data-dark-mode"));

/**
 * A page in a browser without CSS `@scope`, which the legacy dark styles
 * need; scripts/darkMode.js keeps such pages light.
 */
export const darkModeUnsupported: boolean =
  typeof window !== "undefined" &&
  !darkModeAvailable &&
  document.documentElement.hasAttribute("data-dark-mode-unsupported");

export const MUI_MODE_STORAGE_KEY = "mui-mode";
/** MUI's key for the colour scheme dark mode uses (colorSchemeStorageKey + "-dark"). */
export const MUI_DARK_SCHEME_STORAGE_KEY = "mui-color-scheme-dark";
const DS_THEME_STORAGE_KEY = "rspace-ds-theme";

/** What MUI stores for a mode. */
export type StoredColorMode = { mode: "light" | "dark" | "system"; darkScheme: "dark" | "amoled" };

/** The values of MUI's two keys for a mode. Only AMOLED uses the amoled scheme. */
export function storageKeysFor(mode: ColorMode): StoredColorMode {
  return mode === "amoled" ? { mode: "dark", darkScheme: "amoled" } : { mode, darkScheme: "dark" };
}

/**
 * The mode MUI's two keys stand for. The amoled scheme counts only with
 * `mui-mode` dark: MUI also uses it for system mode on a dark system, which
 * must stay plain dark.
 */
export function colorModeFrom(muiMode: string | null | undefined, darkScheme: string | null | undefined): ColorMode {
  if (muiMode === "dark") return darkScheme === "amoled" ? "amoled" : "dark";
  return muiMode === "light" ? "light" : "system";
}

/** Whether a mode shows the true-black surfaces. */
export function isAmoled(mode: ColorMode): boolean {
  return mode === "amoled";
}

function systemPrefersDark(): boolean {
  return typeof window.matchMedia === "function" && window.matchMedia("(prefers-color-scheme: dark)").matches;
}

/** The mode MUI's two keys stand for in storage. */
function readStoredMode(): ColorMode {
  try {
    return colorModeFrom(
      window.localStorage.getItem(MUI_MODE_STORAGE_KEY),
      window.localStorage.getItem(MUI_DARK_SCHEME_STORAGE_KEY),
    );
  } catch {
    // storage unavailable; follow the system preference
    return "system";
  }
}

/**
 * Resets a leftover amoled scheme without dark mode, before any MUI root
 * reads it, as MUI would otherwise show it in system mode on a dark system.
 * Only on page load: while another tab switches, the keys can briefly
 * disagree.
 */
function resetStrayDarkScheme(mode: ColorMode) {
  try {
    const darkScheme = window.localStorage.getItem(MUI_DARK_SCHEME_STORAGE_KEY);
    const expected = storageKeysFor(mode).darkScheme;
    if (darkScheme !== null && darkScheme !== expected) {
      window.localStorage.setItem(MUI_DARK_SCHEME_STORAGE_KEY, expected);
    }
  } catch {
    // storage unavailable; nothing stored to reset
  }
}

/**
 * The page's current mode. Kept in memory as well as storage so a failed
 * storage write cannot undo a change made on this page.
 */
let currentMode: ColorMode | null = null;

function readMode(): ColorMode {
  if (currentMode === null) currentMode = readStoredMode();
  return currentMode;
}

export function resolveColorMode(mode: ColorMode = readMode()): "light" | "dark" {
  if (mode === "system") return systemPrefersDark() ? "dark" : "light";
  return mode === "amoled" ? "dark" : mode;
}

function applyToDocument(mode: ColorMode) {
  const resolved = resolveColorMode(mode);
  const root = document.documentElement;
  root.classList.toggle("dark", resolved === "dark");
  root.classList.toggle("light", resolved === "light");
  root.classList.toggle("amoled", isAmoled(mode));
  // Native scrollbars, form controls, and the canvas follow `color-scheme`.
  root.style.colorScheme = resolved;
  try {
    window.localStorage.setItem(DS_THEME_STORAGE_KEY, resolved);
  } catch {
    // storage unavailable; the class is still applied
  }
}

/**
 * The server renders the legacy pages' dark stylesheets from this cookie
 * (WEB-INF/tags/stylesheet.tag), so it follows the stored mode.
 */
function saveModeCookie(mode: ColorMode) {
  // biome-ignore lint/suspicious/noDocumentCookie: the Cookie Store API is asynchronous, and the cookie must be set before the next navigation
  document.cookie = `rs-color-mode=${mode}; path=/; max-age=31536000; SameSite=Lax`;
}

/** Whether this module is dispatching storage events, which its own listener skips. */
let dispatching = false;

/**
 * Tells this page's MUI roots about a mode, scheme first, so that switching
 * to AMOLED never shows plain dark on the way.
 */
function notifyRoots(mode: ColorMode) {
  const keys = storageKeysFor(mode);
  dispatching = true;
  try {
    window.dispatchEvent(new StorageEvent("storage", { key: MUI_DARK_SCHEME_STORAGE_KEY, newValue: keys.darkScheme }));
    window.dispatchEvent(new StorageEvent("storage", { key: MUI_MODE_STORAGE_KEY, newValue: keys.mode }));
  } finally {
    dispatching = false;
  }
}

/** Set by scripts/darkMode.js on pages that React does not render. */
type LegacyDarkMode = {
  whenReady(mode: ColorMode, callback: () => void): void;
  useReactSystemMode?(): void;
};

export function legacyDarkMode(): LegacyDarkMode | undefined {
  return typeof window === "undefined" ? undefined : (window as Window & { rsDarkMode?: LegacyDarkMode }).rsDarkMode;
}

export function displayedColorMode(): Exclude<ColorMode, "system"> {
  const { classList } = document.documentElement;
  if (classList.contains("amoled")) return "amoled";
  return classList.contains("dark") ? "dark" : "light";
}

/** The user's choice is distinct from the palette that is ready to display. */
export function legacyColorModePreference(): ColorMode | undefined {
  return legacyDarkMode() ? readMode() : undefined;
}

export function subscribeToAppliedMode(callback: () => void): () => void {
  const listener = (event: StorageEvent) => {
    if (dispatching && event.key === MUI_MODE_STORAGE_KEY) callback();
  };
  window.addEventListener("storage", listener);
  return () => window.removeEventListener("storage", listener);
}

/** Counts mode choices, so a slow one cannot show itself after a later one. */
let choice = 0;

export function setColorMode(mode: ColorMode): void {
  currentMode = mode;
  const keys = storageKeysFor(mode);
  try {
    // The scheme first: a tab that sees dark mode before it should never
    // show plain dark on the way to AMOLED.
    window.localStorage.setItem(MUI_DARK_SCHEME_STORAGE_KEY, keys.darkScheme);
    window.localStorage.setItem(MUI_MODE_STORAGE_KEY, keys.mode);
  } catch {
    // storage unavailable; roots still update through the events below
  }
  saveModeCookie(mode);
  whenShowable(mode, () => {
    applyToDocument(mode);
    notifyRoots(mode);
  });
}

/**
 * Calls back once `mode` can be shown, unless a later choice comes first. A
 * legacy page switches once its dark stylesheets have loaded, so its React
 * roots and <html> wait for the same moment.
 */
function whenShowable(mode: ColorMode, callback: () => void) {
  const thisChoice = ++choice;
  // While printing the roots stay light; afterprint shows the stored choice.
  const show = () => {
    if (thisChoice === choice && !printing) callback();
  };
  const legacy = legacyDarkMode();
  if (legacy) legacy.whenReady(mode, show);
  else show();
}

/**
 * MUI saves every mode and scheme a storage event names, even one that
 * another tab has since replaced, and other tabs then follow that stale
 * value. Only the stored choice may be written to MUI's two keys, so such
 * echoes are dropped. RSpace's own writes (setColorMode, the page-load reset)
 * update the choice first; scripts/darkMode.js writes with the setItem it
 * kept before this guard.
 */
function guardMuiKeys() {
  const setItem = Storage.prototype.setItem;
  Storage.prototype.setItem = function (this: Storage, key: string, value: string) {
    if (key === MUI_MODE_STORAGE_KEY || key === MUI_DARK_SCHEME_STORAGE_KEY) {
      const keys = storageKeysFor(readMode());
      if (value !== (key === MUI_MODE_STORAGE_KEY ? keys.mode : keys.darkScheme)) return;
    }
    setItem.call(this, key, value);
  };
}

/**
 * Printouts are always light. Before printing, every root switches to light
 * synchronously, so the print snapshot sees it, and switches back afterwards.
 * MUI saves a mode change as it applies it, so storage writes of both keys
 * are dropped meanwhile; the stored choice, the cookie and other tabs are
 * left alone.
 */
let printing = false;

/** Colour transitions would otherwise still be fading when the page is printed. */
let noTransitions: HTMLStyleElement | null = null;

const PRINT_BLOCKED_KEYS = [MUI_MODE_STORAGE_KEY, MUI_DARK_SCHEME_STORAGE_KEY, DS_THEME_STORAGE_KEY];

function showModeWithoutSaving(mode: ColorMode) {
  const setItem = Storage.prototype.setItem;
  Storage.prototype.setItem = function (this: Storage, key: string, value: string) {
    if (!PRINT_BLOCKED_KEYS.includes(key)) setItem.call(this, key, value);
  };
  try {
    applyToDocument(mode);
    flushSync(() => notifyRoots(mode));
  } finally {
    Storage.prototype.setItem = setItem;
  }
}

let initialised = false;

/**
 * Applies the stored mode to <html> once per page and follows system changes
 * while the mode is "system". Safe to call from every entrypoint.
 */
export function initColorMode(): void {
  if (initialised || !darkModeAvailable) return;
  initialised = true;
  resetStrayDarkScheme(readMode());
  guardMuiKeys();
  saveModeCookie(readMode());
  const legacy = legacyDarkMode();
  // The legacy script already chose the first visible palette, possibly
  // while a newer preference is still waiting for its stylesheets.
  if (legacy) {
    legacy.useReactSystemMode?.();
    applyToDocument(displayedColorMode());
    whenShowable(readMode(), () => {
      applyToDocument(readMode());
      notifyRoots(readMode());
    });
  } else {
    applyToDocument(readMode());
  }
  if (typeof window.matchMedia === "function") {
    window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => {
      if (readMode() !== "system" || printing) return;
      whenShowable("system", () => {
        applyToDocument("system");
        flushSync(() => notifyRoots("system"));
      });
    });
  }
  // Changes from other tabs and from scripts/darkMode.js. The two keys change
  // one after the other, so each event re-reads both. This listener comes
  // before any MUI root's, so it keeps the event from them: an event can name
  // a value that has since been replaced (another tab's choice, delivered
  // after a later one made here). The roots are told the stored choice
  // instead, once a legacy page's dark stylesheets have loaded.
  // While printing, the change is only recorded; afterprint shows it.
  window.addEventListener("storage", (event) => {
    if (dispatching) return;
    if (event.key !== MUI_MODE_STORAGE_KEY && event.key !== MUI_DARK_SCHEME_STORAGE_KEY) return;
    event.stopImmediatePropagation();
    const mode = readStoredMode();
    currentMode = mode;
    saveModeCookie(mode);
    if (printing) return;
    whenShowable(mode, () => {
      applyToDocument(mode);
      notifyRoots(mode);
    });
  });
  // Printing lasts the whole preview, even one that starts light, so a
  // choice another tab makes meanwhile waits for afterprint.
  let modeBeforePrint: ColorMode | null = null;
  window.addEventListener("beforeprint", () => {
    if (printing) return;
    printing = true;
    modeBeforePrint = readMode();
    if (displayedColorMode() === "light") return;
    noTransitions = document.createElement("style");
    noTransitions.textContent = "*, *::before, *::after { transition: none !important; }";
    document.head.appendChild(noTransitions);
    showModeWithoutSaving("light");
  });
  window.addEventListener("afterprint", () => {
    if (!printing) return;
    printing = false;
    const mode = readMode();
    // A choice whose stylesheets finished loading during the preview was skipped.
    if (noTransitions || mode !== modeBeforePrint || mode === "system" || mode !== displayedColorMode()) {
      whenShowable(mode, () => {
        applyToDocument(mode);
        notifyRoots(mode);
      });
    }
    noTransitions?.remove();
    noTransitions = null;
  });
}
