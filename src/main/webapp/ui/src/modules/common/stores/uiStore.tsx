import * as React from "react";
import { useStore } from "zustand";
import { devtools } from "zustand/middleware";
import { createStore, type StoreApi } from "zustand/vanilla";

export type Theme = "light" | "dark";

const THEME_STORAGE_KEY = "rspace-ds-theme";

// TEMPORARY: dark mode is forced off across newApp until it's ready for
// release. Remove this flag (and the two short-circuits below) to restore
// stored-preference / system-preference detection.
export const FORCE_LIGHT_MODE = true;

/** The stored theme, or null when none is stored or storage is unavailable (blocked, or disabled by the browser). */
export function readStoredTheme(): Theme | null {
  try {
    const stored = localStorage.getItem(THEME_STORAGE_KEY);
    return stored === "light" || stored === "dark" ? stored : null;
  } catch {
    return null;
  }
}

/** Stores the theme when storage is available; otherwise the theme lives only in the store for this page. */
function writeStoredTheme(theme: Theme) {
  try {
    localStorage.setItem(THEME_STORAGE_KEY, theme);
  } catch {
    // The in-memory theme still applies.
  }
}

function getInitialTheme(): Theme {
  if (FORCE_LIGHT_MODE) return "light";
  if (typeof window === "undefined") return "light";
  const stored = readStoredTheme();
  if (stored) return stored;
  if (typeof window.matchMedia !== "undefined") {
    return window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  }
  return "light";
}

// Persisted as a raw string (not persist-middleware JSON) so the key stays
// readable and compatible with values written before this store existed.
function applyTheme(theme: Theme) {
  if (typeof document === "undefined") return;
  document.documentElement.classList.toggle("dark", theme === "dark");
  writeStoredTheme(theme);
}

export type UIStore = {
  theme: Theme;
  setTheme: (theme: Theme) => void;
  toggleTheme: () => void;
};

export function createUIStore() {
  return createStore<UIStore>()(
    devtools(
      (set, get) => ({
        theme: getInitialTheme(),
        setTheme: (theme) => {
          if (FORCE_LIGHT_MODE) return;
          applyTheme(theme);
          set({ theme }, undefined, "setTheme");
        },
        toggleTheme: () => get().setTheme(get().theme === "light" ? "dark" : "light"),
      }),
      { name: "uiStore", enabled: import.meta.env.DEV },
    ),
  );
}

const UIStoreContext = React.createContext<StoreApi<UIStore> | null>(null);

export function UIStoreProvider({ children }: { children: React.ReactNode }) {
  const store = React.useRef<StoreApi<UIStore> | null>(null);
  store.current ??= createUIStore();
  const instance = store.current;

  // Reflect the initial (stored or system-preference) theme on <html> once.
  React.useEffect(() => {
    applyTheme(instance.getState().theme);
  }, [instance]);

  return <UIStoreContext.Provider value={instance}>{children}</UIStoreContext.Provider>;
}

export function useUIStore<T>(selector: (state: UIStore) => T) {
  const store = React.useContext(UIStoreContext);
  if (!store) throw new Error("useUIStore must be used within UIStoreProvider");
  return useStore(store, selector);
}
