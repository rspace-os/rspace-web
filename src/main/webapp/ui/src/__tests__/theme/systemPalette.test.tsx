import { useTheme } from "@mui/material/styles";
import { act, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";

const preferenceQuery = "(prefers-color-scheme: dark)";

function Palette({ name }: { name: string }) {
  return <output aria-label={name}>{useTheme().palette.mode}</output>;
}

afterEach(() => {
  document.documentElement.classList.remove("dark", "light");
  document.documentElement.removeAttribute("data-dark-mode");
  document.documentElement.style.removeProperty("color-scheme");
  window.localStorage.clear();
  window.history.replaceState({}, "", "/");
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

it("keeps every JSP React root light until the system dark stylesheets are ready", async () => {
  const root = document.documentElement;
  root.classList.add("light");
  root.setAttribute("data-dark-mode", "");
  window.history.replaceState({}, "", "/workspace");
  window.localStorage.setItem("mui-mode", "system");

  const preference = new EventTarget();
  let prefersDark = false;
  vi.stubGlobal("matchMedia", (query: string) => ({
    get matches() {
      return query === preferenceQuery && prefersDark;
    },
    addEventListener: preference.addEventListener.bind(preference),
    removeEventListener: preference.removeEventListener.bind(preference),
    addListener: (listener: EventListener) => preference.addEventListener("change", listener),
    removeListener: (listener: EventListener) => preference.removeEventListener("change", listener),
  }));

  const pendingDarkSheets: Array<() => void> = [];
  vi.stubGlobal("rsDarkMode", {
    whenReady: (_mode: string, callback: () => void) => {
      if (prefersDark) pendingDarkSheets.push(callback);
      else callback();
    },
  });
  const addEventListener = window.addEventListener.bind(window);
  const added: Array<[string, EventListenerOrEventListenerObject]> = [];
  vi.spyOn(window, "addEventListener").mockImplementation((type, listener, options) => {
    if (!listener) return;
    added.push([type, listener]);
    addEventListener(type, listener, options);
  });
  const setItem = Storage.prototype.setItem;

  try {
    const { default: RSpaceThemeProvider } = await import("@/components/RSpaceThemeProvider");
    const { default: theme } = await import("@/theme");
    render(
      <RSpaceThemeProvider theme={theme}>
        <Palette name="Document toolbar palette" />
      </RSpaceThemeProvider>,
    );
    render(
      <RSpaceThemeProvider theme={theme}>
        <Palette name="Account menu palette" />
      </RSpaceThemeProvider>,
    );

    act(() => {
      prefersDark = true;
      preference.dispatchEvent(Object.assign(new Event("change"), { matches: true }));
    });
    const toolbar = screen.getByRole("status", { name: "Document toolbar palette" });
    const menu = screen.getByRole("status", { name: "Account menu palette" });
    expect(root).toHaveClass("light");
    expect(toolbar).toHaveTextContent("light");
    expect(menu).toHaveTextContent("light");
    expect(pendingDarkSheets).toHaveLength(1);

    act(() => {
      for (const ready of pendingDarkSheets) ready();
    });
    expect(root).toHaveClass("dark");
    expect(toolbar).toHaveTextContent("dark");
    expect(menu).toHaveTextContent("dark");
    expect(window.localStorage.getItem("mui-mode")).toBe("system");
  } finally {
    for (const [type, listener] of added) window.removeEventListener(type, listener);
    Storage.prototype.setItem = setItem;
  }
});
