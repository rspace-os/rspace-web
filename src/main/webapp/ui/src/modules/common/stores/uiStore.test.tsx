import { render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createUIStore, FORCE_LIGHT_MODE, readStoredTheme, UIStoreProvider, useUIStore } from "./uiStore";

beforeEach(() => {
  localStorage.clear();
  document.documentElement.classList.remove("dark");
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
  document.documentElement.classList.remove("dark");
});

describe("uiStore", () => {
  it.skipIf(!FORCE_LIGHT_MODE)("ignores stored/toggled theme while dark mode is force-disabled", () => {
    localStorage.setItem("rspace-ds-theme", "dark");
    const store = createUIStore();

    expect(store.getState().theme).toBe("light");

    store.getState().toggleTheme();

    expect(store.getState().theme).toBe("light");
    expect(document.documentElement.classList.contains("dark")).toBe(false);
  });
});

describe("theme storage", () => {
  it.each(["light", "dark"] as const)("reads a stored %s theme", (theme) => {
    localStorage.setItem("rspace-ds-theme", theme);
    expect(readStoredTheme()).toBe(theme);
  });

  it("ignores a missing or unknown stored theme", () => {
    expect(readStoredTheme()).toBeNull();
    localStorage.setItem("rspace-ds-theme", "sepia");
    expect(readStoredTheme()).toBeNull();
  });

  it("falls back when storage cannot be read", () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new DOMException("Storage is disabled", "SecurityError");
    });
    expect(readStoredTheme()).toBeNull();
  });

  it("still renders the light theme when storage cannot be written", () => {
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("Storage is full", "QuotaExceededError");
    });
    function Theme() {
      return <output aria-label="Theme">{useUIStore((state) => state.theme)}</output>;
    }

    render(
      <UIStoreProvider>
        <Theme />
      </UIStoreProvider>,
    );

    expect(screen.getByRole("status", { name: "Theme" })).toHaveTextContent("light");
    expect(document.documentElement.classList.contains("dark")).toBe(false);
  });
});
