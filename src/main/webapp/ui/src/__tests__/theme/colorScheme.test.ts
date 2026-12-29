import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  type ColorMode,
  colorModeFrom,
  isDarkModePath,
  MUI_DARK_SCHEME_STORAGE_KEY,
  MUI_MODE_STORAGE_KEY,
  storageKeysFor,
} from "@/colorScheme";

type ColorSchemeModule = typeof import("@/colorScheme");

/** Loads colorScheme.ts afresh on a page that can show dark mode. */
async function loadOnDarkModePage(): Promise<ColorSchemeModule> {
  window.history.pushState({}, "", "/gallery");
  vi.resetModules();
  return import("@/colorScheme");
}

/** The setItem from before initColorMode guards MUI's keys, as another tab writes them. */
const originalSetItem = Storage.prototype.setItem;

/**
 * Each test loads colorScheme.ts afresh, as a new page would, so the window
 * listeners of earlier copies are removed after each test, as unloading the
 * page would; otherwise an earlier copy's storage listener handles the next
 * test's events first.
 */
const listeners: Array<[string, EventListenerOrEventListenerObject]> = [];
const addEventListener = window.addEventListener.bind(window);
beforeEach(() => {
  vi.spyOn(window, "addEventListener").mockImplementation(((
    type: string,
    listener: EventListenerOrEventListenerObject | null,
    options?: boolean | AddEventListenerOptions,
  ) => {
    if (!listener) return;
    listeners.push([type, listener]);
    addEventListener(type, listener, options);
  }) as typeof window.addEventListener);
});

// initColorMode also guards setItem on every page it loads on.
afterEach(() => {
  for (const [type, listener] of listeners.splice(0)) window.removeEventListener(type, listener);
  Storage.prototype.setItem = originalSetItem;
});

function store(mode: string | null, darkScheme: string | null) {
  window.localStorage.clear();
  if (mode !== null) originalSetItem.call(window.localStorage, MUI_MODE_STORAGE_KEY, mode);
  if (darkScheme !== null) originalSetItem.call(window.localStorage, MUI_DARK_SCHEME_STORAGE_KEY, darkScheme);
}

function stored() {
  return [window.localStorage.getItem(MUI_MODE_STORAGE_KEY), window.localStorage.getItem(MUI_DARK_SCHEME_STORAGE_KEY)];
}

function cookie(): string | undefined {
  return /(?:^|; )rs-color-mode=([^;]*)/.exec(document.cookie)?.[1];
}

/** Records the storage events this page's MUI roots receive. */
function recordStorageEvents(): { events: Array<[string | null, string | null]>; stop: () => void } {
  const events: Array<[string | null, string | null]> = [];
  const record = (event: StorageEvent) => events.push([event.key, event.newValue]);
  window.addEventListener("storage", record);
  return { events, stop: () => window.removeEventListener("storage", record) };
}

function resetPage() {
  window.history.pushState({}, "", "/");
  window.localStorage.clear();
  delete (window as Window & { rsDarkMode?: unknown }).rsDarkMode;
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.resetModules();
  document.documentElement.className = "";
}

describe("isDarkModePath", () => {
  it.each(["/gallery", "/inventory/search", "/apps", "/about"])("allows %s", (path) => {
    expect(isDarkModePath(path)).toBe(true);
  });

  it.each(["/workspace", "/userform", "/apps/foo"])("leaves %s to the JSP decorator", (path) => {
    expect(isDarkModePath(path)).toBe(false);
  });
});

describe("darkModeAvailable", () => {
  afterEach(() => {
    window.history.pushState({}, "", "/");
    document.documentElement.removeAttribute("data-dark-mode");
    vi.resetModules();
  });

  it("reports a JSP page in a browser without @scope as unsupported", async () => {
    window.history.pushState({}, "", "/userform");
    document.documentElement.setAttribute("data-dark-mode-unsupported", "");
    vi.resetModules();
    expect((await import("@/colorScheme")).darkModeUnsupported).toBe(true);
    document.documentElement.removeAttribute("data-dark-mode-unsupported");
  });

  it("follows the marker the JSP decorator sets", async () => {
    window.history.pushState({}, "", "/userform");
    vi.resetModules();
    expect((await import("@/colorScheme")).darkModeAvailable).toBe(false);

    document.documentElement.setAttribute("data-dark-mode", "");
    vi.resetModules();
    expect((await import("@/colorScheme")).darkModeAvailable).toBe(true);
  });
});

describe("setColorMode", () => {
  afterEach(() => {
    window.history.pushState({}, "", "/");
    vi.restoreAllMocks();
    vi.resetModules();
    document.documentElement.className = "";
  });

  it("keeps the chosen mode when storage cannot be written", async () => {
    window.history.pushState({}, "", "/gallery");
    vi.resetModules();
    const { initColorMode, setColorMode } = await import("@/colorScheme");
    initColorMode();
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("QuotaExceededError");
    });
    vi.spyOn(Storage.prototype, "getItem").mockReturnValue(null);

    setColorMode("dark");

    expect(document.documentElement).toHaveClass("dark");
    window.dispatchEvent(new StorageEvent("storage", { key: MUI_MODE_STORAGE_KEY, newValue: "light" }));
    expect(document.documentElement).toHaveClass("light");
  });
});

describe("legacy pages", () => {
  afterEach(() => {
    window.history.pushState({}, "", "/");
    delete (window as Window & { rsDarkMode?: unknown }).rsDarkMode;
    vi.resetModules();
    document.documentElement.className = "";
  });

  it("stores the mode in the cookie the server renders dark stylesheets from", async () => {
    window.history.pushState({}, "", "/gallery");
    vi.resetModules();
    const { setColorMode } = await import("@/colorScheme");

    setColorMode("dark");

    expect(document.cookie).toContain("rs-color-mode=dark");
  });

  it("switches once the legacy page's dark stylesheets have loaded", async () => {
    window.history.pushState({}, "", "/gallery");
    vi.resetModules();
    const { setColorMode } = await import("@/colorScheme");
    let ready: () => void = () => {};
    (window as Window & { rsDarkMode?: unknown }).rsDarkMode = {
      whenReady: (_mode: string, callback: () => void) => {
        ready = callback;
      },
    };

    setColorMode("dark");
    expect(document.documentElement).not.toHaveClass("dark");

    ready();
    expect(document.documentElement).toHaveClass("dark");
  });
});

describe("printing", () => {
  afterEach(() => {
    window.history.pushState({}, "", "/");
    window.localStorage.clear();
    vi.resetModules();
    document.documentElement.className = "";
  });

  it("prints light without changing the stored mode", async () => {
    window.history.pushState({}, "", "/gallery");
    window.localStorage.setItem(MUI_MODE_STORAGE_KEY, "dark");
    vi.resetModules();
    (await import("@/colorScheme")).initColorMode();
    const events: Array<string | null> = [];
    const record = (event: StorageEvent) => events.push(event.newValue);
    window.addEventListener("storage", record);

    window.dispatchEvent(new Event("beforeprint"));
    expect(document.documentElement).toHaveClass("light");
    expect(events).toContain("light");
    expect(window.localStorage.getItem(MUI_MODE_STORAGE_KEY)).toBe("dark");

    window.dispatchEvent(new Event("afterprint"));
    expect(document.documentElement).toHaveClass("dark");
    expect(window.localStorage.getItem(MUI_MODE_STORAGE_KEY)).toBe("dark");
    window.removeEventListener("storage", record);
  });
});

describe("the mode and MUI's two storage keys", () => {
  it.each([
    ["system", "system", "dark"],
    ["light", "light", "dark"],
    ["dark", "dark", "dark"],
    ["amoled", "dark", "amoled"],
  ] as Array<[ColorMode, string, string]>)(
    "stores %s as mui-mode %s with the %s scheme, and reads it back",
    (mode, muiMode, darkScheme) => {
      expect(storageKeysFor(mode)).toEqual({ mode: muiMode, darkScheme });
      expect(colorModeFrom(muiMode, darkScheme)).toBe(mode);
    },
  );

  it.each([
    ["system", "amoled"],
    [null, "amoled"],
    ["light", "amoled"],
  ])("reads mui-mode %s with the amoled scheme as the mode it names, never AMOLED", (muiMode, darkScheme) => {
    expect(colorModeFrom(muiMode, darkScheme)).toBe(muiMode ?? "system");
  });
});

describe("AMOLED", () => {
  afterEach(resetPage);

  it.each([null, "system"])("resets a leftover amoled scheme when the page loads with mui-mode %s", async (muiMode) => {
    store(muiMode, "amoled");
    const { initColorMode } = await loadOnDarkModePage();

    initColorMode();

    expect(stored()).toEqual([muiMode, "dark"]);
    expect(document.documentElement).not.toHaveClass("amoled");
    expect(cookie()).toBe("system");
  });

  it("stores the scheme before the mode, and tells the page's roots in the same order", async () => {
    store("light", "dark");
    const { initColorMode, setColorMode } = await loadOnDarkModePage();
    initColorMode();
    const writes: string[] = [];
    const setItem = Storage.prototype.setItem;
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(function (this: Storage, key: string, value: string) {
      writes.push(key);
      setItem.call(this, key, value);
    });
    const { events, stop } = recordStorageEvents();

    setColorMode("amoled");
    stop();

    expect(writes.indexOf(MUI_DARK_SCHEME_STORAGE_KEY)).toBeLessThan(writes.indexOf(MUI_MODE_STORAGE_KEY));
    expect(events).toEqual([
      [MUI_DARK_SCHEME_STORAGE_KEY, "amoled"],
      [MUI_MODE_STORAGE_KEY, "dark"],
    ]);
    expect(stored()).toEqual(["dark", "amoled"]);
    expect(cookie()).toBe("amoled");
    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
  });

  it("drops the amoled class and scheme when switching to dark", async () => {
    store("dark", "amoled");
    const { initColorMode, setColorMode } = await loadOnDarkModePage();
    initColorMode();
    expect(document.documentElement).toHaveClass("amoled");

    setColorMode("dark");

    expect(stored()).toEqual(["dark", "dark"]);
    expect(cookie()).toBe("dark");
    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).not.toHaveClass("amoled");
  });

  it("follows another tab by reading both keys", async () => {
    store("dark", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();

    // The other tab has written both keys; the first event names only one.
    store("dark", "amoled");
    window.dispatchEvent(
      new StorageEvent("storage", {
        key: MUI_DARK_SCHEME_STORAGE_KEY,
        newValue: "amoled",
        storageArea: window.localStorage,
      }),
    );

    expect(document.documentElement).toHaveClass("amoled");
    expect(cookie()).toBe("amoled");
  });

  it("drops MUI's echo of a value another tab has since replaced", async () => {
    store("dark", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();
    // MUI saves each mode and scheme a storage event names.
    const saveLikeMui = (event: StorageEvent) => {
      if (event.key && event.newValue) window.localStorage.setItem(event.key, event.newValue);
    };
    window.addEventListener("storage", saveLikeMui);

    // The other tab chose AMOLED and then dark before this tab caught up.
    window.dispatchEvent(
      new StorageEvent("storage", {
        key: MUI_DARK_SCHEME_STORAGE_KEY,
        newValue: "amoled",
        storageArea: window.localStorage,
      }),
    );
    window.removeEventListener("storage", saveLikeMui);

    expect(stored()).toEqual(["dark", "dark"]);
    expect(document.documentElement).not.toHaveClass("amoled");
  });

  it("tells the page's MUI roots the stored choice, not an event's replaced value", async () => {
    store("dark", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();
    // Registered after initColorMode, as the MUI roots are.
    const { events, stop } = recordStorageEvents();

    // The other tab chose AMOLED and then dark before this tab caught up.
    window.dispatchEvent(
      new StorageEvent("storage", {
        key: MUI_DARK_SCHEME_STORAGE_KEY,
        newValue: "amoled",
        storageArea: window.localStorage,
      }),
    );
    stop();

    expect(events).toEqual([
      [MUI_DARK_SCHEME_STORAGE_KEY, "dark"],
      [MUI_MODE_STORAGE_KEY, "dark"],
    ]);
  });

  it("waits for a legacy page's dark stylesheets when another tab switches", async () => {
    store("light", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();
    const pending: Array<() => void> = [];
    (window as Window & { rsDarkMode?: unknown }).rsDarkMode = {
      whenReady: (_mode: string, callback: () => void) => pending.push(callback),
    };

    store("dark", "amoled");
    window.dispatchEvent(
      new StorageEvent("storage", { key: MUI_MODE_STORAGE_KEY, newValue: "dark", storageArea: window.localStorage }),
    );
    expect(document.documentElement).toHaveClass("light");
    for (const callback of pending) callback();

    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
  });

  it("waits for legacy dark stylesheets when the system preference changes", async () => {
    store("system", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    const preference = Object.assign(new EventTarget(), { matches: false });
    vi.stubGlobal("matchMedia", () => preference);
    initColorMode();
    const pending: Array<() => void> = [];
    (window as Window & { rsDarkMode?: unknown }).rsDarkMode = {
      whenReady: (_mode: string, callback: () => void) => pending.push(callback),
    };

    preference.matches = true;
    preference.dispatchEvent(new Event("change"));
    expect(document.documentElement).toHaveClass("light");
    expect(pending).toHaveLength(1);
    for (const callback of pending) callback();

    expect(document.documentElement).toHaveClass("dark");
  });

  it("shows the latest choice even when an earlier one finishes loading later", async () => {
    const { setColorMode } = await loadOnDarkModePage();
    const pending: Array<() => void> = [];
    (window as Window & { rsDarkMode?: unknown }).rsDarkMode = {
      whenReady: (mode: string, callback: () => void) => {
        if (mode === "light") callback();
        else pending.push(callback);
      },
    };

    setColorMode("amoled");
    setColorMode("light");
    for (const callback of pending) callback();

    expect(document.documentElement).toHaveClass("light");
    expect(document.documentElement).not.toHaveClass("amoled");
  });

  it("shows a choice another tab makes while this page prints once printing ends", async () => {
    store("dark", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();
    const { events, stop } = recordStorageEvents();

    window.dispatchEvent(new Event("beforeprint"));
    store("dark", "amoled");
    window.dispatchEvent(
      new StorageEvent("storage", {
        key: MUI_DARK_SCHEME_STORAGE_KEY,
        newValue: "amoled",
        storageArea: window.localStorage,
      }),
    );
    expect(document.documentElement).toHaveClass("light");
    window.dispatchEvent(new Event("afterprint"));
    stop();

    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
    expect(cookie()).toBe("amoled");
    expect(events.slice(-2)).toEqual([
      [MUI_DARK_SCHEME_STORAGE_KEY, "amoled"],
      [MUI_MODE_STORAGE_KEY, "dark"],
    ]);
  });

  it("keeps a light page light while printing when another tab chooses AMOLED", async () => {
    store("light", "dark");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();

    window.dispatchEvent(new Event("beforeprint"));
    store("dark", "amoled");
    window.dispatchEvent(
      new StorageEvent("storage", { key: MUI_MODE_STORAGE_KEY, newValue: "dark", storageArea: window.localStorage }),
    );
    expect(document.documentElement).toHaveClass("light");
    window.dispatchEvent(new Event("afterprint"));

    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
  });

  it("keeps the print preview light when a choice's stylesheets finish loading during it", async () => {
    store("dark", "dark");
    const { initColorMode, setColorMode } = await loadOnDarkModePage();
    initColorMode();
    const pending: Array<() => void> = [];
    let stylesLoaded = false;
    (window as Window & { rsDarkMode?: unknown }).rsDarkMode = {
      whenReady: (_mode: string, callback: () => void) => {
        if (stylesLoaded) callback();
        else pending.push(callback);
      },
    };
    setColorMode("amoled");

    window.dispatchEvent(new Event("beforeprint"));
    const { events, stop } = recordStorageEvents();
    stylesLoaded = true;
    for (const callback of pending) callback();
    stop();
    expect(document.documentElement).toHaveClass("light");
    expect(events).toEqual([]);
    window.dispatchEvent(new Event("afterprint"));

    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
  });

  it("shows a choice made on a light page once printing ends when its stylesheets finish loading during the preview", async () => {
    store("light", "dark");
    const { initColorMode, setColorMode } = await loadOnDarkModePage();
    initColorMode();
    const pending: Array<() => void> = [];
    let stylesLoaded = false;
    (window as Window & { rsDarkMode?: unknown }).rsDarkMode = {
      whenReady: (_mode: string, callback: () => void) => {
        if (stylesLoaded) callback();
        else pending.push(callback);
      },
    };
    setColorMode("dark");

    window.dispatchEvent(new Event("beforeprint"));
    stylesLoaded = true;
    for (const callback of pending.splice(0)) callback();
    expect(document.documentElement).toHaveClass("light");
    window.dispatchEvent(new Event("afterprint"));

    expect(document.documentElement).toHaveClass("dark");
  });

  it("prints light and restores AMOLED afterwards without touching storage or the cookie", async () => {
    store("dark", "amoled");
    const { initColorMode } = await loadOnDarkModePage();
    initColorMode();
    const before = { stored: stored(), ds: window.localStorage.getItem("rspace-ds-theme"), cookie: cookie() };
    const { events, stop } = recordStorageEvents();
    // MUI saves each mode and scheme it is told about.
    const saveLikeMui = (event: StorageEvent) => {
      if (event.key && event.newValue) window.localStorage.setItem(event.key, event.newValue);
    };
    window.addEventListener("storage", saveLikeMui);

    window.dispatchEvent(new Event("beforeprint"));
    expect(document.documentElement).toHaveClass("light");
    expect(document.documentElement).not.toHaveClass("amoled");
    window.dispatchEvent(new Event("afterprint"));
    stop();
    window.removeEventListener("storage", saveLikeMui);

    expect(document.documentElement).toHaveClass("dark");
    expect(document.documentElement).toHaveClass("amoled");
    expect(events.slice(-2)).toEqual([
      [MUI_DARK_SCHEME_STORAGE_KEY, "amoled"],
      [MUI_MODE_STORAGE_KEY, "dark"],
    ]);
    expect({ stored: stored(), ds: window.localStorage.getItem("rspace-ds-theme"), cookie: cookie() }).toEqual(before);
  });
});
